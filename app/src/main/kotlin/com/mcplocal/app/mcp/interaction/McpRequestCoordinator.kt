package com.mcplocal.app.mcp.interaction

import android.util.Log
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.llm.LlmEngine
import com.mcplocal.app.llm.SamplingTurn
import com.mcplocal.app.mcp.McpServerRequestHandler
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageRequest
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageResult
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequest
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequestFormParams
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequestURLParams
import io.modelcontextprotocol.kotlin.sdk.types.ElicitResult
import io.modelcontextprotocol.kotlin.sdk.types.McpException
import io.modelcontextprotocol.kotlin.sdk.types.RPCError
import io.modelcontextprotocol.kotlin.sdk.types.Role
import io.modelcontextprotocol.kotlin.sdk.types.TextContent

/** A sampling request checked and reshaped for the engine. */
internal data class SamplingPlan(
    val systemPrompt: String,
    val history: List<SamplingTurn>,
    val prompt: String,
    val maxOutputTokens: Int,
    /** What the approval dialog shows the user. */
    val preview: String,
)

/**
 * Validates a sampling request and turns it into a [SamplingPlan], or
 * throws [McpException] (`INVALID_PARAMS`) with a reason the server can
 * act on. Pure, so it is unit-tested directly.
 *
 * Rules: text content only (the on-device model here takes text); the last
 * message must be from the user (it is the prompt the model answers); the
 * output budget is the server's `maxTokens`, capped at [maxOutputCap].
 * `modelPreferences` and `temperature` are ignored: there is exactly one
 * local model, and its sampling settings are left at the model's defaults.
 * `includeContext` is ignored too: the user's chat is never shared with a
 * server, which the spec allows a client to decide.
 */
internal fun planSampling(request: CreateMessageRequest, maxOutputCap: Int = MAX_SAMPLING_OUTPUT_TOKENS): SamplingPlan {
    val messages = request.messages
    if (messages.isEmpty()) invalid("The request has no messages")
    val turns = messages.mapIndexed { index, message ->
        val texts = message.content.map { block ->
            (block as? TextContent)?.text
                ?: invalid("Message ${index + 1} contains ${block.type} content; this client supports text-only sampling")
        }
        SamplingTurn(fromUser = message.role == Role.User, text = texts.joinToString("\n"))
    }
    val last = turns.last()
    if (!last.fromUser) invalid("The last message must come from the user")
    if (request.maxTokens <= 0) invalid("maxTokens must be positive, got ${request.maxTokens}")
    // The context window is 8192 tokens (~30k characters); anything bigger can never fit, and
    // feeding it to the engine just burns CPU/battery before failing.
    val totalChars = turns.sumOf { it.text.length } + request.systemPrompt.orEmpty().length
    if (totalChars > MAX_SAMPLING_INPUT_CHARS) {
        invalid("The request is too large for the on-device model ($totalChars characters; limit $MAX_SAMPLING_INPUT_CHARS)")
    }

    val systemPrompt = request.systemPrompt.orEmpty()
    val maxOutputTokens = request.maxTokens.coerceAtMost(maxOutputCap)
    val preview = buildString {
        if (systemPrompt.isNotBlank()) {
            append("Instructions: ").append(systemPrompt.truncated(PREVIEW_SYSTEM_CHARS)).append("\n\n")
        }
        if (turns.size > 1) append("(${turns.size - 1} earlier message(s) included)\n\n")
        append("Prompt: ").append(last.text.truncated(PREVIEW_PROMPT_CHARS))
    }
    return SamplingPlan(systemPrompt, turns.dropLast(1), last.text, maxOutputTokens, preview)
}

/**
 * Answers the requests MCP servers send to this client (Phase 2):
 *
 * - **Sampling (F1):** a server runs a prompt through the on-device model.
 *   The user approves each request (or always allows that server); the
 *   prompt runs in an isolated conversation, never in the chat. A model is
 *   never loaded for a server: if none is loaded, the request fails.
 * - **Elicitation (F2):** a server asks the user to fill in a short form.
 *   Unsupported forms and URL-mode requests are declined.
 */
class McpRequestCoordinator(
    private val engine: LlmEngine,
    private val broker: McpInteractionBroker,
    private val approvals: ToolApprovalStore,
) : McpServerRequestHandler {

    override suspend fun createMessage(serverName: String, request: CreateMessageRequest): CreateMessageResult {
        val plan = planSampling(request)
        requireModelLoaded()

        val approvalKey = ToolApprovalStore.samplingKey(serverName)
        if (approvals.isAllowed(approvalKey) != true) {
            when (broker.askSamplingApproval(serverName, plan.preview, plan.maxOutputTokens)) {
                SamplingDecision.ALLOW_ONCE -> Unit
                SamplingDecision.ALWAYS_ALLOW_SERVER -> approvals.setAlwaysAllowed(approvalKey)
                SamplingDecision.DENY -> throw McpException(USER_REJECTED, "User rejected sampling request")
            }
        }
        // Checked again: the user may have unloaded the model while the dialog was open.
        requireModelLoaded()

        Log.i(TAG, "Running sampling request from '$serverName' (max ${plan.maxOutputTokens} tokens)")
        val text = broker.whileSampling(serverName) {
            try {
                engine.runSampling(plan.systemPrompt, plan.history, plan.prompt, plan.maxOutputTokens)
            } catch (e: Exception) {
                Log.w(TAG, "Sampling for '$serverName' failed", e)
                throw McpException(RPCError.ErrorCode.INTERNAL_ERROR, "On-device generation failed: ${e.message}")
            }
        } ?: throw McpException(RPCError.ErrorCode.INTERNAL_ERROR, "The on-device model produced no text")

        return CreateMessageResult(
            role = Role.Assistant,
            content = TextContent(text),
            model = engine.loadedModelName ?: "on-device",
        )
    }

    override suspend fun elicit(serverName: String, request: ElicitRequest): ElicitResult {
        val params = when (val p = request.params) {
            is ElicitRequestFormParams -> p
            is ElicitRequestURLParams -> {
                // Never advertised (see McpManager), so a compliant server won't send this.
                Log.w(TAG, "Declining URL-mode elicitation from '$serverName'")
                return ElicitResult(action = ElicitResult.Action.Decline)
            }
        }
        val fields = when (val built = buildElicitationForm(params.requestedSchema)) {
            is ElicitationFormBuild.Supported -> built.fields
            is ElicitationFormBuild.Unsupported -> {
                Log.w(TAG, "Declining elicitation from '$serverName': ${built.reason}")
                return ElicitResult(action = ElicitResult.Action.Decline)
            }
        }
        return when (val answer = broker.askElicitation(serverName, params.message, fields)) {
            is ElicitationAnswer.Submit -> ElicitResult(action = ElicitResult.Action.Accept, content = answer.content)
            ElicitationAnswer.Decline -> ElicitResult(action = ElicitResult.Action.Decline)
            ElicitationAnswer.Cancel -> ElicitResult(action = ElicitResult.Action.Cancel)
        }
    }

    private fun requireModelLoaded() {
        if (!engine.isLoaded) {
            throw McpException(
                RPCError.ErrorCode.INTERNAL_ERROR,
                "No model is loaded on the device. Open Bivvy, load a model, then try again.",
            )
        }
    }

    private companion object {
        const val TAG = "McpRequestCoordinator"

        /** The MCP spec's example code for a user declining a sampling request. */
        const val USER_REJECTED = -1
    }
}

private fun invalid(message: String): Nothing = throw McpException(RPCError.ErrorCode.INVALID_PARAMS, message)

private fun String.truncated(max: Int): String = if (length <= max) this else take(max) + "…"

/** Upper bound on one sampling answer, whatever the server asks for: keeps the phone's time and battery bounded. */
internal const val MAX_SAMPLING_OUTPUT_TOKENS = 1024

/** Upper bound on one sampling request's input text; see [planSampling]. */
internal const val MAX_SAMPLING_INPUT_CHARS = 20_000

private const val PREVIEW_SYSTEM_CHARS = 300
private const val PREVIEW_PROMPT_CHARS = 600

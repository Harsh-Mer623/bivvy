package com.mcplocal.app.tools

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.mcplocal.app.actions.DeviceActions

/**
 * Exposes [DeviceActions] to the model as native LiteRT-LM tools, replacing
 * the old `[NOTIFY: ...]`-style text markers. Every method here is
 * pre-approved by default in [com.mcplocal.app.data.ToolApprovalStore] —
 * these are local-only actions, not network calls.
 */
class BuiltinDeviceToolSet(private val deviceActions: DeviceActions) : ToolSet {

    @Tool(description = "[Built-in device tool, not an MCP server] Show a heads-up notification to the user.")
    fun notify(@ToolParam(description = "The message to show") message: String): String =
        deviceActions.notify(message)

    @Tool(description = "[Built-in device tool, not an MCP server] Set an alarm for a specific time today or tomorrow.")
    fun setAlarm(
        @ToolParam(description = "24-hour time, e.g. 07:30") time: String,
        @ToolParam(description = "Label shown when the alarm fires") label: String = "",
    ): String = deviceActions.setAlarm(if (label.isBlank()) time else "$time | $label")

    @Tool(description = "[Built-in device tool, not an MCP server] Turn the camera flashlight on or off.")
    fun setTorch(@ToolParam(description = "'on' or 'off'") state: String): String =
        deviceActions.setTorch(state)

    @Tool(description = "[Built-in device tool, not an MCP server] Vibrate the device for a short duration.")
    fun vibrate(@ToolParam(description = "Duration in milliseconds, 50-5000") millis: String): String =
        deviceActions.vibrate(millis)

    @Tool(description = "[Built-in device tool, not an MCP server] Open the system WiFi panel so the user can toggle WiFi.")
    fun openWifiPanel(): String = deviceActions.openWifiPanel()

    @Tool(description = "[Built-in device tool, not an MCP server] Add an event to the user's default calendar.")
    fun addToCalendar(
        @ToolParam(description = "Start date and time as yyyy-MM-dd HH:mm") dateTime: String,
        @ToolParam(description = "Event title") title: String,
    ): String = deviceActions.addToCalendar("$dateTime | $title")

    @Tool(description = "[Built-in device tool, not an MCP server] Read the device's current battery, storage, and network state.")
    fun getDeviceInfo(): Map<String, Any> = deviceActions.getDeviceInfo()
}

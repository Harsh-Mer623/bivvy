# Phase 2 Plan — Richer MCP Client + Hardening

**Status:** Planned, not started · **Date:** 2026-12-21
**Builds on:** [ARCHITECTURE.md](../ARCHITECTURE.md) (phases P1–P7 done; P8–P9 partial)

This document says **what** we are building next and **why**. It contains no code. Any developer or AI agent should be able to read it and understand the intended behaviour, the boundaries, and how to tell when each item is done.

---

## 1. Where the app stands today

Bivvy is an offline-first Android assistant. A local LLM (Gemma via LiteRT-LM) runs on the phone. It can call built-in device tools and tools from MCP servers, and it has persistent memory, an editable personality ("Soul"), a background heartbeat and model-generated UI screens.

Gaps this phase closes:

- **The MCP client only uses tools.** It connects to a server, lists its tools and calls them, and ignores the rest of the protocol. Servers built with modern frameworks such as FastMCP (Python) also expect a client that supports **sampling**, **elicitation** and **MCP Apps (interactive UI)**.
- **Private data is stored unencrypted.** Memories and chat history are plain JSON files, and secrets use a library Google deprecated in 2025.
- **Reliability and speed gaps:** no MCP reconnect, no handling of low memory, no NPU or multi-token-prediction speedups, and long chats overflow the context window.

## 2. Goals

1. MCP servers can **borrow the on-device model** (sampling), so they get AI features with no API key and no cloud.
2. MCP servers can **ask the user a question mid-task** (elicitation).
3. MCP servers can **show their own interactive UI** inside the chat (MCP Apps).
4. Everything personal at rest is **encrypted**.
5. The app **recovers from failures** (lost connections, low memory, long chats) and **runs faster** on capable hardware.

## 3. Non-goals for this phase

These are deliberately excluded:

- OAuth 2.1 sign-in for MCP servers (planned for Phase 3; servers that need it stay unsupported for now)
- A general shell tool (`shell.run`) or an in-app terminal
- Running Python or FastMCP servers inside the on-phone sandbox
- The chart component for generated screens
- Settings export/import, Hilt migration, any cloud LLM fallback

---

## 4. Features

Each feature lists the user-facing behaviour, the rules, and when it counts as done.

### F1. MCP Sampling: servers use the on-device model ⭐ highest value

**What it is:** In MCP, a server can send the client a "sampling request": *please run this prompt through your LLM and give me the answer.* We will answer these requests with the local Gemma model.

**Why it matters:** A server author (for example, using FastMCP) can write tools like "summarize this page" or "classify these emails" without bundling or paying for an LLM. On our app those calls run privately on the phone. Few MCP clients offer this, so it sets us apart.

**Behaviour:**
- When connecting, the client tells each server that it supports sampling.
- When a sampling request arrives, the app shows an **approval prompt** with the server name, a short preview of the prompt, and Allow once / Always allow for this server / Deny. This reuses the existing tool-approval pattern and its stored "always allow" choices.
- If approved, the prompt runs as an **isolated one-off generation**. It does not enter the user's chat history, and the result goes back to the server.
- Server-requested parameters (max tokens, temperature, system prompt) are honoured where the local engine supports them and safely capped otherwise. Model preferences or hints from the server are ignored, because only one local model exists.
- If no model is loaded, the request fails with a clear error message to the server. The app must **not** silently load a model, which costs battery and time.
- A small chat indicator shows that a server is using the model, so the user is never surprised by GPU activity.

**Rules and limits:**
- Only **text** sampling in this phase; image or audio inputs are rejected with a clear error.
- Each sampling call has a hard token cap and a timeout.
- Hard requirement: the engine serialises all inference through one lock. A sampling request arrives *while a tool call is running*. The design **must make sure the chat generation is not holding the engine lock during tool execution**, or sampling will deadlock. Verify this before building.
- Sampling requests should respect the same "already-loaded model only" rule as the heartbeat.

**Done when:** a test MCP server (a few lines of FastMCP) can call sampling, the user sees and approves the prompt, the local model answers, the server receives the text, and the chat history is unchanged. Denying and "no model loaded" both return clean errors.

### F2. MCP Elicitation: servers can ask the user questions

**What it is:** During a tool call, a server can pause and ask the user for structured input, such as "Which account?", "Confirm deleting 3 files?" or "Enter the city name". The request includes a simple schema (text, number, yes/no, choice from a list).

**Why it matters:** Servers can then stay interactive and safe without guessing, and destructive actions get explicit user confirmation.

**Behaviour:**
- The client tells each server that it supports elicitation.
- An incoming request shows a **dialog/bottom sheet generated from the schema**: text fields, number fields, toggles, and single-choice lists. The server's message is shown as the question, clearly labelled with the server's name.
- The user can **Submit**, **Decline**, or **Cancel**, and the server gets the matching response.
- Input is checked against the schema before it is sent (required fields, types, allowed options).
- Unanswered requests time out and are reported to the server as cancelled.

**Rules and limits:**
- Flat schemas only (no nested objects); unsupported schemas are declined with a reason.
- Every elicitation dialog shows a warning reminding the user that the server, not the assistant, is asking. This matters most for anything that looks like a password or secret.
- One elicitation at a time; others wait in a queue.

**Done when:** a test server can ask for a text value, a yes/no confirmation and a choice, and receives the correct value, decline or cancel in each case.

### F3. MCP Apps: server-provided interactive UI

**What it is:** The MCP Apps extension lets a tool return a reference to an **HTML user interface** (a `ui://` resource) instead of only text. FastMCP supports this via "interactive tools". The client displays that UI, and the UI can talk back to the server through the client.

**Why it matters:** Servers can ship rich interfaces (forms, tables, dashboards, pickers) that a small on-device model could never generate reliably.

**Behaviour:**
- When a tool result points to a UI resource, the app fetches it from the server and shows it **inline in the chat** as a card. The card is shown in a sandboxed web view and can be expanded to full screen.
- The UI can (a) call that same server's tools, (b) send a message into the chat as if the user typed it, and (c) request to open a link. All of this goes through a narrow message bridge, never direct access.
- Tool calls made from inside the UI go through the **same approval gate** as model-initiated calls.
- The model is also given the tool's plain text result, so the conversation still makes sense without the UI.
- This sits beside our existing JSON "generated screens". Those remain the model's own UI; MCP Apps are the *server's* UI.

**Security rules (required):**
- JavaScript runs in an isolated web view with no access to app files, cookies, other servers, or Android APIs.
- Network access from the UI is blocked unless the server declares allowed domains, which are then the only ones allowed.
- The UI can only reach the server that provided it.
- Links open in the external browser, never inside the app.

**Done when:** a FastMCP `app=True` test tool displays inline, a button inside it calls a server tool (with approval), and a "send to chat" action creates a user message. A UI that tries to reach an undeclared domain is blocked.

### F4. Encrypted storage and replacing the deprecated library

**What:** Encrypt memories, chat history and MCP server configs (which contain API tokens in headers) at rest. Replace `androidx.security:security-crypto` (deprecated by Google, no further releases) with an encryption key held in the Android Keystore.

**Behaviour:** Invisible to the user. On first launch after the update, existing plain files are **migrated once**, then the plain copies are deleted. If migration fails, the old data is kept and the error is logged; no data is lost.

**Decision to make first:** stay with simple encrypted files (data is small) or move to Room with SQLCipher as the original architecture planned. Recommendation: **encrypted files now**, Room later only if search or performance needs it.

**Done when:** no personal data or token is readable in app storage on a rooted device or in a backup, and an upgrade from the current version keeps all user data.

### F5. MCP connection reliability

**What:** If an MCP server drops, reconnect automatically with growing delays (exponential backoff with a maximum) instead of staying broken until restart.

**Behaviour:** The Servers screen shows each server as Connected, Reconnecting (attempt N) or Failed, with a manual Retry button. A tool call to a disconnected server tries one quick reconnect before failing. Stdio servers whose sandbox process died are restarted.

**Done when:** turning flight mode off and on, or killing a stdio server process, ends with the server reconnected and no app restart.

### F6. Low-memory safety

**What:** When Android reports memory pressure, the app releases the model instead of being killed.

**Behaviour:** On a critical memory warning while idle, unload the model. Never unload mid-generation; cancel cleanly first. The chat shows "Model unloaded to free memory — tap to reload". The heartbeat and sampling already refuse to cold-load, so nothing reloads behind the user's back.

**Done when:** simulating a critical memory warning unloads the model without a crash, and the user can reload with one tap.

### F7. Faster inference: NPU and multi-token prediction

**What:** Use the LiteRT-LM features the app currently skips. The **NPU backend** runs on supported chips, and **multi-token prediction (MTP)** speeds up text output; Google recommends MTP for all GPU use.

**Behaviour:** Backend order becomes NPU, then GPU, then CPU, keeping today's automatic fallback. MTP is enabled on GPU/NPU when the model supports it. Settings shows which backend is active and offers a "force CPU" switch for troubleshooting.

**Done when:** on a supported device the NPU or MTP path is used and measurably faster (tokens per second recorded before and after), and unsupported devices still fall back cleanly.

### F8. Long-conversation handling (context compaction)

**What:** When a chat nears the model's context limit, older turns are summarised instead of failing or being dropped.

**Behaviour:** When usage passes about 75% of the context window, older messages are summarised into one short "earlier in this chat" note using the local model, and the recent turns are kept word for word. The user sees a small "conversation compacted" marker. The full history stays visible on screen; only what is sent to the model shrinks.

**Done when:** a very long chat continues working with no context-overflow errors, and the model can still recall key facts from the summarised part.

---

## 5. Build order

| Step | Feature | Reason for the order |
|---|---|---|
| 0 | **Pre-check:** confirm the MCP Kotlin SDK version supports sampling, elicitation and MCP Apps; upgrade if needed (currently 0.15.0; the latest MCP spec is 2026-07-28) | Everything in F1–F3 depends on it |
| 1 | F4 Encryption | Protects user data before new features add more data |
| 2 | F5 Reconnect | Gives F1–F3 a stable base |
| 3 | F2 Elicitation | Smallest protocol feature; establishes the "server asks the user" dialog pattern |
| 4 | F1 Sampling | Highest value; reuses the approval pattern from step 3 |
| 5 | F3 MCP Apps | Largest and most security-sensitive; builds on 3–4 |
| 6 | F6, F7, F8 | Independent quality work; can run in parallel |

## 6. Testing approach

- Write **one small FastMCP test server** (Python, run on a PC, connected over HTTP) that demonstrates sampling, elicitation and an `app=True` UI tool. It is the reference for F1–F3 and for regression checks.
- Unit-test the decision logic (approval choices, schema-to-form mapping, schema checks, backoff timing, compaction trigger) in the same style as the existing tests in `app/src/test`.
- Test manually on at least one GPU device and one emulator (CPU-only).

## 7. Risks

| Risk | Mitigation |
|---|---|
| Kotlin SDK lags the new spec | Step 0 pre-check; if it is missing, handle the raw protocol messages ourselves for the smallest feature first, or defer F3 |
| Sampling deadlocks against the chat's engine lock | Explicit design check in F1 before building |
| Small model gives poor sampling answers | Token caps and clear errors; the server's own fallback is the server's responsibility |
| MCP Apps web content is an attack surface | Strict sandbox rules in F3; approval gate on every tool call from the UI |
| Encryption migration loses data | One-time migration that keeps the originals until it succeeds |
| NPU support differs a lot by chip | Automatic fallback chain plus a force-CPU switch |

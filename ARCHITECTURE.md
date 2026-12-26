# Kai-Inspired Local-LLM Android Assistant with MCP — Architecture Plan v2

An offline-first, single-APK Android assistant modeled after [Kai 9000](https://kai9000.com) ([github.com/SimonSchubert/Kai](https://github.com/SimonSchubert/Kai), Apache-2.0): an open-source AI that remembers, acts autonomously, executes tools, connects to MCP servers, and generates full interactive screens — running entirely on-device via LiteRT-LM (Gemma etc.).

Reference implementation to study: `github.com/SimonSchubert/Kai` (Kotlin Multiplatform + Compose Multiplatform). We build **Android-native single app** (no KMP needed unless later desired), reusing its proven feature design.

---

## 1. Product Pillars (from Kai)

| Pillar | Meaning |
|---|---|
| Remembers | Persistent memory of facts/prefs/learnings across conversations |
| Has a Soul | Fully customizable personality via editable system prompt + presets |
| Acts | Tool execution loop + remote MCP servers + sandboxed shell |
| Watches | Autonomous "heartbeat" self-checks that surface what needs attention |
| Builds Screens | Generates full interactive UI panels (quizzes, dashboards, recipes), not just chat bubbles |
| Private | On-device inference, encrypted local storage, no accounts, no tracking |

---

## 2. High-Level Architecture

```
┌──────────────────────────────────────────────────────────────┐
│                       Android App                            │
│                                                              │
│  ┌───────────────────── Compose UI ─────────────────────┐    │
│  │ Chat · Memories · Soul Editor · Servers · Models ·   │    │
│  │ Terminal · Interactive Screens · Settings            │    │
│  └───────────────▲──────────────────────────────────────┘    │
│                  │                                           │
│         ┌────────┴─────────┐      ┌───────────────────┐     │
│         │   Agent Loop     │◄────►│   Tool Registry   │     │
│         │ (ViewModel +     │      │ builtin │ MCP │   │     │
│         │  tool-use cycle) │      │         │shell│   │     │
│         └───┬──────────┬───┘      └─────┬─────────────┘     │
│             │          │                │                   │
│    ┌────────▼───┐  ┌───▼──────────┐     │ Streamable HTTP   │
│    │ LLM Engine │  │ Memory Store │     ▼                   │
│    │ LiteRT-LM  │  │ Room + hit   │  ┌──────────┐           │
│    │ (Gemma…)   │  │ promotion    │  │MCP Client│──► servers│
│    └────────────┘  └───▲──────────┘  └──────────┘           │
│                        │                                    │
│              ┌─────────┴────────┐                           │
│              │ Heartbeat Worker │ WorkManager, 30 min       │
│              └──────────────────┘                           │
│                                                             │
│  ┌──────────────────────────────────────────────────┐       │
│  │ Linux Sandbox: proot + Alpine (~3 MB), optional  │       │
│  │ bash/python3/node/git; in-app terminal           │       │
│  └──────────────────────────────────────────────────┘       │
└──────────────────────────────────────────────────────────────┘
```

---

## 3. Core Subsystems

### 3.1 LLM Engine ✅ FINALIZED
- **LiteRT-LM Kotlin API** (`google-ai-edge/LiteRT-LM`) — same runtime Kai uses for Gemma 4 E2B/E4B.
- GPU/NPU delegates, MTP multi-token prediction (~3x decode speedup), streaming tokens as `Flow<String>`.
- Models `.litertlm` from Hugging Face (`litert-community/*`); one-time download or SAF side-load → then 100% offline.
- Swappable behind `interface LlmEngine` (fallbacks: MediaPipe GenAI, llama.cpp JNI).
- Native LiteRT-LM tool-use/function-calling API preferred over hand-parsed JSON.

### 3.2 Agent Loop (Chat ↔ Tools)
State machine per turn:
`GENERATE → parse tool call → APPROVAL GATE (unless allow-listed) → EXECUTE → append result → GENERATE … → final answer`
- Max ~8 iterations; streaming token updates throughout.
- Tools come from three registries merged into one prompt/tool schema set:
  1. **Built-in tools** (below), 2. **MCP server tools**, 3. **Sandbox shell tool**.

### 3.3 Built-in Tool Set (Kai parity)
| Tool | Notes |
|---|---|
| memory.save / memory.search / memory.delete | see 3.4 |
| notification.send | local push-style heads-up |
| alarm.set / reminder.set | AlarmManager / exact alarms |
| calendar.add | ContentProvider CalendarContract |
| web.search + fetch.page | only outbound call besides MCP; user-enabled, optional |
| device.info | battery, storage, network state |
| shell.run | routes into Linux Sandbox (see 3.7) |

### 3.4 Persistent Memory System (Kai's killer feature)
- Room table `memories(id, content, category, hitCount, createdAt)`.
- The agent calls memory tools during conversation to store/recall facts & preferences.
- **Promotion rule**: when a memory's `hitCount >= 5`, inject it permanently into the assembled system prompt (Kai's rule); demote/delete via review.
- Memory review pass included in Heartbeat.

### 3.5 Soul (Personality System)
- Editable system prompt stored locally; presets: Short & Direct, Tutor, Creative Writer, Custom.
- Prompt assembly order at each turn: `Soul + promoted memories + tool schemas + conversation window`.

### 3.6 Heartbeat (Autonomous Self-Check)
- **WorkManager periodic worker, every 30 min between 8:00–22:00** (user-configurable quiet hours).
- Runs a cheap LLM self-check prompt over: pending reminders, recent memories needing consolidation, stale items.
- Output: either silence (all good) or a user notification summarizing what needs attention.
- Uses the same loaded model when warm; skips silently if model unloaded/device idle-constrained.

### 3.7 Linux Sandbox (Android)
- **proot + Alpine Linux rootfs (~3 MB download)**, no root required — exactly Kai's approach (`build-proot.sh` in their repo is the recipe to study).
- One-tap package installs: bash, curl, git, jq, python3/pip, node.
- In-app interactive terminal screen + `shell.run` tool so the AI can run commands/scripts/data processing.
- Sandboxed entirely inside app-private storage; no host access.

### 3.8 MCP Integration ✅ FINALIZED
- Official **MCP Kotlin SDK** (`io.modelcontextprotocol:kotlin-sdk-client`) + Ktor CIO, `StreamableHttpClientTransport`.
- Multi-server; tools namespaced `server__tool`; **auto-reconnect on app start** (Kai behavior).
- **Curated one-tap server list** (free/no-key like Kai's: Context7 docs, MDN, DeepWiki, Jina URL→markdown, Open-Meteo weather, CoinGecko, Yahoo Finance…).
- Per-tool approval gate with "always allow" per server/tool.

### 3.9 Interactive Generated UI ("Screens, not just text")
- The model can respond with a structured JSON screen spec instead of prose:
  ```json
  { "type": "screen", "title": "...", "components": [
      {"type":"card","title":"..."},{"type":"stat","label":"HP","value":80},
      {"type":"choice","buttons":["Attack","Flee"]},
      {"type":"list","items":[...]}, {"type":"chart", ...} ] }
  ```
- A small Compose renderer maps spec → native components; button taps feed back into the conversation as user actions.
- Enforced via constrained prompting + tolerant parser (LiteRT-LM tool-use API can emit this as a pseudo-tool `render_screen`).

### 3.10 Storage & Privacy
- SQLCipher (or EncryptedFile) for conversations/memories; secrets in Keystore-backed EncryptedSharedPreferences.
- Settings export/import as encrypted JSON file.
- No telemetry/analytics. Outbound traffic limited to: model downloads (one-time), MCP servers, optional web-search tool.

---

## 4. Tech Stack Summary ✅ FINALIZED

| Layer | Choice |
|---|---|
| Language | Kotlin 2.x, minSdk 26, single module-per-layer Gradle setup |
| UI | Jetpack Compose + Material 3, Navigation Compose |
| LLM | LiteRT-LM Kotlin API (Gemma 3n/4, .litertlm, GPU+NPU+MTP) |
| MCP | `io.modelcontextprotocol:kotlin-sdk-client` + Ktor CIO (SSE) |
| Background | WorkManager (heartbeat), AlarmManager (reminders/alarms) |
| Persistence | Room (+ SQLCipher encryption), DataStore for settings |
| DI | Hilt |
| Serialization | kotlinx.serialization |
| Sandbox | proot + Alpine rootfs |

---

## 5. Build Phases (revised)

| Phase | Deliverable |
|---|---|
| **P1** | Skeleton: Compose chat + LiteRT-LM load/stream (Gemma), model manager, SAF import/download |
| **P2** | Soul editor (presets + custom), prompt assembly pipeline |
| **P3** | Memory system: Room store, memory tools, hitCount≥5 promotion |
| **P4** | Tool registry + agent loop with approval gate + first built-ins (notifications, alarms, calendar, device info) — done (2026-08-26), see `docs/superpowers/plans/2026-08-26-tool-registry-heartbeat-screens.md` |
| **P5** | MCP: SDK client, multi-server manager, curated list, auto-reconnect |
| **P6** | Heartbeat worker (30-min self-checks + notifications) — done (2026-08-26) |
| **P7** | Interactive generated screens (JSON spec → Compose renderer) — done (2026-08-26), chart component deferred |
| **P8** | Linux sandbox: proot/Alpine bootstrap, terminal UI, `shell.run` |
| **P9** | Hardening: SQLCipher, export/import, reconnects/backoff, memory-pressure unload, QA |

Ship value early: P1–P4 already form a useful private assistant; P5+ are differentiators.

---

## 6. Key Risks & Mitigations

| Risk | Mitigation |
|---|---|
| Small models produce malformed JSON (tools/screens) | LiteRT-LM native tool-use API; tolerant extractor; retry-with-error feedback |
| Context window pressure (memory + schemas + history) | Compact schema rendering, per-server tool toggles, sliding window + summary compaction |
| proot sandbox complexity | Port Kai's proven `build-proot.sh` pipeline; keep P8 last, feature-flagged off by default |
| Battery/budget of heartbeat | Only runs when model already warm or batched; strict quiet hours; skip on battery-saver |
| SSE flakiness across MCP servers | Timeouts, backoff reconnect, non-streaming fallback POST |

---

## 7. References
- Kai 9000 site: https://kai9000.com · Repo: https://github.com/SimonSchubert/Kai (study `composeApp/`, `CLAUDE.md`, `build-proot.sh`)
- LiteRT-LM: https://github.com/google-ai-edge/LiteRT-LM (Kotlin guide: ai.google.dev/edge/litert-lm/android)
- MCP Kotlin SDK: https://github.com/modelcontextprotocol/kotlin-sdk
- Reference gallery app: https://github.com/google-ai-edge/gallery

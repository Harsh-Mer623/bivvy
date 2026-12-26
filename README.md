# Bivvy

A private AI assistant that runs on your Android phone. The language model runs **on the phone** (no cloud account, no API key), remembers things about you, and can do things on the device: set alarms, add calendar events, use the flashlight, and call tools from MCP servers.

> **Status: early (v0.1.0).** It has mostly been tested on one phone (Android 17). Expect rough edges.

## What it does

- **Chat with a local model.** Runs Google's Gemma 4 (`.litertlm` files) through [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM). It tries the GPU first and falls back to the CPU.
- **Models tab.** Recommends a model for your phone, downloads it once from Hugging Face, and lets you add your own (paste a Hugging Face link, or import a file). A Hugging Face token is only needed for private or gated models.
- **Device tools.** Notifications, alarms, flashlight, vibration, Wi-Fi panel, calendar events, battery and storage info. Tools with a bigger effect (web access, deleting memory, MCP server tools) ask for your approval first. You can review or revoke approvals in Settings.
- **Memory and personality.** It saves facts you ask it to remember and can edit a short "Personality" text. Memory can be viewed, edited, exported and deleted.
- **MCP servers.** Connect remote [MCP](https://modelcontextprotocol.io) servers (Streamable HTTP), or run local ones. Built-in shortcuts: Weather, DeepWiki and Context7. Server tool lists are shortened to fit the small model's context window.
- **Web tools.** Optional web search (DuckDuckGo) and page reading, limited to public `https` addresses.
- **Check-ins.** Optional hourly background check-ins.

## Privacy: what leaves the phone

Answers are generated on the device. These are the only network connections the app makes:

| When | Where |
|---|---|
| You download a model | `huggingface.co` (your token, if you set one, is only ever sent to Hugging Face hosts) |
| You use web search or page reading | `html.duckduckgo.com`, or the page you asked for |
| You connect an MCP server | The server address you added. The shortcuts use `open-meteo.caseyjhand.com` (Weather, run by an independent developer), `mcp.deepwiki.com` and `mcp.context7.com` |
| You start your first local MCP server | `dl-cdn.alpinelinux.org` (about 100 MB, once) |

Everything is stored in the app's private storage. Chats, memory, tokens and MCP server settings (including their headers) are also encrypted at rest. There are no analytics and no ads.

## Requirements

- Android 8.0 or newer. The release APK is 64-bit ARM (`arm64-v8a`) only.
- Enough free space and RAM for a model. The recommended model (Gemma 4 E2B) is about 2.5 GB; a phone with about 5 GB of RAM or more is a good start.

## Install

1. Download the APK from the [Releases](../../releases) page.
2. Open it on your phone and allow installs from your browser or file manager when asked.
3. Open Bivvy, go to **Models**, and download the recommended model.

Each release lists the APK's SHA-256 checksum so you can verify the download.

## Build from source

You need Android Studio (or JDK 17+) and the Android SDK.

```
./gradlew assembleDebug          # debug APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # unit tests
```

To build a release APK you must create your own signing key; the project does not contain one. Never commit it.

More about the design: [ARCHITECTURE.md](ARCHITECTURE.md), [docs/UX-REDESIGN.md](docs/UX-REDESIGN.md), [docs/PHASE-2-PLAN.md](docs/PHASE-2-PLAN.md).

## License

[Apache License 2.0](LICENSE). Third-party components, including GPL/LGPL libraries used to run local MCP servers, are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). AI models you download keep their own licences.

Bivvy's design is inspired by [Kai 9000](https://github.com/SimonSchubert/Kai).

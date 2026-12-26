# Third-party notices

Bivvy is licensed under the Apache License 2.0 (see `LICENSE`). It includes or uses the following
third-party material.

## Native libraries in `app/src/main/jniLibs/` (GPL / LGPL)

These 11 files are **unmodified copies** of the prebuilt libraries in the
[Kai 9000](https://github.com/SimonSchubert/Kai) repository (Apache-2.0), commit
`819eeb7c86a5e38a88b733e1b14899d9616457ca`, folder `androidApp/src/main/jniLibs/`. Each file's git blob
hash was checked against that commit. They are used to run optional local MCP servers in a private
Linux environment on the phone.

| Files | Program | Licence | Source (exact version) |
|---|---|---|---|
| `libproot.so`, `libproot-loader.so`, `libproot-loader32.so` | PRoot (Termux fork) | GPL-2.0 | <https://github.com/termux/proot/tree/4dba3afbf3a63af89b4d9c1a59bf2bda10f4d10f> |
| `libtalloc.so` | talloc 2.4.3 | LGPL-3.0 | <https://www.samba.org/ftp/talloc/talloc-2.4.3.tar.gz> |

- Both were built with `build-proot.sh`, copied into this repo at `third_party/proot/build-proot.sh` (three header lines added)
  (it pins the proot commit and the talloc version above).
- PRoot runs as a **separate process**. It is not linked into Bivvy's own code. talloc is dynamically
  linked by PRoot.
- Full licence texts: `licenses/GPL-2.0.txt` and `licenses/LGPL-3.0.txt`.

**Written offer.** For at least three years from the date of each Bivvy release that contains these
files, you can get the complete corresponding source code of PRoot and talloc from the URLs above. If
those ever stop working, open an issue on this repository and the source will be provided.

PRoot is Copyright (C) STMicroelectronics and the PRoot developers. talloc is Copyright (C) Andrew
Tridgell, Stefan Metzmacher and contributors.

## Font

- **Literata** (upright and italic) — SIL Open Font License 1.1, Copyright 2017 The Literata Project Authors
  (<https://github.com/googlefonts/literata>). Text: `licenses/OFL-Literata.txt`.

## Libraries (not bundled as source; pulled in by Gradle)

- AndroidX, Jetpack Compose and Material 3, Kotlin, kotlinx.coroutines / serialization / io, Ktor,
  Apache Commons Compress, WorkManager, LiteRT-LM — Apache License 2.0.
- MCP Kotlin SDK — MIT for existing code, Apache-2.0 for newer contributions (the project is moving
  from MIT to Apache-2.0).

## Downloaded at run time (not part of this repository)

- **AI models** (Gemma, Qwen and others) are downloaded from Hugging Face by the user and keep their own
  licences. Gemma 4 is Apache-2.0; earlier Gemma models use the Gemma Terms of Use.
- **Alpine Linux** root filesystem (3.22), downloaded from `dl-cdn.alpinelinux.org` the first time a
  local MCP server is started. It contains many packages with their own open-source licences.

## Inspiration

Bivvy's design (memory promotion, heartbeat, Linux sandbox) is inspired by Kai 9000
(<https://github.com/SimonSchubert/Kai>, Apache-2.0).

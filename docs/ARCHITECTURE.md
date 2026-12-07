# `hc-android` Architecture

`hc-android` is an original, native Kotlin + Jetpack Compose (Material 3) Android client designed specifically for **[herdr-core](https://github.com/herdrdev/herdr-core)** and aligned with **herdr-app (`hcapp`)** and **hctui**. All code in this repository is written from scratch for the Herdr ecosystem, with native C/C++ JNI bridges to open-source **Ghostty (`libghostty.so`)** and **whisper.cpp (`libhc_whisper.so`)**.

---

## Module Overview

| Module | Package | Responsibilities |
| --- | --- | --- |
| `:core:herdr` | `dev.herdr.core.herdr` | Native `herdr-core` framed wire protocol (`[channel u32 LE][kind u8][len u32 LE][payload]`), gen 1 `hello` handshake, Channel 0 concurrent JSON-RPC 2.0, `terminal.attach` (interactive + observe-only) with `CREDIT` flow control, `events.subscribe` NDJSON `EventLines`, byte-compatible `"herdr-app"` shared document model (`doc.get`/`doc.set`), workspace/agent priority rollup (`blocked > done > working > idle`), `ChatSessionParser`, `JsonlSessionReader` (remote Claude Code / Codex JSONL transcripts + subagent timelines), and `DiffParser`. |
| `:core:terminal` | `dev.herdr.core.terminal` | Native `libghostty.so` JNI bridge (`GhosttyNativeBridge`) + `VtEmulator` supporting reflow, TrueColor, graphemes, Kitty Graphics Protocol (`APC G`), Sixel (`DCS ... q`), `OSC 8` hyperlinks, `OSC 52` clipboard, `OSC 7501` Herdr agent status, 11+ terminal themes with QR JSON import/export (`TerminalThemes`), `KeyEncoder`, `RuneStrokeRecognizer` (`$1` unistroke gesture recognition), and `DictationEngine`. |
| `:core:transport` | `dev.herdr.core.transport` | True native **Mosh SSP** UDP roaming client (`Aes128Ocb3` RFC 7253 verified, `MoshProtobuf` Protocol v2, `MoshUdpClient` with fragmentation, zlib, SRTT, and `NetworkRoamingMonitor` Wi-Fi↔5G seamless socket rebinding), SSH2 (`SshTransport`: `hc connect`, PTY, `tmux`, ET, ProxyJump, SFTP, local port forward), NFC ISO-7816 YubiKey PIV driver (`PivSmartCardManager`), Bonjour `_ssh._tcp.` LAN discovery (`BonjourSshDiscovery`), URI/QR parser (`HostUriParser`), and Tink AEAD encrypted vault (`EncryptedKeyStore`). |
| `:app` | `dev.herdr.android` | Jetpack Compose Material 3 Android app with `libghostty.so` Canvas renderer (Kitty/Sixel inline images, ligatures, custom `.ttf` font import, PNG screenshot share), `libhc_whisper.so` offline voice dictation + `DictationForegroundService`, Camera QR scanner (hosts + themes), NFC PIV reader, Biometric App Lock, SSH Agent Sign Approval modal, Home Screen Agent Status Widget, 6 switchable launcher icons, 7-language i18n, Gesture Rune Drawing canvas (+ Volume Down trigger), Chat Minimap & Subagent Pulse, Diff/Files/Web Preview, and interactive Demo Workspace. |

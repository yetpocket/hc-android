# `hc-android` Architecture

`hc-android` is an original, native Kotlin + Jetpack Compose (Material 3) Android client designed specifically for **[herdr-core](https://github.com/herdrdev/herdr-core)** and aligned with **herdr-app (`hcapp`)** and **hctui**. All code in this repository is written from scratch for the Herdr ecosystem.

---

## Module Overview

| Module | Package | Responsibilities |
| --- | --- | --- |
| `:core:herdr` | `dev.herdr.core.herdr` | Native `herdr-core` framed wire protocol (`[channel u32 LE][kind u8][len u32 LE][payload]`), gen 1 `hello` handshake, Channel 0 concurrent JSON-RPC 2.0, `terminal.attach` (interactive + observe-only) with `CREDIT` flow control, `events.subscribe` NDJSON `EventLines`, byte-compatible `"herdr-app"` shared document model (`doc.get`/`doc.set`), workspace/agent priority rollup (`blocked > done > working > idle`), `ChatSessionParser`, and `DiffParser`. |
| `:core:terminal` | `dev.herdr.core.terminal` | Pure Kotlin VT100/VT220/xterm-256/TrueColor emulator (`VtEmulator`) with alternate screen, 4000-line scrollback, CJK/Emoji double-width glyphs, `OSC 8` hyperlinks, `OSC 52` clipboard, `OSC 7501` Herdr agent status reporting, 11 curated terminal themes (`TerminalThemes`), `KeyEncoder` (modifiers, SGR mouse, Herdr/tmux/Claude/Codex shortcuts & custom runes), and `DictationEngine` (whole-word replacement rules & transcription history). |
| `:core:transport` | `dev.herdr.core.transport` | SSH2 transport (`SshTransport`) supporting remote `hc connect`, interactive PTY shells, `tmux` session discovery/attach, Mosh & Eternal Terminal bootstrap, ProxyJump jump hosts, SFTP remote browsing & file upload, local port forwarding, native Android Bonjour (`_ssh._tcp.`) LAN discovery (`BonjourSshDiscovery`), `hc://`/`herdr://`/`ssh://`/JSON pairing URI parser (`HostUriParser`), and Tink AEAD + Android Keystore encrypted vault (`EncryptedKeyStore`) with Ed25519/ECDSA/RSA key generation and TOFU host key pinning. |
| `:app` | `dev.herdr.android` | Jetpack Compose Material 3 Android app with native Canvas terminal + Android IME `InputConnection`, bundled JetBrains Mono Nerd Font, Spaces + Agents-only navigation drawer, split pane tree & zoom, worker Peek overlay, dual-mode Terminal ↔ Structured Agent Chat View, Agent Inbox & Android notification quick actions, Git Diff Viewer, Remote File Browser, Web Preview Browser, Command Palette (`^P`), Accessory Toolbar, Voice Dictation, Zen Mode & touch gestures, and an interactive built-in Demo Workspace. |

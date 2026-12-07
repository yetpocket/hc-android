# hc-android

Native Kotlin + Jetpack Compose (Material 3) Android client built specifically for **[herdr-core](https://github.com/herdrdev/herdr-core)** and aligned with **herdr-app (`hcapp`)** and **hctui**. All code in this repository is written from scratch for Herdr.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the module architecture and feature overview.

## Modules

- **`:core:herdr`** — Native `herdr-core` framed wire protocol (`[channel u32 LE][kind u8][len u32 LE][payload]`, gen 1 `hello`, JSON-RPC 2.0 channel 0, `terminal.attach` interactive & observe streams, `CREDIT` flow control, `events.subscribe` NDJSON `EventLines`, byte-compatible `"herdr-app"` shared document model, workspace/agent priority rollup, `ChatSessionParser`, and `DiffParser`).
- **`:core:terminal`** — VT100/VT220/xterm-256/TrueColor emulator (`VtEmulator`) with scrollback, East Asian double-width glyphs, `OSC 8` hyperlinks, `OSC 7501` Herdr agent status, `OSC 52` clipboard, 11 curated themes (`Herdr Dark`, `Herdr Paper Light`, `Catppuccin`, `Tokyo Night`, `Dracula`, `Gruvbox`, `Nord`, `Solarized`, `Rosé Pine Dawn`), `KeyEncoder` (Herdr/tmux/Claude/Codex shortcuts & SGR mouse), and `DictationEngine` (whole-word replacement rules).
- **`:core:transport`** — Multi-transport SSH2 layer (`JSch 2.28.8`) supporting `hc connect` over SSH, interactive PTY shells, `tmux` discovery/attach, Mosh & Eternal Terminal bootstrapping, ProxyJump jump hosts, SFTP remote file browsing & upload, SSH local port forwarding, native Android Bonjour `_ssh._tcp.` LAN discovery, `hc://`/`herdr://`/`ssh://`/JSON URI pairing, and hardware-backed Tink AEAD encrypted SSH key storage (with Ed25519/ECDSA/RSA key generation & TOFU host key pinning).
- **`:app`** — Jetpack Compose Material 3 Android UI with high-FPS Canvas terminal + real Android IME (`InputConnection`), bundled JetBrains Mono Nerd Font, Spaces + Agents-only sidebar drawer, Split Pane tree & Zoom, Peek worker terminals, Dual-Mode Terminal ↔ Structured Agent Chat View, Agent Inbox & Android Notification actions, Git Diff Viewer, Remote File Browser, Embedded Web Preview Browser, Command Palette (`^P`), Customizable Accessory Toolbar (`Esc`, `Tab`, `⇧Tab`, sticky `Ctrl`/`Alt`, D-Pad, One-Shot Arm Right-Click, `Mic`, `Runes`), Voice Dictation with dictionary, Zen Mode & touch gestures, and an interactive built-in Demo Workspace.

## Building & Testing

```bash
# Run all unit tests across all 4 modules
./scripts/build.sh test

# Build debug APK (app/build/outputs/apk/debug/app-debug.apk)
./scripts/build.sh debug

# Run all tests + assemble debug APK
./scripts/build.sh check
```

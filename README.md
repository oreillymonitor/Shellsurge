# ShellSurge

<p align="center">
  <b>A cross-platform SSH and terminal client for Android and Linux desktop, built on <a href="https://github.com/LordOfPolls/Shellwave">Shellwave</a> for remote development and agentic coding workflows.</b>
  <br>
  Shared Kotlin Multiplatform core (SSH engine, encrypted vault, resilient <code>tmux</code> sessions, and embedded Tailscale <code>tsnet</code>) with CLI coding harness presets, approval/completion notifications (plus optional <code>ntfy</code> relay), clickable terminal links, Git diff &amp; SFTP tools, voice dictation, full Android IME keyboard input, and optional AI text tools (Gemini Nano on Android; OpenRouter or local OpenAI-compatible endpoints on desktop).
  <br><br>
  Requires Android 12 (API 31)+ or Linux Desktop (Flatpak x86_64). GPLv3.
</p>

<p align="center">
  <a href="https://github.com/oreillymonitor/Shellsurge/releases">
    <img src="https://img.shields.io/github/v/release/oreillymonitor/Shellsurge?label=Release" alt="Latest release">
  </a>
  <a href="https://github.com/oreillymonitor/Shellsurge/actions/workflows/ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/oreillymonitor/Shellsurge/ci.yml?branch=master&label=CI" alt="CI build status">
  </a>
  <img src="https://img.shields.io/badge/Android-12%2B-3ddc84?logo=android&logoColor=white" alt="Android 12 or later">
  <img src="https://img.shields.io/badge/Linux-Flatpak%20x86__64-4a86cf?logo=linux&logoColor=white" alt="Linux Desktop (Flatpak x86_64)">
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="Licence">
  </a>
</p>

## Screenshots (Android)

<p align="center">
  <img src="assets/screenshots/terminal.png" width="240" alt="SSH terminal with tmux scroll controls, Quick Bar, and circular KeyBar">
  <img src="assets/screenshots/prompt-composer.png" width="240" alt="Prompt Composer bottom sheet with voice dictation, Gemini Nano Polish, Shell cmd, and quick-insert tabs">
  <img src="assets/screenshots/quick-response.png" width="240" alt="Agent Quick Response sheet with 1-tap replies, slash commands, and CLI harness launchers">
</p>
<p align="center">
  <img src="assets/screenshots/settings-general.png" width="240" alt="Settings: Appearance, Terminal & Input, and Notifications">
  <img src="assets/screenshots/settings-agents.png" width="240" alt="Settings: Coding Agents and On-Device AI (Gemini Nano)">
</p>
<p align="center"><sub>Screenshots show the Android client; Linux desktop screenshots coming soon.</sub></p>

---

## Built on Shellwave

ShellSurge is an independent fork of **[Shellwave](https://github.com/LordOfPolls/Shellwave)** by **LordOfPolls**. The core SSH transport, hardware-backed Android Keystore credential vault, strict host key verification, `tmux` session resilience, port forwarding, script automation, and terminal renderer all come from upstream Shellwave.

**If you find ShellSurge useful, please support the original Shellwave project financially:**

- **[GitHub Sponsors — LordOfPolls](https://github.com/sponsors/LordOfPolls)**
- **[Shellwave on Google Play](https://play.google.com/store/apps/details?id=io.github.lordofpolls.shellwave)** (includes an optional one-time supporter tip in Settings)
- **[Shellwave on F-Droid](https://f-droid.org/packages/io.github.lordofpolls.shellwave)**
- **[Upstream Repository](https://github.com/LordOfPolls/Shellwave)**

---

## Cross-Platform: Android & Linux Desktop

ShellSurge now runs on both **Android** and **Linux desktop** using a shared Kotlin Multiplatform core (`shared-core` and `shared-ui`). Both clients share the same SSH engine, resilient `tmux` session behavior (so you can reconnect to the same remote session across phone and desktop), strict host-key verification, embedded Tailscale (`tsnet`) bridge, terminal color schemes, Quick Connect, and saved script templates.

### Linux Desktop Highlights
- **Desktop Layout & Ergonomics:** Collapsible sidebar drawer (saved hosts and Quick Connect), GNOME-style integrated header bar, multi-tab terminal sessions, an always-visible **Prompt Composer** paired with a compact 2-row KeyBar, and a slide-over **Agent Quick Response** pane that overlays the terminal without forcing scrollback redraws.
- **Interactive Terminal Links & Session Tools:** Hover and click URLs, OSC 8 hyperlinks, and compiler/stacktrace file paths directly inside the terminal (plus a Links-in-Session viewer), alongside SFTP browsing, port forwarding, saved scripts (**My scripts** + built-in **Templates**), and Git diff inspection.
- **Embedded Tailscale (`shellsurge-tsbridge`):** Runs the userspace `tsnet` daemon (compiled with `-tags ts_omit_logtail` to disable upstream logtail uploads) with a **Tailnet Devices** browser — no root, no TUN device, and no host `tailscaled` required.
- **Encrypted Vault & SSH Agent:** Local encrypted SQLite credential vault with on-demand setup and unlock (plus automatic connect/save continuation after unlocking), optional XDG Desktop Portal / Secret Service unlock (`PortalSecretSource`), and host `SSH_AUTH_SOCK` forwarding (`--socket=ssh-auth` in Flatpak).
- **Voice Input & AI Text Tools:** PipeWire/PulseAudio microphone recording (`pw-record` / `parecord`) with guided local `whisper-cli` setup or OpenAI-compatible STT, plus guided **OpenRouter** onboarding and custom local OpenAI-compatible LLM endpoints (Ollama, LM Studio, etc.) for **Smart Format** and **Shell cmd** — with deterministic offline fallbacks.
- **Notifications & `ntfy` Relay:** Native desktop notifications plus an optional `ntfy` push relay so long-running builds or agent approvals on desktop can alert your phone.
- **Native Linux Integration & Strict Sandbox:** System Accent theme (tracks GNOME/KDE/portal accent colors), HiDPI and multi-monitor scale detection, single-instance IPC, and a minimal Flatpak sandbox (no `--filesystem=home`, no `--device=all`; uses `--socket=x11` for X11/XWayland compatibility).

---

## Notable Enhancements in ShellSurge

Many of ShellSurge's additions are purpose-built for supervising and driving terminal-based **agentic coding workflows** across phone and desktop without fighting input limits, dropped connections, or interactive TUI prompts.

### Full Android Keyboard Support (Android)
The original motivation for this fork: most Android terminal emulators lock the soft keyboard into password/no-suggestions mode, which breaks modern phone typing when writing long prompts or natural-language instructions.
- **Native IME Typing in the Terminal:** Full Android keyboard support enabled by default directly inside the terminal—including **swipe/glide typing**, **autocorrect**, **predictive text suggestions**, and **native keyboard voice-to-text** (e.g., Gboard voice typing).
- **Instant Toggle Back to Raw Mode:** Toggle **Settings → Terminal configuration → Keyboard suggestions & voice typing** off at any time if you prefer classic password-mode terminal input without IME suggestions.

### Agentic Coding Harness Support (Android & Linux Desktop)
Enable only the CLI harnesses you actually use in **Settings → Coding Agents** to populate launch/resume buttons, tailored slash commands, and voice macros in both the **Quick Response** sheet and the **Prompt Composer**:
- **Claude Code:** Launch or resume (`claude`, `claude -c`), plus slash shortcuts including `/compact`, `/model`, `/cost`, `/plan`, `/review`, `/resume`, `/mcp`, and `/clear`.
- **OpenCode:** Launch (`opencode`), plus slash shortcuts including `/models`, `/compact`, `/sessions`, `/new`, `/undo`, `/redo`, `/mcps`, and `/review`.
- **Codex CLI:** Launch (`codex`), plus slash shortcuts including `/model`, `/approvals`, `/diff`, `/review`, `/compact`, `/new`, and `/mcp`.
- **Aider:** Launch (`aider`), plus slash shortcuts including `/add`, `/drop`, `/diff`, `/undo`, `/architect`, `/ask`, `/code`, `/test`, and `/model`.
- **Antigravity CLI:** Launch or resume (`agy`, `agy -c`), plus slash shortcuts including `/model`, `/usage`, `/plan`, `/goal`, `/grill-me`, `/boost`, `/teamwork`, `/browser`, `/learn`, and `/btw`.
- **Per-Host Directory & Auto-Launch:** Configure a startup working directory (`cd`) and an optional launch/resume harness command (or custom command) per host while safely preserving resilient `tmux` session reattach.
- **Quick Response Sheet & Inline Capsule:** Send 1-tap `y`, `n`, `1`–`4`, `Enter`, `Ctrl+C`, `Esc`, harness slash commands, or quick follow-up directives (`Proceed`, `Run tests`, `Git diff`, `Explain`), plus an automatic inline capsule above the KeyBar when `[y/N]` or numbered approval menus are detected.

### Command & Agent Notifications (Android & Linux Desktop)
- **Background Completion & Approval Alerts:** Get notified when a long-running build, command, or agent turn finishes or stalls waiting for input—driven by configurable idle settle delays and terminal escape hooks (`OSC 133`, `OSC 9`, `OSC 777`).
- **TUI-Aware Prompt Detection:** Strips box borders, input boxes, shortcut footers, and `tmux` status bars (and ignores `tmux` status clock ticks so the idle timer isn't starved) to accurately catch `[y/N]` confirmations, conversational questions, and numbered tool-approval menus (`1. Allow once`, `2. Allow for session`, etc.).
- **Interactive Actions & `ntfy` Relay:** Answer directly from the Android notification shade using inline **Yes / No** or numbered option buttons plus direct **Reply** (`RemoteInput`) with raw-mode TUI Enter timing; on Linux desktop, get native notifications plus optional `ntfy` push relay to your phone.
- **Tab Status Badges & Auto-Digest:** Track background sessions with live `RUNNING`, `COMPLETED`, and `RESPONSE_NEEDED` tab indicators, plus optional automatic digest summaries on Android when returning to a finished tab.

### Embedded Tailscale (`tsnet`) & Network Mobility (Android & Linux Desktop)
- **No VPN Slot or Host Daemon Required:** Runs a userspace Tailscale node (`tailscale-bridge/`) directly with the app via a local SOCKS5 tunnel — leaving Android's system VPN slot free and avoiding root, TUN devices, or host `tailscaled` on Linux.
- **Flexible Sign-In:** Supports interactive browser OAuth login, optional pre-auth keys, and custom Headscale control URLs.
- **MagicDNS & Tailnet Browser:** Resolves MagicDNS FQDNs and short peer hostnames directly through `tsnet` (with peer-directory IP fallback), lists your tailnet peers in a **Tailnet Devices** picker for quick connect or host import, supports keyless Tailscale SSH (`AuthNone`), and preserves remote target ports in `known_hosts` across restarts.
- **Wi-Fi ↔ 5G Handoff & Diagnostics:** On Android, monitors default network transitions to wake reconnecting sessions immediately, update `netmon` routes, and capture startup/crash diagnostics in **Settings → Tailscale (Embedded)**.

### Git Diff, SFTP & Clickable Terminal Links (Android & Linux Desktop)
- **Git Diff & Status Viewer:** Inspect repository branch, changed files, and color-coded diff hunks directly over SSH, jump straight into editing modified files, or draft a review note in the composer.
- **Expanded SFTP Browser & Remote Editor:** Move, copy, compress, multi-download, open-with, copy remote paths, jump straight from a folder into a terminal, navigate breadcrumb history, and edit files remotely with syntax highlighting.
- **Image Attachment (Android):** Pick a photo via Android's photo picker to upload it via SFTP (`/tmp/shellsurge-*`) and insert the remote path into the prompt composer.
- **Clickable Terminal Links & Paths:** Click compiler or stacktrace file references (`path/to/File.kt:142`) to edit remotely, download, copy, or send into the composer — with hover and plain-click URL/OSC 8 link support on Linux desktop.

### Prompt Composer, Voice Dictation & Optional AI Utilities (Android & Linux Desktop)
- **Prompt Composer:** Full-width bottom sheet on Android (with pinned Send/Enter footer above the soft keyboard) and always-visible panel on Linux desktop, featuring clipboard paste, Undo transform restore, and `Templates` / CLI slash-command tabs.
- **Voice Input & Spoken Macros:** Android speech dictation or Linux desktop PipeWire/PulseAudio capture (`pw-record` / `parecord`) with local `whisper-cli` or OpenAI-compatible STT, plus agent-aware macros that expand spoken phrases like `"slash plan"`, `"slash model"` (`/model` or `/models`), `"new line"`, and `"bullet point"`.
- **Optional AI Text Tools:** Uses **Gemini Nano** locally via Android AICore on supported devices (such as Pixel 9+), or **OpenRouter** / custom local OpenAI-compatible endpoints (Ollama, LM Studio, etc.) on Linux desktop, with deterministic offline rule-based fallbacks everywhere else:
  - **Nano Polish / Smart Format:** Cleans up grammar, awkward phrasing, filler words, and multi-step bullet lists while keeping file paths, flags, and commands intact.
  - **Shell cmd:** Converts plain-English requests into a single-line POSIX shell command.
  - **Terminal Digest (Android):** Condenses recent terminal scrollback into a concise summary with error/file extraction, `[y/N]` and numbered option chips, and optional offline Android TTS read-aloud.
- **AI Settings & Onboarding:** Inspect active AICore model status, token window, and capabilities on Android (**Download / Warm up / Refresh**, **Full vs Fast**, **Stable vs Preview**, **Thinking mode**); use guided **OpenRouter** or local endpoint setup on Linux desktop.

### Tmux Scroll Navigation & Terminal Ergonomics (Android & Linux Desktop)
- **Unified Scroll Engine:** Drag the scrollbar or use `[ ▲10 ]` / `[ ▼10 ]` steppers smoothly across both local scrollback and `tmux` mouse-tracking copy-mode / pagers (`less`, `vim`).
- **1-Tap Return to Prompt:** Tapping `[ N↓ ]` while in `tmux` copy-mode sends `q` and returns directly to the live prompt.
- **KeyBar & Input Polish:** Uniform 48dp touch targets, flush soft-keyboard inset alignment, optional KeyBar auto-hide when a hardware keyboard is attached (with `AltGr` support), Material 3 Settings cards, and a user-initiated GitHub Releases update check.

---

## Core Security & Terminal Foundation (from Shellwave)

- **Resilient Connections:** Automatic reconnection without re-prompting for passwords; optional `tmux`-backed sessions reattach with scrollback intact.
- **Encrypted Credential Vault:** Saved passwords and private keys are encrypted with hardware-backed **Android Keystore** (with optional per-credential biometric unlock) on Android, and a local encrypted SQLite vault with optional **XDG Desktop Portal / Secret Service** unlock on Linux desktop.
- **Strict Host Key Verification:** Fingerprints shown on first connect; changed keys block the connection with no blind accept-all fallback, and background script runs never auto-trust new keys.
- **Key Enrolment:** Generate keys on-device and install them directly into the host's `authorized_keys`.
- **Port Forwarding & Chaining:** Local and remote port forwarding, loopback SOCKS5 proxy, `ProxyJump` chaining, SSH agent forwarding, and `~/.ssh/config` import.
- **Scripts & Automation:** Run saved scripts from the app, widgets, app shortcuts, Quick Settings tiles, or external automation intents.
- **Terminal Engine:** Vendored `termux-app` terminal emulator supporting 256-colour and 24-bit truecolour output, wide characters, and alternate screens.
- **Zero Developer Telemetry:** No analytics, no crash-reporting SDKs, and no developer backend servers. See [PRIVACY.md](PRIVACY.md) for full details.

---

## Installation

### Android
- **Releases:** Download the latest signed APK from [GitHub Releases](https://github.com/oreillymonitor/Shellsurge/releases).
- **Package ID:** `io.github.oreillymonitor.shellsurge` (installs side-by-side with upstream Shellwave without conflict).

### Linux Desktop (Flatpak `x86_64`)
Download `shellsurge-<version>-x86_64.flatpak` from [GitHub Releases](https://github.com/oreillymonitor/Shellsurge/releases), ensure Flathub is configured for the `org.freedesktop.Platform//26.08` runtime, then install and run:

```bash
flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
flatpak install --user shellsurge-<version>-x86_64.flatpak
flatpak run io.github.oreillymonitor.shellsurge
```

**Sandbox notes:**
- Uses `--socket=x11` (works on X11 and Wayland+XWayland; pure Wayland without XWayland is not supported in v1).
- No broad `--filesystem=home` access: use the encrypted credential vault or your host SSH agent (`--socket=ssh-auth` / `SSH_AUTH_SOCK`).
- `whisper-cli` is not bundled inside the Flatpak runtime; use an OpenAI-compatible STT endpoint inside the sandbox, or run locally via Gradle if you want host `whisper-cli`.

---

## Building

CI builds the embedded Tailscale AAR (`tailscale-bridge/`) with Go + `gomobile`, compiles the Android app with Gradle, runs shared/desktop KMP tests, builds `shellsurge-tsbridge`, and validates the Flatpak manifest. Release tags automatically publish both the signed APK and the `x86_64` `.flatpak` bundle via [`.github/workflows/release.yml`](.github/workflows/release.yml).

### Android

```bash
# 1. Build the embedded Tailscale bridge AAR (requires Go + Android NDK + gomobile)
#    -tags ts_omit_logtail disables tsnet's logtail uploads to log.tailscale.io, which
#    would otherwise send login URLs and hostnames off the machine by default.
(cd tailscale-bridge && gomobile bind -v -tags ts_omit_logtail -target=android/arm64,android/amd64 -androidapi 31 \
  -javapkg=io.github.lordofpolls.shellwave.tailscale -ldflags="-s -w" -o ../app/libs/tailscale-bridge.aar .)

# 2. Build the Android APK
./gradlew assembleFossRelease   # Signed when SHELLWAVE_RELEASE_* env vars are set
./gradlew assembleFossDebug     # Debug APK
```

### Linux Desktop

```bash
# Run from source (also compiles the native shellsurge-tsbridge daemon)
./gradlew :desktop:run

# Build the standalone distributable used by flatpak-builder
./gradlew :desktop:createDistributable
```

`flatpak/io.github.oreillymonitor.shellsurge.yml` packages the distributable and `shellsurge-tsbridge` into a `.flatpak` bundle (automated on release tags in `.github/workflows/release.yml`).

### Tests & Checks

```bash
./tools/check-invariants.sh
./gradlew testFossDebugUnitTest lintFossDebug
./gradlew :shared-core:desktopTest :shared-ui:desktopTest :desktop:desktopTest
(cd tailscale-bridge && go test ./...)
```

---

## Licence & Attribution

GPLv3 — see [LICENSE](LICENSE).

- Forked from [Shellwave](https://github.com/LordOfPolls/Shellwave) (GPLv3) by [LordOfPolls](https://github.com/sponsors/LordOfPolls).
- Terminal core vendored from [termux-app](https://github.com/termux/termux-app) under GPLv3.
- Third-party attribution and library notices live in [NOTICE](NOTICE).

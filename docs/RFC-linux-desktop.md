# RFC: Porting ShellSurge to Linux Desktop (Compose Multiplatform + Flatpak)

- **Status:** Core Decisions Locked (Phase 1 in progress)
- **Date:** 2026-11-30
- **Baseline:** ShellSurge `v1.16.14` (`e1784da`); execution rebased onto `v1.16.16` (`f691219`, Room DB **v12** — see `specs/001-linux-desktop-client/data-model.md`)
- **Execution strategy (adopted 2026-12-21):** `master` stays the always-releasable trunk. The port lands as short-lived, Android-green slices (`feat/001-p1-*`, …) merged independently; one time-boxed `feat/desktop-poc` spike only for the Phase 2 renderer/`tsbridge` PoC. Port development happens in a git worktree so the main checkout stays on clean `master` for Android work. Kill/gate criteria: stop after Phase 1 if Android CI/APK size regresses; shelve after the Phase 2 PoC if the shared `DrawScope` renderer cannot reach parity/perf on GNOME+KDE. Shelving = tag the port HEAD `archive/linux-desktop-001`, mark this RFC *Shelved*, and `git revert` (or simply delete) the desktop-only modules — tagged Android releases (e.g. `1.16.16`) remain the known-good baseline throughout.
- **Primary Linux Distribution:** Flatpak (`io.github.oreillymonitor.shellsurge`)

---

## 1. Executive Summary

ShellSurge can be ported to Linux desktop with high code reuse by migrating shared business logic, SSH/SFTP networking, persistence, and Compose Material 3 UI into **Kotlin Multiplatform (Android + JVM Desktop)** modules powered by **Compose Multiplatform**, and packaging the Linux build as a **Flatpak** with a `jlink`-trimmed JVM runtime and a native Linux `tailscale-bridge` Go helper binary.

Because the repository's core terminal emulator (`terminal-core/`), SSH engine (`sshj` + BouncyCastle), Room database (`2.8.5`), Compose Material 3 Adaptive UI, and embedded Tailscale bridge (`tailscale-bridge/`) are already JVM/Compose/Go-based, this approach reuses an estimated **75–85% of the existing codebase** without splitting maintenance into a second desktop rewrite.

---

## 2. Goals, Non-Goals & Hard Invariants

### Goals
- Ship a native Linux desktop client (Wayland + X11 fallback) sharing SSH, SFTP, host/credential management, port forwarding, scripts, themes, agent watchers, and embedded Tailscale with Android.
- Distribute primarily as a **Flatpak** (`io.github.oreillymonitor.shellsurge`): `.flatpak` bundles on GitHub Releases and a sandbox-clean manifest suitable for Flathub.
- Keep Android (`app/`) and F-Droid builds completely intact during incremental refactoring.

### Non-Goals
- **No AppImage packaging:** Flatpak is the primary distribution format (sandboxed secrets via XDG Portals, deterministic `org.freedesktop.Platform` runtime, native portal integration).
- **No rewrite** in Rust/GTK/Tauri/Electron.
- **No direct modification of `terminal-core/`:** Vendored Termux code remains untouched.

### Repository Invariants to Preserve
- **`terminal-core/` is immutable** (`tools/check-invariants.sh` rejects any diff under `terminal-core/`).
- **Strict lint:** `app/build.gradle.kts` enables `lint { warningsAsErrors = true }`.
- **No Foojay toolchain downloads:** `settings.gradle.kts` intentionally avoids `foojay-resolver` so offline/F-Droid builds use the host JDK cleanly.
- **Terminal thread confinement:** All `TerminalEmulator` and `TerminalBuffer` reads/writes stay confined to `Dispatchers.Main` (`kotlinx-coroutines-swing` on JVM Desktop).
- **No banned APIs:** `fallbackToDestructiveMigration` and `PromiscuousVerifier` remain forbidden.

---

## 3. Codebase Audit & Porting Matrix

Measured against `app/src/main/java/io/github/lordofpolls/shellwave` (**222 files, 52,184 LOC**) and `terminal-core/src/main/java/com/termux/terminal` (**12 files, 5,098 LOC**):

| Subsystem | Scope (Files / LOC) | Android-Coupled Files | Desktop Strategy | Effort |
|---|---|---|---|---|
| `terminal-core/` | 12 / 5,098 | 3 (`KeyHandler`, `TerminalColors`, `TerminalEmulator`/`Logger`) | Keep untouched; compile desktop source against a tiny `android.*` JVM shim (~100 LOC) | Low |
| `terminal/` | 22 / 7,082 | 11 | Share parsers/models; rewrite `TerminalRenderer` (`android.graphics.Canvas` → Compose `DrawScope`/Skia); swap `KeyEvent`/`ActionMode` | Medium–High |
| `ssh/` | 26 / 6,042 | 10 | `sshj` `0.41.2` + BouncyCastle `1.86` are pure JVM; abstract `UriFileTransfer`, `KeyImport`, clipboard/haptics/notifications, SLF4J | Medium |
| `core/db/` | 22 / 933 | 21 (Room + Hilt module) | Room `2.8.5` supports KMP + JVM Desktop via `androidx.sqlite:sqlite-bundled`; move entities/DAOs/migrations to `commonMain` | Low–Medium |
| `core/prefs/` | 17 / 1,241 | 17 (`SharedPreferences`) | Extract `KeyValueStore` interface; back with JSON/TOML in `$XDG_CONFIG_HOME/shellsurge/` on Linux | Low–Medium |
| `core/crypto/` | 5 / 766 | 3 (`VaultCrypto`, `CredentialVault`, `BiometricGate`) | Abstract `MasterKeyProvider`: XDG Secret Portal (`org.freedesktop.portal.Secret`) + optional Argon2id passphrase on Linux | Medium |
| `tailscale-bridge/` & `core/net/` | Go (`v1.104.7`) + 7 / 1,807 | `gomobile` AAR + Android `ConnectivityManager` | Compile `tailscale-bridge/` natively for Linux (`netif_unix.go` already supports `linux`) as a bundled helper daemon | Low–Medium |
| `ui/design/` | 25 / 2,622 | 25 (`androidx.compose`, 1 `google-material` call) | Share Compose UI in `commonMain`; replace `Blend.harmonize` in `SchemeHarmonizer.kt` with ~30 LOC pure Kotlin | Low–Medium |
| `feature/*` | 72 / 27,201 | 59 (Compose + Hilt/Activity/Pickers) | Share screens via Compose Multiplatform + Material 3 Adaptive; gate Sora Editor (`RemoteTextEditorScreen.kt`) & Gemini Nano (`PromptRefiner.kt`) | Medium–High |
| `service/` & `feature/glance/` | 13 / 1,713 | 12 (`ForegroundService`, Glance widgets) | Keep in `androidMain` only; optional desktop tray/notifications on Linux | Low |
| DI (`dagger.hilt`) | 23 files (0 `@HiltViewModel`s) | Android-only annotation processor | Replace Hilt with a **manual `AppContainer`** in `:shared-core` (zero KSP/runtime deps) | Medium |

---

## 4. Target Multi-Module Architecture

```mermaid
flowchart TD
    TC["terminal-core (immutable Termux Java)"]
    SHIM["terminal-core-jvm-shim (tiny android.* stubs for desktop)"]
    SC["shared-core (KMP: ssh, db, crypto/prefs/net interfaces, parsers)"]
    SUI["shared-ui (Compose Multiplatform: ui/design, TerminalCanvas, feature/*)"]
    APP["app (Android: Hilt/DI wiring, Keystore, SAF, Glance, FGS, ML Kit)"]
    DESK["desktop (Linux JVM: Compose Window, Portals, Secret Portal, Tray)"]
    GO_AAR["tailscale-bridge.aar (gomobile: Android)"]
    GO_BIN["shellsurge-tsbridge (native Linux Go binary)"]

    APP --> SUI
    APP --> SC
    APP --> TC
    APP --> GO_AAR

    DESK --> SUI
    DESK --> SC
    DESK --> SHIM
    SHIM --> TC
    DESK --> GO_BIN

    SUI --> SC
    SC --> TC
```

### Module Responsibilities
- **`:terminal-core`** — Unchanged vendored Termux package.
- **`:terminal-core-jvm-shim`** *(compile-only/runtime for desktop)* — Minimal implementations of the 4 Android references in `terminal-core/`:
  - `android.view.KeyEvent` keycode integer constants used by `KeyHandler.java`
  - `android.graphics.Color` ARGB bit helpers used by `TerminalColors.java`
  - `android.util.Base64` delegating to `java.util.Base64` (`TerminalEmulator.java`)
  - `android.util.Log` delegating to `org.slf4j.LoggerFactory` (`Logger.java`)
- **`:shared-core`** — KMP (`androidTarget`, `jvm("desktop")`) containing `ssh/` engine, Room `2.8.5` schema/DAOs/migrations, pure terminal parsers (`TerminalLinkDetector`, `Osc8LinkTracker`, `ReadableOutputParser`, `TerminalSearch`, `TerminalSelection`, `TerminalMouseModeTracker`, `ColorSchemeImporter`), and platform abstractions (`KeyValueStore`, `MasterKeyProvider`, `PlatformFileTransfer`, `PlatformNotifier`, `PlatformClipboard`, `TailscaleBackend`).
- **`:shared-ui`** — Compose Multiplatform (`androidTarget`, `jvm("desktop")`) containing `ui/design/`, the new `DrawScope`-based `TerminalRenderer`, and shared feature screens (Material 3 Adaptive panes already translate cleanly to wide desktop windows).
- **`:app`** — Android application shell, Keystore/Biometric, SAF pickers, `SessionService` foreground service, Glance widgets, Sora Editor, ML Kit Gemini Nano, and `tailscale-bridge.aar`.
- **`:desktop`** — Linux JVM entry point (`androidx.compose.ui.window.Window`), `kotlinx-coroutines-swing` (`Dispatchers.Main`), XDG portal integrations, desktop keyboard shortcuts, and process lifecycle management for `shellsurge-tsbridge`.

### Repository & UI Migration Strategy
- **Single App Monorepo + Separate Flathub Repo:** Keep `:app`, `:desktop`, `:shared-core`, `:shared-ui`, `:terminal-core`, `tailscale-bridge/`, and `flatpak/` together in `oreillymonitor/Shellsurge` for atomic cross-platform refactors, unified CI, and single-tag releases (`.apk` + `.flatpak`). Only the Flathub submission manifest lives in its own `flathub/io.github.oreillymonitor.shellsurge` repository pointing to tagged releases here.
- **UI Readiness Signals:** `app/src/main/java/` has **zero `R.string.*` references** and only **2 `AndroidView(` call sites** (`RemoteTextEditorScreen.kt` and `TerminalSelectionOverlay.kt`), meaning almost all Compose UI is already pure Kotlin/Compose.
- **Incremental Rollout:** Land Phase 1 refactoring incrementally on `master` (keeping Android CI green at every PR), use a short-lived `feat/desktop-poc` branch only for the Phase 2 PoC, and ensure `:app` never depends on `:desktop` so F-Droid builds and APK size are unaffected.

---

## 5. Key Technical Designs

### 5.1 Terminal Rendering, Key Capture & Linux Ergonomics
- **Shared `DrawScope` Renderer:** Rewrite `TerminalRenderer.kt` (currently using `android.graphics.Canvas` / `Paint` / `Typeface`) onto Compose `Canvas` (`DrawScope`) + `TextMeasurer` / Skia font fallback. Both Android and Linux Desktop can then share a single rendering implementation.
- **Fonts:** Bundle monospace fonts as Compose resources, plus Fontconfig lookup on Linux for user-selected system monospace fonts.
- **Key Capture Contract (Do Not Steal PTY Keys):**
  - Terminal sessions receive `Ctrl+C/D/Z/L/R`, `Alt+*`, `Tab`, `Esc`, and `F1–F12` unmodified.
  - App-level desktop shortcuts are strictly scoped to `Ctrl+Shift+C` / `Ctrl+Shift+V` (copy/paste), `Ctrl+Shift+T` / `Ctrl+Shift+W` (new/close tab), `Ctrl+Tab` / `Ctrl+Shift+Tab` (cycle sessions), `Ctrl+Shift+F` (search), and `Ctrl+=` / `Ctrl+-` / `Ctrl+0` (font zoom). Hide touch `KeyBar` by default on desktop.
- **Linux Mouse, Clipboard & Link Ergonomics:**
  - Replace `android.view.ActionMode` in `TerminalSelectionOverlay.kt` with mouse drag selection, double/triple-click word/line selection, middle-click paste (`PRIMARY` selection on X11/Wayland), `Ctrl+Click` to open OSC 8 & detected links, scroll wheel routing (scrollback vs. alternate screen vs. SGR mouse mode via `TerminalMouseModeTracker`), and a right-click `DropdownMenu` (Copy, Paste, Search, Open Link).
- **Desktop Window & Appearance:**
  - Persist window geometry/state, prompt for confirmation before closing while SSH sessions or port forwards are active (no system tray in v1), and read `org.freedesktop.appearance color-scheme` (plus optional `accent-color`) via `xdg-desktop-portal` so "Follow System" tracks GNOME and KDE dark/light mode.
- **Desktop-First UI Density (GNOME & KDE Integration):**
  - Drop mobile chrome (bottom navigation bars, giant FABs, full-width `ModalBottomSheet`s) in favor of a collapsible left host sidebar, compact top tab strip, and centered dialogs/popovers.
  - Use desktop density (`32–36dp` controls/rows instead of `48–56dp` touch targets), thin visible scrollbars, hairline dividers, pointer hover states, tooltips with keyboard shortcut hints, and the host sans-serif UI font. Test fractional HiDPI scaling on GNOME/KDE (XWayland vs. JDK 25 `WLToolkit`) early in Phase 2.

### 5.2 Database & Preferences
- **Room `2.8.5` KMP:** Move `core/db/` entities, DAOs, and `Migrations.kt` into `:shared-core`. Configure `androidx.sqlite:sqlite-bundled` for `desktop` storing the database at `$XDG_DATA_HOME/shellsurge/shellsurge.db` (inside Flatpak: `~/.var/app/io.github.oreillymonitor.shellsurge/data/shellsurge/shellsurge.db`).
- **Preferences:** Replace direct `SharedPreferences` calls in the 17 `core/prefs/*` classes with a `KeyValueStore` interface backed by `SharedPreferences` on Android and an atomic JSON/properties store in `$XDG_CONFIG_HOME/shellsurge/prefs.json` on Linux.

### 5.3 Credential Vault & Secrets (Flatpak-Native)
On Android, `VaultCrypto.kt` seals secrets with AES-256-GCM using Android Keystore (`unlockedDeviceRequired`) and `BiometricGate.kt`.

Inside Flatpak, avoid requesting `--talk-name=org.freedesktop.secrets` (which opens access to the entire host keyring and is discouraged in Flathub reviews). Instead, implement `MasterKeyProvider` on Linux using:
1. **Primary — XDG Desktop Portal Secret (`org.freedesktop.portal.Secret`):**
   - Supported natively by GNOME Keyring and KWallet via `xdg-desktop-portal`.
   - Returns a per-application, portal-managed secret bound to the app ID (`io.github.oreillymonitor.shellsurge`) with **no extra Flatpak `--talk-name` permissions**.
   - Used as the KEK/wrapping key for the same AES-256-GCM vault envelope used on Android.
2. **Fallback — Master Passphrase (Argon2id):**
   - For headless/minimal WM environments without `xdg-desktop-portal` secret support, derive the vault wrapping key from a user passphrase via Argon2id (BouncyCastle already ships Argon2).

### 5.4 Embedded Tailscale (`tailscale-bridge/`) in Flatpak
`tailscale-bridge/` already compiles on Linux (`netif_unix.go` has `//go:build android || linux`). Because Flatpak sandboxes cannot connect to `/var/run/tailscale/tailscaled.sock` without weakening sandbox isolation, the Flatpak build should compile `tailscale-bridge` as a **native Linux Go binary** (`/app/bin/shellsurge-tsbridge`):

- **Why a companion binary over `cgo`/JNI:**
  - Keeps JVM memory and Go runtime GC cleanly isolated.
  - Communicates with `:desktop` over a private Unix domain socket in `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/tsbridge.sock` (mode `0600`) using JSON-RPC or HTTP-over-UDS, exposing the exact same `Node` lifecycle (`Start`, `Stop`, `Logout`, `StatusJSON`, `PeersJSON`, `PingPeerJSON`, `StartTCPForward`/`StopTCPForward`, and loopback `127.0.0.1:<port>` SOCKS5 proxy).
  - Runs purely in userspace (`tsnet`) inside the Flatpak sandbox requiring only `--share=network` — **no root, no TUN device, no host `tailscaled` dependency**.
- State is persisted in `$XDG_STATE_HOME/shellsurge/tailscale` (`~/.var/app/io.github.oreillymonitor.shellsurge/state/shellsurge/tailscale`).
- **Process Lifecycle & Single-Instance Guard:**
  - `:desktop` spawns `shellsurge-tsbridge` with an open stdin pipe; if the JVM crashes or receives `SIGKILL`, `shellsurge-tsbridge` detects stdin EOF and shuts `tsnet` down cleanly so no orphan process holds the Tailscale state lock.
  - Enforce a single desktop instance via a lock/IPC socket in `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/instance.sock` so a second launch (or an `ssh://` URL click via `x-scheme-handler/ssh`) focuses the active window instead of contending on the SQLite DB or Tailscale state directory.

### 5.5 Desktop Portals & Android-Only Features
- **Files, Links, Notifications (`xdg-desktop-portal`):**
  - File upload/download & SSH key import (`UriFileTransfer.kt`, `KeyImport.kt`): use XDG FileChooser portal (or `FileDialog`) + desktop drag-and-drop, avoiding broad `--filesystem=home` permissions.
  - External URLs: `org.freedesktop.portal.OpenURI`.
  - Session alerts & agent pings: `org.freedesktop.portal.Notification` (or `libnotify` via `notify-send` / D-Bus).
- **Sora Code Editor (`RemoteTextEditorScreen.kt`):**
  - Only referenced in 1 file. Replace on desktop with a Compose `BasicTextField` monospace code editor (with line numbers + optional TextMate/regex highlighting) and/or an **"Open in Local Editor"** flow that pulls via SFTP into `$XDG_CACHE_HOME/shellsurge/edit/` and watches for saves to push back.
- **AI Text Generation (`NanoClientManager` → `TextGenerationBackend`):**
  - `NanoClientManager` currently serves **both** `PromptRefiner.kt` (voice/prompt cleanup) and `AgentDigestModel.kt` (terminal digest summaries) via ML Kit `genai-prompt` on Android.
  - Extract a shared `TextGenerationBackend` interface in `:shared-core`:
    - **Android:** On-device Gemini Nano (`ML Kit genai-prompt`) by default, with optional fallback to the OpenAI-compatible HTTP backend below (useful for non-Pixel Android devices too).
    - **Desktop:** Disabled by default in v1, with an opt-in **`OpenAiCompatibleTextBackend`** implemented via JDK `java.net.http.HttpClient` + `kotlinx.serialization` (zero new Maven dependencies), supporting:
      - **OpenRouter:** `https://openrouter.ai/api/v1/chat/completions` (`Authorization: Bearer <key>`, configurable model ID such as `google/gemini-2.5-flash-lite`, optional `X-Title: ShellSurge` header).
      - **Local Ollama / `llama.cpp` / LM Studio:** `http://127.0.0.1:11434/v1/chat/completions`.
      - Any custom OpenAI-compatible endpoint.
  - **Security & privacy guardrails for `OpenAiCompatibleTextBackend`:**
    - Store API keys **sealed inside `CredentialVault`** (XDG Secret Portal / Argon2id on Linux; Android Keystore on Android) — never in plaintext `prefs.json` and excluded from config exports.
    - Enforce **HTTPS** for all non-loopback URLs (allow plaintext `http://` only for `127.0.0.1`, `localhost`, and `[::1]`).
    - Show a clear privacy notice in Settings whenever a remote endpoint (such as OpenRouter) is enabled, since prompt text or agent digest snippets leave the device.
- **Material Color Harmonization (`SchemeHarmonizer.kt`):**
  - `google-material` is pulled solely for `Blend.harmonize`. Port the HCT/CAM16 hue-shift helper (~30 LOC) to pure Kotlin so `:shared-ui` has zero `com.google.android.material` dependency.
- **DI Migration (`Hilt` → Manual `AppContainer`):**
  - Hilt is only used in 23 files with zero `@HiltViewModel`s (essentially a flat singleton graph). Replace `@AndroidEntryPoint` / `@Module` / `@Provides` with a manual `AppContainer` in `:shared-core` using `by lazy` wiring—100% compile-time checked with zero KSP processors, reflection, or extra Flathub offline dependencies.

### 5.6 Shared Resources, Assets & GPLv3 Attribution
- `app/src/main/java/` only references **11 `R.drawable`**, **11 `R.font`**, and **2 `R.raw`** (`notice.txt`, `license_gplv3.txt`), alongside `assets/gogh_themes.json` and `assets/textmate/`.
- Move shared fonts, vector icons, `gogh_themes.json`, `notice.txt`, and `license_gplv3.txt` into `:shared-ui` (`composeResources`) or `:shared-core` JVM resources so both platforms read a single source of truth.
- Update `copyNoticeToRes` in `app/build.gradle.kts` and `tools/update-gogh-themes.py` to output to the shared resource location so GPLv3 attribution and theme updates stay synchronized across Android and Desktop.

### 5.7 Host SSH Agent (`--socket=ssh-auth`) & Android ↔ Linux Config Portability
- **Host SSH Agent:** Flatpak provides `--socket=ssh-auth`, a narrow, Flathub-safe permission exposing only `SSH_AUTH_SOCK`. Integrating `SSH_AUTH_SOCK` with `sshj` lets Linux users authenticate with their host `ssh-agent`, hardware YubiKeys, or desktop keyring keys alongside ShellSurge's vault, and pairs with `SshConfigParser.kt` + XDG FileChooser for fast `~/.ssh/config` host import.
- **Cross-Platform Config Portability:** Keep `ConfigExport.kt` and `ConfigImport.kt` 100% schema-compatible across Android and Linux so users can export hosts, groups, scripts, profiles, themes, and port forwards from their phone and import them directly into Linux Desktop (sealed vault secrets remain excluded on export by design).

---

## 6. Flatpak Packaging, Sandbox Manifest & CI/CD

### 6.1 Runtime & Sandbox Permissions
- **App ID:** `io.github.oreillymonitor.shellsurge`
- **Base Runtime:** `org.freedesktop.Platform` / `org.freedesktop.Sdk` (`26.08`, which ships `org.freedesktop.Sdk.Extension.golang` `1.27.4` matching `tailscale-bridge/go.mod` `go 1.27.4`, plus `org.freedesktop.Sdk.Extension.openjdk25` `jdk-25.0.5.1+2`)
- **Bundled JRE:** Build a trimmed Java 25 runtime via `jlink` (only required modules: `java.base`, `java.desktop`, `java.logging`, `java.sql`, `jdk.crypto.ec`, `jdk.unsupported` if needed by Skia/Netty/sshj), avoiding runtime JDK Flatpak extensions (`org.freedesktop.Sdk.Extension.openjdk*`) at install time.
- **Sandbox `finish-args` (Flathub-compliant, minimal privileges):**
  ```yaml
  finish-args:
    - --socket=wayland
    - --socket=fallback-x11
    - --share=ipc
    - --device=dri           # Skia hardware-accelerated OpenGL/Vulkan rendering
    - --share=network        # SSH + embedded tsnet Tailscale + OpenRouter
    - --socket=ssh-auth      # Narrow SSH_AUTH_SOCK forwarding for host ssh-agent / YubiKey
  ```
  - Implicit portal access (`FileChooser`, `OpenURI`, `Notification`, `Secret`) works automatically inside Flatpak with **zero** `--filesystem=host`, `--filesystem=home`, or `--talk-name=org.freedesktop.secrets` overrides, and `--socket=ssh-auth` is standard/Flathub-safe.
  - Register `MimeType=x-scheme-handler/ssh;` in `io.github.oreillymonitor.shellsurge.desktop` so clicking `ssh://` URIs opens or focuses the running ShellSurge window.

### 6.2 Draft Flatpak Manifest (`flatpak/io.github.oreillymonitor.shellsurge.yml`)
```yaml
app-id: io.github.oreillymonitor.shellsurge
runtime: org.freedesktop.Platform
runtime-version: '26.08'
sdk: org.freedesktop.Sdk
sdk-extensions:
  - org.freedesktop.Sdk.Extension.openjdk25
  - org.freedesktop.Sdk.Extension.golang
command: shellsurge

finish-args:
  - --socket=wayland
  - --socket=fallback-x11
  - --share=ipc
  - --device=dri
  - --share=network
  - --socket=ssh-auth

modules:
  - name: shellsurge-tsbridge
    buildsystem: simple
    build-options:
      env:
        PATH: /usr/lib/sdk/golang/bin:/usr/bin
        CGO_ENABLED: '1'
    build-commands:
      - cd tailscale-bridge && go build -mod=vendor -trimpath -ldflags="-s -w" -o /app/bin/shellsurge-tsbridge ./cmd/tsbridge
    sources:
      - type: dir
        path: ..

  - name: shellsurge-desktop
    buildsystem: simple
    build-options:
      env:
        JAVA_HOME: /usr/lib/sdk/openjdk25/jvm/openjdk-25
        PATH: /usr/lib/sdk/openjdk25/bin:/usr/bin
    build-commands:
      - ./gradlew --offline :desktop:createDistributable
      - cp -r desktop/build/compose/binaries/main/app/ShellSurge /app/shellsurge
      - install -Dm755 flatpak/shellsurge-launcher.sh /app/bin/shellsurge
      - install -Dm644 flatpak/io.github.oreillymonitor.shellsurge.desktop /app/share/applications/io.github.oreillymonitor.shellsurge.desktop
      - install -Dm644 flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml /app/share/metainfo/io.github.oreillymonitor.shellsurge.metainfo.xml
      - install -Dm644 flatpak/icon-512.png /app/share/icons/hicolor/512x512/apps/io.github.oreillymonitor.shellsurge.png
    sources:
      - type: dir
        path: ..
```

### 6.3 Offline Build Requirement for Flathub
Flathub's `flatpak-builder` runs with **network disabled** during module builds:
- **Go (`tailscale-bridge/`):** Support `go mod vendor` (or Flathub's Go module source generator) for `shellsurge-tsbridge`.
- **Gradle (`:desktop`):** For GitHub Release `.flatpak` builds on GitHub Actions, Gradle can download dependencies cleanly before invoking `flatpak-builder` (or build the app image + bundle inside `flatpak-builder` using a generated Maven repo / Gradle offline cache script such as `flatpak-gradle-generator` for Flathub submission).

### 6.4 CI & Release Integration
- Add a Linux job in `.github/workflows/ci.yml` running `:desktop:desktopTest`, `go build` for `tailscale-bridge/cmd/tsbridge`, and `flatpak-builder-lint` on the Flatpak manifest and AppStream `metainfo.xml`.
- Add a `flatpak` job in `.github/workflows/release.yml` on tag pushes (`[0-9]+.[0-9]+.[0-9]+`) that builds and attaches `shellsurge-<tag>-x86_64.flatpak` (keeping the manifest ready to enable `aarch64` later) to the GitHub Release alongside `shellsurge-<tag>.apk`.

### 6.5 Pre-Flight Verification & Cross-Platform Testing Strategy

Verified against Google Maven, Maven Central, Flathub, and the local toolchain on `2026-11-30`:

| Component | Coordinate / Tool | Verified Version | Notes / Caveats |
|---|---|---|---|
| AGP KMP Library | `com.android.kotlin.multiplatform.library` | **`9.4.1`** (matches `agp = "9.4.1"`; latest `9.5.3`) | Confirmed published on Google Maven for `9.4.1` |
| Kotlin Multiplatform | `org.jetbrains.kotlin.multiplatform` | **`2.4.21`** (matches `kotlin = "2.4.21"`) | Confirmed on Maven Central |
| Compose Multiplatform | `org.jetbrains.compose` | **`1.12.2`** (`1.13.0-rc01` prerelease) | `ComposeBuildConfig` in `1.12.2` deprecates `compose.*` accessors in favor of explicit Maven coordinates; bundles `composeMaterial3Version = 1.9.0` and `slf4j-api 1.7.36` |
| Material 3 & Icons (KMP) | `org.jetbrains.compose.material3:material3` / `material-icons-extended` | **`1.9.0`** (`1.13.0-rc01` pre) / **`1.7.3`** | `ComposeBuildConfig` pins `1.9.0` for stable `1.12.2` |
| Material 3 Adaptive (KMP) | `org.jetbrains.compose.material3.adaptive:adaptive` | **`1.3.0`** (matches `material3Adaptive = "1.3.0"`) | Direct KMP parity with `app/` |
| Room KMP + SQLite | `androidx.room:room-runtime-jvm` / `androidx.sqlite:sqlite-bundled-jvm` | **`2.8.5`** / **`2.7.1`** | Both publish JVM desktop artifacts on Google Maven |
| Coroutines Swing EDT | `org.jetbrains.kotlinx:kotlinx-coroutines-swing` | **`1.11.0`** | Provides `Dispatchers.Main` on JVM Desktop |
| Local Flatpak & `jlink` | `flatpak 1.16.6`, `flatpak-builder`, `jdk-25/bin/jlink 25.0.5.1` | Installed locally | `org.freedesktop.Platform` `25.08` & `26.08` already installed locally; `org.freedesktop.Sdk 26.08` needed for building (`25.08` installed) |
| Flathub SDK Extensions | `org.freedesktop.Sdk.Extension.golang` / `.openjdk25` | **`1.27.4`** / **`jdk-25.0.5.1+2`** on **`26.08`** | Use `runtime-version: '26.08'` (`25.08` only has Go `1.27.3`, while `tailscale-bridge/go.mod` requires `go 1.27.4`) |

- **Room Migration Parity:** Run JVM Room migration tests against `androidx.sqlite:sqlite-bundled` in `:shared-core` alongside Android's `MigrationTestHelper`.
- **Renderer Regression Tests:** Add headless snapshot/pixel assertion tests for the new `DrawScope` `TerminalRenderer` covering wide characters, ANSI attributes, cursor styles, selection highlights, and OSC 8 underlines.

---

## 7. Phased Rollout Plan

1. **Phase 1 — `:shared-core` Extraction (Android-safe)**
   - Add `:terminal-core-jvm-shim` and `:shared-core` to `settings.gradle.kts`.
   - Move pure parsers, `ssh/` core, and Room `2.8.5` schema/DAOs/migrations into `:shared-core`.
   - Extract `KeyValueStore`, `MasterKeyProvider`, `PlatformFileTransfer`, `PlatformNotifier`, `PlatformClipboard`, and `TailscaleBackend`.
   - Verify Android CI (`testFossDebugUnitTest`, `lintFossDebug`, `assembleFossRelease`) stays 100% green.
2. **Phase 2 — Minimal Linux Desktop Terminal PoC (`:desktop`)**
   - Add `cmd/tsbridge` CLI/UDS entrypoint to `tailscale-bridge/` (sharing existing `Node`, `socks5.go`, `forward.go`, `netif_unix.go`).
   - Port `TerminalRenderer` to Compose `DrawScope`/Skia.
   - Launch a desktop Compose `Window` connecting to an SSH host (and optionally via `shellsurge-tsbridge`).
3. **Phase 3 — Shared UI, DI & Flatpak Portals**
   - Migrate DI from Hilt to a manual `AppContainer` in `:shared-core`.
   - Move `ui/design/` and `feature/*` screens into `:shared-ui`.
   - Implement XDG Secret Portal + Argon2id vault, FileChooser/OpenURI/Notification portals, `OpenAiCompatibleTextBackend` (OpenRouter / Ollama), desktop keyboard shortcuts, and mouse selection.
4. **Phase 4 — Flatpak Packaging & Releases**
   - Add `flatpak/` manifest, `.desktop` entry, AppStream `metainfo.xml` (required by Flathub), and desktop CI/release jobs producing `.flatpak` bundles.
   - Test on GNOME (Wayland) and KDE Plasma (Wayland/X11), then submit to Flathub.

---

## 8. Risks & Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Skia / Compose Desktop IME & Wayland scaling quirks | Blurry fonts or dead/compose-key issues on fractional HiDPI Wayland | Test with `-Dskiko.renderApi` / Compose Desktop Wayland flags and `org.freedesktop.Platform` 24.08+ early in Phase 2 |
| `TerminalRenderer` parity regression on Android | Visual glitches or dropped FPS during heavy PTY output | Benchmark Compose `DrawScope` renderer side-by-side on Android before replacing the `Canvas` path |
| Hilt removal churn across 222 files | Large diff / regression risk | Do DI migration as an isolated PR after `:shared-core` extraction, before touching UI screens |
| Flathub offline build rules (Gradle + Go) | Submission rejected if build fetches from network | Use `flatpak-builder` offline source generators for Maven/Gradle and Go modules when preparing the Flathub PR |
| Vault portability across Android ↔ Linux | Encrypted backups/exports | Keep existing behavior: config exports omit sealed vault secrets (`ConfigExport.kt`); each device seals secrets locally |

---

## 9. Resolved Decisions

1. **Multiplatform DI:** **Manual `AppContainer`** in `:shared-core` (compile-time safe, zero KSP/reflection/offline-dependency overhead for a 23-file singleton graph).
2. **Local host shell tabs:** **Strict Flatpak sandbox for v1** (SSH + embedded Tailscale only; no `--talk-name=org.freedesktop.Flatpak` / `flatpak-spawn --host`).
3. **AI text generation (`TextGenerationBackend`):** Disabled by default on desktop; opt-in **`OpenAiCompatibleTextBackend`** supporting **OpenRouter** (vault-sealed API key + configurable model) and local **Ollama / OpenAI-compatible** endpoints, serving both `PromptRefiner` and `AgentDigestModel`.
4. **Flatpak CPU architectures:** Start with **`x86_64`** for initial GitHub Release `.flatpak` bundles, keeping the manifest architecture-agnostic so **`aarch64`** (`ubuntu-24.04-arm` / Flathub) can be enabled afterward.

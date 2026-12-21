# Research: ShellSurge Linux Desktop Client

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

All technical decisions below were verified against the codebase (`v1.16.14`, `e1784da`), Google Maven / Maven Central metadata, Flathub runtime feeds, and local Linux Flatpak/JDK tooling (`2026-11-30`). Zero `NEEDS CLARIFICATION` items remain.

---

## 1. Multi-Module KMP & Compose Multiplatform Stack

- **Decision:** Use Kotlin Multiplatform (`org.jetbrains.kotlin.multiplatform` `2.4.21`) + AGP 9 KMP Android library (`com.android.kotlin.multiplatform.library` `9.4.1`) + Compose Multiplatform (`org.jetbrains.compose` `1.12.2`) across `:shared-core` and `:shared-ui`, keeping `:app` (Android) and `:desktop` (Linux JVM) in the single `oreillymonitor/Shellsurge` monorepo.
- **Rationale:**
  - Verified on Google Maven & Maven Central (`2026-11-30`): `com.android.kotlin.multiplatform.library` `9.4.1`, `org.jetbrains.kotlin.multiplatform` `2.4.21`, `org.jetbrains.compose` `1.12.2`, `org.jetbrains.compose.material3:material3` `1.9.0` (`ComposeBuildConfig.composeMaterial3Version`), `org.jetbrains.compose.material:material-icons-extended` `1.7.3`, `org.jetbrains.compose.material3.adaptive:adaptive` `1.3.0`, `androidx.room:room-runtime-jvm` `2.8.5`, `androidx.sqlite:sqlite-bundled-jvm` `2.7.1`, `kotlinx-coroutines-swing` `1.11.0`, and `slf4j-api` `1.7.36` are all published and version-aligned.
  - Note: Compose Multiplatform `1.12.2` deprecates the old `compose.*` dependency accessors in favor of explicit Maven coordinates in `gradle/libs.versions.toml`.
  - Codebase audit (`222` files / `52,184` LOC in `app/`; `12` files / `5,098` LOC in `terminal-core/`) shows `0` `R.string.*` usages and only `2` `AndroidView(` calls (`RemoteTextEditorScreen.kt` and `TerminalSelectionOverlay.kt`), allowing ~75–85% reuse.
- **Alternatives considered:**
  - *Separate GitHub app repository*: Rejected because cross-platform refactoring across `:shared-core`, `:shared-ui`, and `tailscale-bridge/` requires atomic commits and unified releases; only the Flathub submission manifest lives externally (`flathub/io.github.oreillymonitor.shellsurge`).
  - *Native rewrite (Rust/GTK/Tauri/Electron)*: Rejected because it discards ~50k LOC of SSH, terminal overlays, agent watchers, vault, and theme catalogs.

---

## 2. Preserving Immutable `terminal-core/` via JVM Shim

- **Decision:** Keep `terminal-core/` completely unmodified (enforced by `tools/check-invariants.sh`) and add a small `:terminal-core-jvm-shim` module (~100 LOC) providing JVM desktop implementations of the 4 Android classes referenced by `terminal-core/`:
  - `android.view.KeyEvent` keycode integer constants (`KeyHandler.java`)
  - `android.graphics.Color` ARGB bit-manipulation helpers (`TerminalColors.java`)
  - `android.util.Base64` delegating to `java.util.Base64` (`TerminalEmulator.java`)
  - `android.util.Log` delegating to `org.slf4j.LoggerFactory` (`Logger.java`)
  - Confine all `TerminalEmulator` and `TerminalBuffer` reads/writes on desktop to `Dispatchers.Main` provided by `kotlinx-coroutines-swing` (`1.11.0`).
- **Rationale:** 9 of 12 files in `terminal-core/` already have zero Android imports; compiling the desktop target against `:terminal-core-jvm-shim` honors Constitution Principle I without forking Termux.
- **Alternatives considered:** Forking or modifying `terminal-core/` directly (violates `tools/check-invariants.sh` and upstream sync hygiene) or replacing Termux's VT100 emulator (unnecessary rewrite risk).

---

## 3. Shared `DrawScope` Terminal Renderer & Desktop Ergonomics

- **Decision:** Rewrite `TerminalRenderer.kt` from `android.graphics.Canvas`/`Paint`/`Typeface` onto Compose `DrawScope` + `TextMeasurer` (Skia) in `:shared-ui` so both Android and Linux Desktop share one rendering path. Enforce the strict PTY key-capture contract on desktop (`Ctrl+C/D/Z/L/R`, `Alt+*`, `Tab`, `Esc`, `F1–F12` pass unmodified to the remote shell; app chords use `Ctrl+Shift+C/V/T/W/F`, `Ctrl+Tab`/`Ctrl+Shift+Tab`, `Ctrl+=/−/0`), support drag/word/line selection, middle-click `PRIMARY` paste, `Ctrl+Click` hyperlinks, right-click context menu, single-window tabs + split panes, close confirmation when sessions/tunnels are active (no tray), persisted window geometry, and `org.freedesktop.appearance color-scheme` system theme tracking.
- **Rationale:** Avoids maintaining two separate terminal renderers while eliminating the `android.graphics.Canvas` blocker on desktop. Scoping desktop shortcuts to `Ctrl+Shift+*` prevents stealing terminal interrupt/EOF/line-editing keys.
- **Alternatives considered:** Rendering via AWT `Graphics2D` in a `SwingPanel` (causes Skia/Swing focus, HiDPI fractional scaling, and clipping glitches on Wayland) or supporting multi-window detach / minimize-to-tray in v1 (deferred past v1 per Clarifications Q1 & Q2).

---

## 4. Dependency Injection Migration (`Hilt` → Manual `AppContainer`)

- **Decision:** Replace Dagger/Hilt with a compile-time-checked manual `AppContainer` class in `:shared-core` using `by lazy` singleton wiring and constructor injection.
- **Rationale:** Codebase audit shows Hilt is used in only `23` files with **zero `@HiltViewModel`s** (a flat ~15–20 singleton graph). Manual `AppContainer` removes Android-only annotation processors, avoids KSP lag on Kotlin `2.4.21`, adds zero external Maven dependencies for F-Droid/Flathub offline builds, and avoids R8 reflection risks.
- **Alternatives considered:** `Koin` (runtime resolution risk unless guarded by `checkModules()`, extra deps) or `kotlin-inject` (extra KSP processor overhead for a tiny singleton graph).

---

## 5. Flatpak-Native Credential Vault & Secrets

- **Decision:** Abstract key wrapping behind `MasterKeyProvider` in `:shared-core` while preserving the existing AES-256-GCM encrypted envelope (`SealedBox`) and `CredentialVault` semantics:
  - **Android:** Hardware-backed `AndroidKeyStore` (`vault_default`, `vault_biometric`, `vault_biometric_windowed`) + `BiometricGate`.
  - **Linux Flatpak Primary:** `org.freedesktop.portal.Secret` (`RetrieveSecret` over session D-Bus), returning a per-app, portal-managed secret bound to `io.github.oreillymonitor.shellsurge` without requesting `--talk-name=org.freedesktop.secrets`. Automatically unlocks with the logged-in desktop session.
  - **Linux Fallback (No Secret Portal):** User master passphrase with Argon2id key derivation (`BouncyCastle` `1.86` already in deps), locking on manual "Lock Vault", app quit, or configurable idle timeout (default 15 minutes).
- **Rationale:** Satisfies Flathub's strict sandbox review by avoiding broad host keyring access while ensuring headless/minimal WM environments never fall back to plaintext storage.
- **Alternatives considered:** `--talk-name=org.freedesktop.secrets` (exposes entire host keyring, discouraged on Flathub) or prompting on every launch even with portal support (unnecessary friction on desktop).

---

## 6. Native Linux `tailscale-bridge` Daemon & Single-Instance Guard

- **Decision:** Add a `tailscale-bridge/cmd/tsbridge` native Linux entrypoint compiled alongside the existing Go package (`netif_unix.go` already supports `//go:build android || linux`). `:desktop` spawns `/app/bin/shellsurge-tsbridge` with an open stdin pipe and communicates over a mode-`0600` Unix domain socket (`$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/tsbridge.sock`) via HTTP/JSON-over-UDS. Also enforce a single desktop instance via `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/instance.sock` to focus the running window and route `ssh://` URIs.
- **Rationale:** Isolates Go and JVM GC runtimes, avoids JNI/`cgo` library loading complexity on Linux, requires zero root/TUN/host `tailscaled` inside Flatpak (`--share=network` only), and prevents orphan Go processes on crash because Go exits cleanly on stdin EOF.
- **Alternatives considered:** `cgo` shared library via Java 25 FFM API (couples Go signal/thread handling with JVM process crashes) or talking to `/var/run/tailscale/tailscaled.sock` (unavailable in strict Flatpak sandbox and fails if user lacks host Tailscale).

---

## 7. Host SSH Agent Forwarding (`--socket=ssh-auth`) & Config Portability

- **Decision:** Use Flatpak's narrow `--socket=ssh-auth` permission to read `SSH_AUTH_SOCK` on Linux and wire it into `sshj` authentication alongside `CredentialVault` and `SshConfigParser.kt` (`~/.ssh/config` import via XDG FileChooser portal). Keep `ConfigExport` / `ConfigImport` (`format = "shellwave-config"`) 100% schema-compatible across Android and Linux (secrets remain excluded on export; Android-only keys ignored gracefully on Linux).
- **Rationale:** `--socket=ssh-auth` forwards only the SSH agent socket (no broad filesystem or host-exec warnings on Flathub) and enables hardware YubiKey/desktop keyring SSH auth immediately.
- **Alternatives considered:** Requiring users to re-import private keys into the vault only (blocks hardware token / existing agent workflows) or adding `flatpak-spawn --host` (rejected in v1 for sandbox security).

---

## 8. Shared AI Text Generation (`TextGenerationBackend` + OpenRouter)

- **Decision:** Refactor `NanoClientManager.kt` behind a `TextGenerationBackend` interface in `:shared-core` serving both `PromptRefiner.kt` and `AgentDigestModel.kt`. On desktop, both prompt refinement and automatic session digest summarization have **separate opt-in toggles** (both default **off**). Add `OpenAiCompatibleTextBackend` using JDK `java.net.http.HttpClient` + `kotlinx.serialization` (zero extra dependencies), supporting **OpenRouter** (`https://openrouter.ai/api/v1/chat/completions`), local Ollama (`http://127.0.0.1:11434/v1/chat/completions`), or custom OpenAI-compatible endpoints. Seal API keys inside `CredentialVault`, enforce HTTPS for all non-loopback URLs, display an explicit off-device privacy notice for remote endpoints, and require confirmation before enabling automatic digests on a remote provider.
- **Rationale:** Matches Android's dual consumers of `NanoClientManager`, supports user-requested OpenRouter keys without adding HTTP client dependencies, and protects credentials and terminal privacy.
- **Alternatives considered:** Pulling Ktor/OkHttp for one JSON POST (unnecessary dependency bloat) or a single global AI toggle (risks unexpectedly streaming terminal output to a paid remote API).

---

## 9. Lightweight Built-In Remote Text Editor

- **Decision:** Replace Sora Code Editor (`RemoteTextEditorScreen.kt` — the only Sora call site in the repo) on desktop with a lightweight built-in Compose remote text editor (monospace text, line numbers, search, direct SFTP save back to the server). External host-editor temp-file sync is deferred past v1.
- **Rationale:** Sora Editor is Android View-based; a pure Compose fallback keeps editing self-contained inside the strict Flatpak sandbox with zero host-editor sync conflicts (Clarification Q3).
- **Alternatives considered:** Downloading temp files and launching host editors via XDG OpenURI with file-watcher re-upload (complex conflict/cleanup edge cases inside Flatpak).

---

## 10. Flatpak Packaging (`org.freedesktop.Platform` `26.08`) & Offline Builds

- **Decision:** Target `org.freedesktop.Platform` / `org.freedesktop.Sdk` **`26.08`** with `org.freedesktop.Sdk.Extension.golang` (`1.27.4`) and `org.freedesktop.Sdk.Extension.openjdk25` (`jdk-25.0.5.1+2`), bundling a `jlink`-trimmed Java 25 runtime inside the app so users need no JDK runtime extension. Build `x86_64` first for GitHub Releases while keeping the manifest architecture-agnostic for `aarch64` (`ubuntu-24.04-arm` / Flathub).
- **Rationale:** Pre-flight verification (`2026-11-30`) discovered that Flathub's `25.08` SDK only ships Go `1.27.3`, whereas `tailscale-bridge/go.mod` requires `go 1.27.4`. Runtime `26.08` ships Go `1.27.4` natively and is already installed locally alongside `flatpak 1.16.6` and `flatpak-builder`.
- **Alternatives considered:** AppImage (explicitly rejected by user preference in favor of Flatpak sandbox & portals) or Freedesktop `24.08`/`25.08` (insufficient Go version without custom Go tarball bootstrap).

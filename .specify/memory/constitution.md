<!--
Sync Impact Report
- Version change: template -> 1.0.0 (initial ratification)
- Modified principles: N/A (initial creation from template)
- Added principles:
  - I. Vendored Terminal Immutability (NON-NEGOTIABLE)
  - II. Security-First Vault, Host Verification & Sandboxing (NON-NEGOTIABLE)
  - III. Main-Thread Confinement & Terminal Correctness
  - IV. Pure-JVM Testability & Strict Quality Gates
  - V. FOSS, F-Droid & Reproducible Distribution
  - VI. Shared-Core Monorepo & Simple Architecture
  - VII. Three-Phase Release Discipline
- Added sections:
  - Platform & Technical Constraints
  - Development Workflow & Quality Gates
  - Governance
- Removed sections: None
- Deferred TODOs: None
-->

# ShellSurge Constitution

## Core Principles

### I. Vendored Terminal Immutability (NON-NEGOTIABLE)

`terminal-core/` is vendored Termux code and MUST NOT be modified (`tools/check-invariants.sh` rejects any diff under `terminal-core/`). Terminal extensions—including OSC 8 tracking, link detection, mouse mode tracking, selection overlays, and Compose/Canvas rendering—MUST live outside `terminal-core/` in app or shared modules. Desktop JVM builds MUST adapt `terminal-core/` strictly through an external shim module (`:terminal-core-jvm-shim`).

### II. Security-First Vault, Host Verification & Sandboxing (NON-NEGOTIABLE)

Code in `app/src/main` and `app/src/foss` MUST NOT use `fallbackToDestructiveMigration` or `PromiscuousVerifier` (enforced by `tools/check-invariants.sh`). SSH host verification MUST enforce Trust-On-First-Use (TOFU) with changed-key revocation across all hops including proxy jumps.

All persisted secrets—passwords, private keys, and remote LLM/OpenRouter API keys—MUST be sealed with AES-256-GCM via platform key providers (Android Keystore on Android; XDG Desktop Portal Secret `org.freedesktop.portal.Secret` with an Argon2id master-passphrase fallback on Linux), MUST NOT be written to plaintext preference files, and MUST remain excluded from config exports. Any remote `TextGenerationBackend` endpoint MUST enforce HTTPS on non-loopback hosts and display a clear privacy disclosure before sending prompt or digest data off-device.

On Linux, the Flatpak sandbox (`io.github.oreillymonitor.shellsurge`) MUST remain minimal (`--socket=wayland`, `--socket=fallback-x11`, `--share=ipc`, `--device=dri`, `--share=network`, `--socket=ssh-auth` only); `--filesystem=host`, `--filesystem=home`, `--talk-name=org.freedesktop.secrets`, and `--talk-name=org.freedesktop.Flatpak` MUST NOT be requested for v1.

### III. Main-Thread Confinement & Terminal Correctness

All `TerminalEmulator` and `TerminalBuffer` reads and writes MUST run confined to `Dispatchers.Main` (Android main thread on Android; `kotlinx-coroutines-swing` EDT on JVM Desktop). Desktop keyboard shortcuts MUST NOT intercept standard PTY control keys (`Ctrl+C/D/Z/L/R`, `Alt+*`, `Tab`, `Esc`, `F1–F12`); app-level desktop shortcuts MUST stay scoped to non-colliding chords (`Ctrl+Shift+C/V`, `Ctrl+Shift+T/W`, `Ctrl+Tab`/`Ctrl+Shift+Tab`, `Ctrl+Shift+F`, and `Ctrl+=/−/0`).

### IV. Pure-JVM Testability & Strict Quality Gates

Pure parsing, detection, and model helpers MUST remain free of Android runtime stubs (for example, prefer `java.net.URI` and `java.net.URLDecoder` over `android.net.Uri.parse`, which returns `null` under JVM unit tests). Android lint MUST pass with `warningsAsErrors = true` without adding suppressed warnings. All native Android `.so` artifacts built from `tailscale-bridge/` MUST link with `-Wl,-z,max-page-size=16384` so they satisfy Android 16 KB page-alignment checks (`[Aligned16KB]`).

### V. FOSS, F-Droid & Reproducible Distribution

All shipped dependencies MUST be 100% FOSS (`foss` flavor on Android; Flathub-compatible Flatpak on Linux). `settings.gradle.kts` MUST NOT introduce `foojay-resolver` or automatic online JDK provisioning so F-Droid and offline builders control the host JDK. Android `:app` MUST NEVER depend on `:desktop`-only libraries. GPLv3 attribution (`NOTICE` and `license_gplv3.txt`) MUST remain build-generated and synchronized across both Android and Linux distributions.

### VI. Shared-Core Monorepo & Simple Architecture

Android (`:app`), Linux Desktop (`:desktop`), shared Kotlin/Compose Multiplatform modules (`:shared-core`, `:shared-ui`), `terminal-core/`, and `tailscale-bridge/` MUST live in this single repository (`oreillymonitor/Shellsurge`) for atomic refactoring and unified releases; only the Flathub submission manifest lives externally in `flathub/io.github.oreillymonitor.shellsurge`.

Multiplatform dependency injection MUST use a compile-time-safe manual `AppContainer` in `:shared-core` rather than annotation-processor DI frameworks. Cross-platform extraction MUST land incrementally so Android CI and release cadence remain uninterrupted at every commit.

### VII. Three-Phase Release Discipline

Releases MUST follow the three-phase workflow in `AGENTS.md` and MUST NOT tag directly after local edits:
1. **Phase 1:** Verify locally (unit tests, lint, R8 release shrink check when applicable, and `tools/check-invariants.sh --cached`).
2. **Phase 2:** Commit and push to `origin/master` without a version bump or tag, and wait for `.github/workflows/ci.yml` to pass on a clean runner.
3. **Phase 3:** Run `tools/prepare-release.sh <X.Y.Z>`, review `app/build.gradle.kts` and `CHANGELOG.md`, commit, tag, and push atomically so `.github/workflows/release.yml` signs and publishes artifacts from CI secrets.

## Platform & Technical Constraints

- **Target Platforms:** Android (FOSS APK, `minSdk 31`, `targetSdk 37`) and Linux Desktop (Compose Multiplatform JVM packaged as Flatpak `io.github.oreillymonitor.shellsurge`, `x86_64`-first with an architecture-agnostic manifest ready for `aarch64`).
- **Persistence & Config Portability:** Room (`2.8.5` KMP with `androidx.sqlite:sqlite-bundled` on Linux under `$XDG_DATA_HOME/shellsurge/`) and a `KeyValueStore` abstraction over `SharedPreferences` / `$XDG_CONFIG_HOME/shellsurge/prefs.json`. `ConfigExport` and `ConfigImport` schemas MUST remain 100% compatible between Android and Linux.
- **Networking & Tailscale:** SSH/SFTP via `sshj` + BouncyCastle; embedded userspace `tsnet` via `tailscale-bridge/` (built as `gomobile` AAR for Android and as a native Linux `/app/bin/shellsurge-tsbridge` daemon communicating over a mode-`0600` Unix domain socket in `$XDG_RUNTIME_DIR` with stdin-EOF orphan prevention and a single-instance runtime guard).
- **AI Text Generation (`TextGenerationBackend`):** On-device Gemini Nano on Android (`ML Kit genai-prompt`) by default; disabled by default on Linux Desktop with an opt-in `OpenAiCompatibleTextBackend` (JDK `HttpClient` + `kotlinx.serialization`) supporting OpenRouter and local Ollama/OpenAI-compatible endpoints for both `PromptRefiner` and `AgentDigestModel`.
- **Linux Desktop Sandboxing:** Strictly SSH + embedded Tailscale (plus optional `--socket=ssh-auth` for host `ssh-agent`/YubiKey forwarding and XDG Portals for FileChooser, OpenURI, Notification, and Secret); no local host shell via `flatpak-spawn --host` in v1.

## Development Workflow & Quality Gates

- **Current Mandatory Local & CI Gates:**
  - `./gradlew --no-daemon :app:testFossDebugUnitTest :app:lintFossDebug`
  - `./gradlew --no-daemon :app:assembleFossRelease` (required when touching R8-sensitive areas: Room, Hilt/DI, serialization, reflection, or new libraries)
  - `(cd tailscale-bridge && GOTOOLCHAIN=auto go test -v ./...)` (when `tailscale-bridge/` changes)
  - `bash tools/check-invariants.sh --cached` (enforced via `.git/hooks/pre-commit`)
- **Planned Desktop & KMP Gates (as modules land):**
  - `:desktop:jvmTest` and native `go build` for `tailscale-bridge/cmd/tsbridge` in `.github/workflows/ci.yml`
  - JVM Room migration tests running against `androidx.sqlite:sqlite-bundled`
  - Headless rendering tests for the shared Compose `DrawScope` `TerminalRenderer`
  - `flatpak-builder-lint` on the Flatpak manifest and AppStream `metainfo.xml`

## Governance

This constitution supersedes ad-hoc development shortcuts for both Android and Linux Desktop work. Operational build, toolchain, and release procedures live in `AGENTS.md`, and architectural desktop planning lives in `docs/RFC-linux-desktop.md`.

- **Amendments:** Any change to Core Principles or constraints MUST be proposed via an explicit update to `.specify/memory/constitution.md` with an updated `Last Amended` ISO date (`YYYY-MM-DD`) and semantic version bump:
  - **MAJOR:** Backward-incompatible removal or redefinition of a non-negotiable principle or security/sandbox invariant.
  - **MINOR:** Addition of a new principle/section or material expansion of existing rules.
  - **PATCH:** Clarifications, wording improvements, or non-semantic refinements.
- **Compliance Review:** All specs (`/speckit-specify`), plans (`/speckit-plan`), tasks (`/speckit-tasks`), and code reviews MUST verify compliance against this constitution; any intentional exception MUST be explicitly justified and documented before implementation.

**Version**: 1.0.0 | **Ratified**: 2026-11-30 | **Last Amended**: 2026-11-30

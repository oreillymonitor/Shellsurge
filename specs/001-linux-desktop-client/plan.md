# Implementation Plan: ShellSurge Linux Desktop Client

**Branch**: `001-linux-desktop-client` | **Date**: 2026-11-30 | **Spec**: [spec.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/spec.md)

**Input**: Feature specification from `/specs/001-linux-desktop-client/spec.md`

## Summary

Port ShellSurge to the Linux desktop inside the existing `oreillymonitor/Shellsurge` monorepo using **Kotlin Multiplatform (`2.4.21`) + Compose Multiplatform (`1.12.2`)**, packaged primarily as a sandboxed **Flatpak (`io.github.oreillymonitor.shellsurge`)** on `org.freedesktop.Platform//26.08`. Shared domain logic, `sshj`/BouncyCastle SSH networking, Room `2.8.5` KMP persistence (`sqlite-bundled`), pure terminal parsers, and a shared Compose `DrawScope`/Skia `TerminalRenderer` move incrementally into `:shared-core` and `:shared-ui`, Hilt (`23` files, `0` `@HiltViewModel`s) is replaced by a manual `AppContainer`, `terminal-core/` stays untouched behind `:terminal-core-jvm-shim`, and `tailscale-bridge/` compiles natively on Linux as `/app/bin/shellsurge-tsbridge` communicating over a private Unix domain socket with stdin-EOF lifecycle cleanup.

## Technical Context

**Language/Version**: Kotlin `2.4.21`, Java `25` (`targetCompatibility = 17` / bundled `jlink` Java 25 JRE on Linux), Go `1.27.4` (`tailscale-bridge/`)
**Primary Dependencies**: AGP `9.4.1` (`com.android.kotlin.multiplatform.library`), Compose Multiplatform `1.12.2` (`material3 1.9.0`, `material-icons-extended 1.7.3`, `adaptive 1.3.0`), Room `2.8.5` KMP + `androidx.sqlite:sqlite-bundled 2.7.1`, `kotlinx-coroutines-swing 1.11.0`, `kotlinx-serialization-json 1.11.0`, `sshj 0.41.2`, BouncyCastle `1.86`, `tailscale.com v1.104.7`, `slf4j-api 1.7.36`
**Storage**: Room `2.8.5` SQLite (`ShellwaveDatabase` v12) at `$XDG_DATA_HOME/shellsurge/shellsurge.db`; `KeyValueStore` JSON at `$XDG_CONFIG_HOME/shellsurge/prefs.json`; OpenSSH `known_hosts` + sealed AI key at `$XDG_DATA_HOME/shellsurge/`; Tailscale state at `$XDG_STATE_HOME/shellsurge/tailscale/`
**Testing**: JUnit (`:app:testFossDebugUnitTest`, `:shared-core:desktopTest`, `:desktop:desktopTest`), Room KMP `sqlite-bundled` migration tests, headless `DrawScope` `TerminalRenderer` tests, Go tests (`go test -v ./...`), Android lint (`warningsAsErrors = true`), `tools/check-invariants.sh`, `flatpak-builder-lint`
**Target Platform**: Linux Desktop (Wayland + X11 fallback via Compose Skia, Flatpak `org.freedesktop.Platform//26.08`, `x86_64` first with architecture-agnostic manifest ready for `aarch64`) alongside existing Android (`minSdk 31`, `targetSdk 37`)
**Project Type**: Multiplatform Desktop + Mobile Application (KMP monorepo + Go helper daemon + Flatpak)
**Performance Goals**: 60 fps interactive terminal scrolling/rendering on Compose Skia; `< 2 min` install-to-first-SSH-shell; `< 2 s` clean `shellsurge-tsbridge` exit on stdin EOF
**Constraints**: Minimal Flatpak sandbox (`wayland`, `fallback-x11`, `ipc`, `dri`, `network`, `ssh-auth` only — zero `home`/`host`/`org.freedesktop.secrets`/`org.freedesktop.Flatpak`); `terminal-core/` unmodified; no `foojay-resolver`; 100% Android/F-Droid non-regression; HTTPS required for non-loopback AI endpoints; zero plaintext secrets in prefs/exports
**Scale/Scope**: Migrating/sharing across `222` existing Android Kotlin files (`~52.2k` LOC), `12` immutable `terminal-core/` files (`~5.1k` LOC), and `tailscale-bridge/` Go module

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Pre-Design | Post-Design | Verification in Plan & Artifacts |
|---|---|---|---|
| **I. Vendored Terminal Immutability** | PASS | PASS | `terminal-core/` stays untouched; desktop adapts via `:terminal-core-jvm-shim` (~100 LOC) |
| **II. Security-First Vault, Host Verification & Sandboxing** | PASS | PASS | TOFU + revocation kept in `:shared-core`; AES-256-GCM via `MasterKeyProvider` (`org.freedesktop.portal.Secret` + Argon2id fallback); HTTPS + confirmation for OpenRouter/remote digests; minimal `finish-args` (`contracts/flatpak-sandbox.md`) |
| **III. Main-Thread Confinement & Terminal Correctness** | PASS | PASS | `kotlinx-coroutines-swing` provides `Dispatchers.Main` for `TerminalEmulator`/`TerminalBuffer`; non-colliding `Ctrl+Shift+*`/`Ctrl+Tab`/zoom shortcuts preserve PTY control chords |
| **IV. Pure-JVM Testability & Strict Quality Gates** | PASS | PASS | Pure parsers stay free of Android stubs; `lint { warningsAsErrors = true }` and 16 KB `.so` alignment preserved; Room JVM migration + renderer tests planned |
| **V. FOSS, F-Droid & Reproducible Distribution** | PASS | PASS | 100% FOSS deps; no `foojay-resolver`; `:app` never depends on `:desktop`; `NOTICE`/`license_gplv3.txt` shared across both platforms |
| **VI. Shared-Core Monorepo & Simple Architecture** | PASS | PASS | Single `oreillymonitor/Shellsurge` monorepo; manual `AppContainer` DI replaces Hilt; incremental Phase 1–4 rollout keeps Android CI green |
| **VII. Three-Phase Release Discipline** | PASS | PASS | Local checks → `master` CI → `tools/prepare-release.sh` + atomic tag push producing `.apk` and `.flatpak` |

## Project Structure

### Documentation (this feature)

```text
specs/001-linux-desktop-client/
├── spec.md                              # Clarified feature specification
├── plan.md                              # This implementation plan
├── research.md                          # Phase 0 verified stack & architecture decisions
├── data-model.md                        # Phase 1 Room v12 KMP schema, vault state, config parity
├── quickstart.md                        # Phase 1 end-to-end validation guide
├── checklists/
│   └── requirements.md                  # Specification quality checklist (16/16 passing)
└── contracts/
    ├── platform-interfaces.md           # :shared-core platform abstraction contracts
    ├── tsbridge-ipc.md                  # shellsurge-tsbridge UDS & single-instance socket contracts
    └── flatpak-sandbox.md               # Flatpak 26.08 runtime, finish-args & XDG Portal mapping
```

### Source Code (repository root)

```text
settings.gradle.kts                      # Includes :app, :terminal-core, :terminal-core-jvm-shim, :shared-core, :shared-ui, :desktop
gradle/libs.versions.toml                # Explicit Compose Multiplatform 1.12.2, KMP, Room JVM, sqlite-bundled coordinates

terminal-core/                           # UNCHANGED vendored Termux Java emulator (invariant-protected)
terminal-core-jvm-shim/                  # Desktop-only tiny android.view.KeyEvent / Color / Base64 / Log shims

shared-core/                             # KMP (androidTarget, jvm("desktop"))
└── src/
    ├── commonMain/kotlin/io/github/lordofpolls/shellwave/
    │   ├── di/AppContainer.kt           # Manual compile-time DI graph (replaces Hilt)
    │   ├── core/db/                     # Room 2.8.5 entities, DAOs, Migrations, ShellwaveDatabase
    │   ├── core/crypto/                 # MasterKeyProvider, VaultCrypto, CredentialVault
    │   ├── core/prefs/                  # KeyValueStore + preference models
    │   ├── core/net/                    # TailscaleBackend interface & status models
    │   ├── core/ai/                     # TextGenerationBackend, OpenAiCompatibleTextBackend (OpenRouter/Ollama)
    │   ├── platform/                    # PlatformClipboard, PlatformFileTransfer, PlatformNotifier, HostSshAgentProvider, SystemAppearanceProvider
    │   ├── ssh/                         # sshj engine, SshConfigParser, HostKeyVerifier, ProxyChain, ScriptRunner
    │   └── terminal/                    # Pure parsers (Osc8LinkTracker, TerminalLinkDetector, TerminalSearch, TerminalSelection, ColorSchemeImporter)
    ├── commonTest/                      # Shared parser, config export/import, AI URL validation tests
    ├── androidMain/                     # Android Keystore, SAF, ConnectivityManager, Gemini Nano adapters
    └── desktopMain/                     # Secret Portal/Argon2id, XDG portals, OpenSSH agent socket, UDS Tailscale client, sqlite-bundled

shared-ui/                               # Compose Multiplatform (androidTarget, jvm("desktop"))
└── src/commonMain/
    ├── composeResources/                # Shared fonts, vector drawables, gogh_themes.json, textmate/, NOTICE, license_gplv3.txt
    └── kotlin/io/github/lordofpolls/shellwave/
        ├── ui/design/                   # DesignTokens, ShellwaveTheme, pure-Kotlin SchemeHarmonizer
        ├── terminal/                    # Shared DrawScope/Skia TerminalRenderer, TerminalCanvas
        └── feature/                     # Shared Compose Adaptive screens (home, host, session, scripts, settings, built-in remote editor)

app/                                     # Android shell (MainActivity, SessionService, Glance widgets, BiometricGate, Android AppContainer)
desktop/                                 # Linux JVM entrypoint (Window, single-instance IPC, key capture, close guard, jlink distributable)
tailscale-bridge/
├── bridge.go, forward.go, socks5.go, netif_*.go
└── cmd/tsbridge/main.go                 # Native Linux UDS daemon with stdin-EOF shutdown

flatpak/
├── io.github.oreillymonitor.shellsurge.yml
├── io.github.oreillymonitor.shellsurge.desktop
├── io.github.oreillymonitor.shellsurge.metainfo.xml
└── shellsurge-launcher.sh
```

**Structure Decision**: Multi-module KMP monorepo (`:terminal-core`, `:terminal-core-jvm-shim`, `:shared-core`, `:shared-ui`, `:app`, `:desktop`) paired with `tailscale-bridge/` and `flatpak/`. Android `:app` depends only on `:shared-core`, `:shared-ui`, `:terminal-core`, and `tailscale-bridge.aar` — never on `:desktop` or `:terminal-core-jvm-shim`.

### Desktop-First UI Density & Native-Feel Guidelines
- **Drop mobile chrome on desktop:** Replace bottom navigation bars, giant FABs, and full-width `ModalBottomSheet`s with a collapsible left host sidebar, compact top tab strip, and centered dialogs/popovers.
- **Desktop density & pointer feedback:** Use compact row/control heights (`32–36dp` vs. `48–56dp` touch targets), visible thin scrollbars, subtle hairline dividers, pointer hover highlights, and tooltips showing keyboard shortcut hints (e.g., `Search (Ctrl+Shift+F)`).
- **GNOME & KDE visual integration:** Resolve the host UI sans-serif font (`SystemAppearanceProvider`), support `org.freedesktop.appearance color-scheme` + optional `accent-color` via `org.freedesktop.portal.Settings` alongside terminal-scheme harmonization, and test fractional HiDPI scaling on GNOME/KDE (XWayland vs. JDK 25 `WLToolkit`) early in Phase 2.

## Complexity Tracking

No Constitution Check violations.

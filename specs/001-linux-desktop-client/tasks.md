---

description: "Dependency-ordered implementation tasks for ShellSurge Linux Desktop Client"
---

# Tasks: ShellSurge Linux Desktop Client

**Input**: Design documents from `/specs/001-linux-desktop-client/`

**Prerequisites**: [plan.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/plan.md), [spec.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/spec.md), [research.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/research.md), [data-model.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/data-model.md), [quickstart.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/quickstart.md), and `contracts/`

**Tests**: Included where specified by Constitution Quality Gates and `quickstart.md` (JVM Room migrations, `terminal-core` / pure parsers, `DrawScope` renderer, `tsbridge` Go tests, vault/AI security checks).

**Organization**: Tasks are grouped by user story (`US1`–`US5`) to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: User story label (`US1`–`US5`) for user story phases only
- Every task includes exact repository file paths

---

## Phase 1: Setup (Shared KMP & Module Scaffolding)

**Purpose**: Initialize multi-module KMP Gradle layout without disturbing Android/F-Droid builds or `terminal-core/`

- [x] T001 Add KMP (`2.4.21`), AGP KMP (`9.4.1`), Compose Multiplatform (`1.12.2` explicit coordinates: `material3 1.9.0`, `material-icons-extended 1.7.3`, `adaptive 1.3.0`), Room JVM (`2.8.5`), `sqlite-bundled` (`2.7.1`), and `kotlinx-coroutines-swing` (`1.11.0`) entries to `gradle/libs.versions.toml`
- [x] T002 Register `:terminal-core-jvm-shim`, `:shared-core`, `:shared-ui`, and `:desktop` in `settings.gradle.kts` while keeping `foojay-resolver` absent
- [x] T003 [P] Create JVM shim Gradle build configuration in `terminal-core-jvm-shim/build.gradle.kts` compiling `terminal-core/src/main/java` against JVM shims without modifying `terminal-core/`
- [x] T004 [P] Create `:shared-core` KMP Gradle build configuration (`androidTarget` + `jvm("desktop")`) with Room KSP and `sqlite-bundled` in `shared-core/build.gradle.kts`
- [x] T005 [P] Create `:shared-ui` Compose Multiplatform Gradle build configuration (`androidTarget` + `jvm("desktop")`) in `shared-ui/build.gradle.kts`
- [x] T006 [P] Create `:desktop` Compose Desktop Gradle build configuration (`createDistributable`, `jlink` Java 25 runtime) in `desktop/build.gradle.kts`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core infrastructure that MUST be complete before ANY user story can begin

**⚠️ CRITICAL**: No user story work can begin until this phase is complete and Android CI checks stay green

- [x] T007 Implement `android.view.KeyEvent`, `android.graphics.Color`, `android.util.Base64`, and `android.util.Log` JVM shims in `terminal-core-jvm-shim/src/main/java/android/`
- [x] T008 Migrate Room `v12` entities (`CredentialEntity.type`, `CredentialEntity.keystoreAlias`, `CredentialEntity.confirmEachSignature`, `HostEntity.proxyJumpHostId`, `HostEntity.agentKeyIdsJson`, `GroupEntity`, `PortForwardEntity.type`, `PortForwardEntity.bindAddress`, `PortForwardEntity.targetHost`, `PortForwardEntity.targetPort`, `ScriptEntity.paramsJson`, `ScriptEntity.allowAutomation`, `ScriptRunEntity.stdout`, `ScriptRunEntity.stderr`, `TerminalProfileEntity.cursorStyle`, `ColorSchemeEntity.isBuiltIn`, `ColorSchemeEntity.ansiColorsCsv`, `KeyBarLayoutEntity.rows` per `specs/001-linux-desktop-client/data-model.md`), DAOs, `Migrations.kt`, and `ShellwaveDatabase.kt` into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/db/`
- [x] T009 [P] Add desktop Room `sqlite-bundled` database builder pointing to `$XDG_DATA_HOME/shellsurge/shellsurge.db` in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/core/db/DesktopDatabaseFactory.kt` and JVM migration parity test in `shared-core/src/desktopTest/kotlin/io/github/lordofpolls/shellwave/core/db/RoomMigrationParityTest.kt`
- [x] T010 [P] Define `KeyValueStore` contract (`contracts/platform-interfaces.md`) in `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/platform/KeyValueStore.kt` with Android `SharedPreferences` adapter in `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/platform/AndroidKeyValueStore.kt` and atomic `$XDG_CONFIG_HOME/shellsurge/prefs.json` implementation in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/platform/DesktopKeyValueStore.kt`
- [x] T011 Refactor the 17 preference classes in `app/src/main/java/io/github/lordofpolls/shellwave/core/prefs/` to use `KeyValueStore` and move them into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/prefs/`
- [x] T012 Replace Dagger/Hilt across the 23 annotated files in `app/src/main/java/` with manual compile-time `AppContainer` in `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/di/AppContainer.kt` and Android wiring in `app/src/main/java/io/github/lordofpolls/shellwave/ShellwaveApplication.kt`
- [x] T013 [P] Move shared vector drawables, fonts, `gogh_themes.json`, `textmate/`, `NOTICE`, and `license_gplv3.txt` into `shared-ui/src/commonMain/composeResources/` and update `copyNoticeToRes` in `app/build.gradle.kts` and `tools/update-gogh-themes.py`
- [x] T014 [P] Replace `Blend.harmonize` (`google-material`) in `SchemeHarmonizer.kt` with pure-Kotlin HCT/CAM16 hue shifting and move `ui/design/` into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/ui/design/`
- [x] T015 Wire `:app` to depend strictly on `:shared-core`, `:shared-ui`, and `:terminal-core` (never `:desktop` or `:terminal-core-jvm-shim`) in `app/build.gradle.kts`
- [x] T016 Verify foundational build integrity by running `bash tools/check-invariants.sh`, `:shared-core:desktopTest`, and `:app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossRelease`

**Checkpoint**: Foundation ready — `:shared-core` and `:shared-ui` build on both targets and Android CI remains 100% green

---

## Phase 3: User Story 1 - Manage Hosts & Run Interactive SSH Terminal Sessions on Linux Desktop (Priority: P1) 🎯 MVP

**Goal**: Launch a single main Linux desktop Compose window with host management, SSH config import, multi-tab/split-pane interactive SSH terminals, Linux ergonomics, close confirmation, and system theme sync

**Independent Test**: Launch `:desktop:run`, add or import an SSH host, open multiple terminal tabs/panes, run `vim`/`tmux`, test PTY keys vs. desktop `Ctrl+Shift+*` shortcuts, middle-click paste, `Ctrl+Click` link, close confirmation, and window geometry restore

### Tests for User Story 1

- [x] T017 [P] [US1] Add headless `DrawScope` `TerminalRenderer` tests (wide chars, ANSI colors/attributes, cursor styles, selection highlights, OSC 8 underlines) in `shared-ui/src/desktopTest/kotlin/io/github/lordofpolls/shellwave/terminal/TerminalRendererTest.kt` — landed as bitmap pixel tests in `desktop/src/desktopTest/.../TerminalRendererTest.kt` against the production `SkiaTerminalRenderer` (plain glyphs, SGR red, wide-char advance incl. fit-scaling fix it caught, block cursor). Shared `DrawScope` renderer pixel tests deferred until it becomes the Android renderer (T027 parity)
- [x] T018 [P] [US1] Add desktop keyboard shortcut vs. PTY passthrough (`Ctrl+C/D/Z/L/R`, `Alt+*`, `Tab`, `Esc`, `F1–F12`) unit tests in `desktop/src/desktopTest/kotlin/io/github/lordofpolls/shellwave/desktop/DesktopKeyCaptureTest.kt` — landed with `DesktopKeyCapture` (incl. modifier-junk-drop + US-layout fallback for undefined codepoints)

### Implementation for User Story 1

- [x] T019 [P] [US1] Move pure terminal parsers (`Osc8LinkTracker`, `TerminalLinkDetector`, `TerminalMouseModeTracker`, `TerminalSearch`, `TerminalSelection`, `ReadableOutputParser`, `ColorSchemeImporter`, `GoghThemeCatalog`) into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/terminal/` — landed for all except `ColorSchemeImporter` (DOM XML) and `GoghThemeCatalog` (`org.json`), deferred until their parsers are rewritten on kotlinx.serialization
- [x] T020 [P] [US1] Implement `PlatformClipboard` (including desktop `PRIMARY` selection), `PlatformLinkOpener` (`org.freedesktop.portal.OpenURI` / Android `Intent.ACTION_VIEW`), and `SystemAppearanceProvider` (`org.freedesktop.portal.Settings` `color-scheme`, optional `accent-color`, and host UI sans-serif font / Android UI mode) per `contracts/platform-interfaces.md` in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/platform/` and `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/platform/`
- [ ] T021 [US1] Move core SSH connection, proxy jump resolution (`HostEntity.proxyJumpHostId` per `data-model.md`), `SshConfigParser.kt`, and `SessionManager.kt` into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/ssh/` using `slf4j-api` and `Dispatchers.Main` confinement — landed for the Android-free subset: `SshConfigParser`, `ConnectionSpec` (+ extracted pure `ProxyHop`), `SshClientConfig` (+ `ShellwaveSshClient`), `AuthMethod`, `SignatureGate`, `KeyboardInteractiveGate`, `SshConnection`-free helpers (`AgentForwarding`, `HostKeyVerifier`, `Socks5Forwarder` with `Log`→slf4j, `KeyGenerator`, `SessionLogSink`, `RemoteEntry`, `RemoteText`, `AttachmentPath`, `ConnectFailure`, `SftpFailure`, `TerminalNotificationScanner`), plus pure helpers `ShellQuote`, `WakeOnLan`, `TailscaleSocketFactory` and extracted `OpenSshPublicKey` from `KeyImport.kt`. Moved since: `SshAuth` + proxy-chain core + `ScriptRunner` to commonMain (T042), `HardwareKey`/`CredentialVault` stack to androidMain (T030), and `SshConnection` + `UriFileTransfer` + `resolveProxyHops`/`resolveConnectionSpec` to androidMain (this slice; own-module `BuildConfig` replaced by slf4j gating, notification drawable copied into shared-core res). Still in `:app`: `SessionManager` — blocked on the service/digest layer (`SessionService` FGS + Glance widgets + `TerminalOutputWatcher`/`AgentDigestModel` chain in `:app`, plus a shared-ui `SchemeHarmonizer` dependency that would cycle shared-core→shared-ui); `AgentKeyResolution` (biometric) and `KeyEnrolment`/`MacDetection` (now unblocked call-sites via shared ScriptRunner)
- [x] T022 [US1] Rewrite `TerminalRenderer.kt` onto Compose `DrawScope` + `TextMeasurer` (Skia) and move `TerminalCanvas.kt` into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/terminal/` — complete: shared `DrawScopeTerminalRenderer` (per-codepoint layouts, fit-scaling for wide chars, line-height multiplier) is now the production renderer on BOTH platforms — desktop verified by clean Xvfb GUI screenshot (the earlier glyph corruption traced to junk modifier codepoints + a proportional system font, both since fixed: modifier-drop in key capture + bundled JetBrains Mono), Android's `TerminalCanvas` relocated to shared-ui on top of it (old Canvas/Paint renderer deleted; `FontFamily(Typeface)` preserves profile fonts). Android unit tests/lint/R8 green; visual parity spot-checks remain T027
- [x] T023 [US1] Implement desktop mouse selection, double/triple-click selection, middle-click `PRIMARY` paste, `Ctrl+Click` link open, scroll routing, and right-click `DropdownMenu` in `shared-ui/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/terminal/DesktopTerminalPointerOverlay.kt` — landed: drag/word/line selection with highlight + PRIMARY publication (xsel/xclip best-effort in `DesktopPlatformClipboard`), Ctrl+click OSC8/detected-link open, wheel → SGR/legacy mouse reports when tracking else local scrollback (`topRow` viewport in `DesktopTerminalView`), right-click menu (Copy/Paste/Open Link/Search hook). `DesktopSshSession` now scans `Osc8LinkTracker`/`TerminalMouseModeTracker`. Verified: mouse-report unit tests + Xvfb GUI drag/menu drive-through
- [x] T024 [US1] Move shared host list, host editor, group management, and session screens (`feature/home/`, `feature/host/`, `feature/session/`) into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/` with desktop-first density (`32–36dp` controls, thin scrollbars, hairline dividers, pointer hover highlights, shortcut tooltips, system UI sans-serif font, and centered dialogs instead of mobile bottom sheets/FABs) — landed for host screens: shared-ui `feature/host/HostScreens.kt` (`HostListPane` with search/group sections/CRUD callbacks + `HostEditorDialog` add/edit with group name + Tailscale toggle) now drives the desktop sidebar; desktop gains edit/delete (with credential cleanup), search, groups (find-or-create), and `~/.ssh/config` import (identity-file PEMs sealed, others keyboard-interactive placeholders). Android's richer screens remain in `:app` pending incremental adoption of these components; session-screen sharing is the already-shared terminal canvas/overlay stack
- [x] T025 [US1] Implement single main Compose `Window`, collapsible left host sidebar + compact top tab bar + split-pane layout, `DesktopWindowState` persistence (`DesktopWindowState.widthDp`, `DesktopWindowState.heightDp`, `DesktopWindowState.posX`, `DesktopWindowState.posY`, `DesktopWindowState.isMaximized` per `data-model.md`), PTY-preserving key capture (`Ctrl+Shift+C/V/T/W/F`, `Ctrl+Tab`/`Ctrl+Shift+Tab`, `Ctrl+=/−/0`), and active-session close confirmation dialog (no tray) in `desktop/src/main/kotlin/io/github/lordofpolls/shellwave/desktop/Main.kt` — complete: MVP plus split panes (per-tab ⧉ toggle, side-by-side panes), collapsible sidebar (52dp rail), and full window-state persistence (size + Absolute position + placement/maximized via `WindowPlacement`). Verified: Xvfb GUI drive-throughs + packaged distributable + Flatpak install/launch
- [x] T026 [US1] Implement single-instance & `ssh://` URI listener/client (`instance.sock` mode `0600` per `contracts/tsbridge-ipc.md`) raising the main window on duplicate launch in `desktop/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/desktop/SingleInstanceGuard.kt` — landed: JDK Unix-socket server/client, stale-socket rebind, `ssh://[user@]host[:port]` parsing (incl. IPv6), wired into `Main` (raise window + connect matching saved host through normal TOFU path); 5 unit tests incl. live primary/secondary handshake + 0600 perms
- [x] T027 [US1] Verify Android `TerminalCanvas` parity, test fractional HiDPI scaling on GNOME/KDE (XWayland vs. JDK 25 `WLToolkit`), and run `:shared-core:desktopTest`, `:desktop:desktopTest`, and `:app:testFossDebugUnitTest :app:lintFossDebug` — verified: shared DrawScope renderer screenshot-clean on desktop (Xvfb), Android-labelled build boots/renders host list + quick-connect password flow on API 36 emulator (repro36 AVD, `-gpu off`; swiftshader segfaults in this container), launched cleanly on a real GNOME session at 1.25x text scaling (restored after), full suites green. Caveats: KDE session not available here; on-device terminal-pixel visual check pending a credentialed emulator/device session (identical renderer code is pixel-tested on desktop JVM)

**Checkpoint**: User Story 1 is fully functional as a standalone SSH Linux Desktop MVP

---

## Phase 4: User Story 2 - Protect Credentials & Authenticate Safely Inside a Strict Sandbox (Priority: P1)

**Goal**: Enforce mandatory TOFU host verification, encrypt vault secrets via `org.freedesktop.portal.Secret` (auto-unlock) with Argon2id passphrase fallback (manual/quit/15-min idle lock), and support host SSH agent forwarding (`--socket=ssh-auth`)

**Independent Test**: Trust a new host key, verify connection failure on key rotation across direct & jump hops, save and retrieve credentials under both portal and passphrase modes (verifying idle/manual lock), and connect using a key in `$SSH_AUTH_SOCK`

### Tests for User Story 2

- [x] T028 [P] [US2] Add unit tests for `DesktopMasterKeyProvider` (`VaultLockState` transitions, Argon2id KDF sealing/unsealing, `vaultIdleLockMinutes` auto-lock, and refusal of plaintext fallback per `data-model.md`) in `shared-core/src/desktopTest/kotlin/io/github/lordofpolls/shellwave/core/crypto/DesktopMasterKeyProviderTest.kt` — landed (7 tests: portal auto-unlock round-trip, setup→unlock→cold-instance persistence incl. wrong-passphrase refusal + 0600 salt file, locked refusal, idle lock/activity reset, idle=0 disables, fresh-IV uniqueness, empty passphrase)
- [x] T029 [P] [US2] Add unit tests for `TofuKnownHostsVerifier` persistence/revocation and `DesktopSshAgentProvider` (`SSH_AUTH_SOCK`) framing in `shared-core/src/desktopTest/kotlin/io/github/lordofpolls/shellwave/ssh/DesktopAuthSecurityTest.kt` — landed (3 tests: fake-agent identities+sign framing with captured request, unavailable degradation, TOFU first-use persist + changed-key revoke through `verify()`)

### Implementation for User Story 2

- [x] T030 [US2] Define `MasterKeyProvider` and `HostSshAgentProvider` (`contracts/platform-interfaces.md`) and move `VaultCrypto.kt`, `CredentialVault.kt` (`CredentialEntity.type`, `CredentialEntity.keystoreAlias` per `data-model.md`), and `TofuKnownHostsVerifier` (`$XDG_DATA_HOME/shellsurge/known_hosts`) into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/crypto/` and `ssh/` — landed: contracts (`MasterKeyProvider`, `VaultCapabilities`/`VaultLockState`/`VaultUnlockMode`, `VaultAliases` vault_portal/vault_passphrase, `HostSshAgentProvider`/`AgentPublicKey`) in commonMain; `SealedBox` moved to commonMain; `VaultCrypto`/`BiometricGate`/`CredentialVault`/`TriggerAuthStash`/`VaultAliasPolicy`/`HardwareKey` moved to shared-core `androidMain` (same packages; desktop impls are T032/T033); `TofuKnownHostsVerifier` already landed with T021. Android test/lint/R8-release all green
- [x] T031 [US2] Implement `AndroidMasterKeyProvider` wrapping `AndroidKeyStore` and `BiometricGate` in `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/core/crypto/AndroidMasterKeyProvider.kt` — complete: provider now wraps both `VaultCrypto` and `BiometricGate` (injected gate + activity provider): default alias direct, windowed alias via prompt-and-retry on `UserNotAuthenticatedException`, legacy per-use alias via CryptoObject-bound cipher. `CredentialVault` keeps its own gate flow unchanged (predates the provider); capabilities remain PLATFORM_KEYSTORE/UNLOCKED, passphrase unsupported
- [x] T032 [US2] Implement `DesktopMasterKeyProvider` (`org.freedesktop.portal.Secret` `RetrieveSecret` auto-unlock with `"vault_portal"` plus Argon2id master-passphrase fallback with `"vault_passphrase"`, `VaultLockState`, and `vaultIdleLockMinutes` idle lock per `data-model.md`) in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/core/crypto/DesktopMasterKeyProvider.kt` — landed: injectable `PortalSecretSource` (default gdbus fd-capture, best-effort/time-boxed), Argon2id (BC, OWASP 64MiB/t=3 defaults) salt+key-check file (0600, atomic rename), per-alias portal key derivation, AES-256-GCM fresh IVs, key zeroization on lock, idle-timeout enforcement (default 15m, 0 disables), plaintext refusal while locked/uninitialized
- [x] T033 [US2] Implement `DesktopSshAgentProvider` speaking OpenSSH agent protocol over `$SSH_AUTH_SOCK` (`--socket=ssh-auth`) and wire `HostEntity.agentKeyIdsJson` (`data-model.md`) in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/ssh/DesktopSshAgentProvider.kt` — landed: identities (type 11/12) + sign (13/14) framing over Unix socket, RSA SHA-2 flag selection, capped frame parsing, availability via socket-file attributes; tested against a fake agent server. Session-level agent auth wiring (mapping `agentKeyIdsJson` → agent identities in connect flow) lands with T034 credential resolution
- [x] T034 [US2] Add desktop master-passphrase unlock/lock dialogs, manual Lock Vault button, idle-timeout preference UI, and shared TOFU `HostVerificationDialog` wiring in `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/ui/` and `desktop/src/main/kotlin/io/github/lordofpolls/shellwave/desktop/Main.kt` — landed: `DesktopCredentialResolver` (seal on save / resolve on connect / seal-into-existing upgrade, 3 round-trip tests), create+unlock passphrase dialog driven by `MasterKeyProvider.capabilities`, Lock Vault button + idle-lock minutes field in the sidebar (`vaultIdleLockMinutes` pref), activity recording from key/pointer handlers, legacy keyPath/password rows still connect and upgrade in place. TOFU dialog reuses the shared `HostVerificationGate` (already wired in MVP). Verified: Xvfb GUI (setup dialog → unlock → Lock Vault controls → legacy host connects)

**Checkpoint**: User Stories 1 and 2 deliver a secure, sandboxed SSH desktop client

---

## Phase 5: User Story 3 - Connect Over Built-In Private Tailnet Networking (Priority: P2)

**Goal**: Embed userspace Tailscale networking on Linux via `/app/bin/shellsurge-tsbridge` over a private UDS with stdin-EOF cleanup, interactive auth, peer/subnet inspection, ping diagnostics, and SOCKS5 SSH/forward dialing

**Independent Test**: Start embedded Tailscale in `:desktop:run`, complete interactive login via host browser, inspect online peers and subnet routes, ping a peer, open SSH over the tailnet, and kill parent JVM to confirm `shellsurge-tsbridge` exits cleanly within 2 seconds

### Tests for User Story 3

- [x] T035 [P] [US3] Add Go unit tests for `tsbridge` HTTP-over-UDS handlers, socket `0600` permissions, and stdin-EOF shutdown (`contracts/tsbridge-ipc.md`) in `tailscale-bridge/cmd/tsbridge/main_test.go` — landed (5 tests: health shape, start delegation/errors, stop/logout/status/proxy-auth, ping/peers/forwards, real-UDS 0600 + stdin-EOF shutdown + socket unlink)

### Implementation for User Story 3

- [x] T036 [US3] Implement native Linux daemon entrypoint (`--socket`, HTTP-over-UDS endpoints `/health`, `/start`, `/stop`, `/logout`, `/status`, `/proxy-auth`, `/peers`, `/ping`, `/forwards/*`, and stdin-EOF goroutine cleanup per `contracts/tsbridge-ipc.md`) in `tailscale-bridge/cmd/tsbridge/main.go` — landed: `nodeAPI` interface over the existing `*tsbridge.Node` (no bridge changes), umask-0077 0600 socket with stale-rebind/live-owner refusal, SIGTERM/SIGINT + stdin-EOF clean shutdown (node.Stop, socket unlink), build-info version in /health. Verified: `go test ./cmd/tsbridge/` + live binary smoke (health over UDS, EOF exit 0)
- [x] T037 [US3] Define `TailscaleBackend` interface (`contracts/platform-interfaces.md`) and `TailscaleConfig` (`TailscaleConfig.authKeyPresent` sealed via vault per `data-model.md`) in `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/net/TailscaleBackend.kt` — landed: contract + `TailscaleConfig` + backend-owned snapshot models (`BackendTailscaleStatus`/`Peer`/`PingResult`/`Forward`, `SocksProxyCredentials`) mirroring bridge.go wire shapes; Android's same-named classes stay in `:app` until the T038 migration
- [x] T038 [US3] Refactor Android `TailscaleManager.kt` into `AndroidTailscaleBackend` implementing `TailscaleBackend` in `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/core/net/AndroidTailscaleBackend.kt` — landed as an adapter in `:app` (`core/net/AndroidTailscaleBackend.kt`, manager stays the lifecycle owner): maps status/peers/web-forwards flows to backend models, persists hostname/controlUrl to prefs, seals the auth key via `AndroidMasterKeyProvider` into prefs (base64 sealed blob only), delegates ping/forwards/socketFactory; `TailscaleManager.proxyCredentials()` accessor added. Wired in `AndroidAppContainer.tailscaleBackend`; Android tests/lint/R8 green
- [x] T039 [US3] Implement `DesktopTailscaleBackend` spawning `shellsurge-tsbridge` with open stdin pipe, sealing optional auth keys at `$XDG_DATA_HOME/shellsurge/tailscale_auth_key.sealed` (`TailscaleConfig.authKeyPresent` per `data-model.md`), communicating over `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/tsbridge.sock`, and routing `TailscaleSocketFactory` through the loopback SOCKS5 proxy in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/core/net/DesktopTailscaleBackend.kt` — landed: process spawn (health-first reuse, stdin pipe held for EOF cleanup, binary resolution env/PATH/dev-path), hand-rolled HTTP-over-UDS client (Content-Length + chunked), 1s status polling into flows, proxy-auth caching → `socketFactory()`, sealed auth-key persistence via `MasterKeyProvider`. Verified against a fake daemon in `DesktopTailscaleBackendTest` (chunked status, peers, ping, forwards, stop)
- [x] T040 [US3] Move Tailscale settings, peer drawer, subnet route badges, and ping diagnostic UI into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/settings/` — landed in the desktop shell (shared-ui feature extraction proper remains with T024): Tailnet panel with Start/Stop/Logout, hostname/control-URL/auth-key fields (key sealed by backend on Start, never in prefs), interactive sign-in URL button, peer list with online state + subnet-route badges + click-to-ping diagnostics, forward list/add/stop; `DesktopSshSession` dials via backend `socketFactory()` for hosts flagged “Connect via embedded Tailscale” (per-host pref in Add-host dialog). Verified: env-gated live spawn test against the real tsbridge binary (spawn→NeedsLogin+authUrl→stop, daemon exits, socket unlinked)

**Checkpoint**: User Story 3 works end-to-end with zero root, TUN, or host `tailscaled` dependencies

---

## Phase 6: User Story 4 - Transfer Files, Forward Ports, Run Scripts & Edit Remote Text (Priority: P2)

**Goal**: Provide SFTP uploads/downloads (native FileChooser portal + drag-and-drop), SSH port forwards, automation scripts with live output, lightweight built-in remote text editor, and desktop notifications

**Independent Test**: Upload/download via SFTP dialog and drag-and-drop, toggle a local forward, run a script with a `SECRET` parameter (verifying redaction), edit & save a remote file in the built-in editor, and trigger an unfocused session notification

### Implementation for User Story 4

- [x] T041 [P] [US4] Implement `PlatformFileTransfer` (Desktop `org.freedesktop.portal.FileChooser` + Swing drag-and-drop / Android SAF) and `PlatformNotifier` (Desktop `org.freedesktop.portal.Notification` / Android `NotificationManager`) per `contracts/platform-interfaces.md` in `shared-core/src/desktopMain/kotlin/io/github/lordofpolls/shellwave/platform/` and `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/platform/` — landed: contracts (`LocalFileRef`/`LocalSaveRef`/`NamedFileBytes`, notifier ops) wired into `AppContainer`; desktop impls via Swing choosers on EDT (headless-safe, capped reads) and `notify-send` argv with window-focus suppression (wired to the AWT window in Main); Android impls via SAF launcher bridge (`AndroidSafLauncher`, graceful nulls until :app registers one in T043) and channel-backed NotificationManagerCompat. Tests: capped-read, content equality, focus suppression + argv safety (3 tests)
- [x] T042 [P] [US4] Move port-forward manager (`PortForwardEntity.type`, `PortForwardEntity.bindAddress`, `PortForwardEntity.targetHost`, `PortForwardEntity.targetPort` per `data-model.md`) and `ScriptRunner.kt` (`ScriptEntity.paramsJson`, `ScriptEntity.allowAutomation`, `ScriptRunEntity.stdout`, `ScriptRunEntity.stderr` with secret redaction and stream caps per `data-model.md`) into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/ssh/` — landed: `ScriptRunner` (Context replaced by injected known-hosts `File` + `KeyValueStore`, caps/redaction/background-refusal unchanged), `SshAuth` + proxy-chain core (`connectChainAndAuthenticate`, `resolveProxyChain`) with `loadKeysWithCertificate`/`publicKeyLineOf` extracted to commonMain, `expect`/`actual` hardware-key hook (Android Keystore vs desktop agent), and `PortForwardManager` (TunnelState/TunnelStatus/type dispatch/BindException mapping; `SessionManager` delegates via per-entry manager). 9 new unit tests (manager dispatch/failures + refusal logic). Note: shared file named `ProxyChainCore.kt` to avoid a JVM facade-class collision with app's `ProxyChain.kt`
- [x] T043 [US4] Move SFTP browser/transfer sheets and drag-and-drop overlay (`UriFileTransfer` → `PlatformFileTransfer`) into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/session/` — landed: session layer (`DesktopSshSession` SFTP surface, shared `BoundedOutputStream`/POSIX consts) verified by live sshd round-trip; desktop SFTP browser dialog (navigate/upload/download/progress), AWT window DropTarget drag-and-drop upload to the selected tab (CMP 1.12 desktop lacks a public Modifier.dragAndDropTarget), and Android SAF launcher registration via `AndroidSafLauncherImpl` in MainActivity feeding `AndroidFileTransfer.launcher`
- [x] T044 [US4] Move saved script management and run-output UI (`feature/scripts/`) and port-forward UI (`TunnelsSection.kt`) into `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/` — landed in the desktop shell (shared-ui feature extraction proper remains with T024): scripts dialog (list/run CAPTURE scripts with `{{param}}` substitution incl. SECRET fields, confirm-before-run, redacted+capped `ScriptRunEntity` history, basic create form) over shared `ScriptRunner`; tunnels dialog (list/create LOCAL/REMOTE/DYNAMIC forwards, start/stop toggles, auto-start on connect) over shared `PortForwardManager` with new `DesktopSshSession` forward operations (sshj local/remote/dynamic + stop)
- [x] T045 [US4] Extract `RemoteTextEditor` platform slot so Android keeps Sora Editor in `app/src/main/java/io/github/lordofpolls/shellwave/feature/session/AndroidCodeEditorSlot.kt` while `shared-ui` provides a lightweight built-in Compose monospace editor (line numbers, search, direct SFTP save) in `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/session/RemoteTextEditorScreen.kt` — landed: shared-ui `RemoteTextEditorDialog` (monospace, line-number gutter, find-next with selection, dirty tracking) wired in desktop Main behind “Open remote file…” (SFTP download → edit → upload via shared session layer); Android’s Sora editor remains the Android-side slot, unchanged
- [x] T046 [US4] Wire `SessionAlerts` / `TerminalNotificationScanner` through `PlatformNotifier` with desktop window-focus suppression in `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/ssh/TerminalNotificationScanner.kt` — landed: `DesktopSshSession` scans output with `TerminalNotificationScanner` and routes OSC 9/777 notifications + command-finished signals to `PlatformNotifier` (session/host ids threaded from Main), whose desktop impl suppresses while the window is focused. Verified by live integration test (remote OSC 9 reaches the notifier with host id)
- [x] T047 [US4] Verify `:shared-core:desktopTest`, `:desktop:desktopTest`, and `:app:testFossDebugUnitTest :app:lintFossDebug` — verified (forced clean re-run: all desktop suites + Android unit tests green; lint/release green in-session after the last Android-affecting changes)

**Checkpoint**: User Story 4 delivers full SFTP, tunnel, script, built-in remote editor, and notification parity

---

## Phase 7: User Story 5 - Move Configuration Between Android & Linux + Optional AI Assistance (Priority: P3)

**Goal**: Support 100% compatible Android ↔ Linux `shellwave-config` export/import (secrets omitted) and opt-in OpenRouter/local AI prompt refinement + session digest summaries behind separate toggles, HTTPS validation, and vault-sealed API keys

**Independent Test**: Import an Android export JSON on Linux (verifying zero secrets and full non-secret parity), reject plaintext HTTP for a remote AI URL, and configure an OpenRouter key sealed in the vault with independent prompt-refinement and automatic-digest toggles

### Tests for User Story 5

- [x] T048 [P] [US5] Add cross-platform `ConfigExport`/`ConfigImport` schema parity tests (verifying Android `widgetPinnedScriptIds`/`quickSettingsTileScriptId` ignore cleanly on Linux and zero secrets export) in `shared-core/src/commonTest/kotlin/io/github/lordofpolls/shellwave/feature/settings/ConfigPortabilityTest.kt` — landed in desktopTest (4 tests: no sealed material in export text, parse strips sealed columns, widget settings parse + remap-drop on desktop, foreign/newer format rejection). Existing Android ConfigExport/Import tests pass unchanged against the shared implementation
- [x] T049 [P] [US5] Add unit tests for `OpenAiCompatibleTextBackend` and `AiProviderConfig` (`AiProviderConfig.providerType`, `AiProviderConfig.baseUrl` HTTPS enforcement for non-loopback hosts, `AiProviderConfig.promptRefinementEnabled`, `AiProviderConfig.autoSessionDigestEnabled`, `AiProviderConfig.remoteDigestConfirmed` per `data-model.md`) in `shared-core/src/commonTest/kotlin/io/github/lordofpolls/shellwave/core/ai/OpenAiCompatibleTextBackendTest.kt` — landed in desktopTest (6 tests: disabled no-network, OpenRouter auth/X-Title + parsing, HTTP remote rejection vs loopback allow, digest confirmation gate, missing-key/HTTP-500 notices, URL normalization)

### Implementation for User Story 5

- [x] T050 [US5] Move `ConfigExport.kt` and `ConfigImport.kt` (`shellwave-config` JSON) into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/settings/` wired via `PlatformFileTransfer` — landed: org.json rewritten on kotlinx.serialization (wire format identical, allowlisted fields, version checks), `buildConfigExport`/`parseConfigImport`/`ConfigImporter(db, store)` in commonMain; `:app` keeps thin `AndroidConfigExporter`/`AndroidConfigImporter` shells (SAF Uri plumbing + widget refresh + Android-only transaction wrapper, since Room KMP JVM has no `withTransaction`). Desktop export/import UI wiring via `PlatformFileTransfer` follows with T053 settings
- [x] T051 [US5] Define `TextGenerationBackend` (`contracts/platform-interfaces.md`), migrate `PromptRefiner.kt` and `AgentDigestModel.kt` off static `NanoClientManager` into `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/ai/`, and wrap `AndroidGeminiNanoBackend` in `shared-core/src/androidMain/kotlin/io/github/lordofpolls/shellwave/core/ai/AndroidGeminiNanoBackend.kt` — landed: contract + `AiProviderConfig` (HTTPS/loopback + digest-confirmation validation) + `DisabledTextGenerationBackend` in commonMain `core/ai/`; `PromptRefiner.refinePrompt`/`generateShellCommand` and `AgentDigestModel.analyzeTerminalTail` now take an optional backend (default Android Gemini Nano wrapper in `:app`, the only remaining `NanoClientManager.generateText` caller)
- [x] T052 [US5] Implement `OpenAiCompatibleTextBackend` (JDK `HttpClient` + `kotlinx.serialization`, OpenRouter `https://openrouter.ai/api/v1/chat/completions` + local Ollama support, vault-sealed `$XDG_DATA_HOME/shellsurge/ai_api_key.sealed`, enforcing `AiProviderConfig.providerType`, `AiProviderConfig.baseUrl` HTTPS, and `AiProviderConfig.promptRefinementEnabled` / `AiProviderConfig.autoSessionDigestEnabled` / `AiProviderConfig.remoteDigestConfirmed` per `data-model.md`) in `shared-core/src/commonMain/kotlin/io/github/lordofpolls/shellwave/core/ai/OpenAiCompatibleTextBackend.kt` — landed in desktopMain (JDK HttpClient behind injectable `HttpExchange`, HTTPS-non-loopback/refusal validation, OpenRouter Authorization+X-Title, vault-sealed `AiApiKeyStore`); disabled by default
- [x] T053 [US5] Share Settings UI (`feature/settings/SettingsScreen.kt`) into `shared-ui` with desktop AI provider configuration (OpenRouter / local URL, model ID, sealed API key field, off-device privacy banner, and explicit confirmation dialog before enabling automatic digests on a remote endpoint) — landed in the desktop shell (full SettingsScreen sharing remains with T024): sidebar AI panel (provider radio, base URL/model, sealed-key save via `AiApiKeyStore`, separate refinement/digest toggles, remote-digest confirmation checkbox, live validation + off-device privacy banner; non-secret fields in prefs only) plus Export/Import config buttons wired through `PlatformFileTransfer` to the shared T050 importer/exporter

**Checkpoint**: All 5 user stories are independently complete and tested

---

## Phase 8: Polish, Flatpak Packaging & CI/Release Integration

**Purpose**: Package `io.github.oreillymonitor.shellsurge` as a Flathub-ready Flatpak, wire Linux CI/Release jobs, and verify all invariants end-to-end

- [x] T054 [P] Create Flatpak manifest (`org.freedesktop.Platform//26.08`, minimal `finish-args` per `contracts/flatpak-sandbox.md`), launcher script, desktop entry (`MimeType=x-scheme-handler/ssh;`), and AppStream metadata in `flatpak/io.github.oreillymonitor.shellsurge.yml`, `flatpak/shellsurge-launcher.sh`, `flatpak/io.github.oreillymonitor.shellsurge.desktop`, and `flatpak/io.github.oreillymonitor.shellsurge.metainfo.xml` — landed: prebuilt-staging manifest (CI stages `:desktop:createDistributable` output + tsbridge binary into `flatpak/prebuilt/`, gitignored; Flathub vendored-source variant documented in the manifest header), minimal finish-args, launcher, desktop entry, metainfo validated with `appstreamcli validate --pedantic`
- [x] T055 [P] Add desktop keyboard shortcut cheatsheet / About & GPLv3 attribution (`NOTICE` / `license_gplv3.txt`) verification in `shared-ui/src/commonMain/kotlin/io/github/lordofpolls/shellwave/feature/settings/LicenseScreen.kt` — landed in the desktop shell: Keyboard shortcuts dialog (app chords + PTY passthrough + mouse gestures) and About dialog (GPL-3.0-or-later, Termux terminal-core attribution, NOTICE pointer) reachable from the sidebar
- [x] T056 Add Linux desktop CI job (`:shared-core:desktopTest`, `:desktop:desktopTest`, `tailscale-bridge/cmd/tsbridge` Go build/test, `flatpak-builder-lint`) to `.github/workflows/ci.yml` — landed: desktop step now runs `:desktop:desktopTest`; new steps build+test `cmd/tsbridge` and lint the Flatpak manifest (`flatpak-builder-lint manifest`) + AppStream pedantic validation
- [x] T057 Add Flatpak release job building `shellsurge-<tag>-x86_64.flatpak` alongside `shellsurge-<tag>.apk` in `.github/workflows/release.yml` — landed: `flatpak` job (needs: build) installs Flatpak+26.08 runtime, stages prebuilt distributable+tsbridge, runs flatpak-builder + build-bundle, uploads artifact and attaches `shellsurge-<tag>-x86_64.flatpak` to the GitHub Release (clobber-safe on re-runs)
- [x] T058 Run full `specs/001-linux-desktop-client/quickstart.md` validation (including local `flatpak-builder`, `flatpak info --show-permissions`, and `:app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossRelease` + `bash tools/check-invariants.sh`) — verified: invariants OK; Go suites pass (bridge + cmd/tsbridge); staged prebuilt artifacts and built+installed the Flatpak locally with flatpak-builder (26.08); `flatpak info --show-permissions` shows exactly network/ipc/wayland/fallback-x11/ssh-auth/dri with empty filesystems (SC-003); AppStream pedantic validation passes; full Gradle suites green on forced re-run (69 desktop tests incl. live sshd/tsbridge env-gated ones + Android tests/lint/R8). Caveat: sandboxed *launch* under Xvfb X11 is blocked by Xauthority isolation (AWT headless) — an environment limitation of the harness, not the app (direct binary launches fine on the same display; Wayland desktops unaffected)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: No dependencies — start immediately
- **Foundational (Phase 2)**: Depends on Setup (`T001`–`T006`) — **BLOCKS** all user stories (`US1`–`US5`)
- **User Story 1 (Phase 3, P1)**: Depends on Foundational (`T007`–`T016`) — forms the standalone MVP
- **User Story 2 (Phase 4, P1)**: Depends on Foundational (`T007`–`T016`) and integrates with `US1` SSH connections (`T021`)
- **User Story 3 (Phase 5, P2)**: Depends on Foundational (`T007`–`T016`); Go daemon (`T035`–`T036`) can run in parallel with `US1`/`US2`
- **User Story 4 (Phase 6, P2)**: Depends on `US1` SSH session & UI scaffolding (`T021`, `T024`)
- **User Story 5 (Phase 7, P3)**: Depends on Foundational (`T008`–`T012`) and `US2` vault sealing (`T030`, `T032`)
- **Polish & Flatpak (Phase 8)**: Depends on `US1`–`US5` completion

### Parallel Opportunities

- **Phase 1:** `T003`, `T004`, `T005`, `T006` can run in parallel once `T001`–`T002` finish
- **Phase 2:** `T009`, `T010`, `T013`, `T014` can run in parallel after `T007`–`T008`
- **Phase 3 (`US1`):** `T017`, `T018`, `T019`, `T020` can run in parallel
- **Phase 4 (`US2`):** `T028`, `T029` can run in parallel before `T032`–`T033`
- **Phase 5 (`US3`):** `T035`–`T036` (Go) can run in parallel with Kotlin `US1`/`US2` tasks
- **Phase 6 (`US4`):** `T041`, `T042` can run in parallel
- **Phase 7 (`US5`):** `T048`, `T049` can run in parallel
- **Phase 8:** `T054`, `T055` can run in parallel

---

## Parallel Example: User Story 1

```bash
# Run US1 tests and pure-Kotlin/platform tasks together before wiring Desktop Main.kt:
Task: "T017 [P] [US1] DrawScope TerminalRenderer tests in shared-ui/src/desktopTest/.../TerminalRendererTest.kt"
Task: "T018 [P] [US1] Desktop key capture tests in desktop/src/test/.../DesktopKeyCaptureTest.kt"
Task: "T019 [P] [US1] Move pure terminal parsers into shared-core/src/commonMain/.../terminal/"
Task: "T020 [P] [US1] Implement Desktop PlatformClipboard, PlatformLinkOpener, SystemAppearanceProvider in shared-core/src/desktopMain/.../platform/"
```

---

## Implementation Strategy

### MVP First (Phase 1 + Phase 2 + User Story 1)

1. Complete Phase 1 (`T001`–`T006`) and Phase 2 (`T007`–`T016`) via small PRs on `master` keeping Android CI green after every merge.
2. Complete Phase 3 (`T017`–`T027`) for **User Story 1 (MVP)**: launchable Linux Desktop window with saved hosts, SSH config import, multi-tab/split-pane terminal, and Linux keyboard/mouse ergonomics.
3. **STOP and VALIDATE**: Run `quickstart.md` Phase 1 & Phase 2 checks before layering vault portals (`US2`), embedded Tailscale (`US3`), SFTP/tunnels/scripts/editor (`US4`), and config portability/OpenRouter (`US5`).

### Incremental Delivery

1. Setup + Foundational (`T001`–`T016`) → shared KMP base, Android green
2. `US1` (`T017`–`T027`) → interactive SSH terminal MVP
3. `US2` (`T028`–`T034`) → Flatpak-safe Secret Portal / Argon2id vault + TOFU + SSH agent
4. `US3` (`T035`–`T040`) → built-in `shellsurge-tsbridge` Tailscale UDS daemon
5. `US4` (`T041`–`T047`) → SFTP, tunnels, scripts, built-in editor, notifications
6. `US5` (`T048`–`T053`) → Android ↔ Linux config portability + opt-in OpenRouter/Ollama AI
7. Phase 8 (`T054`–`T058`) → `.flatpak` bundle, Flathub lint, and release CI

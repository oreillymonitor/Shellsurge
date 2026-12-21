# Quickstart & Validation Guide: ShellSurge Linux Desktop Client

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

Use this guide to validate each milestone end-to-end against [spec.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/spec.md), [data-model.md](file:///home/morningbus/Documents/Projects/shellwave-fork/specs/001-linux-desktop-client/data-model.md), and the contracts in `specs/001-linux-desktop-client/contracts/`.

---

## Prerequisites
- **JDK 25** (`JAVA_HOME=/home/morningbus/.local/share/jdk-25`, includes `jlink` `25.0.5.1`)
- **Android SDK & NDK** (`sdk.dir=/home/morningbus/Android/Sdk` in `local.properties`)
- **Go 1.27.4** (`GOTOOLCHAIN=auto` for `tailscale-bridge/`)
- **Flatpak toolchain** (`flatpak 1.16.6`, `flatpak-builder`, `org.freedesktop.Platform//26.08`, `org.freedesktop.Sdk//26.08`, plus `.golang` and `.openjdk25` `26.08` SDK extensions)

---

## Phase 1 Validation (`:shared-core` Extraction & Invariants)
1. Run invariant checks (`terminal-core/` untouched, no banned APIs):
   ```bash
   bash tools/check-invariants.sh
   ```
2. Verify `:shared-core` JVM tests (including Room `2.8.5` + `sqlite-bundled` migrations and pure parsers):
   ```bash
   ./gradlew --no-daemon :shared-core:desktopTest
   ```
3. Verify Android remains 100% green (`SC-008`):
   ```bash
   ./gradlew --no-daemon :app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossRelease
   ```

---

## Phase 2 Validation (Native `shellsurge-tsbridge` & Desktop PoC)
1. Build and test `tailscale-bridge` + `cmd/tsbridge` on Linux:
   ```bash
   (cd tailscale-bridge && GOTOOLCHAIN=auto go test -v ./... && GOTOOLCHAIN=auto go build -o ../build-artifacts/shellsurge-tsbridge ./cmd/tsbridge)
   ```
2. Verify stdin-EOF orphan prevention (`SC-005`, `contracts/tsbridge-ipc.md`):
   - Launch `shellsurge-tsbridge --socket /tmp/ts-test.sock` with stdin open, verify `GET /health` over `/tmp/ts-test.sock`, then close stdin / `SIGKILL` parent and confirm `shellsurge-tsbridge` exits `0` and removes `/tmp/ts-test.sock` within 2 seconds.
3. Launch `:desktop` directly on the JVM and verify `US1` + `SC-002`:
   ```bash
   ./gradlew --no-daemon :desktop:run
   ```
   - Connect to an SSH host (verifying TOFU dialog), launch `vim` / `tmux` / `htop`, and confirm `Ctrl+C`, `Ctrl+D`, `Ctrl+Z`, `Ctrl+L`, `Ctrl+R`, `Alt+b`, `Tab`, `Esc`, and `F1–F12` pass unmodified to the remote shell while `Ctrl+Shift+C/V`, `Ctrl+Shift+T/W`, `Ctrl+Tab`, `Ctrl+Shift+F`, and `Ctrl+=/−/0` operate desktop UI actions.

---

## Phase 3 Validation (Vault, Portals, Tailnet, Config Portability & AI)
- **Keyring Portal & Passphrase Fallback (`US2`):**
  - On GNOME/KDE: save a host password/key, restart the app, verify auto-unlock via `org.freedesktop.portal.Secret` with zero plaintext in `$XDG_CONFIG_HOME/shellsurge/prefs.json`.
  - Without Secret Portal (e.g., `DBUS_SESSION_BUS_ADDRESS` portal blocked or headless test harness): verify master passphrase prompt, manual **Lock Vault**, and idle auto-lock after configured minutes (default `15`).
- **Host SSH Agent (`US2`, `contracts/flatpak-sandbox.md`):**
  - Connect to a host using an agent-held key via `--socket=ssh-auth` (`SSH_AUTH_SOCK`).
- **Single-Instance & `ssh://` (`SC-006`, `contracts/tsbridge-ipc.md`):**
  - While running, launch a second process or pass `ssh://user@host:22`; verify the existing window focuses without corrupting DB or tailnet state.
- **Close Confirmation & Geometry (`US1`):**
  - Open an active SSH session, click the window close button, confirm cancellation keeps the session alive, and confirm quitting disconnects cleanly and restores window size/position on relaunch.
- **Config Portability (`US5`, `SC-004`, `data-model.md`):**
  - Export a `shellwave-config` JSON from Android, confirm zero secrets in the JSON, import into Linux Desktop, and verify all hosts, groups, scripts, tunnels, profiles, and schemes appear cleanly.
- **OpenRouter / Local AI (`US5`, `SC-007`):**
  - Attempt to configure `http://example.com/v1` and verify rejection (HTTPS required for non-loopback).
  - Configure `https://openrouter.ai/api/v1/chat/completions` + model + API key; verify key is sealed in vault, prompt refinement runs only when toggled on, and automatic session digests remain off unless explicitly toggled on after privacy confirmation.

---

## Phase 4 Validation (Flatpak Build & Sandbox Audit)
1. Build and install the Flatpak locally:
   ```bash
   flatpak-builder --force-clean --user --install build-dir flatpak/io.github.oreillymonitor.shellsurge.yml
   ```
2. Lint manifest & AppStream metadata (`SC-003`):
   ```bash
   flatpak run --command=flatpak-builder-lint org.flatpak.Builder manifest flatpak/io.github.oreillymonitor.shellsurge.yml
   ```
3. Audit runtime permissions (`SC-003`):
   ```bash
   flatpak info --show-permissions io.github.oreillymonitor.shellsurge
   ```
   Confirm only `wayland`, `fallback-x11`, `ipc`, `dri`, `network`, and `ssh-auth` are present (no `host`, `home`, `org.freedesktop.secrets`, or `org.freedesktop.Flatpak`).
4. Launch sandboxed and complete `SC-001` in under 2 minutes:
   ```bash
   flatpak run io.github.oreillymonitor.shellsurge
   ```

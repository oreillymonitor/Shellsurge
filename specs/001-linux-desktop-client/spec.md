# Feature Specification: ShellSurge Linux Desktop Client

**Feature Branch**: `001-linux-desktop-client`

**Created**: 2026-11-30

**Status**: Draft

**Input**: User description: "Port ShellSurge to the Linux desktop as a sandboxed desktop client sharing SSH, terminal, credential vault, Tailscale networking, file transfer, automation, and configuration workflows with Android, using a strict sandbox, optional remote/local AI text assistance (such as OpenRouter), and Flatpak-first distribution."

## Clarifications

### Session 2026-11-30

- Q: Should v1 of the Linux desktop app run in a single main window with tabs and split panes, or also support detaching sessions into multiple OS windows? → A: Single main window with session tabs and side-by-side split panes (multi-window deferred past v1).
- Q: When the user closes the main window while SSH sessions or port forwards are active, should v1 always confirm and quit, or also offer an optional minimize-to-system-tray mode? → A: Confirm and disconnect/quit on window close (no system tray / minimize-to-tray in v1).
- Q: How should remote text file editing work on the Linux desktop in v1? → A: Lightweight built-in editor in-app (monospace, line numbers, search, direct save back to remote server).
- Q: How should credential vault unlocking and locking behave on the Linux desktop? → A: Keyring portal unlocks automatically with the logged-in desktop session; passphrase fallback locks on manual lock, app quit, or configurable idle timeout (default 15 min).
- Q: When a remote AI provider like OpenRouter is configured, should prompt refinement and automatic session digest summarization have separate opt-in toggles? → A: Separate toggles for prompt refinement and automatic session digests (both default off; explicit confirmation before enabling automatic digests on a remote provider).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Manage Hosts & Run Interactive SSH Terminal Sessions on Linux Desktop (Priority: P1)

A Linux desktop user installs and launches ShellSurge, adds or imports their saved SSH hosts, organizes them into groups, and opens one or more live interactive SSH terminal sessions inside a native multi-pane desktop window with Linux-native keyboard, mouse, and theme behavior.

**Why this priority**: Managing saved servers and running reliable interactive SSH sessions is the core reason ShellSurge exists. Everything else builds on top of a fast, ergonomic desktop terminal experience.

**Independent Test**: Can be fully tested by launching the desktop app, creating or importing a host entry, connecting to an SSH server, running interactive full-screen terminal programs, using copy/paste/search/zoom shortcuts, and verifying that window size and dark/light appearance match the desktop session.

**Acceptance Scenarios**:

1. **Given** a fresh Linux desktop installation, **When** the user adds an SSH host (manually or by importing an existing SSH configuration file) and initiates a connection, **Then** an interactive terminal session opens with accurate text styling, colors, cursor rendering, scrollback, clickable links, and in-session text search.
2. **Given** an active terminal session, **When** the user presses standard terminal control combinations (`Ctrl+C`, `Ctrl+D`, `Ctrl+Z`, `Ctrl+L`, `Ctrl+R`, `Alt+*`, `Tab`, `Esc`, `F1–F12`), **Then** those keystrokes are delivered unmodified to the remote shell without being intercepted by application shortcuts.
3. **Given** an active desktop window with multiple sessions, **When** the user uses dedicated desktop shortcuts (`Ctrl+Shift+C/V` for copy/paste, `Ctrl+Shift+T/W` for new/close tab, `Ctrl+Tab` / `Ctrl+Shift+Tab` to switch tabs, `Ctrl+Shift+F` for search, `Ctrl+=/−/0` for font zoom), drags to select text, middle-clicks to paste primary selection, `Ctrl+Click`s a link, or right-clicks for a context menu, **Then** each desktop interaction performs its expected action cleanly.
4. **Given** at least one active SSH session or port forward, **When** the user attempts to close the desktop window, **Then** the application asks for confirmation before disconnecting and persists the window geometry for the next launch.
5. **Given** a Linux desktop configured for dark or light appearance, **When** the system theme changes while ShellSurge is set to follow the system theme, **Then** the application updates its appearance automatically.

---

### User Story 2 - Protect Credentials & Authenticate Safely Inside a Strict Sandbox (Priority: P1)

A security-conscious Linux user stores SSH passwords, private keys, and passphrases in ShellSurge, authenticates to direct and jump-host servers with strict host-key verification, and optionally uses keys held by their desktop SSH agent or hardware security token—all without granting the app unrestricted access to their home folder or host system.

**Why this priority**: ShellSurge handles high-value server credentials. A sandboxed desktop app must match Android's zero-trust host verification and encrypted credential protection from day one.

**Independent Test**: Can be fully tested by connecting to a new host (verifying first-use prompt), connecting after rotating the remote host key (verifying connection block and revocation), storing a credential and restarting the app to confirm encrypted retrieval, and authenticating via the desktop SSH agent.

**Acceptance Scenarios**:

1. **Given** a first-time connection to an unknown SSH host (directly or via a jump host), **When** the server presents its host key, **Then** the user must explicitly inspect and trust the fingerprint before authentication proceeds, and any subsequent mismatch on that host or jump hop blocks the connection until explicitly resolved.
2. **Given** a Linux desktop with a standard system keyring portal, **When** the user saves an SSH password, private key, or passphrase, **Then** the secret is encrypted at rest using a per-application portal-managed key and never written in plaintext to preference files or exported backups.
3. **Given** a minimal Linux desktop environment where no system keyring portal is available, **When** the user sets up or unlocks the credential vault, **Then** the application falls back gracefully to a user-chosen master passphrase without failing or storing secrets unencrypted.
4. **Given** a user whose keys reside in their host SSH agent or on a hardware security key, **When** they connect to a host configured for agent authentication, **Then** authentication succeeds via the narrow forwarded SSH agent socket while the application still has no broad read/write access to the user's home directory or host shell execution.

---

### User Story 3 - Connect Over Built-In Private Tailnet Networking (Priority: P2)

A user connects to servers on their private tailnet from within ShellSurge without needing administrator privileges, system-wide VPN configuration, or a separate tailnet daemon running on the host machine.

**Why this priority**: Built-in userspace tailnet connectivity is a signature ShellSurge differentiator, allowing seamless SSH and port forwarding inside restricted or sandboxed desktop environments.

**Independent Test**: Can be fully tested by signing into a tailnet inside the desktop app (via browser login or auth key), viewing online peers and advertised subnet routes, pinging a peer for latency/path details, opening an SSH session to a tailnet peer, and closing or terminating the app to verify clean shutdown.

**Acceptance Scenarios**:

1. **Given** the embedded tailnet feature is enabled, **When** the user starts it without an auth key, **Then** the app opens or presents the sign-in URL in the desktop browser and transitions to a connected state with peer listing once authorized.
2. **Given** an active embedded tailnet connection, **When** the user views peers or runs diagnostics, **Then** online/offline peers, tailnet addresses, advertised subnet routes, and direct-vs-relayed latency checks are displayed, and SSH connections or port forwards can target tailnet hostnames and IPs.
3. **Given** the embedded tailnet service is running, **When** the user quits the app normally or the main window process terminates unexpectedly, **Then** the background networking component shuts down cleanly without leaving orphaned processes or locked state directories.

---

### User Story 4 - Transfer Files, Forward Ports, Run Scripts & Edit Remote Text (Priority: P2)

A user transfers files to and from remote servers, configures SSH tunnels, executes saved automation scripts, edits remote configuration files, and receives native desktop notifications when background tasks or monitored sessions need attention.

**Why this priority**: These productivity workflows turn ShellSurge from a basic SSH client into a complete remote operations workbench matching the mobile feature set.

**Independent Test**: Can be fully tested over an active SSH session by uploading/downloading a file via the native file picker and drag-and-drop, starting a local port forward and reaching the tunneled port, running a saved script and inspecting captured output, editing and saving a remote text file, and triggering a desktop notification.

**Acceptance Scenarios**:

1. **Given** an active SSH connection, **When** the user uploads or downloads files via the desktop file chooser or drops files onto the session window, **Then** files transfer over SSH file transfer (SFTP) with progress feedback and without requiring broad filesystem permissions.
2. **Given** saved local, remote, or dynamic port forward rules, **When** the user starts a session or toggles a forward, **Then** traffic is relayed securely over the SSH tunnel (with local forwards bound to loopback by default).
3. **Given** saved automation scripts or a remote text file, **When** the user runs a script or opens a remote file in the text editor, **Then** script output is captured and displayed in real time, and edited text files save cleanly back to the remote server.
4. **Given** a session alert, terminal bell, or monitored agent state change, **When** the event fires while the window is unfocused, **Then** a native Linux desktop notification is posted.

---

### User Story 5 - Move Configuration Between Android & Linux + Optional AI Assistance (Priority: P3)

A user who already runs ShellSurge on Android exports their hosts, groups, scripts, profiles, themes, and port forwards and imports them on Linux Desktop, and optionally enables AI-assisted prompt cleanup and session summaries using a remote API key (such as OpenRouter) or a local model server.

**Why this priority**: Seamless multi-device onboarding and optional AI workflows add high convenience for existing users without blocking core SSH, security, or tailnet functionality.

**Independent Test**: Can be fully tested by exporting configuration from Android and importing it on Linux (verifying all non-secret entities match and zero secrets appear in the export file), and by enabling an OpenRouter or local AI endpoint, polishing a prompt, and confirming encrypted key storage and privacy disclosure.

**Acceptance Scenarios**:

1. **Given** a configuration export generated by ShellSurge on Android, **When** the user imports it into ShellSurge on Linux Desktop (and vice versa), **Then** all hosts, groups, scripts, terminal profiles, color schemes, and port forwards restore accurately while omitted secrets remain excluded and prompt safely for re-entry.
2. **Given** prompt refinement and automatic session digest summarization are both disabled by default on Linux Desktop, **When** the user configures a remote provider such as OpenRouter with an API key and model name and toggles prompt refinement on (and separately confirms before enabling automatic session digests), **Then** the application stores the API key encrypted in the credential vault, discloses clearly that text leaves the device, and runs only the enabled AI actions.
3. **Given** a user configures a custom AI endpoint URL, **When** the URL uses unencrypted HTTP for any non-local host, **Then** the application rejects the configuration and requires HTTPS for remote endpoints (permitting plain HTTP only for loopback local servers).

---

### Edge Cases

- What happens when a second instance of ShellSurge is launched—or the user clicks an `ssh://` link—while a window is already open? The running instance MUST be focused (and handle the `ssh://` target) instead of opening a competing process against the same local database and tailnet state.
- What happens when the user presses `Ctrl+C`, `Ctrl+D`, `Ctrl+Z`, `Tab`, `Esc`, or function keys inside a full-screen remote editor or multiplexer? The terminal MUST pass them straight to the remote session, never swallowing them as desktop window shortcuts.
- What happens when the desktop app crashes or is force-killed while embedded tailnet networking is active? The background tailnet helper MUST detect parent termination and exit cleanly so restarting the app works immediately without manual lock cleanup.
- What happens when the desktop lacks a keyring portal service? The credential vault MUST prompt for a master passphrase rather than crashing or falling back to plaintext storage.
- What happens when a user imports an Android configuration bundle containing biometric-protected credentials? Non-secret host metadata, groups, scripts, themes, and tunnel definitions import cleanly, and missing secrets are clearly flagged for local re-entry.
- What happens if an SSH jump host's key changes while the destination host's key is unchanged? Connection establishment MUST fail immediately and require explicit verification before proceeding.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: System MUST provide a single main native Linux desktop window supporting Wayland natively with automatic X11 fallback, hardware-accelerated rendering, session tabs and side-by-side split panes (multi-window and detachable windows deferred past v1), window geometry persistence, and automatic system dark/light theme synchronization.
- **FR-002**: System MUST allow users to create, edit, group, search, and delete SSH host entries, import host definitions from standard SSH configuration files, and open multiple concurrent interactive SSH terminal sessions in tabs or panes.
- **FR-003**: Terminal sessions MUST accurately render colors, text attributes, wide characters, scrollback history, clickable links (both explicit hyperlinks and detected URLs), and in-terminal text search.
- **FR-004**: Desktop input handling MUST forward standard terminal control sequences (`Ctrl+C/D/Z/L/R`, `Alt+*`, `Tab`, `Esc`, `F1–F12`) unmodified to the remote session while supporting non-colliding desktop shortcuts (`Ctrl+Shift+C/V`, `Ctrl+Shift+T/W`, `Ctrl+Tab`/`Ctrl+Shift+Tab`, `Ctrl+Shift+F`, `Ctrl+=/−/0`), drag selection, middle-click primary paste, `Ctrl+Click` link opening, and right-click context actions.
- **FR-005**: System MUST prompt for user confirmation before closing the desktop window while at least one SSH session or port forward is active, and cleanly disconnect all sessions and exit on confirmation (no system tray icon or minimize-to-tray mode in v1).
- **FR-006**: System MUST enforce mandatory Trust-On-First-Use (TOFU) host key verification with changed-key revocation across all direct and jump-host SSH connections.
- **FR-007**: System MUST encrypt all stored secrets (passwords, private keys, passphrases, and remote AI API keys) using authenticated encryption backed by the desktop keyring portal (unlocking automatically with the logged-in desktop session), with an explicit master-passphrase fallback when no keyring portal is available (locking on manual lock, app quit, or a configurable idle timeout defaulting to 15 minutes), and MUST NEVER write secrets in plaintext to preferences or exported backups.
- **FR-008**: System MUST support authenticating via the host's forwarded SSH agent socket while keeping the desktop sandbox strictly limited (no unrestricted home/host filesystem access and no local host shell execution in v1).
- **FR-009**: System MUST include built-in userspace tailnet connectivity requiring no root privileges or host tailnet daemon, supporting interactive browser login and auth-key onboarding, peer and subnet route inspection, reachability/latency checks, and SSH/tunnel routing over the tailnet.
- **FR-010**: Embedded tailnet background processes MUST automatically terminate cleanly if the desktop application exits or terminates unexpectedly.
- **FR-011**: System MUST support single-instance enforcement and `ssh://` URL handling so secondary launches focus and route to the active desktop window rather than opening duplicate instances against shared local data.
- **FR-012**: System MUST support SFTP file upload and download via native desktop file dialogs and drag-and-drop, local/remote/dynamic SSH port forwarding (defaulting local binds to loopback), saved automation scripts with live output capture, a lightweight built-in remote text file viewer/editor (monospace text, line numbers, search, and direct save back to the remote server; external host-editor handoff deferred past v1), and native desktop notifications.
- **FR-013**: System MUST maintain 100% schema compatibility for configuration export and import between Android and Linux Desktop, excluding sealed secrets on export.
- **FR-014**: AI-assisted prompt refinement and automatic session digest summarization MUST have separate opt-in toggles (both disabled by default on Linux Desktop) and support OpenAI-compatible remote endpoints (including OpenRouter) or local endpoints, storing API keys encrypted in the vault, enforcing HTTPS on all non-loopback endpoints, displaying an explicit off-device privacy notice when a remote endpoint is configured, and requiring explicit user confirmation before enabling automatic session digests on a remote provider.
- **FR-015**: All existing Android application capabilities, offline distribution guarantees, and release updates MUST continue functioning with zero regressions or desktop-only bloat.
- **FR-016**: System MUST preserve open-source GPLv3 attribution notices synchronized across both Android and Linux Desktop.

### Key Entities

- **Host & Host Group**: Saved SSH connection target (hostname, port, username, jump chain, startup script, tailnet routing toggle, terminal profile) and organizational grouping.
- **Sealed Credential**: Encrypted secret record (password, private key, passphrase, or AI provider API key) protected by the platform key provider.
- **Known Host Fingerprint**: Trusted SSH host public key record associated with a host/port for TOFU verification and mismatch detection.
- **Terminal Session**: Live interactive remote shell state, scrollback buffer, search state, and active mouse/link tracking.
- **Port Forward Rule**: Saved or ephemeral local, remote, or dynamic tunnel definition bound to a host.
- **Saved Script**: Reusable remote command template with optional parameters and execution output history.
- **Terminal Profile & Color Scheme**: Font family, font size, cursor style, palette, and theme selection applied to sessions.
- **Tailnet Node & Peer State**: Embedded tailnet identity, authentication state, peer list, subnet routes, and active diagnostic metrics.
- **AI Provider Configuration**: Opt-in endpoint URL, model identifier, enablement flags, and reference to a vault-sealed API key.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A user on a clean Linux desktop can install the sandboxed package, add or import an SSH host, verify its fingerprint, and reach an interactive remote shell in under 2 minutes.
- **SC-002**: 100% of standard terminal control chords (`Ctrl+C`, `Ctrl+D`, `Ctrl+Z`, `Ctrl+L`, `Ctrl+R`, `Alt+*`, `Tab`, `Esc`, `F1–F12`) pass unmodified to remote terminal sessions without triggering desktop UI shortcuts.
- **SC-003**: Desktop packages request zero broad host filesystem permissions (`home` or `host`), zero host-execution escape permissions, and zero unrestricted keyring permissions.
- **SC-004**: 100% of host, group, script, tunnel, profile, and color scheme records exported from ShellSurge on Android import cleanly on Linux Desktop (and vice versa) with zero plaintext secrets present in exported files.
- **SC-005**: Terminating the desktop application—either gracefully or forcibly—leaves zero orphaned background tailnet processes and allows immediate clean relaunch.
- **SC-006**: Clicking an `ssh://` link or launching the app twice focuses the existing window in 100% of tested cases without corrupting or locking local state.
- **SC-007**: Configuring a non-local AI endpoint over unencrypted HTTP is rejected 100% of the time, and valid OpenRouter requests succeed while keeping the API key encrypted at rest.
- **SC-008**: 100% of existing Android user workflows and release updates continue passing verification with zero functional regressions or measurable Android package growth from desktop features.

## Assumptions

- Target users run a modern Linux desktop environment on `x86_64` (with `aarch64` support planned afterward) providing Wayland or X11 and standard desktop portals; headless environments without a secret portal are handled via master-passphrase fallback.
- Multiple OS windows and detachable pop-out terminal windows are out of scope for v1 (v1 uses a single main window with session tabs and side-by-side split panes).
- System tray icon and minimize-to-tray background mode are out of scope for v1.
- Local host shell tabs (running local system shells outside SSH) are explicitly out of scope for v1 to keep the sandbox minimal and Flathub-friendly.
- AI prompt/digest assistance is disabled by default on desktop and requires explicit user opt-in and configuration (OpenRouter API key or local endpoint).
- Existing Android users and F-Droid/GitHub Release distribution channels must experience zero breaking changes.

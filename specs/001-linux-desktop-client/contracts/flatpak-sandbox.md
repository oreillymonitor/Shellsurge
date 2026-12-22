# Contract: Flatpak Sandbox, XDG Portals & Desktop Integration

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

---

## 1. Flatpak Application Identity & Runtime

- **Application ID:** `io.github.oreillymonitor.shellsurge`
- **Runtime / SDK:** `org.freedesktop.Platform` / `org.freedesktop.Sdk` **`26.08`**
- **Build-time SDK Extensions:**
  - `org.freedesktop.Sdk.Extension.golang` (`1.27.4` — matches `tailscale-bridge/go.mod`)
  - `org.freedesktop.Sdk.Extension.openjdk25` (`jdk-25.0.5.1+2` — matches CI JDK 25)
- **Bundled Runtime:** `jlink`-trimmed Java 25 JRE packaged inside `/app/shellsurge` (end users need zero JDK runtime extensions).

---

## 2. Allowed & Forbidden Sandbox Permissions

### Allowed `finish-args` (Flathub-Compliant)
```yaml
finish-args:
  - --socket=x11
  - --share=ipc
  - --device=dri
  - --share=network
  - --socket=ssh-auth
```

> **X11, not Wayland (amended after launch failure):** Compose Desktop windows are
> AWT-backed and require `DISPLAY`. With `wayland`+`fallback-x11`, Flatpak selects
> Wayland on Wayland sessions and AWT dies with `HeadlessException` ("No X11 DISPLAY
> variable was set"). `--socket=x11` forces the X11 proxy + `DISPLAY` on both X11 and
> Wayland+XWayland sessions (GNOME/KDE default). The launcher also backfills `DISPLAY`
> from any `/tmp/.X11-unix/X<n>` socket when the variable is unset.

### Explicitly Forbidden Permissions (v1)
- `--filesystem=host` / `--filesystem=home` (broad filesystem access)
- `--talk-name=org.freedesktop.secrets` (unrestricted host keyring access)
- `--talk-name=org.freedesktop.Flatpak` (host command execution / `flatpak-spawn --host`)
- `--device=all` or `--allow=devel`

---

## 3. XDG Directory Mapping Inside Flatpak

| Purpose | Standard XDG Path | Flatpak Container Mapping |
|---|---|---|
| Preferences (`prefs.json`) | `$XDG_CONFIG_HOME/shellsurge/` | `~/.var/app/io.github.oreillymonitor.shellsurge/config/shellsurge/` |
| Room DB, `known_hosts`, sealed AI key | `$XDG_DATA_HOME/shellsurge/` | `~/.var/app/io.github.oreillymonitor.shellsurge/data/shellsurge/` |
| Embedded Tailscale state & logs | `$XDG_STATE_HOME/shellsurge/tailscale/` | `~/.var/app/io.github.oreillymonitor.shellsurge/state/shellsurge/tailscale/` |
| `tsbridge.sock` & `instance.sock` | `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/` | Per-user runtime directory (mode `0700`) |

---

## 4. XDG Desktop Portals Used (Zero Extra `finish-args` Required)

| Portal Interface | Purpose | Fallback when Absent |
|---|---|---|
| `org.freedesktop.portal.Secret` (`RetrieveSecret`) | Auto-unlock AES-256-GCM credential vault with desktop session | Master passphrase with Argon2id KDF (locks on manual lock, quit, or 15-min idle) |
| `org.freedesktop.portal.FileChooser` | SFTP upload/download, SSH key import, `.ssh/config` import, `ConfigExport`/`ConfigImport` | Swing/AWT `FileDialog` constrained to sandbox-accessible paths |
| `org.freedesktop.portal.OpenURI` | Open Tailscale login URLs and terminal OSC 8 / detected `https://` links in host browser | `xdg-open` inside sandbox |
| `org.freedesktop.portal.Notification` | Session alerts, terminal bell, and monitored agent state notifications | Silent log / in-app banner |
| `org.freedesktop.portal.Settings` | Read `org.freedesktop.appearance color-scheme` (and optional `accent-color`) for system dark/light theme | Default dark theme |

---

## 5. Desktop Entry & AppStream Metadata Requirements
- **`io.github.oreillymonitor.shellsurge.desktop`:**
  - `Exec=shellsurge %u`
  - `MimeType=x-scheme-handler/ssh;`
  - `Categories=Network;Utility;TerminalEmulator;`
  - `StartupWMClass=io.github.oreillymonitor.shellsurge`
- **`io.github.oreillymonitor.shellsurge.metainfo.xml`:**
  - Validated with `flatpak-builder-lint` (`appstreamcli validate --pedantic`), matching `app-id`, license (`GPL-3.0-or-later`), screenshots, and release changelog entries.

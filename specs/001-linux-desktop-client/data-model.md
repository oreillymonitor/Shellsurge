# Data Model: ShellSurge Linux Desktop Client

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

---

## 1. Shared Room Database Schema (Version 12, KMP)

`ShellwaveDatabase` (`version = 12`) moves into `:shared-core` using Room `2.8.5` KMP + `androidx.sqlite:sqlite-bundled` (`2.7.1`) on Linux Desktop, preserving exact table names, columns, foreign keys, indices, and `Migrations.kt` so Android and Linux share identical persistence and config import/export semantics.

- **Android path:** App private database directory (`Context.getDatabasePath(...)`).
- **Linux Desktop path:** `$XDG_DATA_HOME/shellsurge/shellsurge.db` (inside Flatpak: `~/.var/app/io.github.oreillymonitor.shellsurge/data/shellsurge/shellsurge.db`).

### Core Tables & Relationships

```mermaid
erDiagram
    credentials ||--o{ hosts : "credentialId (RESTRICT)"
    hosts ||--o{ hosts : "proxyJumpHostId (RESTRICT)"
    host_groups ||--o{ hosts : "groupId (nullable)"
    terminal_profiles ||--o{ hosts : "terminalProfileId (nullable)"
    color_schemes ||--o{ hosts : "colorSchemeId (nullable)"
    key_bar_layouts ||--o{ hosts : "keyBarLayoutId (nullable)"
    hosts ||--o{ port_forwards : "hostId (CASCADE)"
    hosts ||--o{ scripts : "targetHostId (SET_NULL)"
    scripts ||--o{ script_runs : "scriptId (CASCADE)"
```

| Table | Key Fields | Validation / Invariants |
|---|---|---|
| `credentials` (`CredentialEntity`) | `id`, `type` (`PASSWORD` \| `PRIVATE_KEY` \| `KEYBOARD_INTERACTIVE` \| `HARDWARE_KEY`), `label`, `keystoreAlias`, `secretIv`, `secretCiphertext`, `passphraseIv`, `passphraseCiphertext`, `publicKeyText`, `createdAt`, `certificate`, `confirmEachSignature` | `KEYBOARD_INTERACTIVE` stores no secret; Linux seals using `keystoreAlias` values `"vault_portal"` or `"vault_passphrase"`. `HARDWARE_KEY` + per-signature biometric confirmation (`confirmEachSignature`, DB v12, upstream `9401845`/`a30880f`) are Android-Keystore-only: on Linux they import as unusable/keyring-reprompt rows while hardware auth goes through `HostSshAgentProvider` (`--socket=ssh-auth`). |
| `hosts` (`HostEntity`) | `id`, `label`, `hostname`, `port`, `username`, `credentialId`, `lastConnectedAt`, `createdAt`, `resilientSession`, `terminalProfileId`, `colorSchemeId`, `keyBarLayoutId`, `proxyJumpHostId`, `macAddress`, `groupId`, `color`, `position`, `connectCount`, `agentForwarding`, `agentKeyIdsJson` | `proxyJumpHostId` cycles prevented at connect/edit time (`resolveProxyChain`); `agentKeyIdsJson` drops unparseable IDs (fail-closed). |
| `host_groups` (`GroupEntity`) | `id`, `name`, `color`, `collapsed`, `position` | Table named `host_groups` (avoiding SQLite `GROUPS` keyword). |
| `port_forwards` (`PortForwardEntity`) | `id`, `hostId`, `type` (`LOCAL` \| `REMOTE` \| `DYNAMIC`), `bindAddress`, `bindPort`, `targetHost`, `targetPort`, `autoStart` | `LOCAL` defaults `bindAddress` to `127.0.0.1`; `DYNAMIC` leaves `targetHost`/`targetPort` null. |
| `scripts` (`ScriptEntity`) | `id`, `name`, `icon` (legacy nullable), `color`, `targetHostId`, `snippet`, `mode`, `disconnectAfter`, `paramsJson`, `confirmBeforeRun`, `createdAt`, `allowAutomation` | `paramsJson` stores parameter definitions only, never `SECRET` runtime values; `allowAutomation` defaults `false`. |
| `script_runs` (`ScriptRunEntity`) | `id`, `scriptId`, `startedAt`, `finishedAt`, `exitStatus`, `stdout`, `stderr` | Streams capped in memory (`[truncated]` marker); known `SECRET` param values redacted before persistence. |
| `terminal_profiles` (`TerminalProfileEntity`) | `id`, `name`, `fontFamily`, `customFontUri`, `fontSizeSp`, `lineHeightMultiplier`, `cursorStyle`, `cursorBlink`, `scrollbackLines` | Row `1` is the app-wide default; `cursorStyle` is `"BLOCK"`, `"UNDERLINE"`, or `"BAR"`. |
| `color_schemes` (`ColorSchemeEntity`) | `id`, `name`, `isBuiltIn`, `background`, `foreground`, `cursor`, `selection`, `ansiColorsCsv` | Editing any color clears `isBuiltIn`; `ansiColorsCsv` matches `TerminalColorScheme.updateWith`. |
| `key_bar_layouts` (`KeyBarLayoutEntity`) | `id`, `name`, `keysJson`, `rows` | `rows` validated on read (`1` or `2`). |

### Known Hosts Storage
- Trusted SSH host public keys are stored in OpenSSH `known_hosts` format at `$XDG_DATA_HOME/shellsurge/known_hosts` (mode `0600`) via `OpenSSHKnownHosts` / `TofuKnownHostsVerifier`, with SHA-256 fingerprints (`SHA256:<base64>`) across direct and proxy-jump hops.

---

## 2. Sealed Secrets & Vault State Machine

### Non-SSH Secrets (AI Provider API Keys)
- To avoid breaking Room v12 migrations for Android-only/desktop-optional fields, the OpenRouter / OpenAI-compatible API key is sealed with `MasterKeyProvider` (`AES-256-GCM`, 128-bit tag, unique 96-bit IV per `seal` call) and stored in a dedicated sealed blob file under `$XDG_DATA_HOME/shellsurge/ai_api_key.sealed` (mode `0600`) on Linux (or encrypted prefs on Android) rather than plaintext `prefs.json`.
- Config export (`ConfigExport`) never includes sealed credential blobs or AI API keys.

### Linux Vault Lifecycle (`VaultLockState`)

```mermaid
stateDiagram-v2
    [*] --> Unlocked : "Portal Secret available (auto-unlock with desktop session)"
    [*] --> LockedPassphrase : "No Secret Portal (passphrase mode configured)"
    [*] --> UninitializedPassphrase : "No Secret Portal & first secret write"
    UninitializedPassphrase --> Unlocked : "User sets master passphrase (Argon2id)"
    LockedPassphrase --> Unlocked : "Valid passphrase entered (Argon2id KDF)"
    Unlocked --> LockedPassphrase : "Manual Lock Vault / Idle timeout (default 15m)"
    Unlocked --> Terminated : "App quit (zeroize in-memory key)"
```

- **Portal mode (`vault_portal`):** Unlocks automatically with the logged-in desktop session; retrieved per-app secret from `org.freedesktop.portal.Secret` is held in memory and zeroized on exit.
- **Passphrase mode (`vault_passphrase`):** Stores a random 16-byte salt + Argon2id parameters + key-check tag alongside encrypted payloads; locks on manual Lock Vault action, app exit, or inactivity exceeding `vaultIdleLockMinutes` (default `15`, configurable `0` = never on idle, or `5`–`60` minutes).

---

## 3. Desktop Preferences, Window State & AI Configuration

Backed by `KeyValueStore` at `$XDG_CONFIG_HOME/shellsurge/prefs.json` (atomic temp-file + rename writes):

| Model | Fields | Validation / Rules |
|---|---|---|
| `DesktopWindowState` | `widthDp: Int`, `heightDp: Int`, `posX: Int?`, `posY: Int?`, `isMaximized: Boolean` | Clamped to available screen bounds on restore. |
| `AiProviderConfig` | `providerType: AiProviderType` (`DISABLED` \| `OPENROUTER` \| `CUSTOM_OPENAI_COMPATIBLE`), `baseUrl: String`, `modelId: String`, `promptRefinementEnabled: Boolean`, `autoSessionDigestEnabled: Boolean`, `remoteDigestConfirmed: Boolean` | Both toggles default `false`. Non-loopback `baseUrl` MUST use `https://` (`http://` permitted only for `127.0.0.1`, `localhost`, `[::1]`). Enabling `autoSessionDigestEnabled` when `baseUrl` is non-loopback requires `remoteDigestConfirmed == true` (explicit privacy dialog). |
| `TailscaleConfig` | `enabled: Boolean`, `hostname: String`, `controlUrl: String`, `authKeyPresent: Boolean` | Auth key (if stored) sealed via `MasterKeyProvider` at `$XDG_DATA_HOME/shellsurge/tailscale_auth_key.sealed` (mode `0600`) on Linux, never plaintext in `prefs.json`. |

---

## 4. Cross-Platform Config Portability (`shellwave-config`)

- Export/import JSON (`format = "shellwave-config"`, `version = CONFIG_EXPORT_VERSION`) stays 100% schema-compatible between Android and Linux (`ConfigExport.kt` / `ConfigImport.kt` moved to `:shared-core`).
- **Remapping:** All entity IDs are reassigned on import (`id = 0`) and cross-references (`credentialId`, `proxyJumpHostId`, `hostId`, `targetHostId`, `terminalProfileId`, `colorSchemeId`, `keyBarLayoutId`) are repointed cleanly.
- **Platform-specific fields:** Android-only `ImportedSettings` fields (`widgetPinnedScriptIds`, `quickSettingsTileScriptId`) are ignored harmlessly on Linux; Android ignores unknown future desktop keys without failing parse.
- **Secrets:** Sealed columns (`secretIv`, `secretCiphertext`, `passphraseIv`, `passphraseCiphertext`, `keystoreAlias`) are always omitted on export (`hasStoredSecret == false` after import).

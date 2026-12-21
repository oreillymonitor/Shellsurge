# Contract: Shared Platform Interfaces (`:shared-core`)

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

All Android vs. Linux Desktop platform capabilities are abstracted behind interfaces in `shared-core/src/commonMain` and wired via the manual `AppContainer` (`:app` provides Android implementations; `:desktop` provides Linux Flatpak/JVM implementations).

---

## 1. `KeyValueStore`
- **Purpose:** Replaces direct `android.content.SharedPreferences` calls across `core/prefs/*`.
- **Operations:**
  - `getString(key: String, default: String?): String?` / `putString(key: String, value: String?)`
  - `getBoolean(key: String, default: Boolean): Boolean` / `putBoolean(key: String, value: Boolean)`
  - `getInt(key: String, default: Int): Int` / `putInt(key: String, value: Int)`
  - `getLong(key: String, default: Long): Long` / `putLong(key: String, value: Long)`
  - `remove(key: String)` / `clear()`
- **Invariants:** Writes MUST be thread-safe and durable (atomic file replacement on Linux under `$XDG_CONFIG_HOME/shellsurge/prefs.json`). Secrets MUST NOT be stored here.

## 2. `MasterKeyProvider`
- **Purpose:** Abstracts AES-256-GCM key wrapping (`VaultCrypto` / `CredentialVault`) across Android Keystore and Linux Desktop.
- **Operations:**
  - `val capabilities: StateFlow<VaultCapabilities>` (reports `PortalAutoUnlock` vs. `PassphraseRequired`, `isUnlocked`, `requiresSetup`)
  - `suspend fun seal(alias: String, plaintext: ByteArray): SealedBox`
  - `suspend fun unseal(alias: String, box: SealedBox): ByteArray`
  - `suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit>` (Argon2id fallback)
  - `fun lock()` (zeros in-memory derived key; notifies UI)
  - `fun recordUserActivity()` (resets idle-lock timer when in passphrase mode; default 15 min)
- **Invariants:**
  - Every `seal` call generates a fresh 96-bit random IV (`AES/GCM/NoPadding`, 128-bit auth tag).
  - Linux primary uses `org.freedesktop.portal.Secret`; if unavailable, refuses to fall back to plaintext and requires passphrase setup/unlock.

## 3. `PlatformClipboard`
- **Operations:**
  - `copyText(label: String, text: String)` (system `CLIPBOARD` selection)
  - `pasteText(): String?` (system `CLIPBOARD`)
  - `pastePrimarySelection(): String?` (Linux X11/Wayland `PRIMARY` selection for middle-click paste; returns `null` on Android)

## 4. `PlatformFileTransfer` & `PlatformLinkOpener`
- **Operations:**
  - `suspend fun pickFilesToUpload(): List<LocalFileRef>` (SAF `OpenMultipleDocuments` on Android; XDG `FileChooser` portal on Linux)
  - `suspend fun pickDownloadTarget(suggestedName: String): LocalSaveRef?` (SAF `CreateDocument` on Android; XDG `FileChooser` SaveFile portal on Linux)
  - `suspend fun pickTextFileContent(maxBytes: Long): NamedFileBytes?` (SSH key / `.ssh/config` / `ConfigImport` import; respects existing 1 MiB key cap)
  - `suspend fun saveExportFile(suggestedName: String, content: ByteArray): Boolean` (`ConfigExport`, session log export)
  - `suspend fun openExternalUrl(url: String): Boolean` (`Intent.ACTION_VIEW` on Android; `org.freedesktop.portal.OpenURI` on Linux; rejects non-`http`/`https` schemes)

## 5. `PlatformNotifier`
- **Operations:**
  - `notifySessionAlert(sessionId: Long, title: String, body: String, hostId: Long?)`
  - `notifyAgentState(sessionId: Long, title: String, body: String)`
  - `dismissForSession(sessionId: Long)`
- **Linux mapping:** `org.freedesktop.portal.Notification` (`AddNotification` / `RemoveNotification`), suppressed automatically if the desktop window currently has focus unless explicitly configured.

## 6. `HostSshAgentProvider`
- **Operations:**
  - `fun isAvailable(): Boolean` (checks `$SSH_AUTH_SOCK` on Linux via `--socket=ssh-auth`; `false` on Android)
  - `fun listIdentities(): List<AgentPublicKey>`
  - `fun sign(publicKeyBlob: ByteArray, data: ByteArray, flags: Int): ByteArray`
- **Invariants:** Never reads host `~/.ssh` private keys directly; speaks standard OpenSSH agent protocol over `$SSH_AUTH_SOCK`.

## 7. `TailscaleBackend`
- **Operations:** Mirrors `tailscale-bridge`'s `Node` contract (`start(stateDir, hostname, authKey, controlURL)`, `stop()`, `logout()`, `statusFlow: StateFlow<TailscaleStatus>`, `peersFlow: StateFlow<List<TailscalePeer>>`, `pingPeer(target)`, `startTcpForward(host, port)`, `stopTcpForward(localPort)`, `socksProxyCredentials()`).
- **Implementations:** `AndroidTailscaleBackend` (`gomobile` AAR + `ConnectivityManager` callbacks) and `DesktopTailscaleBackend` (manages `/app/bin/shellsurge-tsbridge` over UDS — see `contracts/tsbridge-ipc.md`).

## 8. `TextGenerationBackend`
- **Purpose:** Unified replacement for direct `NanoClientManager` calls in `PromptRefiner.kt` and `AgentDigestModel.kt`.
- **Operations:**
  - `suspend fun isConfiguredAndReady(): Boolean`
  - `suspend fun generateText(systemPrompt: String, userPrompt: String, maxTokens: Int): TextGenerationResult`
- **Implementations:**
  - `AndroidGeminiNanoBackend` (default on supported Android devices)
  - `OpenAiCompatibleTextBackend` (JDK `HttpClient` + `kotlinx.serialization`; OpenRouter + local Ollama/LM Studio; validates `https://` for non-loopback hosts and pulls API key from `MasterKeyProvider` / vault).

## 9. `SystemAppearanceProvider`
- **Operations:**
  - `val isSystemDark: StateFlow<Boolean>`
  - `val systemAccentColorArgb: StateFlow<Int?>` (optional; returns `null` when unavailable or when terminal-scheme harmonization is active)
  - `fun systemUiFontFamily(): String?` (optional host sans-serif UI font name from Fontconfig/desktop settings, falling back to Compose default sans-serif)
- **Linux mapping:** Subscribes to `org.freedesktop.portal.Settings` (`org.freedesktop.appearance` / `color-scheme` and `accent-color` + `SettingChanged` signal) so "Follow System" tracks GNOME and KDE theme and accent changes live.

package io.github.lordofpolls.shellwave.core.notify

import io.github.lordofpolls.shellwave.core.ai.HttpExchangeResponse
import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import io.github.lordofpolls.shellwave.platform.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration

/**
 * When desktop notifications should also be pushed to an `ntfy` topic.
 */
enum class NtfyDeliveryRule(val label: String) {
    ALWAYS("Always"),
    WHEN_UNFOCUSED("Unfocused"),
    WHEN_IDLE("Away (idle)"),
}

data class NtfyConfig(
    val enabled: Boolean = false,
    val serverUrl: String = DEFAULT_SERVER_URL,
    val topic: String = "",
    val deliveryRule: NtfyDeliveryRule = NtfyDeliveryRule.WHEN_UNFOCUSED,
    val idleThresholdMinutes: Int = DEFAULT_IDLE_MINUTES,
) {
    fun publishUrl(): String = "${serverUrl.trim().trimEnd('/')}/${topic.trim()}"

    fun validationError(): String? {
        if (!enabled) return null
        val trimmedUrl = serverUrl.trim()
        if (trimmedUrl.isEmpty()) return "ntfy server URL is required"
        val uri = runCatching { URI(trimmedUrl) }.getOrNull()
            ?: return "Invalid ntfy server URL"
        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme != "http" && scheme != "https") {
            return "ntfy server URL must use http:// or https://"
        }
        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() }
            ?: return "ntfy server URL must include a host"
        if (scheme == "http" && !isAllowedPlaintextHost(host)) {
            return "Public ntfy servers must use HTTPS (HTTP allowed for localhost or Tailscale)"
        }
        val trimmedTopic = topic.trim()
        if (trimmedTopic.isEmpty()) return "ntfy topic is required"
        if (!TOPIC_REGEX.matches(trimmedTopic)) {
            return "Topic may only use letters, numbers, '-' or '_' (max 64 chars)"
        }
        if (idleThresholdMinutes !in 1..120) {
            return "Idle threshold must be between 1 and 120 minutes"
        }
        return null
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://ntfy.sh"
        const val DEFAULT_IDLE_MINUTES = 2
        private val TOPIC_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

        fun isAllowedPlaintextHost(host: String): Boolean {
            val normalized = host.lowercase().trim('[', ']', '.')
            if (normalized == "localhost" || normalized == "127.0.0.1" || normalized == "::1") {
                return true
            }
            if (normalized.endsWith(".ts.net")) {
                return true
            }
            val octets = normalized.split('.')
            if (octets.size == 4) {
                val parsed = octets.map { it.toIntOrNull() ?: return false }
                if (parsed.all { it in 0..255 } && parsed[0] == 100 && parsed[1] in 64..127) {
                    return true
                }
            }
            return false
        }
    }
}

object DesktopNotificationPreferences {
    private const val KEY_DESKTOP_SOUND = "notify.desktop.sound"
    private const val KEY_DESKTOP_CRITICAL_URGENCY = "notify.desktop.criticalUrgency"
    private const val KEY_NTFY_ENABLED = "notify.ntfy.enabled"
    private const val KEY_NTFY_SERVER_URL = "notify.ntfy.serverUrl"
    private const val KEY_NTFY_TOPIC = "notify.ntfy.topic"
    private const val KEY_NTFY_DELIVERY_RULE = "notify.ntfy.deliveryRule"
    private const val KEY_NTFY_IDLE_MINUTES = "notify.ntfy.idleMinutes"

    fun isDesktopSoundEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_DESKTOP_SOUND, false)

    fun setDesktopSoundEnabled(store: KeyValueStore, enabled: Boolean) {
        store.putBoolean(KEY_DESKTOP_SOUND, enabled)
    }

    fun isCriticalUrgencyEnabled(store: KeyValueStore): Boolean =
        store.getBoolean(KEY_DESKTOP_CRITICAL_URGENCY, true)

    fun setCriticalUrgencyEnabled(store: KeyValueStore, enabled: Boolean) {
        store.putBoolean(KEY_DESKTOP_CRITICAL_URGENCY, enabled)
    }

    fun loadNtfyConfig(store: KeyValueStore): NtfyConfig = NtfyConfig(
        enabled = store.getBoolean(KEY_NTFY_ENABLED, false),
        serverUrl = store.getString(KEY_NTFY_SERVER_URL, NtfyConfig.DEFAULT_SERVER_URL)
            ?.ifBlank { NtfyConfig.DEFAULT_SERVER_URL } ?: NtfyConfig.DEFAULT_SERVER_URL,
        topic = store.getString(KEY_NTFY_TOPIC, "") ?: "",
        deliveryRule = runCatching {
            NtfyDeliveryRule.valueOf(
                store.getString(KEY_NTFY_DELIVERY_RULE, NtfyDeliveryRule.WHEN_UNFOCUSED.name)
                    ?: NtfyDeliveryRule.WHEN_UNFOCUSED.name,
            )
        }.getOrDefault(NtfyDeliveryRule.WHEN_UNFOCUSED),
        idleThresholdMinutes = store.getInt(KEY_NTFY_IDLE_MINUTES, NtfyConfig.DEFAULT_IDLE_MINUTES)
            .coerceIn(1, 120),
    )

    fun saveNtfyConfig(store: KeyValueStore, config: NtfyConfig) {
        store.putBoolean(KEY_NTFY_ENABLED, config.enabled)
        store.putString(KEY_NTFY_SERVER_URL, config.serverUrl.trim().ifBlank { NtfyConfig.DEFAULT_SERVER_URL })
        store.putString(KEY_NTFY_TOPIC, config.topic.trim())
        store.putString(KEY_NTFY_DELIVERY_RULE, config.deliveryRule.name)
        store.putInt(KEY_NTFY_IDLE_MINUTES, config.idleThresholdMinutes.coerceIn(1, 120))
    }
}

/**
 * Vault-sealed storage for the optional `ntfy` Bearer/Basic auth token (`0600` atomic write).
 */
class NtfyTokenStore(
    private val masterKey: MasterKeyProvider,
    private val sealedFile: File,
) {
    fun exists(): Boolean = sealedFile.isFile

    suspend fun load(): String? {
        if (!sealedFile.exists()) return null
        return runCatching {
            val raw = sealedFile.readBytes()
            require(raw.size > IV_BYTES) { "corrupt sealed ntfy token" }
            val box = SealedBox(
                iv = raw.copyOfRange(0, IV_BYTES),
                ciphertext = raw.copyOfRange(IV_BYTES, raw.size),
            )
            masterKey.unseal(ALIAS, box).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun save(token: String) {
        val trimmed = token.trim()
        require(trimmed.isNotEmpty()) { "Token must not be blank" }
        val box = masterKey.seal(ALIAS, trimmed.toByteArray(Charsets.UTF_8))
        sealedFile.parentFile?.mkdirs()
        val tmp = sealedFile.toPath().resolveSibling(sealedFile.name + ".tmp")
        Files.deleteIfExists(tmp)
        Files.createFile(
            tmp,
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
        Files.write(tmp, box.iv + box.ciphertext)
        if (!tmp.toFile().renameTo(sealedFile)) {
            Files.copy(tmp, sealedFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.deleteIfExists(tmp)
        }
        runCatching {
            Files.setPosixFilePermissions(sealedFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
        logger.info("sealed ntfy auth token stored at {}", sealedFile.absolutePath)
    }

    fun clear() {
        runCatching { Files.deleteIfExists(sealedFile.toPath()) }
    }

    companion object {
        const val ALIAS = "ntfy_auth_token"
        const val SEALED_FILE_NAME = "ntfy_auth_token.sealed"
        private const val IV_BYTES = 12
        private val logger = LoggerFactory.getLogger("NtfyTokenStore")
    }
}

fun interface NtfyHttpExchange {
    fun post(url: String, headers: Map<String, String>, body: String): HttpExchangeResponse
}

class JdkNtfyHttpExchange(
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build(),
) : NtfyHttpExchange {
    override fun post(url: String, headers: Map<String, String>, body: String): HttpExchangeResponse {
        val builder = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .POST(HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return HttpExchangeResponse(status = response.statusCode(), body = response.body() ?: "")
    }
}

class DesktopNtfyClient(
    private val configProvider: () -> NtfyConfig,
    private val tokenProvider: suspend () -> String?,
    private val exchange: NtfyHttpExchange = JdkNtfyHttpExchange(),
) {
    suspend fun send(
        title: String,
        body: String,
        isUrgent: Boolean = false,
        isError: Boolean = false,
        force: Boolean = false,
        configOverride: NtfyConfig? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseConfig = configOverride ?: configProvider()
            if (!force && !baseConfig.enabled) return@runCatching
            val effective = if (force) baseConfig.copy(enabled = true) else baseConfig
            effective.validationError()?.let { error(it) }

            val cleanTitle = title.replace('\r', ' ').replace('\n', ' ').trim().take(120)
            val highPriority = isUrgent || isError
            val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            val headers = buildMap {
                if (cleanTitle.isNotEmpty()) put("Title", cleanTitle)
                put("Priority", if (highPriority) "high" else "default")
                put("Tags", if (highPriority) "warning,computer" else "white_check_mark,computer")
                if (token != null) {
                    val authValue = if (
                        token.startsWith("Bearer ", ignoreCase = true) ||
                        token.startsWith("Basic ", ignoreCase = true)
                    ) {
                        token
                    } else {
                        "Bearer $token"
                    }
                    put("Authorization", authValue)
                }
            }
            val response = exchange.post(effective.publishUrl(), headers, body)
            check(response.status in 200..299) {
                "ntfy returned HTTP ${response.status}: ${response.body.take(160)}"
            }
        }
    }
}

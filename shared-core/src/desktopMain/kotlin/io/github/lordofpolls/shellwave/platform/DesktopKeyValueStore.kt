package io.github.lordofpolls.shellwave.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Desktop [KeyValueStore]: a JSON object file (default
 * `$XDG_CONFIG_HOME/shellsurge/prefs.json`). Every mutation rewrites the whole file
 * atomically (temp file in the same directory + rename), under a lock, so a crash
 * mid-write can never corrupt the previous contents.
 */
class DesktopKeyValueStore(
    private val file: File = defaultFile(),
) : KeyValueStore {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }

    private fun primitive(key: String): JsonPrimitive? = read()[key] as? JsonPrimitive

    override fun getString(key: String, default: String?): String? =
        synchronized(lock) { primitive(key)?.contentOrNull } ?: default

    override fun putString(key: String, value: String?) = mutate { map ->
        if (value == null) map.remove(key) else map[key] = JsonPrimitive(value)
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        synchronized(lock) { primitive(key)?.contentOrNull?.toBooleanStrictOrNull() } ?: default

    override fun putBoolean(key: String, value: Boolean) = mutate { map ->
        map[key] = JsonPrimitive(value)
    }

    override fun getInt(key: String, default: Int): Int =
        synchronized(lock) { primitive(key)?.longOrNull?.toInt() } ?: default

    override fun putInt(key: String, value: Int) = mutate { map ->
        map[key] = JsonPrimitive(value)
    }

    override fun getLong(key: String, default: Long): Long =
        synchronized(lock) { primitive(key)?.longOrNull } ?: default

    override fun putLong(key: String, value: Long) = mutate { map ->
        map[key] = JsonPrimitive(value)
    }

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        synchronized(lock) {
            val arr = read()[key] as? kotlinx.serialization.json.JsonArray
                ?: return@synchronized default
            arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        }

    override fun putStringSet(key: String, value: Set<String>) = mutate { map ->
        map[key] = kotlinx.serialization.json.JsonArray(value.map { JsonPrimitive(it) })
    }

    override fun remove(key: String) = mutate { map -> map.remove(key) }

    override fun clear() = mutate { map -> map.clear() }

    private fun mutate(block: (MutableMap<String, JsonElement>) -> Unit) {
        synchronized(lock) {
            val map = read().toMutableMap()
            block(map)
            write(map)
        }
    }

    private fun read(): Map<String, JsonElement> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            json.parseToJsonElement(file.readText()).jsonObject
        }.getOrDefault(emptyMap())
    }

    private fun write(map: Map<String, JsonElement>) {
        file.parentFile?.mkdirs()
        val text = Json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            buildJsonObject { map.forEach { (k, v) -> put(k, v) } },
        )
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        try {
            Files.move(
                tmp.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        fun defaultFile(): File {
            val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".config").path
            return File(xdg, "shellsurge/prefs.json")
        }
    }
}

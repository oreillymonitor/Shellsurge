package io.github.lordofpolls.shellwave.feature.scripts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Stored as ScriptEntity.mode's `.name`, same plain-string convention as CredentialType. */
enum class ScriptMode {
    /** Connect, send the snippet, stay in the session. */
    ATTACH,

    /** Headless `exec`, collect stdout/stderr/exit status, result sheet + ScriptRunEntity history. */
    CAPTURE,

    /** Write into the already-focused session - see SessionsScreen. */
    SEND_TO_CURRENT,
}

fun ScriptMode.label(): String =
    when (this) {
        ScriptMode.ATTACH -> "Attach"
        ScriptMode.CAPTURE -> "Capture"
        ScriptMode.SEND_TO_CURRENT -> "Send to current session"
    }

enum class ParamType { TEXT, CHOICE, SECRET }

/**
 * One `{{name}}` placeholder's editor-defined metadata; what kind of prompt field it gets and, for
 * [ParamType.CHOICE], the fixed set of values to offer. A list of these encodes to
 * `ScriptEntity.paramsJson`; see [encodeParams]/[decodeParams]. Never carries a run's actual value:
 * see `ScriptEntity`'s class doc for why that distinction matters for `SECRET`.
 */
data class ScriptParam(
    val name: String,
    val type: ParamType = ParamType.TEXT,
    val label: String = name,
    val choices: List<String> = emptyList(),
)

fun parseChoices(raw: String): List<String> = raw.split(",").map(String::trim).filter(String::isNotEmpty)

/** Encodes [params] to the JSON wire format stored in `ScriptEntity.paramsJson`. */
fun encodeParams(params: List<ScriptParam>): String =
    buildJsonArray {
        params.forEach { param ->
            add(
                buildJsonObject {
                    put("name", param.name)
                    put("type", param.type.name)
                    put("label", param.label)
                    if (param.choices.isNotEmpty()) {
                        put(
                            "choices",
                            buildJsonArray {
                                param.choices.forEach { add(JsonPrimitive(it)) }
                            },
                        )
                    }
                },
            )
        }
    }.toString()

/**
 * Tolerant of blank or malformed input, so a hand-edited or corrupt row degrades to "no params"
 * instead of crashing the script list.
 */
fun decodeParams(json: String): List<ScriptParam> {
    if (json.isBlank()) return emptyList()
    return runCatching {
        val array = Json.parseToJsonElement(json) as? JsonArray ?: return emptyList()
        array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val rawType = (obj["type"] as? JsonPrimitive)?.contentOrNull
            val type = rawType?.let { runCatching { ParamType.valueOf(it) }.getOrNull() } ?: ParamType.TEXT
            val label = (obj["label"] as? JsonPrimitive)?.contentOrNull ?: name
            val choices = (obj["choices"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.jsonPrimitive?.contentOrNull }
                ?: emptyList()
            ScriptParam(
                name = name,
                type = type,
                label = label,
                choices = choices,
            )
        }
    }.getOrDefault(emptyList())
}

/** A small fixed accent palette for `ScriptEntity.color`, and not a full colour picker. */
object ScriptColor {
    val PRESETS: List<Int> =
        listOf(
            0xFF3C6E48.toInt(),
            0xFF396569.toInt(),
            0xFF6E3C3C.toInt(),
            0xFF6E5C3C.toInt(),
            0xFF4A3C6E.toInt(),
            0xFF3C526E.toInt(),
        )
    val DEFAULT: Int = PRESETS.first()
}

package com.saurlax.a13ngo.hui

import kotlinx.serialization.json.*

data class HuiControls(val thinking: String? = null, val fast: String? = null, val reasoning: String? = null) {
    internal fun json() = buildJsonObject {
        // The catalog mixes boolean switches and named effort / speed levels.
        fun value(text: String) = text.toBooleanStrictOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(text)
        thinking?.let { put("thinking", value(it)) }
        fast?.let { put("fast", value(it)) }
        reasoning?.let { put("reasoning_mode", it) }
    }
}

data class HuiEffort(val value: String, val label: String, val description: String?, val disabled: String?)
data class HuiModelOptions(
    val efforts: List<HuiEffort>, val defaultEffort: String?, val summary: String?, val thinkingReason: String?,
    val speed: String?, val fast: Boolean, val fastReason: String?, val ultra: Boolean, val ultraReason: String?,
    val reasoning: String?, val supportsReasoning: Boolean, val reasoningReason: String?,
)

internal fun JsonObject.modelOptions(): HuiModelOptions {
    val thinking = obj("thinking")
    val speed = obj("fast")
    val reasoning = obj("reasoning_mode")
    return HuiModelOptions(
        thinking?.array("options").orEmpty().mapNotNull { option ->
            val value = option.string("value") ?: return@mapNotNull null
            HuiEffort(value, option.required("label"), option.string("description"), option.string("disabled_reason"))
        },
        thinking?.string("default_value"), thinking?.string("default_summary"), thinking?.string("reason"),
        speed?.string("state"), speed?.bool("supported") == true, speed?.string("reason"),
        speed?.bool("ultrafast_supported") == true, speed?.string("ultrafast_reason"),
        reasoning?.string("state"), reasoning?.bool("supported") == true, reasoning?.string("reason"),
    )
}

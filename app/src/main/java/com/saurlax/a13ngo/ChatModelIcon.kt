package com.saurlax.a13ngo

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

private val modelFamilies = listOf(
    "openai|gpt|codex|o[134]" to R.drawable.ic_model_openai,
    "deepseek" to R.drawable.ic_model_deepseek,
    "claude|anthropic|sonnet|opus|haiku" to R.drawable.ic_model_claude,
    "gemini|gemma|google" to R.drawable.ic_model_gemini,
    "qwen|qwq|alibaba|dashscope" to R.drawable.ic_model_qwen,
    "grok|xai" to R.drawable.ic_model_grok,
    "kimi|moonshot" to R.drawable.ic_model_kimi,
    "mistral|codestral|pixtral|ministral" to R.drawable.ic_model_mistral,
    "llama|meta" to R.drawable.ic_model_meta,
    "minimax" to R.drawable.ic_model_minimax,
).map { (names, icon) -> Regex("(?<![a-z0-9])(?:$names)(?![a-z])", RegexOption.IGNORE_CASE) to icon }

private fun modelFamilyIcon(identity: String): Int? =
    modelFamilies.firstOrNull { (family, _) -> family.containsMatchIn(identity) }?.second

@Composable
internal fun ChatModelIcon(route: String?, name: String, size: Dp) {
    val icon = remember(route, name) {
        val upstream = route?.substringAfter(':').orEmpty()
        // Model family takes precedence over the gateway hosting it.
        modelFamilyIcon(upstream)
            ?: modelFamilyIcon(name)
            ?: modelFamilyIcon(route?.substringBefore(':').orEmpty())
            ?: R.drawable.ic_model_generic
    }
    val colors = MaterialTheme.colorScheme
    val tint = when (icon) {
        R.drawable.ic_model_generic -> colors.onSurfaceVariant
        R.drawable.ic_model_openai, R.drawable.ic_model_grok, R.drawable.ic_model_kimi ->
            if (colors.surface.luminance() < 0.5f) Color.White else Color.Black
        else -> Color.Unspecified
    }
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(size), tint = tint)
}

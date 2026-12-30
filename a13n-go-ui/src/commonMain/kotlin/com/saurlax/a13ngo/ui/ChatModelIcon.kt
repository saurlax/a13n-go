package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp

internal enum class ModelBrand { OpenAI, DeepSeek, Claude, Gemini, Qwen, Grok, Kimi, Mistral, Meta, MiniMax, Generic }

@Composable
private fun modelPainter(brand: ModelBrand): Painter = painterResource(when (brand) {
    ModelBrand.OpenAI -> Res.drawable.ic_model_openai
    ModelBrand.DeepSeek -> Res.drawable.ic_model_deepseek
    ModelBrand.Claude -> Res.drawable.ic_model_claude
    ModelBrand.Gemini -> Res.drawable.ic_model_gemini
    ModelBrand.Qwen -> Res.drawable.ic_model_qwen
    ModelBrand.Grok -> Res.drawable.ic_model_grok
    ModelBrand.Kimi -> Res.drawable.ic_model_kimi
    ModelBrand.Mistral -> Res.drawable.ic_model_mistral
    ModelBrand.Meta -> Res.drawable.ic_model_meta
    ModelBrand.MiniMax -> Res.drawable.ic_model_minimax
    ModelBrand.Generic -> Res.drawable.ic_model_generic
})

private val modelFamilies = listOf(
    "openai|gpt|codex|o[134]" to ModelBrand.OpenAI,
    "deepseek" to ModelBrand.DeepSeek,
    "claude|anthropic|sonnet|opus|haiku" to ModelBrand.Claude,
    "gemini|gemma|google" to ModelBrand.Gemini,
    "qwen|qwq|alibaba|dashscope" to ModelBrand.Qwen,
    "grok|xai" to ModelBrand.Grok,
    "kimi|moonshot" to ModelBrand.Kimi,
    "mistral|codestral|pixtral|ministral" to ModelBrand.Mistral,
    "llama|meta" to ModelBrand.Meta,
    "minimax" to ModelBrand.MiniMax,
).map { (names, icon) -> Regex("(?<![a-z0-9])(?:$names)(?![a-z])", RegexOption.IGNORE_CASE) to icon }

private fun modelFamilyIcon(identity: String): ModelBrand? =
    modelFamilies.firstOrNull { (family, _) -> family.containsMatchIn(identity) }?.second

@Composable
fun ChatModelIcon(route: String?, name: String, size: Dp) {
    val icon = remember(route, name) {
        val upstream = route?.substringAfter(':').orEmpty()
        // Model family takes precedence over the gateway hosting it.
        modelFamilyIcon(upstream)
            ?: modelFamilyIcon(name)
            ?: modelFamilyIcon(route?.substringBefore(':').orEmpty())
            ?: ModelBrand.Generic
    }
    val colors = MaterialTheme.colorScheme
    val tint = when (icon) {
        ModelBrand.Generic -> colors.onSurfaceVariant
        ModelBrand.OpenAI, ModelBrand.Grok, ModelBrand.Kimi ->
            if (colors.surface.luminance() < 0.5f) Color.White else Color.Black
        else -> Color.Unspecified
    }
    Icon(modelPainter(icon), contentDescription = null, modifier = Modifier.size(size), tint = tint)
}

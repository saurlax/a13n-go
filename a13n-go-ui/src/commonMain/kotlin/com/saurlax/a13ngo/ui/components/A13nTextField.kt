package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.resources.Res
import com.saurlax.a13ngo.ui.resources.invalid_input
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun A13nTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, hint: String,
) {
    val desktop = LocalDesktopUi.current
    val caption: @Composable () -> Unit = { Text(hint, maxLines = 1) }
    A13nTextField(
        value, onValueChange, if (desktop) modifier.semantics { contentDescription = hint } else modifier,
        enabled = enabled, singleLine = true, label = if (desktop) null else caption,
        placeholder = if (desktop) caption else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun A13nTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null, isError: Boolean = false,
    singleLine: Boolean = false, minLines: Int = 1, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = if (LocalDesktopUi.current) MaterialTheme.typography.bodyMedium else LocalTextStyle.current,
    mobileShape: Shape = OutlinedTextFieldDefaults.shape,
) {
    if (!LocalDesktopUi.current) {
        OutlinedTextField(
            value, onValueChange, modifier, enabled, readOnly, textStyle, label, placeholder,
            supportingText = supportingText, isError = isError, singleLine = singleLine,
            minLines = minLines, maxLines = maxLines, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, shape = mobileShape,
        )
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val ink = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f)
    val fieldColors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outlineVariant)
    val bounds = if (label == null) modifier else modifier.semantics(mergeDescendants = true) {}.padding(top = 8.dp)
    val minHeight = if (label == null) A13nSize.Default.height else A13nTheme.labeledFieldHeight
    val invalid = if (isError) stringResource(Res.string.invalid_input) else null
    BasicTextField(
        value, onValueChange, bounds.defaultMinSize(OutlinedTextFieldDefaults.MinWidth, minHeight)
            .semantics { if (invalid != null) error(invalid) },
        enabled = enabled, readOnly = readOnly, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        textStyle = textStyle.copy(color = textStyle.color.takeOrElse { ink }),
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        interactionSource = interaction, cursorBrush = SolidColor(if (isError) colors.error else colors.primary),
    ) { field ->
        OutlinedTextFieldDefaults.DecorationBox(
            value, field, enabled, singleLine, visualTransformation, interaction,
            isError = isError, label = label, placeholder = placeholder, supportingText = supportingText,
            colors = fieldColors, contentPadding = A13nTheme.fieldPadding,
            container = {
                OutlinedTextFieldDefaults.Container(enabled, isError, interaction, colors = fieldColors,
                    shape = A13nSize.Default.shape, focusedBorderThickness = 1.dp)
            },
        )
    }
}

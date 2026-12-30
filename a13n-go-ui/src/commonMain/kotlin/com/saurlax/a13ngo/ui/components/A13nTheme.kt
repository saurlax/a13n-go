package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saurlax.a13ngo.ui.LocalDesktopUi

internal enum class A13nSize(val height: Dp, val radius: Dp, val padding: PaddingValues) {
    Small(24.dp, 6.dp, PaddingValues(horizontal = 6.dp, vertical = 3.dp)),
    Compact(28.dp, 6.dp, PaddingValues(horizontal = 8.dp, vertical = 5.dp)),
    Default(32.dp, 8.dp, PaddingValues(horizontal = 12.dp, vertical = 6.dp));

    val shape = RoundedCornerShape(radius)
}

internal object A13nTheme {
    val iconSize @Composable get() = if (LocalDesktopUi.current) 16.dp else 18.dp
    val chevronSize @Composable get() = if (LocalDesktopUi.current) 12.dp else 18.dp
    val menuShape = RoundedCornerShape(10.dp)
    val toolbarSpacing = 4.dp
    val itemSpacing = 8.dp
    val fieldPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
    val labeledFieldHeight = 40.dp
    val triggerPadding = PaddingValues(horizontal = 6.dp)

    private val desktopTypography = Typography().run {
        copy(
            bodyLarge = bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
            titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
            titleMedium = titleMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            titleSmall = titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            labelLarge = labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
        )
    }

    @Composable
    fun Desktop(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDesktopUi provides true, LocalMinimumInteractiveComponentSize provides A13nSize.Default.height) {
            MaterialTheme(typography = desktopTypography, content = content)
        }
    }
}

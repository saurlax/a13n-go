package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource

enum class NativeAppearance(val label: StringResource) {
    System(Res.string.appearance_system),
    Light(Res.string.appearance_light),
    Dark(Res.string.appearance_dark),
}

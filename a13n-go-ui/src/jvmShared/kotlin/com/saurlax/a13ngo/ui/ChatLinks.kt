package com.saurlax.a13ngo.ui

import java.net.URI
import java.net.URISyntaxException

internal actual fun isChatWebUrl(value: String): Boolean = try {
    val uri = URI(value)
    uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank()
} catch (_: URISyntaxException) {
    false
}

package com.saurlax.a13ngo.hui

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** The authenticated address of one local or remote Harness UI instance. */
data class HuiEndpoint(
    val origin: String,
    val apiKey: String? = null,
) {
    init {
        require(origin == originOf(URI(origin))) { "HUI origin must not contain a path, query, or fragment" }
    }

    val authorization: String?
        get() = apiKey?.let { "Bearer $it" }

    /** URL consumed by HUI's browser login flow; never use this as an API request URL. */
    val browserUrl: String
        get() = apiKey?.let { "$origin/#api_key=${encode(it)}" } ?: origin

    companion object {
        fun fromLoginUrl(value: String): HuiEndpoint {
            val uri = URI(value)
            val origin = originOf(uri)
            val fragment = uri.rawFragment.orEmpty()
            val key = fragment.split('&')
                .asSequence()
                .mapNotNull { item ->
                    val separator = item.indexOf('=')
                    if (separator < 0) null else item.substring(0, separator) to item.substring(separator + 1)
                }
                .firstOrNull { it.first == "api_key" }
                ?.second
                ?.let(::decode)
            return HuiEndpoint(origin, key)
        }

        private fun originOf(uri: URI): String {
            require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) {
                "HUI URL must be an HTTP(S) URL with a host"
            }
            require(uri.userInfo == null) { "HUI URL must not contain credentials" }
            return URI(uri.scheme.lowercase(), null, uri.host, uri.port, null, null, null).toString().removeSuffix("/")
        }

        private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
        private fun decode(value: String): String = URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }
}

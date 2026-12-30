package com.saurlax.a13ngo.hui

import java.net.HttpURLConnection
import java.net.URI

/** Minimal transport shared by hosts before feature-specific HUI APIs are added. */
class HuiClient(private val endpoint: HuiEndpoint) {
    fun status(): Int {
        val connection = URI("${endpoint.origin}/api/status").toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 15000
        endpoint.authorization?.let { connection.setRequestProperty("Authorization", it) }
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}

package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.resources.*
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val CALLBACK = "/oauth/mcp/callback"

// Cookies are scoped by host, not port. Relay only this attempt's callback cookie to
// the system browser on the runtime's loopback host, never the workspace credential.
internal suspend fun handoffMcpLogin(
    origin: String,
    attemptId: String,
    setCookie: String,
    authorizationUrl: String,
    delivered: () -> Unit,
    open: (String) -> Unit,
): Boolean {
    val port = origin.removePrefix("http://127.0.0.1:").toIntOrNull() ?: return false
    if (port !in 1..65535 || origin != "http://127.0.0.1:$port") return false
    if (!attemptId.matches(Regex("[a-f0-9]{32}"))) return false
    val cookie = setCookie.substringBefore(';')
    if (!cookie.matches(Regex("mcpa_$attemptId=[A-Za-z0-9_-]{43}"))) return false
    val attributes = setCookie.split(';').drop(1).map { it.trim() }
    if ("Path=$CALLBACK" !in attributes || attributes.none { it.equals("HttpOnly", true) }) return false
    val target = try { URI(authorizationUrl) } catch (_: URISyntaxException) { return false }
    if (target.scheme != "https" || target.host.isNullOrEmpty() || target.rawUserInfo != null ||
        target.rawFragment != null || target.port == 0 || target.port > 65535
    ) return false
    val redirect = target.rawQuery?.split('&')?.singleOrNull { it.startsWith("redirect_uri=") } ?: return false
    if (URLDecoder.decode(redirect.substringAfter('='), "UTF-8") != origin + CALLBACK) return false

    val response = ("HTTP/1.1 302 Found\r\n" +
        "Set-Cookie: $cookie; Path=$CALLBACK; HttpOnly; SameSite=Lax; Max-Age=600\r\n" +
        "Location: ${target.toASCIIString()}\r\n" +
        "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n" +
        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
    return ServerSocketChannel.open().use { listener ->
        withContext(Dispatchers.IO) { listener.bind(InetSocketAddress("127.0.0.1", 0), 4) }
        val host = "127.0.0.1:${listener.socket().localPort}"
        val path = "/${UUID.randomUUID()}"
        open("http://$host$path")
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(30_000) { listener.serveOnce(host, path, response, delivered) } == true
        }
    }
}

// Interrupting blocking NIO closes the channel, including on screen disposal.
private suspend fun ServerSocketChannel.serveOnce(host: String, path: String, response: ByteArray, delivered: () -> Unit): Boolean {
    while (isOpen) {
        val client = try {
            runInterruptible { accept() }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw error
        }
        client.use {
            val sent = withTimeoutOrNull(3_000) {
                try {
                    runInterruptible {
                        if (!client.isBrowserRequest(host, path)) return@runInterruptible false
                        close()
                        client.socket().getOutputStream().write(response)
                        delivered()
                        true
                    }
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    false
                }
            }
            if (sent == true) return true
        }
    }
    return false
}

private fun SocketChannel.isBrowserRequest(host: String, path: String): Boolean {
    val input = socket().getInputStream().buffered()
    val header = StringBuilder()
    while (header.length < 16_384) {
        val byte = input.read()
        if (byte < 0) return false
        header.append(byte.toChar())
        if (byte == 10 && header.endsWith("\r\n\r\n")) {
            val lines = header.split("\r\n")
            if (lines.first() != "GET $path HTTP/1.1") return false
            val authority = lines.singleOrNull { it.startsWith("Host:", ignoreCase = true) }
            return authority?.substringAfter(':')?.trim() == host
        }
    }
    return false
}

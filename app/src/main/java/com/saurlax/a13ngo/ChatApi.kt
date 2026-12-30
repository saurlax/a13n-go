package com.saurlax.a13ngo

import android.net.Uri
import com.saurlax.a13ngo.ui.workspace.MobileModel
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.saurlax.a13ngo.hui.HuiEndpoint
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal val remoteChatSocket = okhttp3.OkHttpClient.Builder().followRedirects(false).build()
internal val localChatSocket = remoteChatSocket.newBuilder().proxy(Proxy.NO_PROXY).build()

internal class ChatRequestException(val status: Int? = null) : IOException()

internal class ChatApi(val endpoint: HuiEndpoint) {
    constructor(address: Uri) : this(HuiEndpoint.fromLoginUrl(address.toString()))

    val origin = endpoint.origin
    private val local = endpoint.origin.startsWith("http://")
    private val key = endpoint.apiKey

    fun mobileSocketRequest(): Request {
        check(local)
        return Request.Builder()
            .url("$origin/api/apps/a13n-go/live")
            .header("Origin", origin)
            .build()
    }

    fun socketAuth(): String = JSONObject().put("api_key", key ?: JSONObject.NULL).toString()

    suspend fun mobileModels(): List<MobileModel> =
        JSONArray(response("/api/apps/a13n-go/models", null, "GET")).objects().map {
            MobileModel(it.getString("id"), it.getString("name"))
        }

    suspend fun response(path: String, body: JSONObject?, method: String): String = withContext(Dispatchers.IO) {
        connection(path, method, "application/json", write = { connection ->
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }) { connection -> connection.inputStream.bufferedReader().use { it.readText() } }
    }

    fun <T> connection(
        path: String,
        method: String,
        accept: String,
        write: (HttpURLConnection) -> Unit = {},
        read: (HttpURLConnection) -> T,
    ): T {
        val url = URL(origin + path)
        val connection = (if (local) url.openConnection(Proxy.NO_PROXY) else url.openConnection()) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.connectTimeout = 5000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", accept)
            if (key != null) connection.setRequestProperty("Authorization", "Bearer $key")
            write(connection)
            val status = connection.responseCode
            if (status !in 200..299) throw ChatRequestException(status)
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it) }

internal data class ChatIssue(val label: Int, val status: Int? = null)

internal suspend fun chatRequest(onError: (ChatIssue) -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (error: ChatRequestException) {
        val status = error.status
        if (status == 401 || status == 403) onError(ChatIssue(R.string.chat_access_denied))
        else onError(ChatIssue(R.string.chat_request_failed, status))
    } catch (_: SSLHandshakeException) {
        onError(ChatIssue(R.string.workspace_tls))
    } catch (_: IOException) {
        onError(ChatIssue(R.string.workspace_unavailable))
    } catch (_: JSONException) {
        onError(ChatIssue(R.string.chat_response_invalid))
    }
}

@Composable
internal fun ChatIssueText(issue: ChatIssue, modifier: Modifier = Modifier) {
    val text = if (issue.status == null) stringResource(issue.label)
    else stringResource(R.string.chat_http_error, issue.status)
    Text(text, modifier, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

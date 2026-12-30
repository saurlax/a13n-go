package com.saurlax.a13ngo.desktop

import com.saurlax.a13ngo.hui.HuiClient
import com.saurlax.a13ngo.hui.HuiEndpoint
import com.saurlax.a13ngo.ui.ChatFile
import com.saurlax.a13ngo.ui.HuiWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.net.URI

internal fun desktopWorkspace(endpoint: HuiEndpoint): HuiWorkspace {
    val client = HuiClient(endpoint)
    fun browse(url: String) = Desktop.getDesktop().browse(URI(url))
    return HuiWorkspace(endpoint, { path ->
        val fragment = URI(endpoint.browserUrl).rawFragment
        browse(endpoint.origin + path + fragment?.let { "#$it" }.orEmpty())
    }, picker = {
        val dialog = FileDialog(null as Frame?, "Add attachment", FileDialog.LOAD)
        val file = try {
            dialog.isVisible = true
            dialog.files.firstOrNull()
        } finally {
            dialog.dispose()
        }
        file?.let {
            val bytes = withContext(Dispatchers.IO) {
                val limit = 10 * 1024 * 1024
                it.inputStream().use { stream -> stream.readNBytes(limit + 1) }.also { data ->
                    require(data.isNotEmpty() && data.size <= limit) { "Choose a nonempty file up to 10 MiB." }
                }
            }
            ChatFile(it.name, bytes.size) { id -> client.upload(id, it.name, bytes) }
        }
    })
}

package com.saurlax.a13ngo

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.saurlax.a13ngo.LocalRuntime.Stage
import java.io.IOException
import java.net.URI
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private sealed interface Screen {
        data object Home : Screen
        data object Remote : Screen
        data class Starting(val stage: Stage) : Screen
        data class StartupFailed(val details: String?) : Screen
        data class Workspace(val address: Uri, val local: Boolean) : Screen
    }

    private var screen: Screen by mutableStateOf(Screen.Home)
    private var runtime: LocalRuntime? = null
    private var browser: WebView? = null
    private var webIssue: Int? by mutableStateOf(null)
    private var webLoading by mutableStateOf(false)
    private var webRefreshing by mutableStateOf(false)
    private var webAttempt by mutableIntStateOf(0)
    private var confirmStop by mutableStateOf(false)
    private var remoteLink by mutableStateOf("")
    private var remoteKey by mutableStateOf("")
    private var invalidLink by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(clear, clear),
            navigationBarStyle = SystemBarStyle.light(clear, clear),
        )
        setContent {
            GoTheme {
                BackHandler(enabled = screen != Screen.Home) {
                    if (screen is Screen.Workspace && webIssue == null && browser?.canGoBack() == true) {
                        browser?.goBack()
                    } else {
                        goBack()
                    }
                }
                val current = screen
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .safeDrawingPadding().imePadding()
                ) {
                    when (current) {
                        Screen.Home -> WorkspaceChooser(::startLocal) {
                            invalidLink = false
                            screen = Screen.Remote
                        }
                        Screen.Remote -> {
                            GoHeader(R.string.remote_title, ::goBack)
                            RemoteConnection(
                                link = remoteLink,
                                accessKey = remoteKey,
                                invalid = invalidLink,
                                onLinkChange = {
                                    remoteLink = it
                                    invalidLink = false
                                },
                                onKeyChange = { remoteKey = it },
                                onConnect = ::connectRemote,
                            )
                        }
                        is Screen.Starting -> Box(Modifier.fillMaxSize()) {
                            WorkspaceStatus(current.stage.label, current.stage.progress / 100f)
                            GoHeader(R.string.local_title, ::goBack)
                        }
                        is Screen.StartupFailed -> {
                            GoHeader(R.string.local_title, ::goBack)
                            WorkspaceStatus(R.string.local_failed, details = current.details, retry = ::startLocal)
                        }
                        is Screen.Workspace -> {
                            GoHeader(if (current.local) R.string.local_title else R.string.remote_title, ::goBack)
                            Box(Modifier.weight(1f)) {
                                key(current, webAttempt) {
                                    AndroidView(
                                        factory = { openBrowser(current) },
                                        modifier = Modifier.fillMaxSize(),
                                        onRelease = { view ->
                                            if (browser === view) browser = null
                                            view.destroy()
                                        },
                                    )
                                }
                                val issue = webIssue
                                if (issue != null) WorkspaceStatus(issue, retry = ::retryWorkspace)
                                else if (webLoading) WorkspaceStatus(R.string.opening, progress = null, busy = true)
                                else if (webRefreshing) AnimatedGoLogo(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(36.dp))
                            }
                        }
                    }
                }
                if (confirmStop) AlertDialog(
                    onDismissRequest = { confirmStop = false },
                    title = { Text(stringResource(R.string.local_stop_title)) },
                    text = { Text(stringResource(R.string.local_stop_description)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmStop = false
                            stopLocal()
                            screen = Screen.Home
                        }) { Text(stringResource(R.string.local_stop)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmStop = false }) { Text(stringResource(android.R.string.cancel)) }
                    },
                )
            }
        }
    }

    private fun goBack() {
        val current = screen
        when {
            current is Screen.Workspace && current.local -> confirmStop = true
            current is Screen.Workspace -> screen = Screen.Remote
            current is Screen.Remote -> {
                remoteLink = ""
                remoteKey = ""
                screen = Screen.Home
            }
            current is Screen.Starting -> {
                stopLocal()
                screen = Screen.Home
            }
            else -> screen = Screen.Home
        }
    }

    private fun startLocal() {
        if (runtime != null) return
        val local = LocalRuntime(this)
        runtime = local
        screen = Screen.Starting(Stage.PREPARING)
        worker.execute {
            try {
                local.run(
                    progress = { stage ->
                        runOnUiThread {
                            val current = screen as? Screen.Starting
                            if (runtime === local && current != null && stage.progress > current.stage.progress) {
                                screen = Screen.Starting(stage)
                            }
                        }
                    },
                    ready = { url ->
                        runOnUiThread {
                            if (runtime === local && !isFinishing) showWorkspace(Uri.parse(url), local = true)
                        }
                    },
                )
            } catch (error: IOException) {
                runOnUiThread {
                    if (runtime === local && !isFinishing) {
                        stopLocal()
                        screen = Screen.StartupFailed(error.message)
                    }
                }
            }
        }
    }

    private fun stopLocal() {
        val local = runtime
        runtime = null
        local?.stop()
    }

    private fun connectRemote() {
        val entered = try {
            URI(remoteLink.trim())
        } catch (_: java.net.URISyntaxException) {
            null
        }
        if (entered == null || !entered.scheme.equals("https", ignoreCase = true) ||
            entered.host.isNullOrBlank() || entered.userInfo != null || entered.port !in -1..65535 || entered.port == 0
        ) {
            invalidLink = true
            return
        }
        val address = Uri.parse(entered.toASCIIString()).normalizeScheme()
        val login = if (remoteKey.isBlank()) address else address.buildUpon()
            .encodedFragment("api_key=${Uri.encode(remoteKey)}")
            .build()
        showWorkspace(login, local = false)
    }

    private fun showWorkspace(address: Uri, local: Boolean) {
        webIssue = null
        webLoading = true
        webRefreshing = false
        screen = Screen.Workspace(address, local)
    }

    private fun retryWorkspace() {
        webIssue = null
        webLoading = true
        webRefreshing = false
        webAttempt++
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openBrowser(workspace: Screen.Workspace): WebView {
        val origin = workspace.address
        val view = RefreshableWebView(
            context = this,
            canRefresh = { screen == workspace && !webLoading && !webRefreshing && webIssue == null },
            refresh = {
                webRefreshing = true
                browser?.reload()
            },
        )
        browser = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView, url: String) {
                if (browser === view && screen == workspace) {
                    webLoading = false
                    webRefreshing = false
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                val outsideOrigin = url.scheme != origin.scheme || !url.host.equals(origin.host, ignoreCase = true) ||
                    url.effectivePort() != origin.effectivePort() || url.userInfo != null
                if (outsideOrigin && request.isForMainFrame && webLoading && browser === view && screen == workspace) {
                    webIssue = R.string.workspace_redirect
                }
                return outsideOrigin
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && browser === view && screen == workspace) {
                    webRefreshing = false
                    webIssue = if (error.errorCode == ERROR_FAILED_SSL_HANDSHAKE) R.string.workspace_tls
                    else R.string.workspace_unavailable
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && browser === view && screen == workspace) {
                    webRefreshing = false
                    webIssue = R.string.workspace_server_error
                }
            }
        }
        view.loadUrl(origin.toString())
        return view
    }

    private fun Uri.effectivePort(): Int = if (port != -1) port else if (scheme == "https") 443 else 80

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        runtime?.onScreenPermission(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        runtime?.onVoicePermission(requestCode)
    }

    override fun onDestroy() {
        stopLocal()
        super.onDestroy()
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}

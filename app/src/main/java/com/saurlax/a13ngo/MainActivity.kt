package com.saurlax.a13ngo

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.WindowInsets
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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.saurlax.a13ngo.LocalRuntime.Stage
import java.io.IOException
import java.net.URI
import okhttp3.HttpUrl
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private sealed interface Screen {
        data object Home : Screen
        data object Remote : Screen
        data class Starting(val stage: Stage) : Screen
        data class Downloads(val progress: RuntimeProgress, val running: Boolean) : Screen
        data class StartupFailed(val details: String?) : Screen
        data class Workspace(val address: Uri, val local: Boolean) : Screen
    }

    private var screen: Screen by mutableStateOf(Screen.Home)
    private var runtime: LocalRuntime? = null
    private val plan by lazy { runtimePlan() }
    private var browser: WebView? = null
    private var nativeChat = NativeChatState()
    private val shares = IncomingShares()
    private var webAddress: Uri? by mutableStateOf(null)
    private var webIssue: Int? by mutableStateOf(null)
    private var webLoading by mutableStateOf(false)
    private var webRefreshing by mutableStateOf(false)
    private var webAttempt by mutableIntStateOf(0)
    private var confirmStop by mutableStateOf(false)
    private var remoteLink by mutableStateOf("")
    private var remoteKey by mutableStateOf("")
    private var invalidLink by mutableStateOf(false)
    private var localReady by mutableStateOf(false)
    private var autoLaunchLocal by mutableStateOf(false)
    private var recentLinks by mutableStateOf(emptyList<String>())
    private var appearance by mutableStateOf(NativeAppearance.System)
    private lateinit var modeGesture: GestureDetector
    private var doubleTapAtTop = false
    private var switchOnTouchUp = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shares.receive(this, intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shares.receive(this, intent)
        val preferences = getPreferences(MODE_PRIVATE)
        appearance = NativeAppearance.entries.firstOrNull { it.name == preferences.getString("native_appearance", null) }
            ?: NativeAppearance.System
        autoLaunchLocal = preferences.getBoolean("auto_launch_local", false)
        recentLinks = preferences.getString("recent_remotes", null)
            ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        worker.execute {
            val installed = LocalRuntime.isInstalled(this, plan)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    localReady = installed
                    if (installed && autoLaunchLocal && savedInstanceState == null && screen == Screen.Home) {
                        startLocal()
                    }
                }
            }
        }
        modeGesture = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent) = true

            override fun onDoubleTap(event: MotionEvent): Boolean {
                doubleTapAtTop = isWebTitleArea(event)
                return doubleTapAtTop
            }

            override fun onDoubleTapEvent(event: MotionEvent): Boolean {
                doubleTapAtTop = doubleTapAtTop && isWebTitleArea(event)
                if (event.actionMasked == MotionEvent.ACTION_UP) switchOnTouchUp = doubleTapAtTop
                return doubleTapAtTop
            }
        })
        modeGesture.setIsLongpressEnabled(false)
        setContent {
            GoTheme {
                val native = screen is Screen.Workspace && webAddress == null
                val dark = native && when (appearance) {
                    NativeAppearance.System -> isSystemInDarkTheme()
                    NativeAppearance.Light -> false
                    NativeAppearance.Dark -> true
                }
                LaunchedEffect(dark) {
                    val clear = android.graphics.Color.TRANSPARENT
                    val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                BackHandler(enabled = screen != Screen.Home, onBack = ::backFromCurrentScreen)
                val current = screen
                Column(
                    Modifier.fillMaxSize().background(
                        when {
                            native -> nativeChatBackground(dark)
                            webAddress != null -> Color.White
                            else -> MaterialTheme.colorScheme.background
                        },
                    ).safeDrawingPadding().imePadding()
                ) {
                    when (current) {
                        Screen.Home -> WorkspaceChooser(
                            localReady = localReady,
                            autoLaunch = autoLaunchLocal,
                            onAutoLaunchChange = { enabled ->
                                autoLaunchLocal = enabled
                                preferences.edit().putBoolean("auto_launch_local", enabled).apply()
                            },
                            onLocal = { startLocal() },
                            onRemote = {
                                invalidLink = false
                                screen = Screen.Remote
                            },
                        )
                        Screen.Remote -> {
                            GoHeader(R.string.remote_title, ::goBack)
                            RemoteConnection(
                                link = remoteLink,
                                accessKey = remoteKey,
                                invalid = invalidLink,
                                recentLinks = recentLinks,
                                onLinkChange = {
                                    remoteLink = it
                                    invalidLink = false
                                },
                                onKeyChange = { remoteKey = it },
                                onConnect = ::connectRemote,
                            )
                        }
                        is Screen.Downloads -> {
                            GoHeader(R.string.runtime_title, ::goBack)
                            RuntimeSources(current.progress, current.running, pause = {
                                stopLocal()
                                startLocal()
                            }) { url -> startLocal(url, current.progress.copy(error = null)) }
                        }
                        is Screen.Starting -> Box(Modifier.fillMaxSize()) {
                            WorkspaceStatus(current.stage.label, current.stage.progress / 100f)
                            GoHeader(R.string.local_title, ::goBack)
                        }
                        is Screen.StartupFailed -> {
                            GoHeader(R.string.local_title, ::goBack)
                            WorkspaceStatus(R.string.local_failed, details = current.details, retry = { startLocal() })
                        }
                        is Screen.Workspace -> {
                            val api = remember(current.address) { ChatApi(current.address) }
                            val label = if (current.local) stringResource(R.string.chat_on_phone) else current.address.authority.orEmpty()
                            var notice by remember(api) { mutableStateOf<ChatThread?>(null) }
                            SessionNotices(api) { notice = it }
                            val target = notice
                            if (target != null && !nativeChat.writing && !nativeChat.changingModel && !nativeChat.publishingSetup) {
                                val open = {
                                    webAddress = null
                                    nativeChat.openNotice(target)
                                    notice = null
                                }
                                if (nativeChat.selected?.id != target.id && nativeChat.hasDraft) {
                                    AlertDialog(
                                        onDismissRequest = { notice = null },
                                        title = { Text(stringResource(R.string.workspace_discard_draft)) },
                                        confirmButton = { TextButton(onClick = open) { Text(stringResource(R.string.inbox_open_thread)) } },
                                        dismissButton = { TextButton(onClick = { notice = null }) { Text(stringResource(android.R.string.cancel)) } },
                                    )
                                } else LaunchedEffect(target) { open() }
                            } else if (!nativeChat.publishingSetup) shares.Confirm(nativeChat, label) {
                                // Reset stale reads without adopting a different thread from the browser.
                                if (webAddress != null) {
                                    nativeChat.returnFromWeb()
                                    webAddress = null
                                }
                            }
                            val web = webAddress
                            if (web == null) {
                                NativeChat(
                                    api, nativeChat, current.local,
                                    workspaceLabel = label,
                                    dark = dark,
                                    appearance = appearance,
                                    onAppearanceChange = { choice ->
                                        appearance = choice
                                        preferences.edit().putString("native_appearance", choice.name).apply()
                                    },
                                    openWeb = { path -> showWeb(current.address, path) },
                                    leave = ::goBack,
                                )
                            } else {
                                WorkspaceWeb(current, web)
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

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (webAddress == null) return super.dispatchTouchEvent(event)
        modeGesture.onTouchEvent(event)
        if (!switchOnTouchUp) return super.dispatchTouchEvent(event)
        switchOnTouchUp = false

        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
        showNativeChat()
        return true
    }

    private fun isWebTitleArea(event: MotionEvent): Boolean {
        // Observe the WebView's title area so single taps and drags still
        // reach the page, including its own navigation controls.
        val decor = window.decorView
        val top = decor.rootWindowInsets
            ?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
        val bottom = top + 48 * resources.displayMetrics.density
        return event.y >= top && event.y < bottom && event.x in decor.width * 0.12f..decor.width * 0.65f
    }

    @Composable
    private fun WorkspaceWeb(workspace: Screen.Workspace, address: Uri) {
        Box(Modifier.fillMaxSize()) {
            key(workspace, address, webAttempt) {
                AndroidView(
                    factory = { openBrowser(workspace, address) },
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

    private fun showWeb(address: Uri, path: String?) {
        webIssue = null
        webLoading = true
        webRefreshing = false
        webAddress = if (path == null) address else address.buildUpon()
            .encodedPath(path.substringBefore('?'))
            .encodedQuery(path.substringAfter('?', "").ifEmpty { null })
            .build()
    }

    private fun showNativeChat() {
        browser?.url?.let { Uri.parse(it).chatThread() }?.let(nativeChat::select)
        nativeChat.returnFromWeb()
        webAddress = null
    }

    private fun backFromCurrentScreen() {
        when {
            webAddress != null && webIssue == null && browser?.canGoBack() == true -> browser?.goBack()
            webAddress != null -> showNativeChat()
            else -> goBack()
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
            current is Screen.Starting || current is Screen.Downloads -> {
                stopLocal()
                screen = Screen.Home
            }
            else -> screen = Screen.Home
        }
    }

    private fun startLocal(source: HttpUrl? = null, previous: RuntimeProgress? = null) {
        if (runtime != null) return
        val local = LocalRuntime(this)
        runtime = local
        screen = if (previous == null) Screen.Starting(Stage.PREPARING) else Screen.Downloads(previous, true)
        worker.execute {
            try {
                val installed = local.installer.prepare(plan, source) { progress ->
                    runOnUiThread {
                        if (runtime === local) {
                            val running = source != null && progress.error == null
                            if (!running) stopLocal()
                            screen = Screen.Downloads(progress, running)
                        }
                    }
                }
                if (!installed) return@execute
                runOnUiThread { if (runtime === local) screen = Screen.Starting(Stage.CHECKING) }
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
                            if (runtime === local && !isFinishing) {
                                localReady = true
                                showWorkspace(Uri.parse(url), local = true)
                            }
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
        val canonical = address.toString()
        val updated = (listOf(canonical) + recentLinks.filterNot { it == canonical }).take(5)
        recentLinks = updated
        getPreferences(MODE_PRIVATE).edit().putString("recent_remotes", updated.joinToString("\n")).apply()
        val login = if (remoteKey.isBlank()) address else address.buildUpon()
            .encodedFragment("api_key=${Uri.encode(remoteKey)}")
            .build()
        showWorkspace(login, local = false)
    }

    private fun showWorkspace(address: Uri, local: Boolean) {
        webIssue = null
        webLoading = true
        webRefreshing = false
        webAddress = null
        nativeChat.clearAttachments()
        nativeChat = NativeChatState().apply { select(address.chatThread()) }
        screen = Screen.Workspace(address, local)
    }

    private fun retryWorkspace() {
        webIssue = null
        webLoading = true
        webRefreshing = false
        webAttempt++
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openBrowser(workspace: Screen.Workspace, origin: Uri): WebView {
        val view = RefreshableWebView(
            context = this,
            canRefresh = { screen == workspace && webAddress != null && !webLoading && !webRefreshing && webIssue == null },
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
                val outsideOrigin = !url.isSameOriginAs(origin)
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

    private fun Uri.chatThread(): ChatThread? {
        val segments = pathSegments
        return if (segments.size == 2 && segments[0] == "threads") ChatThread(segments[1], null) else null
    }

    private fun Uri.isSameOriginAs(origin: Uri): Boolean =
        scheme == origin.scheme && host.equals(origin.host, ignoreCase = true) &&
            effectivePort() == origin.effectivePort() && userInfo == null

    private fun Uri.effectivePort(): Int = if (port != -1) port else if (scheme == "https") 443 else 80

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        runtime?.onScreenPermission(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        runtime?.onMobilePermission(requestCode)
    }

    override fun onDestroy() {
        nativeChat.clearAttachments()
        stopLocal()
        super.onDestroy()
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}

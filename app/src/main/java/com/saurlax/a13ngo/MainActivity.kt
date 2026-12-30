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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.saurlax.a13ngo.hui.HuiEndpoint
import com.saurlax.a13ngo.ui.A13nGoTheme
import com.saurlax.a13ngo.ui.ChatThread
import com.saurlax.a13ngo.ui.ConfirmStopWorkspace
import com.saurlax.a13ngo.ui.HuiWorkspace
import com.saurlax.a13ngo.ui.RemoteConnection
import com.saurlax.a13ngo.ui.WorkspaceChooser
import com.saurlax.a13ngo.ui.WorkspaceHeaderTitle
import com.saurlax.a13ngo.ui.WorkspaceStatus
import com.saurlax.a13ngo.ui.WorkspaceUi
import com.saurlax.a13ngo.ui.a13nGoColors
import com.saurlax.a13ngo.ui.rememberChatSession
import com.saurlax.a13ngo.ui.workspace.LocalWorkspaceHost
import com.saurlax.a13ngo.ui.workspace.NativeAppearance
import com.saurlax.a13ngo.ui.workspace.WorkspaceHost
import java.io.IOException
import java.net.URI
import java.util.concurrent.Executors
import okhttp3.HttpUrl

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
    private var returnedThread by mutableStateOf<ChatThread?>(null)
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
            A13nGoTheme {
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
                            native -> a13nGoColors(dark).background
                            webAddress != null -> Color.White
                            else -> MaterialTheme.colorScheme.background
                        },
                    ).safeDrawingPadding().imePadding()
                ) {
                    when (current) {
                        Screen.Home -> WorkspaceChooser({ startLocal() }) {
                            invalidLink = false
                            screen = Screen.Remote
                        }
                        Screen.Remote -> {
                            WorkspaceHeaderTitle(stringResource(R.string.remote_title), ::goBack)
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
                        is Screen.Downloads -> {
                            WorkspaceHeaderTitle(stringResource(R.string.runtime_title), ::goBack)
                            RuntimeSources(current.progress, current.running, pause = {
                                stopLocal()
                                startLocal()
                            }) { url -> startLocal(url, current.progress.copy(error = null)) }
                        }
                        is Screen.Starting -> Box(Modifier.fillMaxSize()) {
                            WorkspaceStatus(stringResource(current.stage.label), current.stage.progress / 100f, logo = { AnimatedGoLogo(it) })
                            WorkspaceHeaderTitle(stringResource(R.string.local_title), ::goBack)
                        }
                        is Screen.StartupFailed -> {
                            WorkspaceHeaderTitle(stringResource(R.string.local_title), ::goBack)
                            WorkspaceStatus(stringResource(R.string.local_failed), details = current.details, retry = { startLocal() })
                        }
                        is Screen.Workspace -> {
                            val api = remember(current.address) { ChatApi(current.address) }
                            val label = if (current.local) stringResource(R.string.chat_on_phone) else current.address.authority.orEmpty()
                            val shared = remember(api) {
                                HuiWorkspace(api.endpoint, { showWeb(current.address, it) }, attachments = { append, writing ->
                                        AndroidAttachments(api, append, writing)
                                    })
                            }
                            val session = rememberChatSession(shared, current.address.chatThread(), appearance)
                            var notice by remember(api) { mutableStateOf<ChatThread?>(null) }
                            SessionNotices(api) { notice = it }
                            LaunchedEffect(notice, returnedThread, session.busy) {
                                if (!session.busy) {
                                    val target = notice ?: returnedThread
                                    if (target != null) {
                                        webAddress = null
                                        session.open(target)
                                        notice = null
                                        returnedThread = null
                                    }
                                }
                            }
                            if (!session.busy) shares.Confirm(session, label) {
                                webAddress = null
                                session.open(session.selected)
                            }
                            val web = webAddress
                            if (web != null) WorkspaceWeb(current, web)
                            else {
                                val host = WorkspaceHost(
                                    notifications = { NativeNotifications(api) },
                                    mobile = if (current.local) ({ openModels -> NativeMobilePage(api, openModels) }) else null,
                                    leave = ::goBack,
                                    saveRealtimeModel = if (current.local) ({ id ->
                                        getSharedPreferences("live_mobile", MODE_PRIVATE).edit().putString("model_id", id).apply()
                                    }) else null,
                                    appearanceChanged = { choice ->
                                        appearance = choice
                                        preferences.edit().putString("native_appearance", choice.name).apply()
                                    },
                                )
                                CompositionLocalProvider(LocalWorkspaceHost provides host) {
                                    WorkspaceUi(session, label, Modifier.fillMaxSize(), keyboardSend = false)
                                }
                            }
                        }
                    }
                }
                if (confirmStop) ConfirmStopWorkspace(dismiss = { confirmStop = false }) {
                    confirmStop = false
                    stopLocal()
                    screen = Screen.Home
                }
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
            if (issue != null) WorkspaceStatus(stringResource(issue), retry = ::retryWorkspace)
            else if (webLoading) WorkspaceStatus(stringResource(R.string.opening), progress = null, busy = true, logo = { AnimatedGoLogo(it) })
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
        returnedThread = browser?.url?.let { Uri.parse(it).chatThread() }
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
                    ready = { endpoint: HuiEndpoint ->
                        runOnUiThread {
                            if (runtime === local && !isFinishing) showWorkspace(Uri.parse(endpoint.browserUrl), local = true)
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
        webAddress = null
        returnedThread = null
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
        stopLocal()
        super.onDestroy()
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}

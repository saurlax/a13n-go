package com.saurlax.a13ngo

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.saurlax.a13ngo.LocalRuntime.Stage
import java.io.IOException
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val runtime by lazy { LocalRuntime(this) }
    private var browser: WebView? = null

    private lateinit var content: FrameLayout
    private lateinit var startup: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        }
        content = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                )
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                WindowInsets.CONSUMED
            }
        }
        startup = layoutInflater.inflate(R.layout.startup, content, false)
        startup.setBackgroundColor(android.graphics.Color.WHITE)
        content.addView(startup)
        setContentView(content)
        val output = startup.findViewById<TextView>(R.id.status)
        val progress = startup.findViewById<ProgressBar>(R.id.progress)
        val retry = startup.findViewById<Button>(R.id.retry)
        retry.setOnClickListener {
            retry.visibility = View.GONE
            progress.visibility = View.VISIBLE
            progress.progress = Stage.PREPARING.progress
            output.setText(Stage.PREPARING.label)
            worker.execute {
                try {
                    runtime.run(
                        progress = { stage ->
                            runOnUiThread {
                                if (stage.progress > progress.progress) {
                                    output.setText(stage.label)
                                    progress.setProgress(stage.progress, true)
                                }
                            }
                        },
                        ready = { url ->
                            runOnUiThread {
                                if (!isDestroyed && !isFinishing) showLocalUI(url)
                            }
                        },
                    )
                } catch (error: IOException) {
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing) {
                            removeBrowser()
                            startup.visibility = View.VISIBLE
                            progress.visibility = View.GONE
                            output.text = error.message
                            retry.visibility = View.VISIBLE
                        }
                    }
                }
            }
        }
        retry.performClick()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showLocalUI(url: String) {
        val origin = android.net.Uri.parse(url)
        val view = WebView(this)
        browser = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView, url: String) {
                if (browser === view) startup.visibility = View.GONE
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != origin.scheme || request.url.authority != origin.authority
        }
        content.addView(view, 0)
        Log.i("A13nGo", "HUI authenticated on port ${origin.port}")
        view.loadUrl(url)
    }

    private fun removeBrowser() {
        browser?.let {
            content.removeView(it)
            it.destroy()
        }
        browser = null
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        runtime.onScreenPermission(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        runtime.onVoicePermission(code)
    }

    override fun onDestroy() {
        runtime.stop()
        removeBrowser()
        super.onDestroy()
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}

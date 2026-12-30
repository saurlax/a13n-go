package com.saurlax.a13ngo.desktop

import javafx.application.Platform
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.web.WebView

class JavaFxBrowser {
    val panel = JFXPanel()
    private var loadedUrl: String? = null

    fun load(url: String) {
        if (loadedUrl == url) return
        loadedUrl = url
        Platform.runLater {
            val view = WebView()
            view.engine.load(url)
            panel.scene = Scene(view)
        }
    }

    fun dispose() {
        Platform.runLater { panel.scene = null }
    }
}

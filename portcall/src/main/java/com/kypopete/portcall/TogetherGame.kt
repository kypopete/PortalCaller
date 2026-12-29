package com.kypopete.portcall

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.kypopete.common.Ui
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * A game played during a call. It's the same web page the phone uses (server/public/together), bundled
 * into the app. It can only load its own files, and only talks to its twin through [send] and [receive].
 */
@SuppressLint("SetJavaScriptEnabled")
class TogetherGame(context: Context, id: String, about: Map<String, String>, private val send: (String) -> Unit) {

    private val main = Handler(Looper.getMainLooper())

    val hint = Ui.text(context, 14f, Ui.MUTED).apply {
        text = "OK turns over a card. Back stops the game."
        gravity = Gravity.CENTER
    }

    val view = WebView(context).apply {
        isFocusable = false // Buttons are passed in by the call screen.
        setBackgroundColor(Ui.INK)
        settings.javaScriptEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        addJavascriptInterface(Bridge(), "PortBridge")
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = serve(context, request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        val address = Uri.parse("https://$HOST/$id/index.html").buildUpon()
        about.forEach { (name, value) -> address.appendQueryParameter(name, value) }
        loadUrl(address.build().toString())
    }

    fun receive(text: String) =
        view.evaluateJavascript("window.received && received(${JSONObject.quote(text)})", null)

    private inner class Bridge {
        /** Called by the page, on one of its own threads. */
        @JavascriptInterface
        fun send(text: String) { main.post { this@TogetherGame.send(text) } }
    }

    companion object {
        const val PAIR_UP = "pair-up"
        private const val HOST = "together.portcall.invalid" // Never on the internet
        private val TYPES = mapOf("html" to "text/html", "js" to "text/javascript", "css" to "text/css")

        fun serve(context: Context, address: Uri): WebResourceResponse {
            val path = address.path.orEmpty().trimStart('/')
            val type = TYPES[path.substringAfterLast('.')]
            val file = if (address.host == HOST && type != null) runCatching { context.assets.open(path) }.getOrNull() else null
            return if (file != null) WebResourceResponse(type, "utf-8", file)
            else WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
    }
}

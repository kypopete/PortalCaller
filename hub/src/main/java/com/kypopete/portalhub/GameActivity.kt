package com.kypopete.portalhub

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.kypopete.common.Item
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Plays a downloaded web game full screen, offline. The remote and gamepads arrive in the page as
 * ordinary keyboard events: arrow keys, Enter for OK or A, and Space for X. Back always leaves.
 */
class GameActivity : Activity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ID)
        val dir = intent.getStringExtra(EXTRA_DIR)?.let(::File)
        if (id == null || dir == null || !dir.isDirectory) return finish()

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val host = "$id.portalhub.invalid" // Never on the internet; gives each game its own saved data.
        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                if (request.url.host == host) serve(dir, request.url.path.orEmpty()) else null

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.host != host
        }
        setContentView(web)
        web.loadUrl("https://$host/index.html")
        web.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = KEYS[event.keyCode] ?: return super.dispatchKeyEvent(event)
        val type = if (event.action == KeyEvent.ACTION_DOWN) "keydown" else "keyup"
        web.evaluateJavascript(
            "(function(){var e=new KeyboardEvent('$type',{key:'${key.name}',code:'${key.code}'," +
                "repeat:${event.repeatCount > 0},bubbles:true,cancelable:true});" +
                "Object.defineProperty(e,'keyCode',{value:${key.legacy}});" +
                "(document.activeElement||document).dispatchEvent(e)})()",
            null,
        )
        return true
    }

    override fun onPause() {
        super.onPause()
        if (::web.isInitialized) web.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    private class Key(val name: String, val code: String, val legacy: Int)

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_DIR = "dir"

        fun intent(context: Context, item: Item, dir: File): Intent =
            Intent(context, GameActivity::class.java).putExtra(EXTRA_ID, item.id).putExtra(EXTRA_DIR, dir.path)

        private val ENTER = Key("Enter", "Enter", 13)
        private val KEYS = mapOf(
            KeyEvent.KEYCODE_DPAD_LEFT to Key("ArrowLeft", "ArrowLeft", 37),
            KeyEvent.KEYCODE_DPAD_UP to Key("ArrowUp", "ArrowUp", 38),
            KeyEvent.KEYCODE_DPAD_RIGHT to Key("ArrowRight", "ArrowRight", 39),
            KeyEvent.KEYCODE_DPAD_DOWN to Key("ArrowDown", "ArrowDown", 40),
            KeyEvent.KEYCODE_DPAD_CENTER to ENTER,
            KeyEvent.KEYCODE_ENTER to ENTER,
            KeyEvent.KEYCODE_BUTTON_A to ENTER,
            KeyEvent.KEYCODE_BUTTON_X to Key(" ", "Space", 32),
        )

        private val TYPES = mapOf(
            "html" to "text/html", "js" to "text/javascript", "mjs" to "text/javascript",
            "css" to "text/css", "json" to "application/json", "wasm" to "application/wasm",
            "png" to "image/png", "jpg" to "image/jpeg", "webp" to "image/webp", "svg" to "image/svg+xml",
            "mp3" to "audio/mpeg", "ogg" to "audio/ogg", "wav" to "audio/wav",
            "glb" to "model/gltf-binary", "woff2" to "font/woff2",
        )

        fun serve(dir: File, path: String): WebResourceResponse {
            val file = File(dir, path.trimStart('/').ifEmpty { "index.html" })
            val inside = file.canonicalPath.startsWith(dir.canonicalPath + File.separator)
            if (!inside || !file.isFile) {
                return WebResourceResponse(
                    "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)),
                )
            }
            val type = TYPES[file.extension.lowercase()] ?: "application/octet-stream"
            val text = type.startsWith("text/") || type == "application/json"
            return WebResourceResponse(type, if (text) "utf-8" else null, file.inputStream())
        }
    }
}

package com.kypopete.portcall

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.kypopete.common.Ui
import com.kypopete.portcall.InviteActivity.Companion.below
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import kotlin.concurrent.thread

/** A big letter grid for the remote. Used for your name, and for invite codes, which the camera can also read. */
class TypeActivity : Activity() {

    private val app get() = application as PortCallApp
    private val forCode by lazy { intent.getBooleanExtra(CODE, false) }
    private var typed = ""
    private var sending = false
    private lateinit var entry: TextView
    private lateinit var note: TextView
    private var scanner: Scanner? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!forCode) typed = app.contacts.name
        entry = Ui.text(this, 40f, Ui.GOLD, bold = true).apply { letterSpacing = if (forCode) .14f else 0f }
        note = Ui.text(this, 16f, Ui.MUTED).apply {
            text = if (forCode) "Hold the invite up to the camera, or type it here." else "It’s shown when you call someone."
        }
        val side = InviteActivity.column(this).apply {
            addView(Ui.text(context, 36f, Ui.PAPER, bold = true).apply { text = if (forCode) "Enter a code" else "What’s your name?" })
            addView(note, LinearLayout.LayoutParams(Ui.ui(context, 350), WRAP_CONTENT).apply { topMargin = Ui.ui(context, 8) })
            addView(entry, below(24))
        }
        if (forCode && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            val preview = SurfaceViewRenderer(this)
            side.addView(preview, LinearLayout.LayoutParams(Ui.ui(this, 320), Ui.ui(this, 180)).apply { topMargin = Ui.ui(this@TypeActivity, 24) })
            scanner = Scanner(this, preview) { code -> runOnUiThread { if (!sending) { typed = code; showTyped(); send() } } }
        }
        setContentView(LinearLayout(this).apply {
            setBackgroundColor(Ui.INK)
            gravity = Gravity.CENTER
            addView(side, LinearLayout.LayoutParams(Ui.ui(context, 360), WRAP_CONTENT))
            addView(keys(), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = Ui.ui(context, 30) })
        })
        showTyped()
        window.decorView.findViewWithTag<View>("A").requestFocus()
    }

    override fun onStart() { super.onStart(); scanner?.start() }
    override fun onStop() { scanner?.stop(); super.onStop() }
    override fun onDestroy() { scanner?.release(); super.onDestroy() }

    // --- Letters -------------------------------------------------------------------------------

    private fun keys(): View {
        val letters = if (forCode) LETTERS + "23456789" else "ABCDEFGHIJKLMNOPQRSTUVWXYZ'-&"
        return InviteActivity.column(this).apply {
            letters.chunked(if (forCode) 8 else 6).forEach { line ->
                addView(LinearLayout(context).apply { line.forEach { letter -> addView(key(letter.toString(), 1) { type(letter) }) } })
            }
            addView(LinearLayout(context).apply {
                addView(key("Delete", 2) { typed = typed.dropLast(1); showTyped() })
                if (!forCode) addView(key("Space", 2) { type(' ') })
                addView(key(if (forCode) "Join" else "Save", 2) { send() })
            })
        }
    }

    private fun key(label: String, width: Int, press: () -> Unit): View {
        val size = Ui.ui(this, if (forCode) 52 else 56)
        val gap = Ui.ui(this, 7)
        return Ui.text(this, if (width > 1) 17f else 23f, Ui.PAPER, bold = true).apply {
            text = label
            gravity = Gravity.CENTER
            Ui.pressable(this)
            fun panel(colour: Int) = GradientDrawable().apply { setColor(colour); cornerRadius = Ui.u(context, 13f) }
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), panel(Ui.GOLD))
                addState(intArrayOf(), panel(Color.parseColor("#2A2440")))
            }
            setOnFocusChangeListener { _, focused -> setTextColor(if (focused) Ui.INK else Ui.PAPER) }
            setOnClickListener { if (!sending) press() }
            tag = label
            layoutParams = LinearLayout.LayoutParams(size * width + gap * (width - 1), size).apply { setMargins(0, 0, gap, gap) }
        }
    }

    private fun type(letter: Char) {
        if (typed.length >= if (forCode) CODE_LENGTH else 20) return
        // Names look nicer as "Pete" than "PETE".
        typed += if (forCode || typed.isEmpty() || !typed.last().isLetter() && typed.last() != '\'') letter else letter.lowercaseChar()
        showTyped()
        if (forCode && typed.length == CODE_LENGTH) send()
    }

    private fun showTyped() {
        entry.text = if (forCode) typed.padEnd(CODE_LENGTH, '·') else typed.ifEmpty { "·" }
    }

    // --- Finishing -----------------------------------------------------------------------------

    private fun send() {
        if (!forCode) {
            if (typed.isBlank()) return
            app.rename(typed)
            return finish()
        }
        if (typed.length < CODE_LENGTH || sending) return
        sending = true
        note.text = "Linking up…"
        thread {
            val result = runCatching { Server.claim(typed) }
            runOnUiThread {
                result.onSuccess { app.add(it) } // Kept even if this screen has gone: the code is used up now.
                if (isDestroyed) return@runOnUiThread
                result.onSuccess {
                    scanner?.stop()
                    setContentView(InviteActivity.message(this, "You’re linked with ${it.name}", "They’re on your home screen now. Press Back, then call them."))
                }.onFailure {
                    sending = false
                    typed = ""
                    showTyped()
                    note.text = it.message ?: "Check the internet connection, then try again."
                }
            }
        }
    }

    companion object {
        private const val CODE = "code"
        private const val CODE_LENGTH = 6
        private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        private val INVITE = Regex("/j/([A-HJ-NP-Z2-9]{6})$")

        fun forCode(context: Context): Intent = Intent(context, TypeActivity::class.java).putExtra(CODE, true)
        fun forName(context: Context): Intent = Intent(context, TypeActivity::class.java)

        /** The code inside a scanned invite, if it's one of ours. */
        fun codeIn(scanned: String, server: String): String? =
            if (server.isNotEmpty() && scanned.startsWith("$server/")) INVITE.find(scanned)?.groupValues?.get(1) else null
    }
}

/** Shows the camera and looks for an invite in it a few times a second. */
private class Scanner(private val context: Context, private val preview: SurfaceViewRenderer, private val found: (String) -> Unit) {
    private val helper = SurfaceTextureHelper.create("scan", Camera.egl.eglBaseContext)
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
    }
    private var camera: CameraVideoCapturer? = null
    private var lastLook = 0L

    init {
        preview.init(Camera.egl.eglBaseContext, null)
        preview.setMirror(true)
    }

    fun start() {
        if (camera != null) return
        camera = Camera.open(context)?.apply {
            initialize(helper, context, object : CapturerObserver {
                override fun onCapturerStarted(success: Boolean) {}
                override fun onCapturerStopped() {}
                override fun onFrameCaptured(frame: VideoFrame) { preview.onFrame(frame); look(frame) }
            })
            startCapture(1280, 720, 15)
        }
    }

    fun stop() {
        runCatching { camera?.stopCapture() }
        camera?.dispose()
        camera = null
    }

    fun release() {
        stop()
        helper.dispose()
        preview.release()
    }

    private fun look(frame: VideoFrame) {
        if (frame.timestampNs - lastLook < 300_000_000L) return
        lastLook = frame.timestampNs
        val picture = frame.buffer.toI420() ?: return
        try {
            val grey = ByteArray(picture.width * picture.height)
            val data = picture.dataY
            for (y in 0 until picture.height) {
                data.position(y * picture.strideY)
                data.get(grey, y * picture.width, picture.width)
            }
            val source = PlanarYUVLuminanceSource(grey, picture.width, picture.height, 0, 0, picture.width, picture.height, false)
            val text = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text }.getOrNull()
            text?.let { TypeActivity.codeIn(it, Server.address) }?.let(found)
        } finally {
            picture.release()
        }
    }
}

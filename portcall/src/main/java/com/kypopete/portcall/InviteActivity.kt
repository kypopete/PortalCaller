package com.kypopete.portcall

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.kypopete.common.Ui
import kotlin.concurrent.thread

/** Shows a code that opens WhatsApp on a phone with the invite already written. */
class InviteActivity : Activity() {

    private val app get() = application as PortCallApp
    private var contact: Contact? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show("One moment…", "Making your invite.")
        val key = Contacts.randomId(32)
        thread {
            val result = runCatching { Server.createInvite(key, app.contacts.name) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { code ->
                    contact = Contact(key, Contacts.WAITING).also(app::add)
                    showInvite(code)
                }.onFailure { show("That didn’t work", it.message ?: "Check the internet connection, then try again.") }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.onChange = {
            val name = contact?.name.orEmpty()
            if (name != Contacts.WAITING) show("You’re linked with $name", "They’re on your home screen now. Press Back, then call them.")
        }
    }

    override fun onPause() {
        app.onChange = null
        super.onPause()
    }

    internal fun showInvite(code: String) {
        val link = "${Server.address}/j/$code"
        val words = "Let’s video call! Tap this to link up with me on PortCall: $link"
        val picture = ImageView(this).apply {
            setImageBitmap(qr("https://wa.me/?text=${Uri.encode(words)}"))
            setBackgroundColor(Color.WHITE)
            contentDescription = "Code to scan with your phone"
            val edge = Ui.ui(context, 14)
            setPadding(edge, edge, edge, edge)
        }
        val steps = column(this).apply {
            addView(Ui.text(context, 40f, Ui.PAPER, bold = true).apply { text = "Scan with your phone" })
            addView(Ui.text(context, 19f, Ui.MUTED).apply {
                text = "WhatsApp opens with the invite ready to send. Pick who it’s for."
                setLineSpacing(0f, 1.2f)
            }, below(10))
            addView(Ui.text(context, 17f, Ui.PAPER, bold = true).apply { text = "Or tell them this code" }, below(34))
            addView(Ui.text(context, 54f, Ui.GOLD, bold = true).apply { text = code; letterSpacing = .12f }, below(6))
            addView(Ui.text(context, 16f, Ui.MUTED).apply { text = "It works once, within a day. Waiting for them…" }, below(18))
        }
        setContentView(LinearLayout(this).apply {
            setBackgroundColor(Ui.INK)
            gravity = Gravity.CENTER
            addView(picture, LinearLayout.LayoutParams(Ui.ui(context, 330), Ui.ui(context, 330)))
            addView(steps, LinearLayout.LayoutParams(Ui.ui(context, 420), WRAP_CONTENT).apply { marginStart = Ui.ui(context, 56) })
        })
    }

    private fun show(title: String, about: String) = setContentView(message(this, title, about))

    companion object {
        fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun Activity.below(units: Int) =
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = Ui.ui(this@below, units) }

        fun message(activity: Activity, title: String, about: String) = column(activity).apply {
            setBackgroundColor(Ui.INK)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.ui(context, 96), 0, Ui.ui(context, 96), 0)
            addView(Ui.text(context, 48f, Ui.PAPER, bold = true).apply { text = title })
            addView(Ui.text(context, 20f, Ui.MUTED).apply { text = about; setLineSpacing(0f, 1.2f) }, activity.below(12))
        }

        fun qr(value: String): Bitmap {
            val grid = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1))
            val scale = 12
            val size = grid.width * scale
            val pixels = IntArray(size * size) { i -> if (grid[i % size / scale, i / size / scale]) Color.BLACK else Color.WHITE }
            return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }
    }
}

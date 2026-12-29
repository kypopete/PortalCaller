package com.kypopete.portalhub

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import com.kypopete.common.Ui
import kotlin.math.abs

/** Shows device facts, and names every remote or gamepad button as it's pressed. */
class DeviceCheckActivity : Activity() {

    private lateinit var button: TextView
    private lateinit var detail: TextView
    private lateinit var history: TextView
    private val recent = ArrayDeque<String>()
    private var lastBack = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val side = Ui.ui(this, 48)

        val facts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        facts.addView(Ui.text(this, 28f, Ui.PAPER, bold = true).apply { text = "This Portal" })
        for ((name, value) in deviceFacts()) {
            facts.addView(
                Ui.text(this, 13f, Ui.MUTED).apply { text = name },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = Ui.ui(this@DeviceCheckActivity, 13) },
            )
            facts.addView(Ui.text(this, 16f, Ui.PAPER).apply { text = value; setLineSpacing(0f, 1.15f) })
        }

        button = Ui.text(this, 40f, Ui.GOLD, bold = true).apply { text = "Press any button" }
        detail = Ui.text(this, 16f, Ui.MUTED).apply { text = "On the remote, or on a paired gamepad" }
        history = Ui.text(this, 15f, Ui.PAPER).apply { setLineSpacing(0f, 1.35f) }
        val tester = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(button)
            addView(detail, spaced(8))
            addView(history, spaced(22))
            addView(Ui.text(context, 14f, Ui.MUTED).apply { text = "Press Back twice to leave" }, spaced(22))
        }

        setContentView(
            LinearLayout(this).apply {
                setBackgroundColor(Ui.INK)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(side, side, side, side)
                addView(facts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(tester, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            },
        )
    }

    private fun spaced(units: Int) =
        LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = Ui.ui(this@DeviceCheckActivity, units) }

    private fun deviceFacts(): List<Pair<String, String>> {
        val screen = resources.displayMetrics
        val web = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
        return listOf(
            "Model" to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Build" to Build.VERSION.INCREMENTAL,
            "Processor type" to Build.SUPPORTED_ABIS.joinToString(),
            "Screen" to "${screen.widthPixels} × ${screen.heightPixels}, ${screen.densityDpi} dpi",
            "Camera, as apps see it" to CameraFacts.read(this),
            "Web engine for games" to (web?.versionName ?: "Not found"),
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            show(KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_"), "Key code ${event.keyCode} from ${event.device?.name ?: "unknown"}")
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.eventTime - lastBack < 1500) finish()
                lastBack = event.eventTime
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val x = event.getAxisValue(MotionEvent.AXIS_X)
        val y = event.getAxisValue(MotionEvent.AXIS_Y)
        if (abs(x) > .5f || abs(y) > .5f) {
            button.text = "Left stick"
            detail.text = "%.1f, %.1f from %s".format(x, y, event.device?.name)
        }
        return true
    }

    private fun show(name: String, about: String) {
        button.text = name
        detail.text = about
        recent.addFirst("$name  ·  $about")
        while (recent.size > 5) recent.removeLast()
        history.text = recent.joinToString("\n")
    }
}

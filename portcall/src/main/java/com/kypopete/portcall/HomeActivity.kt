package com.kypopete.portcall

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import com.kypopete.common.Backdrop
import com.kypopete.common.Ui

/** Everyone you can call, in one row, followed by ways to add someone. */
class HomeActivity : Activity() {

    private class Port(
        val id: String,
        val label: String,
        val title: String,
        val about: String,
        val colour: Int,
        val icon: Int? = null,
        val lively: Boolean = false,
        val initial: String? = null,
        val hold: (() -> Unit)? = null,
        val press: () -> Unit,
    )

    private val app get() = application as PortCallApp
    private lateinit var backdrop: Backdrop
    private lateinit var title: TextView
    private lateinit var about: TextView
    private lateinit var row: LinearLayout
    private var focusedId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (needed.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(needed, 1)
        if (app.contacts.all.isNotEmpty()) StayReachable.start(this)
    }

    override fun onResume() {
        super.onResume()
        app.onChange = ::showPeople
        showPeople()
        app.checkForUpdate()
    }

    override fun onPause() {
        app.onChange = null
        super.onPause()
    }

    private fun buildScreen(): View {
        val side = Ui.ui(this, 48)
        backdrop = Backdrop(this)
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "H:mm"
            setTextColor(Ui.PAPER)
            typeface = Ui.bold(context)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.u(context, 17f))
        }
        val top = LinearLayout(this).apply {
            setPadding(side, Ui.ui(context, 30), side, 0)
            addView(Ui.text(context, 17f, Ui.PAPER, bold = true).apply { text = getString(R.string.app_name) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(clock)
        }
        title = Ui.text(this, 50f, Ui.PAPER, bold = true).apply { maxLines = 1 }
        about = Ui.text(this, 19f, Ui.MUTED).apply { setLineSpacing(0f, 1.2f) }
        row = LinearLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(Ui.ui(context, 40), Ui.ui(context, 16), side, Ui.ui(context, 34))
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            clipChildren = false
            clipToPadding = false
            addView(row)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(top)
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(title, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = side; marginEnd = side })
            addView(about, LinearLayout.LayoutParams(Ui.ui(context, 620), Ui.ui(context, 52)).apply { marginStart = side; topMargin = Ui.ui(context, 8) })
            addView(scroller, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.ui(context, 26) })
        }
        return FrameLayout(this).apply {
            setBackgroundColor(Ui.INK)
            addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    private fun showPeople() {
        val wanted = focusedId
        row.removeAllViews()
        val ports = app.contacts.all.map(::person) + listOfNotNull(updatePort()) + tools()
        val views = ports.map { port ->
            PortholeView(
                this, port.label, port.initial,
                port.icon?.let(::getDrawable), port.colour, port.lively,
            ).apply {
                tag = port.id
                setOnFocusChangeListener { _, focused -> if (focused) describe(port) }
                setOnClickListener { port.press() }
                port.hold?.let { hold -> setOnLongClickListener { hold(); true } }
            }
        }
        views.forEach { row.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = Ui.ui(this@HomeActivity, 14) }) }
        (views.firstOrNull { it.tag == wanted } ?: views.first()).requestFocus()
    }

    private fun describe(port: Port) {
        focusedId = port.id
        title.text = port.title
        about.text = port.about
        backdrop.glowTo(port.colour)
    }

    private fun person(contact: Contact): Port {
        val online = app.links[contact.key]?.online == true
        val waiting = contact.name == Contacts.WAITING
        return Port(
            contact.key,
            label = if (waiting) "Invite sent" else contact.name,
            title = if (waiting) "Waiting for a reply" else contact.name,
            about = when {
                waiting -> "They haven’t used your invite yet. Hold OK to cancel it."
                online -> "Ready to talk. Press OK to call, or hold OK to remove."
                else -> "Their PortCall isn’t online right now. Hold OK to remove."
            },
            colour = PortholeView.colourFor(contact.key),
            lively = online,
            initial = if (waiting) "?" else contact.name.take(1).uppercase(),
            hold = { confirmRemove(contact, waiting) },
        ) { if (online) app.start(contact) }
    }

    /** Only shown when there's an update to install. This screen is hidden during calls, so it never interrupts one. */
    private fun updatePort(): Port? {
        val item = app.update ?: return null
        val updater = app.updater() ?: return null
        return Port(
            "update", "Update ready", "Update ready",
            "Version ${item.versionName}. Press OK, then say yes when Android asks. PortCall reopens afterwards.",
            Color.parseColor("#C4476B"), R.drawable.ic_update,
        ) { if (app.call == null) startActivity(updater) }
    }

    private fun tools() = listOf(
        Port("invite", "Invite", "Invite someone", "Scan a code with your phone and send the link on WhatsApp.", Color.parseColor("#D9772B"), R.drawable.ic_add) {
            named { startActivity(Intent(this, InviteActivity::class.java)) }
        },
        Port("code", "Enter a code", "Enter a code", "Been sent an invite? Show it to the camera, or type its 6 letters.", Color.parseColor("#2A9D8F"), R.drawable.ic_code) {
            named { startActivity(TypeActivity.forCode(this)) }
        },
        Port("settings", "Settings", "Settings", settingsSummary(), Color.parseColor("#5B5674"), R.drawable.ic_settings) { settings() },
    )

    /** Asks for a name first, the first time, so the other person sees who is calling. */
    private fun named(then: () -> Unit) {
        if (app.contacts.name.isEmpty()) startActivity(TypeActivity.forName(this)) else then()
    }

    private fun settingsSummary(): String {
        val name = app.contacts.name.ifEmpty { "not chosen yet" }
        val sound = if (app.contacts.portalSound) "the Portal’s" else "PortCall’s"
        return "Your name: $name.  Echo removal: $sound."
    }

    private fun settings() {
        val sound = if (app.contacts.portalSound) "PortCall’s" else "the Portal’s"
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(arrayOf("Change your name", "Use $sound echo removal instead")) { _, which ->
                if (which == 0) startActivity(TypeActivity.forName(this))
                else { app.contacts.portalSound = !app.contacts.portalSound; showPeople() }
            }
            .show()
    }

    private fun confirmRemove(contact: Contact, waiting: Boolean) {
        AlertDialog.Builder(this)
            .setTitle(if (waiting) "Cancel this invite?" else "Remove ${contact.name}?")
            .setMessage(if (waiting) "The link you sent will stop working." else "You’ll both need to link up again to call.")
            .setNegativeButton("Keep", null)
            .setPositiveButton(if (waiting) "Cancel invite" else "Remove") { _, _ -> app.remove(contact, tellThem = true) }
            .show()
    }
}

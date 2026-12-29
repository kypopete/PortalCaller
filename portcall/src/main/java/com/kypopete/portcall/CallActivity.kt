package com.kypopete.portcall

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.kypopete.common.Backdrop
import com.kypopete.common.Ui
import com.kypopete.common.WebKeys
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/** The call itself. OK answers; Back declines or hides the buttons; End hangs up. */
class CallActivity : Activity(), Call.Watcher {

    private val app get() = application as PortCallApp
    private val main = Handler(Looper.getMainLooper())
    private var call: Call? = null
    private var ringtone: Ringtone? = null
    private var shownState: Call.State? = null

    private lateinit var them: SurfaceViewRenderer
    private lateinit var me: SurfaceViewRenderer
    private lateinit var words: LinearLayout
    private lateinit var who: TextView
    private lateinit var status: TextView
    private lateinit var backdrop: Backdrop
    private lateinit var bar: LinearLayout
    private lateinit var answer: TextView
    private lateinit var mute: TextView
    private lateinit var cameraButton: TextView
    private lateinit var end: TextView
    private lateinit var play: TextView
    private lateinit var note: TextView
    private lateinit var frame: FrameLayout
    private var game: TogetherGame? = null
    private var theirTrack: VideoTrack? = null
    private var myTrack: VideoTrack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildScreen()
        follow()
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        follow()
    }

    /** Shows whichever call is current. */
    private fun follow() {
        val current = app.call ?: return if (call == null) finish() else Unit
        if (current === call) return
        call?.watcher = null
        main.removeCallbacksAndMessages(null)
        shownState = null
        call = current
        current.watcher = this
        volumeControlStream = if (app.contacts.portalSound) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        backdrop.glowTo(PortholeView.colourFor(current.link.contact.key))
        changed(current)
    }

    // --- Screen --------------------------------------------------------------------------------

    private fun buildScreen() {
        backdrop = Backdrop(this)
        them = SurfaceViewRenderer(this).apply {
            init(Camera.egl.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
            visibility = View.GONE
        }
        me = SurfaceViewRenderer(this).apply {
            init(Camera.egl.eglBaseContext, null)
            setZOrderMediaOverlay(true)
            setMirror(true)
            visibility = View.GONE
        }
        who = Ui.text(this, 64f, Ui.PAPER, bold = true).apply { gravity = Gravity.CENTER }
        status = Ui.text(this, 22f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        words = InviteActivity.column(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(who)
            addView(status, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = Ui.ui(context, 10) })
        }
        answer = button("Answer", "#7BE0A3", Ui.INK) { call?.answer() }
        mute = button("Mute", "#3A3354", Ui.PAPER) { call?.let { it.muted = !it.muted } }
        cameraButton = button("Camera off", "#3A3354", Ui.PAPER) { call?.let { it.cameraOff = !it.cameraOff } }
        play = button("Play a game", "#FFC857", Ui.INK) { startGame(tellThem = true) }
        note = Ui.text(this, 17f, Ui.PAPER, bold = true).apply {
            setPadding(Ui.ui(context, 14), Ui.ui(context, 7), Ui.ui(context, 14), Ui.ui(context, 7))
            background = GradientDrawable().apply { setColor(0xCC120F1E.toInt()); cornerRadius = Ui.u(context, 18f) }
            visibility = View.GONE
        }
        end = button("End", "#E5484D", Color.WHITE) {
            call?.let { if (it.state == Call.State.RINGING) it.decline() else it.hangUp() }
        }
        bar = LinearLayout(this).apply {
            clipChildren = false
            listOf(answer, play, mute, cameraButton, end).forEach {
                addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, Ui.ui(context, 58)).apply { setMargins(Ui.ui(context, 9), 0, Ui.ui(context, 9), 0) })
            }
        }
        val edge = Ui.ui(this, 32)
        frame = FrameLayout(this).apply {
            setBackgroundColor(Ui.INK)
            clipChildren = false
            addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(them, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            addView(me, FrameLayout.LayoutParams(0, 0))
            addView(note, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(edge, edge, 0, 0) })
            addView(words, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { bottomMargin = Ui.ui(context, 40) })
            addView(bar, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = edge })
        }
        setContentView(frame)
        arrange()
    }

    /** The other person fills the screen, or moves to the side to make room for a game. */
    private fun arrange() {
        val edge = Ui.ui(this, 32)
        val playing = game != null
        them.layoutParams = if (playing) {
            FrameLayout.LayoutParams(Ui.ui(this, SIDE - 24), Ui.ui(this, (SIDE - 24) * 9 / 16), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.ui(this@CallActivity, 90), Ui.ui(this@CallActivity, 12), 0) }
        } else {
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)
        }
        me.layoutParams = if (playing) {
            FrameLayout.LayoutParams(Ui.ui(this, SIDE - 24), Ui.ui(this, (SIDE - 24) * 9 / 16), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.ui(this@CallActivity, 270), Ui.ui(this@CallActivity, 12), 0) }
        } else {
            FrameLayout.LayoutParams(Ui.ui(this, 208), Ui.ui(this, 117), Gravity.TOP or Gravity.END).apply { setMargins(edge, edge, edge, edge) }
        }
    }

    // --- Playing together ----------------------------------------------------------------------

    internal fun startGame(tellThem: Boolean) {
        val now = call ?: return
        if (game != null) return
        if (tellThem) now.play(JSONObject().put("t", "open").put("game", TogetherGame.PAIR_UP))
        val about = mapOf("host" to if (now.hosting) "1" else "0", "me" to app.contacts.name, "them" to now.link.contact.name)
        val made = TogetherGame(this, TogetherGame.PAIR_UP, about) { now.play(JSONObject().put("t", "game").put("d", it)) }
        game = made
        frame.addView(made.view, frame.indexOfChild(them), FrameLayout.LayoutParams(Ui.ui(this, 960 - SIDE), MATCH_PARENT))
        frame.addView(made.hint, FrameLayout.LayoutParams(Ui.ui(this, SIDE - 24), WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, Ui.ui(this@CallActivity, 12), Ui.ui(this@CallActivity, 32)) })
        bar.visibility = View.INVISIBLE
        arrange()
    }

    private fun stopGame(tellThem: Boolean) {
        val old = game ?: return
        game = null
        if (tellThem) call?.play(JSONObject().put("t", "close"))
        frame.removeView(old.hint)
        frame.removeView(old.view)
        old.view.destroy()
        arrange()
    }

    override fun played(message: JSONObject) {
        when (message.getString("t")) {
            "open" -> if (message.getString("game") == TogetherGame.PAIR_UP) startGame(tellThem = false)
            "close" -> if (game != null) { stopGame(tellThem = false); showBar(); play.requestFocus() }
            "game" -> game?.receive(message.getString("d"))
        }
    }

    private fun button(label: String, colour: String, ink: Int, press: () -> Unit) =
        Ui.text(this, 20f, ink, bold = true).apply {
            text = label
            gravity = Gravity.CENTER
            minWidth = Ui.ui(context, 130)
            setPadding(Ui.ui(context, 24), 0, Ui.ui(context, 24), 0)
            Ui.pressable(this)
            fun pill(outline: Int) = GradientDrawable().apply {
                setColor(Color.parseColor(colour))
                cornerRadius = Ui.u(context, 29f)
                setStroke(Ui.ui(context, 4), outline)
            }
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), pill(Ui.PAPER))
                addState(intArrayOf(), pill(Color.TRANSPARENT))
            }
            setOnFocusChangeListener { view, focused ->
                val scale = if (focused) 1.08f else 1f
                view.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
            }
            setOnClickListener { press() }
        }

    // --- Following the call --------------------------------------------------------------------

    override fun changed(call: Call) {
        if (call !== this.call) return
        val state = call.state
        showVideo(call)
        val live = state == Call.State.LIVE
        val ringing = state == Call.State.RINGING
        who.text = call.link.contact.name
        status.text = when (state) {
            Call.State.CALLING -> "Calling…"
            Call.State.RINGING -> "is calling"
            Call.State.ENDED -> call.reason
            else -> "Connecting…"
        }
        words.visibility = if (live) View.GONE else View.VISIBLE
        answer.visibility = if (ringing) View.VISIBLE else View.GONE
        mute.visibility = if (live) View.VISIBLE else View.GONE
        cameraButton.visibility = if (live && call.myVideo != null) View.VISIBLE else View.GONE
        play.visibility = if (live && call.canPlay) View.VISIBLE else View.GONE
        note.text = call.note
        note.visibility = if (live && call.note.isNotEmpty()) View.VISIBLE else View.GONE
        if (state == Call.State.ENDED) stopGame(tellThem = false)
        mute.text = if (call.muted) "Unmute" else "Mute"
        cameraButton.text = if (call.cameraOff) "Camera on" else "Camera off"
        end.text = if (ringing) "Decline" else "End"

        if (state == shownState) return
        shownState = state
        ring(ringing)
        when (state) {
            Call.State.ENDED -> {
                bar.visibility = View.GONE
                main.removeCallbacksAndMessages(null)
                main.postDelayed(::finish, if (call.reason.isEmpty()) 0 else 2500)
            }
            Call.State.LIVE -> { showBar(); mute.requestFocus() }
            else -> { bar.visibility = View.VISIBLE; (if (ringing) answer else end).requestFocus() }
        }
    }

    private fun showVideo(call: Call) {
        if (call.theirVideo !== theirTrack) {
            if (call.state != Call.State.ENDED || theirTrack != null) theirTrack?.removeSink(them)
            theirTrack = call.theirVideo?.also { it.addSink(them) }
        }
        if (call.myVideo !== myTrack) {
            myTrack?.removeSink(me)
            myTrack = call.myVideo?.also { it.addSink(me) }
        }
        if (call.state == Call.State.ENDED) {
            // The video is about to be thrown away, so let go of it now.
            theirTrack?.removeSink(them)
            myTrack?.removeSink(me)
            theirTrack = null
            myTrack = null
        }
        them.visibility = if (call.state == Call.State.LIVE && theirTrack != null) View.VISIBLE else View.GONE
        me.visibility = if (myTrack != null && !call.cameraOff) View.VISIBLE else View.GONE
    }

    private fun ring(on: Boolean) {
        ringtone?.stop()
        ringtone = null
        if (!on) return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return
        ringtone = runCatching { RingtoneManager.getRingtone(this, sound)?.apply { isLooping = true; play() } }.getOrNull()
    }

    // --- Remote --------------------------------------------------------------------------------

    /** During a call the buttons hide after a few seconds; any key or touch brings them back. */
    private fun showBar() {
        bar.visibility = View.VISIBLE
        main.removeCallbacksAndMessages(HIDE)
        main.postAtTime({ if (call?.state == Call.State.LIVE) bar.visibility = View.INVISIBLE }, HIDE, android.os.SystemClock.uptimeMillis() + 6000)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The button that opened the game is still being let go of; that shouldn't turn over a card.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) pressedIn = game
        game?.let { if (pressedIn === it && WebKeys.press(it.view, event)) return true }
        val volume = event.keyCode in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
        if (call?.state == Call.State.LIVE && !volume && event.keyCode != KeyEvent.KEYCODE_BACK) {
            val hidden = bar.visibility != View.VISIBLE
            if (event.action == KeyEvent.ACTION_DOWN) {
                showBar()
                if (hidden) { mute.requestFocus(); swallow = event.keyCode }
            }
            // The key that brings the buttons back shouldn't also press one.
            if (event.keyCode == swallow) {
                if (event.action == KeyEvent.ACTION_UP) swallow = 0
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
    private var swallow = 0
    private var pressedIn: TogetherGame? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (call?.state == Call.State.LIVE && game == null) showBar()
        return super.dispatchTouchEvent(event)
    }

    @Deprecated("Needed for Android 9 and 10")
    override fun onBackPressed() {
        val now = call ?: return finish()
        when (now.state) {
            Call.State.RINGING -> now.decline()
            Call.State.LIVE -> if (game != null) {
                stopGame(tellThem = true)
                showBar()
                play.requestFocus()
            } else if (bar.visibility == View.VISIBLE) bar.visibility = View.INVISIBLE else { showBar(); end.requestFocus() }
            Call.State.ENDED -> finish()
            else -> now.hangUp()
        }
    }

    override fun onDestroy() {
        ring(false)
        stopGame(tellThem = false)
        main.removeCallbacksAndMessages(null)
        call?.let { if (it.watcher === this) it.watcher = null }
        theirTrack?.removeSink(them)
        myTrack?.removeSink(me)
        // Closing the screen another way, such as the Home button's "clear all", ends the call too.
        if (isFinishing) call?.takeIf { it.state != Call.State.ENDED }?.hangUp()
        them.release()
        me.release()
        super.onDestroy()
    }

    private companion object {
        val HIDE = Any()
        const val SIDE = 250 // Width of the faces beside a game
    }
}

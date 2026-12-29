package com.kypopete.common

import android.view.KeyEvent
import android.webkit.WebView

/**
 * Turns remote and gamepad buttons into ordinary keyboard events in a web game: arrow keys, Enter for
 * OK or A, and Space for X.
 */
object WebKeys {
    private class Key(val name: String, val code: String, val legacy: Int)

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

    /** True if the game was given this button. */
    fun press(web: WebView, event: KeyEvent): Boolean {
        val key = KEYS[event.keyCode] ?: return false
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
}

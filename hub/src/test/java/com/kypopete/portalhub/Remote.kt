package com.kypopete.portalhub

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** Presses remote buttons on a screen under test, and saves pictures of it to build/screens. */
object Remote {
    fun focused(activity: Activity): View? = activity.window.decorView.findFocus()

    fun press(activity: Activity, code: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val used = activity.dispatchKeyEvent(KeyEvent(now, now, action, code, 0))
            // Outside a real window, Android leaves moving the focus to whoever sends the key.
            if (used || action == KeyEvent.ACTION_UP) continue
            val direction = when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
                KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
                else -> continue
            }
            focused(activity)?.focusSearch(direction)?.requestFocus(direction)
        }
        settle(activity)
    }

    fun settle(activity: Activity) {
        repeat(2) {
            ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
            val root = activity.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1920, 1080)
        }
    }

    fun picture(activity: Activity, name: String) {
        settle(activity)
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        activity.window.decorView.draw(Canvas(bitmap))
        val file = File("build/screens/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

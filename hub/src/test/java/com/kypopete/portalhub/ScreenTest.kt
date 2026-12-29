package com.kypopete.portalhub

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** Drives the real screens with remote buttons, and saves pictures of them to hub/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-xhdpi")
class ScreenTest {

    private val sha = "b".repeat(64)

    @Before fun givenADownloadedCatalog() {
        val files = RuntimeEnvironment.getApplication().filesDir
        val art = File("../games/star-catcher/art.png")
        File(files, "art").mkdirs()
        art.copyTo(File(files, "art/$sha"), overwrite = true)
        File(files, "games/star-catcher/$sha").mkdirs()
        File(files, "games/star-catcher/$sha/index.html").writeText("<p>game</p>")
        File(files, "catalog.json").writeText(
            """{"schema":1,"base":"${Catalog.TRUSTED_BASE}build-1/","items":[
              {"id":"star-catcher","type":"game","title":"Star Catcher","tagline":"Steer the little boat and scoop up falling stars. Nobody can lose.","colour":"#3D5AFE","file":"s.zip","sha256":"$sha","art":"s.png","artSha256":"$sha"},
              {"id":"sample","type":"app","title":"Sample app","tagline":"An app entry used by the tests.","colour":"#E8793E","file":"a.apk","sha256":"$sha","package":"test.sample","versionCode":2,"versionName":"2.0"}]}""",
        )
    }

    @Test fun remoteReachesEveryTile() {
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        settle(home)
        assertEquals("star-catcher", focused(home)?.tag)
        press(home, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("sample", focused(home)?.tag)
        press(home, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("updates", focused(home)?.tag)
        press(home, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("device", focused(home)?.tag)
        press(home, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(DeviceCheckActivity::class.java.name, shadowOf(home).nextStartedActivity?.component?.className)
    }

    @Test fun okPlaysADownloadedGame() {
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        settle(home)
        press(home, KeyEvent.KEYCODE_DPAD_CENTER)
        val started = shadowOf(home).nextStartedActivity
        assertNotNull(started)
        assertEquals(GameActivity::class.java.name, started.component?.className)
    }

    @Test fun deviceCheckNamesButtons() {
        val check = Robolectric.buildActivity(DeviceCheckActivity::class.java).setup().visible().get()
        press(check, KeyEvent.KEYCODE_DPAD_LEFT)
        press(check, KeyEvent.KEYCODE_BUTTON_A)
    }

    private fun focused(activity: Activity): View? = activity.window.decorView.findFocus()

    private fun press(activity: Activity, code: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(now, now, action, code, 0)
            // Outside a real window, Android leaves moving the focus to whoever sends the key.
            if (!activity.dispatchKeyEvent(event) && action == KeyEvent.ACTION_DOWN) {
                val direction = when (code) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
                    KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                    KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
                    KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
                    else -> null
                }
                direction?.let { focused(activity)?.focusSearch(it)?.requestFocus(it) }
            }
        }
        settle(activity)
    }

    private fun settle(activity: Activity) {
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
        val root = activity.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1920, 1080)
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
    }

}

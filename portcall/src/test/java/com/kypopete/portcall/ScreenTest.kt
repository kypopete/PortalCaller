package com.kypopete.portcall

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent
import com.kypopete.common.Catalog
import com.kypopete.common.Item
import com.kypopete.common.ItemType
import com.kypopete.portcall.Remote.focused
import com.kypopete.portcall.Remote.picture
import com.kypopete.portcall.Remote.press
import com.kypopete.portcall.Remote.settle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the real screens with the remote. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-xhdpi")
class ScreenTest {
    private val app get() = RuntimeEnvironment.getApplication() as PortCallApp

    @Before fun allowCamera() = shadowOf(app).denyPermissions(android.Manifest.permission.CAMERA)

    @Test fun remoteMovesBetweenPeople() {
        app.contacts.name = "Pete"
        app.add(Contact("one", "Mum"))
        app.add(Contact("two", "Dave and Jo"))
        app.add(Contact("three", Contacts.WAITING))
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        settle(home)
        assertEquals("one", focused(home)?.tag)
        picture(home, "home")
        repeat(3) { press(home, KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals("invite", focused(home)?.tag)
        picture(home, "home-invite")
        press(home, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(InviteActivity::class.java.name, shadowOf(home).nextStartedActivityNotService())
    }

    @Test fun asksForANameFirst() {
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        settle(home)
        picture(home, "home-empty")
        press(home, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(TypeActivity::class.java.name, shadowOf(home).nextStartedActivityNotService())
    }

    @Test fun namesAreTypedWithTheRemote() {
        val screen = Robolectric.buildActivity(TypeActivity::class.java, TypeActivity.forName(app)).setup().visible().get()
        settle(screen)
        assertEquals("A", focused(screen)?.tag)
        press(screen, KeyEvent.KEYCODE_DPAD_CENTER)
        press(screen, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(screen, KeyEvent.KEYCODE_DPAD_CENTER)
        picture(screen, "name")
        screen.window.decorView.findViewWithTag<android.view.View>("Save").performClick()
        assertEquals("Ab", app.contacts.name)
        assertTrue(screen.isFinishing)
    }

    @Test fun codeScreen() {
        val screen = Robolectric.buildActivity(TypeActivity::class.java, TypeActivity.forCode(app)).setup().visible().get()
        settle(screen)
        listOf("K", "7", "M").forEach { screen.window.decorView.findViewWithTag<android.view.View>(it).performClick() }
        picture(screen, "code")
    }

    @Test fun updatesAreHandedToPortalHub() {
        app.contacts.name = "Pete"
        app.add(Contact("one", "Mum"))
        app.update = Item("portcall", ItemType.APP, "PortCall", "", "#C4476B", "p.apk", "", null, null, app.packageName, 9, "0.2.0")
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        settle(home)
        press(home, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("without Portal Hub there's nothing to offer", "invite", focused(home)?.tag)

        val hub = ComponentName(Catalog.HUB, "${Catalog.HUB}.HomeActivity")
        shadowOf(app.packageManager).addActivityIfNotPresent(hub)
        shadowOf(app.packageManager).addIntentFilterForActivity(hub, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        app.onChange?.invoke()
        settle(home)
        press(home, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("update", focused(home)?.tag)
        picture(home, "home-update")
        press(home, KeyEvent.KEYCODE_DPAD_CENTER)
        val sent = shadowOf(home).nextStartedActivity
        assertEquals(hub, sent.component)
        assertEquals(app.packageName, sent.getStringExtra(Catalog.UPDATE_ME))
    }

    @Test fun inviteScreen() {
        val screen = Robolectric.buildActivity(InviteActivity::class.java).setup().visible().get()
        settle(screen)
        screen.showInvite("K7M4QX")
        picture(screen, "invite")
    }

    private fun org.robolectric.shadows.ShadowActivity.nextStartedActivityNotService() = nextStartedActivity?.component?.className
}

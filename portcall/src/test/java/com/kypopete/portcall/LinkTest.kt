package com.kypopete.portcall

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], application = android.app.Application::class)
class LinkTest {
    private val key = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ"

    /** Made by server/public/link.js, so the Portal and the web page are sure to understand each other. */
    @Test fun readsNotesFromTheWebPage() {
        assertEquals("1f2dd0af8aa67122f0717368bfff8debfcf4347341eee4b234015040cee7c55e", Sealer.room(key))
        assertEquals("Zoë", Sealer.unseal(key, "CnFX/bc7uwsN2Gt4JjXG2NU6BaRL3g8xteUeba3OrvxFr4izVUt+wpeRISh/yeRyP0OxvSlKKA==").getString("name"))
    }

    @Test fun onlyTheSameKeyOpensANote() {
        val sealed = Sealer.seal(key, JSONObject().put("k", "ring"))
        assertEquals("ring", Sealer.unseal(key, sealed).getString("k"))
        assertThrows(Exception::class.java) { Sealer.unseal(key.reversed(), sealed) }
    }

    @Test fun onlyAcceptsInvitesFromOurServer() {
        val server = "https://portcall.example.workers.dev"
        assertEquals("ABC234", TypeActivity.codeIn("$server/j/ABC234", server))
        assertNull(TypeActivity.codeIn("https://elsewhere.example/j/ABC234", server))
        assertNull(TypeActivity.codeIn("$server/j/ABC234/more", server))
        assertNull(TypeActivity.codeIn("/j/ABC234", ""))
    }

    @Test fun drawsAReadableCode() {
        val picture = InviteActivity.qr("https://wa.me/?text=hello")
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(picture.width, picture.height, pixels)))
        assertEquals("https://wa.me/?text=hello", QRCodeReader().decode(bitmap).text)
    }
}

package com.kypopete.portalhub

import com.kypopete.common.Catalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CatalogTest {

    @get:Rule val folder = TemporaryFolder()

    private val sha = "a".repeat(64)
    private fun game(id: String = "stars", file: String = "stars.zip") =
        """{"id":"$id","type":"game","title":"Stars","tagline":"","colour":"#112233","file":"$file","sha256":"$sha"}"""
    private fun list(vararg items: String, base: String = Catalog.TRUSTED_BASE + "build-1/", schema: Int = 1) =
        """{"schema":$schema,"base":"$base","items":[${items.joinToString(",")}]}"""

    @Test fun readsGames() {
        val catalog = Catalog.parse(list(game()))
        assertEquals("Stars", catalog.items.single().title)
        assertEquals(Catalog.TRUSTED_BASE + "build-1/stars.zip", catalog.url("stars.zip"))
    }

    @Test fun skipsEntriesItDoesNotUnderstand() {
        val future = """{"id":"x","type":"hologram"}"""
        assertEquals(listOf("stars"), Catalog.parse(list(future, game())).items.map { it.id })
    }

    @Test fun skipsUnsafeNames() {
        assertTrue(Catalog.parse(list(game(id = "../up"), game(file = "../../x.zip"))).items.isEmpty())
    }

    @Test fun refusesOtherServersAndNewerLists() {
        assertThrows(IllegalArgumentException::class.java) { Catalog.parse(list(base = "https://example.com/")) }
        assertThrows(IllegalArgumentException::class.java) { Catalog.parse(list(schema = 2)) }
    }

    @Test fun findsOnlyNewerVersions() {
        val app = """{"id":"portcall","type":"app","title":"PortCall","file":"p.apk","sha256":"$sha","package":"a.b","versionCode":3}"""
        val catalog = Catalog.parse(list(app, game()))
        assertEquals("portcall", catalog.updateFor("a.b", 2)?.id)
        assertNull(catalog.updateFor("a.b", 3))
        assertNull(catalog.updateFor("x.y", 1))
    }

    @Test fun unzipStaysInsideItsFolder() {
        val target = File(folder.root, "game")
        Store.unzip(zip("js/a.js" to "hi").inputStream(), target)
        assertEquals("hi", File(target, "js/a.js").readText())
        assertThrows(IOException::class.java) { Store.unzip(zip("../evil" to "x").inputStream(), target) }
    }

    @Test fun servesOnlyGameFiles() {
        val dir = folder.newFolder("g")
        File(dir, "index.html").writeText("page")
        File(folder.root, "secret").writeText("no")
        assertEquals("text/html", GameActivity.serve(dir, "/").mimeType)
        assertEquals(404, GameActivity.serve(dir, "/../secret").statusCode)
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }
}

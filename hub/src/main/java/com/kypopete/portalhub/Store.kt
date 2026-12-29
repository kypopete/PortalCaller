package com.kypopete.portalhub

import android.content.Context
import android.content.pm.PackageManager
import com.kypopete.common.Catalog
import com.kypopete.common.Item
import com.kypopete.common.ItemType
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Keeps the app list, artwork and games on the device. Call the network methods off the main thread. */
class Store(private val context: Context) {

    private val catalogFile = File(context.filesDir, "catalog.json")
    private val artDir = File(context.filesDir, "art")
    private val gamesDir = File(context.filesDir, "games")
    private val downloadDir = File(context.cacheDir, "downloads")

    fun cachedCatalog(): Catalog? =
        runCatching { Catalog.parse(catalogFile.readText()) }.getOrNull()

    /** Fetches the newest list, then any artwork and games that changed. Games need no install prompt. */
    fun sync(): Catalog = synchronized(LOCK) {
        val text = open(Catalog.ADDRESS) { it.readBytes().toString(Charsets.UTF_8) }
        val catalog = Catalog.parse(text)
        writeSafely(catalogFile, text)
        for (item in catalog.items) {
            // One broken download shouldn't stop the others; it's tried again on the next sync.
            runCatching { fetchArt(catalog, item) }
            if (item.type == ItemType.GAME) runCatching { fetchGame(catalog, item) {} }
        }
        removeOldFiles(catalog)
        catalog
    }

    fun art(item: Item): File? =
        item.artSha256?.let { File(artDir, it) }?.takeIf { it.exists() }

    private fun fetchArt(catalog: Catalog, item: Item) {
        val art = item.art ?: return
        val sha = item.artSha256 ?: return
        val target = File(artDir, sha)
        if (!target.exists()) download(catalog.url(art), sha, target) {}
    }

    // --- Games ---------------------------------------------------------------------------------

    fun gameDir(item: Item): File? =
        File(gamesDir, "${item.id}/${item.sha256}").takeIf { File(it, "index.html").exists() }

    fun fetchGame(catalog: Catalog, item: Item, progress: (Int) -> Unit): File = synchronized(LOCK) {
        gameDir(item)?.let { return it }
        val zip = File(downloadDir, "${item.id}.zip")
        download(catalog.url(item.file), item.sha256, zip, progress)
        val target = File(gamesDir, "${item.id}/${item.sha256}")
        val staging = File(gamesDir, "${item.id}/unpacking")
        staging.deleteRecursively()
        zip.inputStream().use { unzip(it, staging) }
        zip.delete()
        if (!File(staging, "index.html").exists()) throw IOException("${item.title} has no index.html")
        target.deleteRecursively()
        if (!staging.renameTo(target)) throw IOException("Couldn't save ${item.title}")
        target
    }

    private fun removeOldFiles(catalog: Catalog) {
        val art = catalog.items.mapNotNull { it.artSha256 }.toSet()
        artDir.listFiles()?.filter { it.name !in art }?.forEach { it.delete() }
        val games = catalog.items.filter { it.type == ItemType.GAME }.associateBy { it.id }
        gamesDir.listFiles()?.forEach { dir ->
            val item = games[dir.name]
            when {
                item == null -> dir.deleteRecursively()
                // Keep the old version until the new one has arrived.
                gameDir(item) != null ->
                    dir.listFiles()?.filter { it.name != item.sha256 }?.forEach { it.deleteRecursively() }
            }
        }
    }

    // --- Installed apps ------------------------------------------------------------------------

    fun installedVersion(packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).longVersionCode
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun fetchApk(catalog: Catalog, item: Item, progress: (Int) -> Unit): File {
        val apk = File(downloadDir, "${item.id}.apk")
        download(catalog.url(item.file), item.sha256, apk, progress)
        if (!signedLikeHub(apk)) {
            apk.delete()
            throw IOException("${item.title} isn't signed with your key")
        }
        return apk
    }

    @Suppress("DEPRECATION") // The replacement returns nothing for APK files on Android 9.
    private fun signedLikeHub(apk: File): Boolean {
        val pm = context.packageManager
        val flag = PackageManager.GET_SIGNATURES
        val theirs = pm.getPackageArchiveInfo(apk.path, flag)?.signatures?.toSet().orEmpty()
        val ours = pm.getPackageInfo(context.packageName, flag).signatures?.toSet().orEmpty()
        return theirs.isNotEmpty() && theirs == ours
    }

    // --- Files ---------------------------------------------------------------------------------

    private fun download(url: String, sha256: String, target: File, progress: (Int) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            openSized(url) { total ->
                { input: InputStream ->
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            done += n
                            if (total > 0) progress((done * 100 / total).toInt())
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != sha256) throw IOException("The download was damaged. Try again.")
            target.delete()
            if (!part.renameTo(target)) throw IOException("Couldn't save the download")
        } finally {
            part.delete()
        }
    }

    private fun <T> open(url: String, read: (InputStream) -> T): T = openSized(url) { _ -> read }

    private fun <T> openSized(url: String, reader: (Long) -> (InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        try {
            val code = connection.responseCode
            if (code == 404) throw IOException("Nothing has been released yet")
            if (code != 200) throw IOException("The download server answered $code")
            return connection.inputStream.use(reader(connection.contentLengthLong))
        } finally {
            connection.disconnect()
        }
    }

    private fun writeSafely(file: File, text: String) {
        val temp = File(file.path + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) throw IOException("Couldn't save ${file.name}")
    }

    companion object {
        /** The background job and the open screen use different Store objects, so they share one lock. */
        private val LOCK = Any()

        fun unzip(input: InputStream, target: File) {
            val root = target.canonicalPath + File.separator
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val file = File(target, entry.name)
                    if (!file.canonicalPath.startsWith(root)) throw IOException("Unsafe path in game file")
                    if (entry.isDirectory) {
                        file.mkdirs()
                    } else {
                        file.parentFile?.mkdirs()
                        file.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        }
    }
}

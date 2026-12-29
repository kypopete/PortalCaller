package com.kypopete.portcall

import android.os.Handler
import android.os.Looper
import com.kypopete.common.Catalog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Seals notes so the server can pass them on without reading them. Matches server/public/link.js. */
object Sealer {
    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    private fun cipher(mode: Int, key: String, iv: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(hash("portcall seal $key"), "AES"), GCMParameterSpec(128, iv))
    }

    fun room(key: String) = hash("portcall room $key").joinToString("") { "%02x".format(it) }

    fun seal(key: String, message: JSONObject): String {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val box = cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(message.toString().toByteArray())
        return Base64.getEncoder().encodeToString(iv + box)
    }

    fun unseal(key: String, sealed: String): JSONObject {
        val bytes = Base64.getDecoder().decode(sealed)
        val plain = cipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(12)).doFinal(bytes, 12, bytes.size - 12)
        return JSONObject(String(plain))
    }
}

/** The server's ordinary web requests. Call these off the main thread. */
object Server {
    val address: String get() = BuildConfig.SERVER
    val http: OkHttpClient = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()

    fun createInvite(key: String, name: String): String =
        ask("invite", JSONObject().put("key", key).put("name", name)).getString("code")

    fun claim(code: String): Contact =
        ask("invite/$code/claim", JSONObject()).let { Contact(it.getString("key"), it.getString("name")) }

    /** The project's app list, straight from GitHub. */
    fun catalog(): Catalog = http.newCall(Request.Builder().url(Catalog.ADDRESS).build()).execute().use {
        if (!it.isSuccessful) throw IOException("GitHub answered ${it.code}")
        Catalog.parse(it.body!!.string())
    }

    private fun ask(path: String, body: JSONObject): JSONObject {
        if (address.isEmpty()) throw IOException("Calling isn't set up yet. See \"Set up calling\" in the README.")
        val request = Request.Builder().url("$address/api/$path")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            val answer = runCatching { JSONObject(response.body!!.string()) }.getOrDefault(JSONObject())
            if (!response.isSuccessful) throw IOException(answer.optString("error", "The server answered ${response.code}"))
            return answer
        }
    }
}

/** A live connection to one contact. Everything here happens on the main thread. */
class Link(val contact: Contact, private val myId: String, private val events: Events) {

    interface Events {
        fun online(link: Link)
        fun message(link: Link, message: JSONObject)
        fun gone(link: Link)
    }

    var online = false
        private set
    private val main = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var closed = false
    private var wait = 1000L
    private var onIce: ((JSONArray?) -> Unit)? = null

    private val beat = object : Runnable {
        override fun run() {
            // The server uses these to tell a device that's really here from one that lost its Wi-Fi.
            socket?.send("ping")
            main.postDelayed(this, 25_000)
        }
    }
    private val reopen = Runnable { waiting = false; open() }
    private var waiting = false

    init { open(); beat.run() }

    /** Call when the network comes back, so nobody waits out the delay between tries. */
    fun retryNow() {
        if (!waiting) return
        main.removeCallbacks(reopen)
        wait = 1000
        reopen.run()
    }

    private fun open() {
        if (closed || Server.address.isEmpty()) return
        val url = "${Server.address}/api/pair/${Sealer.room(contact.key)}?m=$myId"
        socket = Server.http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            private var over = false
            override fun onOpen(webSocket: WebSocket, response: Response) = later { wait = 1000 }
            override fun onMessage(webSocket: WebSocket, text: String) = later { if (text != "pong") runCatching { receive(JSONObject(text)) } }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                later { ended(retry = code != REPLACED && code != UNLINKED) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                later { ended(retry = response?.code != 403) }

            private fun later(job: () -> Unit) { main.post { if (webSocketIsCurrent()) job() } }
            private fun webSocketIsCurrent() = !over && !closed
            private fun ended(retry: Boolean) {
                over = true
                setOnline(false)
                if (retry) { waiting = true; main.postDelayed(reopen, wait) }
                wait = (wait * 2).coerceAtMost(30_000)
            }
        })
    }

    private fun receive(note: JSONObject) {
        when (note.getString("t")) {
            "peer" -> setOnline(note.getBoolean("online"))
            "gone" -> events.gone(this)
            "ice" -> onIce?.invoke(note.optJSONArray("servers"))
            "m" -> events.message(this, Sealer.unseal(contact.key, note.getString("d")))
        }
    }

    private fun setOnline(now: Boolean) {
        online = now
        events.online(this)
    }

    fun send(message: JSONObject) {
        socket?.send(JSONObject().put("t", "m").put("d", Sealer.seal(contact.key, message)).toString())
    }

    /** Asks which helper servers to use for a call. Gives null if the answer takes too long. */
    fun iceServers(then: (JSONArray?) -> Unit) {
        var answered = false
        val once = { servers: JSONArray? -> if (!answered) { answered = true; onIce = null; then(servers) } }
        onIce = once
        socket?.send("""{"t":"ice"}""")
        main.postDelayed({ once(null) }, 4000)
    }

    fun close(forget: Boolean = false) {
        if (forget) socket?.send("""{"t":"forget"}""")
        closed = true
        main.removeCallbacksAndMessages(null)
        socket?.close(1000, null)
    }

    private companion object {
        const val REPLACED = 4001
        const val UNLINKED = 4002
    }
}

package com.kypopete.portcall

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64

/** Someone we're linked with. [key] is shared only by the two devices, and never changes. */
class Contact(val key: String, var name: String)

/** What this Portal remembers: who it is, who it's linked with, and its settings. */
class Contacts(context: Context) {
    private val prefs = context.getSharedPreferences("portcall", Context.MODE_PRIVATE)

    val id: String = prefs.getString("id", null) ?: randomId(16).also { prefs.edit().putString("id", it).apply() }

    var name: String
        get() = prefs.getString("name", "").orEmpty()
        set(value) = prefs.edit().putString("name", value.trim()).apply()

    /** True to use the Portal's own echo and noise processing; false to use WebRTC's. */
    var portalSound: Boolean
        get() = prefs.getBoolean("portalSound", false)
        set(value) = prefs.edit().putBoolean("portalSound", value).apply()

    val all = mutableListOf<Contact>().apply {
        val list = JSONArray(prefs.getString("contacts", "[]"))
        for (i in 0 until list.length()) list.getJSONObject(i).let { add(Contact(it.getString("key"), it.getString("name"))) }
    }

    fun save() {
        val list = JSONArray(all.map { JSONObject().put("key", it.key).put("name", it.name) })
        prefs.edit().putString("contacts", list.toString()).apply()
    }

    companion object {
        /** A contact made by an invite that nobody has answered yet. */
        const val WAITING = ""

        fun randomId(bytes: Int): String {
            val random = ByteArray(bytes).also(SecureRandom()::nextBytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(random)
        }
    }
}

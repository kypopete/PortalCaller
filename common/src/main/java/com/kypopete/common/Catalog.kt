package com.kypopete.common

import org.json.JSONObject

enum class ItemType { HUB, APP, GAME }

/** One app or game that the hub can install. Files are named relative to [Catalog.base]. */
data class Item(
    val id: String,
    val type: ItemType,
    val title: String,
    val tagline: String,
    val colour: String,
    val file: String,
    val sha256: String,
    val art: String?,
    val artSha256: String?,
    val packageName: String?,
    val versionCode: Long,
    val versionName: String,
)

data class Catalog(val base: String, val items: List<Item>) {

    fun url(file: String) = base + file

    /** The entry for an installed app, if the list has a newer version of it. */
    fun updateFor(packageName: String, installed: Long): Item? =
        items.firstOrNull { it.packageName == packageName && it.versionCode > installed }

    companion object {
        /** The newest release always answers at this address. */
        const val ADDRESS = "https://github.com/kypopete/PortalCaller/releases/latest/download/catalog.json"

        /** Portal Hub, and the extra an app passes it (its own package name) to be updated straight away. */
        const val HUB = "com.kypopete.portalhub"
        const val UPDATE_ME = "com.kypopete.portalhub.UPDATE_ME"

        /** Downloads may only come from this project's own releases. */
        const val TRUSTED_BASE = "https://github.com/kypopete/PortalCaller/releases/download/"
        private const val SCHEMA = 1

        private val ID = Regex("[a-z0-9][a-z0-9-]{0,40}")
        private val FILE = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        private val SHA = Regex("[0-9a-f]{64}")
        private val COLOUR = Regex("#[0-9A-Fa-f]{6}")

        /** Throws if the catalogue is unusable; skips single entries that this hub can't understand. */
        fun parse(text: String): Catalog {
            val json = JSONObject(text)
            require(json.getInt("schema") == SCHEMA) { "This app list needs a newer Portal Hub" }
            val base = json.getString("base")
            require(base.startsWith(TRUSTED_BASE) && base.endsWith("/")) { "Untrusted download address" }
            val array = json.getJSONArray("items")
            val items = (0 until array.length()).mapNotNull { i ->
                runCatching { item(array.getJSONObject(i)) }.getOrNull()
            }
            return Catalog(base, items.distinctBy { it.id })
        }

        private fun item(o: JSONObject): Item {
            val type = ItemType.valueOf(o.getString("type").uppercase())
            val art = o.optString("art").ifEmpty { null }
            return Item(
                id = o.getString("id").matching(ID),
                type = type,
                title = o.getString("title"),
                tagline = o.optString("tagline"),
                colour = o.optString("colour", "#6C5CE7").matching(COLOUR),
                file = o.getString("file").matching(FILE),
                sha256 = o.getString("sha256").matching(SHA),
                art = art?.matching(FILE),
                artSha256 = art?.let { o.getString("artSha256").matching(SHA) },
                packageName = if (type == ItemType.GAME) null else o.getString("package"),
                versionCode = o.optLong("versionCode", 0),
                versionName = o.optString("versionName"),
            )
        }

        private fun String.matching(rule: Regex): String {
            require(rule.matches(this)) { "Bad value in app list: $this" }
            return this
        }
    }
}

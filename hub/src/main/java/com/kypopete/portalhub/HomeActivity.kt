package com.kypopete.portalhub

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import com.kypopete.common.Backdrop
import com.kypopete.common.Catalog
import com.kypopete.common.Item
import com.kypopete.common.ItemType
import com.kypopete.common.Ui
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.Executors

/** The home screen: what's focused is described at the top, with apps and games in rows below. */
class HomeActivity : Activity() {

    /** Everything a tile needs. [action] is the word shown beside OK. */
    private class Tile(
        val id: String,
        val title: String,
        val tagline: String,
        val colour: Int,
        val action: String,
        val badge: String? = null,
        val icon: Int = R.drawable.ic_app,
        val item: Item? = null,
        val run: () -> Unit,
    )

    private lateinit var store: Store
    internal var sync: () -> Catalog = { store.sync() } // Replaced in tests
    private lateinit var backdrop: Backdrop
    private lateinit var title: TextView
    private lateinit var tagline: TextView
    private lateinit var action: TextView
    private lateinit var status: TextView
    private lateinit var rows: LinearLayout
    private lateinit var scroller: ScrollView

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var catalog: Catalog? = null
    private var focusedId: String? = null
    private var busy = false
    private var lastSync = 0L

    /** An app that sent someone here to update it. It's reopened once that's done. */
    private var sentBy: String? = null
    private var reopen: Item? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext)
        catalog = store.cachedCatalog()
        setContentView(buildScreen())
        Installer.onResult = { message ->
            busy = false
            showRows()
            say(message ?: "Installed")
            val sender = reopen
            reopen = null
            if (message == null && sender != null) openApp(sender)
        }
        SyncJob.schedule(this)
        sentBy = intent.getStringExtra(Catalog.UPDATE_ME)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sentBy = intent.getStringExtra(Catalog.UPDATE_ME)
    }

    override fun onResume() {
        super.onResume()
        showRows() // An app may have been installed or removed while we were away.
        val stale = lastSync == 0L || SystemClock.elapsedRealtime() - lastSync > REFRESH_AFTER
        if (busy) return
        if (sentBy != null) checkForUpdates(quiet = false) else if (stale) checkForUpdates(quiet = true)
    }

    override fun onDestroy() {
        Installer.onResult = null
        worker.shutdown()
        super.onDestroy()
    }

    // --- Screen --------------------------------------------------------------------------------

    private fun buildScreen(): View {
        val side = Ui.ui(this, 48)
        backdrop = Backdrop(this)

        val brand = Ui.text(this, 17f, Ui.PAPER, bold = true).apply { text = getString(R.string.app_name) }
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "H:mm"
            setTextColor(Ui.PAPER)
            typeface = Ui.bold(context)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.u(context, 17f))
        }
        status = Ui.text(this, 13f, Ui.MUTED).apply {
            gravity = Gravity.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, Ui.ui(context, 30), side, 0)
            addView(brand)
            addView(status, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = Ui.ui(context, 20) })
            addView(clock)
        }

        title = Ui.text(this, 46f, Ui.PAPER, bold = true).apply { maxLines = 1 }
        tagline = Ui.text(this, 18f, Ui.MUTED).apply { maxLines = 2 }
        action = Ui.text(this, 15f, Ui.GOLD, bold = true)
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, 0, side, 0)
            addView(title)
            addView(tagline, LinearLayout.LayoutParams(Ui.ui(context, 620), WRAP_CONTENT).apply { topMargin = Ui.ui(context, 8) })
            addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = Ui.ui(context, 14) })
        }

        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, Ui.ui(context, 170)) // Room for the last row to scroll to the top.
        }
        scroller = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            clipToPadding = false
            addView(rows)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(hero, LinearLayout.LayoutParams(MATCH_PARENT, Ui.ui(context, 172)))
            addView(scroller, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        return FrameLayout(this).apply {
            setBackgroundColor(Ui.INK)
            addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    private fun showRows() {
        val wanted = focusedId
        val items = catalog?.items.orEmpty()
        val groups = listOf(
            "Games" to items.filter { it.type == ItemType.GAME }.map(::gameTile),
            "Apps" to items.filter { it.type == ItemType.APP }.map(::appTile),
            "This Portal" to toolTiles(items.firstOrNull { it.type == ItemType.HUB }),
        ).filter { it.second.isNotEmpty() }

        rows.removeAllViews()
        val cards = mutableListOf<CardView>()
        for ((name, tiles) in groups) {
            val heading = Ui.text(this, 14f, Ui.MUTED, bold = true).apply { text = name }
            val strip = LinearLayout(this).apply {
                clipChildren = false
                clipToPadding = false
                setPadding(Ui.ui(context, 48), Ui.ui(context, 10), Ui.ui(context, 48), Ui.ui(context, 16))
            }
            tiles.forEach { tile ->
                val card = card(tile, heading)
                cards += card
                strip.addView(card, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = Ui.ui(this@HomeActivity, 14) })
            }
            rows.addView(
                heading,
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = Ui.ui(this@HomeActivity, 48) },
            )
            rows.addView(
                HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    isFocusable = false
                    clipToPadding = false
                    clipChildren = false
                    addView(strip)
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
            )
        }
        (cards.firstOrNull { it.tag == wanted } ?: cards.first()).requestFocus()
    }

    private fun card(tile: Tile, heading: View) = CardView(
        this, tile.title, tile.colour, tile.item?.let(store::art), getDrawable(tile.icon), tile.badge,
    ).apply {
        tag = tile.id
        setOnFocusChangeListener { _, focused ->
            if (focused) { describe(tile); scroller.smoothScrollTo(0, heading.top) }
        }
        setOnClickListener { if (!busy) tile.run() }
    }

    private fun describe(tile: Tile) {
        focusedId = tile.id
        backdrop.glowTo(tile.colour)
        title.text = tile.title
        tagline.text = tile.tagline
        if (!busy) action.text = "OK  ·  ${tile.action}"
    }

    private fun say(message: String) {
        status.text = message
        main.removeCallbacksAndMessages(CLEAR)
        main.postAtTime({ status.text = "" }, CLEAR, SystemClock.uptimeMillis() + 8_000)
    }

    // --- Tiles ---------------------------------------------------------------------------------

    private fun gameTile(item: Item): Tile {
        val ready = store.gameDir(item) != null
        return Tile(
            item.id, item.title, item.tagline, Color.parseColor(item.colour),
            action = if (ready) "Play" else "Download and play",
            icon = R.drawable.ic_game, item = item,
        ) { playGame(item) }
    }

    private fun appTile(item: Item): Tile {
        val installed = item.packageName?.let(store::installedVersion)
        val update = installed != null && installed < item.versionCode
        return Tile(
            item.id, item.title, item.tagline, Color.parseColor(item.colour),
            action = when {
                installed == null -> "Install"
                update -> "Update to ${item.versionName}"
                else -> "Open"
            },
            badge = if (installed == null) "NEW" else if (update) "UPDATE" else null,
            item = item,
        ) { if (installed == null || update) installApp(item) else openApp(item) }
    }

    private fun toolTiles(hub: Item?): List<Tile> {
        val newer = hub?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        return listOf(
            if (newer != null) {
                Tile(
                    "updates", "Update Portal Hub", "Version ${newer.versionName} is ready. The hub closes while it updates.",
                    Color.parseColor("#E8793E"), "Update", badge = "UPDATE", icon = R.drawable.ic_update,
                ) { installApp(newer) }
            } else {
                Tile(
                    "updates", "Check for updates", "New games download by themselves. You have Portal Hub ${BuildConfig.VERSION_NAME}.",
                    Color.parseColor("#2A9D8F"), "Check now", icon = R.drawable.ic_update,
                ) { checkForUpdates(quiet = false) }
            },
            Tile(
                "device", "Device check", "Test the remote or a gamepad, and see what's inside this Portal.",
                Color.parseColor("#4C6FBF"), "Open", icon = R.drawable.ic_remote,
            ) { startActivity(Intent(this, DeviceCheckActivity::class.java)) },
        )
    }

    // --- Actions -------------------------------------------------------------------------------

    private fun checkForUpdates(quiet: Boolean) {
        if (!quiet || catalog == null) say("Checking for updates…")
        lastSync = SystemClock.elapsedRealtime()
        work({ sync() }, blocking = false) { result ->
            result.onSuccess {
                catalog = it
                val sender = takeSender(it)
                if (sender != null) focusedId = sender.id
                showRows()
                when {
                    sender != null -> { reopen = sender; installApp(sender) }
                    quiet -> status.text = ""
                    else -> say(updateSummary(it))
                }
            }.onFailure {
                lastSync = 0
                sentBy = null
                if (!quiet || catalog == null) say(explain(it))
            }
        }
    }

    private fun takeSender(list: Catalog): Item? {
        val name = sentBy ?: return null
        sentBy = null
        return list.updateFor(name, store.installedVersion(name) ?: return null)
    }

    private fun updateSummary(list: Catalog): String {
        val waiting = list.items.count { item ->
            val name = item.packageName ?: return@count false
            list.updateFor(name, store.installedVersion(name) ?: return@count false) != null
        }
        return when (waiting) {
            0 -> "Everything is up to date"
            1 -> "1 update is ready"
            else -> "$waiting updates are ready"
        }
    }

    private fun playGame(item: Item) {
        store.gameDir(item)?.let { return startActivity(GameActivity.intent(this, item, it)) }
        val list = catalog ?: return
        work({ store.fetchGame(list, item, ::showProgress) }) { result ->
            result.onSuccess { startActivity(GameActivity.intent(this, item, it)) }
                .onFailure { showRows(); say(explain(it)) }
        }
    }

    private fun installApp(item: Item) {
        val list = catalog ?: return
        val packageName = item.packageName ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            return say("Portal Hub isn't allowed to install apps yet. Run the setup wizard on your PC again.")
        }
        work({ Installer.install(applicationContext, store.fetchApk(list, item, ::showProgress), packageName) }) { result ->
            result.onSuccess { action.text = "Say yes when Android asks" }
                .onFailure { showRows(); say(explain(it)) }
        }
    }

    private fun openApp(item: Item) {
        val name = item.packageName ?: return
        val intent = packageManager.getLeanbackLaunchIntentForPackage(name) ?: packageManager.getLaunchIntentForPackage(name)
        if (intent != null) startActivity(intent) else say("${item.title} can't be opened")
    }

    /** Runs [job] in the background. A blocking job stops other tiles being pressed until it ends. */
    private fun <T> work(job: () -> T, blocking: Boolean = true, done: (Result<T>) -> Unit) {
        if (blocking) {
            busy = true
            action.text = "Getting ready…"
        }
        worker.execute {
            val result = runCatching(job)
            main.post {
                if (isDestroyed) return@post
                if (blocking) busy = false
                done(result)
            }
        }
    }

    private fun showProgress(percent: Int) {
        main.post { if (busy) action.text = "Downloading  $percent%" }
    }

    private fun explain(error: Throwable) = when (error) {
        is UnknownHostException -> "No internet connection"
        is IOException, is IllegalArgumentException -> error.message ?: "Something went wrong"
        else -> "The app list couldn't be read"
    }

    companion object {
        private const val REFRESH_AFTER = 10 * 60 * 1000L
        private val CLEAR = Any()
    }
}

package com.kypopete.portcall

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.kypopete.common.Catalog
import com.kypopete.common.Item
import org.json.JSONObject
import kotlin.concurrent.thread

/** Holds the links and the current call for the whole app, whichever screen is showing. */
class PortCallApp : Application(), Link.Events {

    lateinit var contacts: Contacts
        private set
    val links = mutableMapOf<String, Link>()
    var call: Call? = null
        private set
    /** The visible screen, told whenever a contact changes. */
    var onChange: (() -> Unit)? = null

    /** A newer PortCall on GitHub, if there is one. */
    var update: Item? = null
        internal set
    private var checkedAt = 0L

    override fun onCreate() {
        super.onCreate()
        contacts = Contacts(this)
        contacts.all.forEach(::connect)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Handler(Looper.getMainLooper()).post { links.values.forEach(Link::retryNow) }
            }
        })
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(READY, "Ready for calls", NotificationManager.IMPORTANCE_MIN),
                NotificationChannel(INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
            ),
        )
    }

    // --- Updates -------------------------------------------------------------------------------

    /** Asks GitHub for a newer version, at most once an hour. Failing quietly is fine: it tries again. */
    fun checkForUpdate() {
        val now = SystemClock.elapsedRealtime()
        if (checkedAt != 0L && now - checkedAt < HOUR) return
        checkedAt = now
        thread {
            val result = runCatching { Server.catalog().updateFor(packageName, BuildConfig.VERSION_CODE.toLong()) }
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { update = it; onChange?.invoke() }.onFailure { checkedAt = 0 }
            }
        }
    }

    /** Portal Hub does the installing, because it already has permission. Null if it isn't on this Portal. */
    fun updater(): Intent? {
        val hub = packageManager.getLeanbackLaunchIntentForPackage(Catalog.HUB)
            ?: packageManager.getLaunchIntentForPackage(Catalog.HUB)
        return hub?.putExtra(Catalog.UPDATE_ME, packageName)
    }

    // --- Contacts ------------------------------------------------------------------------------

    fun add(contact: Contact) {
        contacts.all += contact
        contacts.save()
        connect(contact)
        StayReachable.start(this)
        onChange?.invoke()
    }

    fun remove(contact: Contact, tellThem: Boolean) {
        call?.takeIf { it.link.contact === contact }?.hangUp()
        links.remove(contact.key)?.close(forget = tellThem)
        contacts.all.remove(contact)
        contacts.save()
        onChange?.invoke()
    }

    fun rename(name: String) {
        contacts.name = name
        links.values.filter { it.online }.forEach(::hello)
    }

    private fun connect(contact: Contact) {
        links[contact.key] = Link(contact, contacts.id, this)
    }

    private fun hello(link: Link) = link.send(JSONObject().put("k", "hello").put("name", contacts.name))

    override fun online(link: Link) {
        if (link.online) hello(link) else call?.takeIf { it.link === link }?.lostThem()
        onChange?.invoke()
    }

    override fun gone(link: Link) = remove(link.contact, tellThem = false)

    // --- Calls ---------------------------------------------------------------------------------

    fun start(contact: Contact) {
        val link = links[contact.key]
        // Their ring arrived just before the press, so both want the same call.
        call?.takeIf { it.link === link && it.state == Call.State.RINGING }?.let { return it.answer() }
        if (call != null || link == null || !link.online) return
        begin(link).ring(contacts.id)
        showCall()
    }

    private fun begin(link: Link, id: String = Contacts.randomId(16)): Call {
        val made = Call(this, link, contacts.portalSound, id)
        made.onEnd = {
            if (call === made) call = null
            getSystemService(NotificationManager::class.java).cancel(INCOMING_ID)
        }
        call = made
        return made
    }

    override fun message(link: Link, message: JSONObject) {
        val current = call
        when (message.getString("k")) {
            "hello" -> {
                val name = message.optString("name").trim().take(30)
                if (name.isNotEmpty() && name != link.contact.name) {
                    link.contact.name = name
                    contacts.save()
                    onChange?.invoke()
                }
            }
            "ring" -> {
                val id = message.getString("call")
                if (current == null) {
                    begin(link, id).incoming()
                    showCall()
                } else if (current.link === link && current.state == Call.State.CALLING) {
                    // Both rang at once. Both sides keep the call from the lower ID.
                    if (contacts.id < message.getString("from")) return
                    current.end("")
                    begin(link, id).answer()
                    showCall()
                } else {
                    link.send(JSONObject().put("k", "busy").put("call", id))
                }
            }
            else -> if (current?.link === link) current.receive(message)
        }
    }

    private fun showCall() {
        val intent = Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        val ringing = call?.takeIf { it.state == Call.State.RINGING } ?: return
        // From Android 10, a call that arrives while another app is open has to come through a notification.
        val open = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, INCOMING)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("${ringing.link.contact.name} is calling")
            .setCategory(Notification.CATEGORY_CALL)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .build()
        getSystemService(NotificationManager::class.java).notify(INCOMING_ID, notice)
    }

    companion object {
        const val READY = "ready"
        private const val INCOMING = "incoming"
        private const val INCOMING_ID = 2
        private const val HOUR = 60 * 60 * 1000L
    }
}

/** Keeps the app running so calls can arrive at any time. Portals have no Google push service. */
class StayReachable : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(this, 1, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(
            1,
            Notification.Builder(this, PortCallApp.READY)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle("PortCall is ready for calls")
                .setContentIntent(open)
                .build(),
        )
        return START_STICKY
    }

    companion object {
        fun start(context: Context) {
            context.startForegroundService(Intent(context, StayReachable::class.java))
        }
    }
}

class StartAtBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PortCallApp
        if (app.contacts.all.isNotEmpty()) StayReachable.start(context)
    }
}

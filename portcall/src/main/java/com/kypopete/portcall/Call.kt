package com.kypopete.portcall

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.Priority
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer

/** Finds and opens the Portal's camera, for calls and for scanning codes. */
object Camera {
    val egl: EglBase by lazy { EglBase.create() }

    fun open(context: Context): CameraVideoCapturer? {
        val cameras = if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(true)
        val names = cameras.deviceNames
        val name = names.firstOrNull(cameras::isFrontFacing) ?: names.firstOrNull() ?: return null
        return cameras.createCapturer(name, null)
    }
}

/**
 * One call. The caller rings, the other side accepts, and only then does the caller send an offer.
 * The same steps as server/public/call.js. Everything here happens on the main thread.
 */
class Call(
    private val context: Context,
    val link: Link,
    private val portalSound: Boolean,
    val id: String = Contacts.randomId(16),
) {
    enum class State { NEW, CALLING, RINGING, CONNECTING, LIVE, ENDED }

    interface Watcher {
        fun changed(call: Call)
        fun played(message: JSONObject)
    }

    var state = State.NEW
        private set
    var reason = ""
        private set
    var myVideo: VideoTrack? = null
        private set
    var theirVideo: VideoTrack? = null
        private set
    var watcher: Watcher? = null
    var onEnd: () -> Unit = {}

    private val main = Handler(Looper.getMainLooper())
    private var outgoing = false
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var camera: CameraVideoCapturer? = null
    private var cameraHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var microphone: AudioTrack? = null
    private var audioSource: org.webrtc.AudioSource? = null
    private val early = mutableListOf<IceCandidate>()
    private var described = false
    private var channel: DataChannel? = null
    private val quality = Quality()
    private var watching = false
    private var lost = false

    /** Said over the picture when the connection is having trouble. */
    val note get() = if (lost) "Reconnecting…" else if (quality.weak) "Weak connection" else ""

    /** The device that rang keeps the score in games, so the two never disagree. */
    val hosting get() = outgoing
    val canPlay get() = channel?.state() == DataChannel.State.OPEN

    var muted = false
        set(value) { field = value; microphone?.setEnabled(!value); watcher?.changed(this) }
    var cameraOff = false
        set(value) { field = value; myVideo?.setEnabled(!value); watcher?.changed(this) }

    // --- Starting and ending -------------------------------------------------------------------

    fun ring(myId: String) {
        outgoing = true
        to(State.CALLING)
        say("ring") { put("from", myId) }
        main.postDelayed({ hangUp("No answer") }, 45_000)
    }

    fun incoming() {
        to(State.RINGING)
        main.postDelayed({ end("Missed call") }, 50_000)
    }

    fun answer() {
        if (state != State.RINGING && state != State.NEW) return
        connecting()
        prepare { say("accept") }
    }

    /** Every call has to connect or give up, so nobody is left looking at "Connecting…". */
    private fun connecting() {
        main.removeCallbacksAndMessages(null)
        to(State.CONNECTING)
        main.postAtTime({ hangUp("The two devices couldn’t connect") }, CONNECT, SystemClock.uptimeMillis() + 30_000)
    }

    /** The other device left before the call began. Once it's live, the call no longer needs the server. */
    fun lostThem() {
        if (state == State.CALLING) end("They’re not online any more")
        if (state == State.RINGING) end("Missed call")
    }

    fun decline() { say("decline"); end("Declined") }
    fun hangUp(why: String = "Call ended") { say("hangup"); end(why) }

    fun end(why: String) {
        if (state == State.ENDED) return
        main.removeCallbacksAndMessages(null)
        reason = why
        // Screens let go of the video before it's thrown away.
        to(State.ENDED)
        runCatching { camera?.stopCapture() }
        camera?.dispose()
        cameraHelper?.dispose()
        channel?.dispose()
        channel = null
        peer?.dispose()
        videoSource?.dispose()
        audioSource?.dispose()
        factory?.dispose()
        myVideo = null
        theirVideo = null
        peer = null
        val audio = context.getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_NORMAL
        onEnd()
    }

    private fun to(next: State) {
        state = next
        watcher?.changed(this)
    }

    private fun say(kind: String, more: JSONObject.() -> Unit = {}) =
        link.send(JSONObject().put("k", kind).put("call", id).apply(more))

    // --- Notes from the other side -------------------------------------------------------------

    fun receive(message: JSONObject) {
        if (message.optString("call") != id || state == State.ENDED) return
        when (message.getString("k")) {
            "accept" -> if (outgoing && state == State.CALLING) {
                connecting()
                prepare { peer?.createOffer(described { sendDescription(it) }, MediaConstraints()) }
            }
            "sdp" -> {
                val type = SessionDescription.Type.fromCanonicalForm(message.getString("type"))
                peer?.setRemoteDescription(done {
                    described = true
                    early.forEach { peer?.addIceCandidate(it) }
                    early.clear()
                    if (type == SessionDescription.Type.OFFER) {
                        peer?.createAnswer(described { sendDescription(it) }, MediaConstraints())
                    }
                }, SessionDescription(type, message.getString("sdp")))
            }
            "ice" -> {
                val candidate = IceCandidate(message.getString("mid"), message.getInt("line"), message.getString("candidate"))
                if (described) peer?.addIceCandidate(candidate) else early += candidate
            }
            "decline" -> end("They can’t talk right now")
            "busy" -> end("They’re on another call")
            "hangup" -> end(if (state == State.RINGING) "Missed call" else "Call ended")
        }
    }

    private fun sendDescription(description: SessionDescription) {
        peer?.setLocalDescription(done {
            say("sdp") { put("type", description.type.canonicalForm()).put("sdp", description.description) }
        }, description)
    }

    // --- Camera, sound and connection ----------------------------------------------------------

    private fun prepare(ready: () -> Unit) = link.iceServers { servers ->
        if (state != State.ENDED) {
            runCatching { connect(servers); ready() }.onFailure { hangUp("The camera or microphone couldn’t start") }
        }
    }

    private fun connect(servers: JSONArray?) {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions(),
        )
        val sound = soundModule()
        val made = PeerConnectionFactory.builder()
            .setAudioDeviceModule(sound)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(Camera.egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(Camera.egl.eglBaseContext))
            .createPeerConnectionFactory()
        sound.release()
        factory = made

        val config = PeerConnection.RTCConfiguration(iceServers(servers)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE // One route for everything connects faster.
        }
        val connection = checkNotNull(made.createPeerConnection(config, Observer()))
        peer = connection

        // Both sides open the same channel, for games played during the call.
        channel = connection.createDataChannel("play", DataChannel.Init().apply { negotiated = true; id = 1 }).also { made ->
            made.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(previous: Long) {}
                override fun onStateChange() { main.post { watcher?.changed(this@Call) } }
                override fun onMessage(buffer: DataChannel.Buffer) {
                    val bytes = ByteArray(buffer.data.remaining()).also(buffer.data::get) // Only valid until this returns
                    main.post { if (state == State.LIVE) runCatching { watcher?.played(JSONObject(String(bytes))) } }
                }
            })
        }

        // WebRTC's own processing is switched on only when the Portal's isn't, so the two never fight.
        val own = (!portalSound).toString()
        audioSource = made.createAudioSource(MediaConstraints().apply {
            listOf("googEchoCancellation", "googNoiseSuppression", "googAutoGainControl", "googHighpassFilter")
                .forEach { mandatory += MediaConstraints.KeyValuePair(it, own) }
        })
        microphone = made.createAudioTrack("sound", audioSource).also {
            it.setEnabled(!muted)
            connection.addTrack(it, listOf("me"))
        }
        // No camera still leaves a sound-only call.
        Camera.open(context)?.let { capturer ->
            camera = capturer
            val helper = SurfaceTextureHelper.create("camera", Camera.egl.eglBaseContext).also { cameraHelper = it }
            val source = made.createVideoSource(false).also { videoSource = it }
            capturer.initialize(helper, context, source.capturerObserver)
            capturer.startCapture(1280, 720, 30)
            myVideo = made.createVideoTrack("picture", source).also {
                it.setEnabled(!cameraOff)
                connection.addTrack(it, listOf("me"))
            }
        }
        watcher?.changed(this)
    }

    private fun soundModule(): JavaAudioDeviceModule {
        val audio = context.getSystemService(AudioManager::class.java)
        // The Portal's own processing works on phone-style calls. Otherwise play the call like a
        // film, which every TV and speaker setup can do.
        audio.mode = if (portalSound) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        if (portalSound) audio.isSpeakerphoneOn = true
        return JavaAudioDeviceModule.builder(context)
            .setAudioSource(if (portalSound) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC)
            .setUseHardwareAcousticEchoCanceler(portalSound)
            .setUseHardwareNoiseSuppressor(portalSound)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (portalSound) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .createAudioDeviceModule()
    }

    private fun iceServers(servers: JSONArray?): List<PeerConnection.IceServer> {
        if (servers == null) return listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
        return (0 until servers.length()).map { i ->
            val server = servers.getJSONObject(i)
            val urls = server.optJSONArray("urls") ?: JSONArray().put(server.getString("urls"))
            PeerConnection.IceServer.builder((0 until urls.length()).map(urls::getString))
                .setUsername(server.optString("username"))
                .setPassword(server.optString("credential"))
                .createIceServer()
        }
    }

    // --- Keeping it going on weak Wi-Fi --------------------------------------------------------

    private fun after(delay: Long, token: Any, job: () -> Unit) = main.postAtTime(job, token, SystemClock.uptimeMillis() + delay)

    private fun connected() {
        main.removeCallbacksAndMessages(LOST)
        main.removeCallbacksAndMessages(CONNECT)
        lost = false
        to(State.LIVE)
        if (!watching) {
            watching = true
            applyQuality()
            // The first few seconds always look slow, while the connection finds its speed.
            after(6000, WATCH, ::measure)
        }
    }

    /** The network went away mid-call. Keep the call open and look for a new way through. */
    private fun dropped() {
        if (lost || state != State.LIVE) return
        lost = true
        watcher?.changed(this)
        after(30_000, LOST) { hangUp("The connection dropped") }
        if (outgoing) after(4000, LOST, ::mend)
    }

    private fun mend() {
        val again = MediaConstraints().apply { mandatory += MediaConstraints.KeyValuePair("IceRestart", "true") }
        peer?.createOffer(described { sendDescription(it) }, again)
        after(4000, LOST, ::mend)
    }

    private fun measure() {
        after(2000, WATCH, ::measure)
        if (lost) return
        peer?.getStats { report ->
            var kbps = Double.MAX_VALUE
            var loss = 0.0
            var struggling = false
            for (stat in report.statsMap.values) {
                val facts = stat.members
                when (stat.type) {
                    "candidate-pair" -> if (facts["nominated"] == true) (facts["availableOutgoingBitrate"] as? Number)?.let { kbps = it.toDouble() / 1000 }
                    "remote-inbound-rtp" -> if (facts["kind"] == "video") (facts["fractionLost"] as? Number)?.let { loss = it.toDouble() }
                    "outbound-rtp" -> if (facts["kind"] == "video") struggling = facts["qualityLimitationReason"] == "cpu"
                }
            }
            main.post {
                if (state == State.LIVE && quality.reading(kbps, loss, struggling)) {
                    applyQuality()
                    watcher?.changed(this)
                }
            }
        }
    }

    /** Sets the picture size, and lets sound go first when there isn't room for both. */
    private fun applyQuality() {
        for (sender in peer?.senders.orEmpty()) {
            val settings = sender.parameters
            val encoding = settings.encodings.firstOrNull() ?: continue
            if (sender.track() is VideoTrack) {
                // Our steps choose the size, so when it's tight drop a few frames rather than blur the picture.
                settings.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
                encoding.scaleResolutionDownBy = quality.now.scale
                encoding.maxFramerate = quality.now.fps
                encoding.maxBitrateBps = quality.now.kbps * 1000
            } else {
                encoding.bitratePriority = 4.0
                encoding.networkPriority = Priority.HIGH
            }
            sender.parameters = settings
        }
    }

    fun play(message: JSONObject) {
        if (!canPlay) return
        channel?.send(DataChannel.Buffer(ByteBuffer.wrap(message.toString().toByteArray()), false))
    }

    /** WebRTC reports on its own threads; every report is moved to the main one. */
    private inner class Observer : PeerConnection.Observer {
        private fun later(job: () -> Unit) { main.post { if (state != State.ENDED) job() } }

        override fun onIceCandidate(candidate: IceCandidate) = later {
            say("ice") { put("candidate", candidate.sdp).put("mid", candidate.sdpMid).put("line", candidate.sdpMLineIndex) }
        }
        override fun onTrack(transceiver: RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.let { later { theirVideo = it; watcher?.changed(this@Call) } }
        }
        override fun onConnectionChange(now: PeerConnection.PeerConnectionState) = later {
            when (now) {
                PeerConnection.PeerConnectionState.CONNECTED -> connected()
                PeerConnection.PeerConnectionState.DISCONNECTED -> dropped()
                PeerConnection.PeerConnectionState.FAILED ->
                    if (state == State.LIVE) dropped() else hangUp("The two devices couldn’t connect")
                else -> {}
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
    }

    private fun described(then: (SessionDescription) -> Unit) = Step(created = then)
    private fun done(then: () -> Unit) = Step(set = then)

    private inner class Step(
        private val created: (SessionDescription) -> Unit = {},
        private val set: () -> Unit = {},
    ) : SdpObserver {
        private fun later(job: () -> Unit) { main.post { if (state != State.ENDED) job() } }
        override fun onCreateSuccess(description: SessionDescription) = later { created(description) }
        override fun onSetSuccess() = later(set)
        override fun onCreateFailure(error: String?) = later { hangUp("The call couldn’t start") }
        override fun onSetFailure(error: String?) = later { hangUp("The call couldn’t start") }
    }

    private companion object {
        val LOST = Any()
        val CONNECT = Any()
        val WATCH = Any()
    }
}

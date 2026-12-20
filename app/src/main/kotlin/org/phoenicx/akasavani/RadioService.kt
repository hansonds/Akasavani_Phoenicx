package org.phoenicx.akasavani

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Status { IDLE, BUFFERING, PLAYING, ERROR }

data class PlayerUi(
    val status: Status = Status.IDLE,
    val key: String = "",
    val name: String = "",
    val sub: String = "",
    val message: String = "",
) {
    val active: Boolean get() = status == Status.PLAYING || status == Status.BUFFERING
}

/** Shared playback state the UI observes. */
object PlayerState {
    internal val mutable = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = mutable
}

/** Plays one live stream in the background with Even sound attached. */
class RadioService : Service() {

    companion object {
        const val ACTION_PLAY = "org.phoenicx.akasavani.PLAY"
        const val ACTION_STOP = "org.phoenicx.akasavani.STOP"
        const val ACTION_TOGGLE = "org.phoenicx.akasavani.TOGGLE"
        const val ACTION_LEVEL = "org.phoenicx.akasavani.LEVEL"
        const val EXTRA_NAME = "name"
        const val EXTRA_URL = "url"
        const val EXTRA_SUB = "sub"
        const val EXTRA_KEY = "key"

        private const val CHANNEL = "playback"
        private const val NOTIF_ID = 7
        private const val MAX_RETRIES = 6

        fun send(c: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent) else c.startService(intent)
        }

        fun play(c: Context, s: Station) = send(
            c, Intent(c, RadioService::class.java).setAction(ACTION_PLAY)
                .putExtra(EXTRA_NAME, s.name).putExtra(EXTRA_SUB, s.subtitle)
                .putExtra(EXTRA_KEY, s.key).putExtra(EXTRA_URL, s.url)
        )

        fun stop(c: Context) = send(c, Intent(c, RadioService::class.java).setAction(ACTION_STOP))

        fun levelChanged(c: Context) {
            if (PlayerState.ui.value.status != Status.IDLE) {
                send(c, Intent(c, RadioService::class.java).setAction(ACTION_LEVEL))
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private val leveler = Leveler()
    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var retries = 0
    private var noisyRegistered = false
    private var pausedForFocus = false

    private var curName = ""
    private var curSub = ""
    private var curKey = ""
    private var curUrl = ""

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = stopPlayback()
    }

    private val retryRunnable = Runnable { startStream() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "akasavani:radio")
            ?.apply { setReferenceCounted(false) }
        createChannel()
        session = MediaSession(this, "AkasavaniPhoenicx").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumeLast()
                override fun onPause() = stopPlayback()
                override fun onStop() = stopPlayback()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always satisfy the foreground-service promise first.
        startForegroundCompat(buildNotification())
        when (intent?.action) {
            ACTION_PLAY -> play(
                intent.getStringExtra(EXTRA_NAME).orEmpty(),
                intent.getStringExtra(EXTRA_SUB).orEmpty(),
                intent.getStringExtra(EXTRA_KEY).orEmpty(),
                intent.getStringExtra(EXTRA_URL).orEmpty()
            )
            ACTION_STOP -> stopPlayback()
            ACTION_TOGGLE -> if (PlayerState.ui.value.active) stopPlayback() else resumeLast()
            ACTION_LEVEL -> player?.let { leveler.apply(it.audioSessionId, Prefs.levelMode(this)) }
            else -> if (PlayerState.ui.value.status == Status.IDLE) stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun resumeLast() {
        if (curUrl.isNotEmpty()) {
            play(curName, curSub, curKey, curUrl)
            return
        }
        val last = Prefs.lastStation(this)
        StationRepo.get(this).firstOrNull { it.key == last }?.let {
            play(it.name, it.subtitle, it.key, it.url)
        } ?: stopPlayback()
    }

    private fun play(name: String, sub: String, key: String, url: String) {
        if (url.isEmpty()) return
        curName = name; curSub = sub; curKey = key; curUrl = url
        retries = 0
        Prefs.setLastStation(this, key)
        if (!requestFocus()) {
            setState(Status.ERROR, "Audio is busy (call in progress?)")
            return
        }
        registerNoisy()
        wifiLock?.acquire()
        startStream()
    }

    private fun startStream() {
        main.removeCallbacks(retryRunnable)
        try {
            val mp = player ?: MediaPlayer().also { p ->
                p.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                p.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                p.setOnPreparedListener { m ->
                    leveler.apply(m.audioSessionId, Prefs.levelMode(this))
                    m.start()
                    retries = 0
                    setState(Status.PLAYING)
                }
                p.setOnErrorListener { _, what, extra ->
                    scheduleRetry("Stream error ($what/$extra)")
                    true
                }
                // A live stream should never "finish": reconnect.
                p.setOnCompletionListener { scheduleRetry("Stream ended") }
                p.setOnInfoListener { _, what, _ ->
                    when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> setState(Status.BUFFERING)
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> setState(Status.PLAYING)
                    }
                    false
                }
                // Attach Even sound as early as possible on this session.
                leveler.apply(p.audioSessionId, Prefs.levelMode(this))
                player = p
            }
            mp.reset()
            mp.setDataSource(
                this, Uri.parse(curUrl),
                mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 14) AkasavaniPhoenicx/2.0")
            )
            setState(Status.BUFFERING)
            mp.prepareAsync()
        } catch (e: Exception) {
            scheduleRetry("Cannot open stream")
        }
    }

    private fun scheduleRetry(why: String) {
        if (PlayerState.ui.value.status == Status.IDLE) return
        if (retries >= MAX_RETRIES) {
            setState(Status.ERROR, "$why – station may be off air")
            releasePlayer()
            return
        }
        retries++
        setState(Status.BUFFERING, "Reconnecting ($retries)…")
        main.removeCallbacks(retryRunnable)
        main.postDelayed(retryRunnable, minOf(2000L * retries, 8000L))
    }

    private fun stopPlayback() {
        main.removeCallbacks(retryRunnable)
        releasePlayer()
        abandonFocus()
        unregisterNoisy()
        wifiLock?.let { if (it.isHeld) it.release() }
        setState(Status.IDLE)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releasePlayer() {
        leveler.release()
        player?.let {
            runCatching { it.reset() }
            it.release()
        }
        player = null
    }

    private fun setState(s: Status, msg: String = "") {
        PlayerState.mutable.value = PlayerUi(s, curKey, curName, curSub, msg)
        updateSession()
        if (s != Status.IDLE) {
            (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)
                ?.notify(NOTIF_ID, buildNotification())
        }
    }

    // ---- audio focus -------------------------------------------------------
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (player == null && !pausedForFocus) return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> stopPlayback()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Phone call etc. Live radio cannot pause, so drop the stream.
                pausedForFocus = true
                main.removeCallbacks(retryRunnable)
                releasePlayer()
                setState(Status.BUFFERING, "Paused for call")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.3f, 0.3f)
            AudioManager.AUDIOFOCUS_GAIN -> if (pausedForFocus) {
                pausedForFocus = false
                startStream()
            } else {
                player?.setVolume(1f, 1f)
            }
        }
    }

    private fun requestFocus(): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return audio.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        pausedForFocus = false
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy, f)
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        runCatching { unregisterReceiver(noisy) }
        noisyRegistered = false
    }

    // ---- media session + notification ------------------------------------
    private fun updateSession() {
        val ui = PlayerState.ui.value
        val ps = when (ui.status) {
            Status.PLAYING -> PlaybackState.STATE_PLAYING
            Status.BUFFERING -> PlaybackState.STATE_BUFFERING
            Status.ERROR -> PlaybackState.STATE_ERROR
            Status.IDLE -> PlaybackState.STATE_STOPPED
        }
        val b = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            )
            .setState(ps, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
        if (ui.status == Status.ERROR) b.setErrorMessage(ui.message)
        session.setPlaybackState(b.build())
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, curName)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, curSub)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Akashvani live")
                .build()
        )
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)?.createNotificationChannel(ch)
    }

    private fun servicePi(action: String, req: Int): PendingIntent {
        val i = Intent(this, RadioService::class.java).setAction(action)
        return PendingIntent.getForegroundService(
            this, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val ui = PlayerState.ui.value
        val open = Intent(this, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val content = PendingIntent.getActivity(
            this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (ui.status) {
            Status.PLAYING -> "Live • Even sound: ${Leveler.label(Prefs.levelMode(this))}"
            Status.BUFFERING -> ui.message.ifEmpty { "Connecting…" }
            Status.ERROR -> ui.message
            Status.IDLE -> "Stopped"
        }
        val active = ui.active
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(curName.ifEmpty { getString(R.string.app_name) })
            .setContentText(text)
            .setContentIntent(content)
            .setOngoing(active)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(
                        this, if (active) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                    ),
                    if (active) "Stop" else "Play", servicePi(ACTION_TOGGLE, 1)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Close", servicePi(ACTION_STOP, 2)
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        main.removeCallbacks(retryRunnable)
        releasePlayer()
        abandonFocus()
        unregisterNoisy()
        wifiLock?.let { if (it.isHeld) it.release() }
        session.release()
        PlayerState.mutable.value = PlayerState.ui.value.copy(status = Status.IDLE, message = "")
        super.onDestroy()
    }
}

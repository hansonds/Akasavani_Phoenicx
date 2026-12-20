package org.phoenicx.akasavani

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Status { IDLE, BUFFERING, PLAYING, PAUSED, ERROR }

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

/** Plays one live stream in the background (Media3 ExoPlayer) with Even sound in the audio path. */
class RadioService : Service() {

    companion object {
        const val ACTION_PLAY = "org.phoenicx.akasavani.PLAY"
        const val ACTION_STOP = "org.phoenicx.akasavani.STOP"
        const val ACTION_TOGGLE = "org.phoenicx.akasavani.TOGGLE"
        const val ACTION_LEVEL = "org.phoenicx.akasavani.LEVEL"
        const val ACTION_VOL_UP = "org.phoenicx.akasavani.VOL_UP"
        const val ACTION_VOL_DOWN = "org.phoenicx.akasavani.VOL_DOWN"
        private const val CUSTOM_VOL_UP = "vol_up"
        private const val CUSTOM_VOL_DOWN = "vol_down"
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

        /** Pause if playing, continue if paused. */
        fun toggle(c: Context) = send(c, Intent(c, RadioService::class.java).setAction(ACTION_TOGGLE))

        fun soundSettingsChanged(c: Context) {
            if (PlayerState.ui.value.active) {
                send(c, Intent(c, RadioService::class.java).setAction(ACTION_LEVEL))
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val loudness = LoudnessProcessor()
    private lateinit var session: MediaSession
    private var retries = 0

    private var curName = ""
    private var curSub = ""
    private var curKey = ""
    private var curUrl = ""

    private val retryRunnable = Runnable { startStream() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "AkasavaniPhoenicx").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumeLast()
                override fun onPause() = pausePlayback()
                override fun onStop() = stopPlayback()
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    when (action) {
                        CUSTOM_VOL_UP -> changeVolume(AudioManager.ADJUST_RAISE)
                        CUSTOM_VOL_DOWN -> changeVolume(AudioManager.ADJUST_LOWER)
                    }
                }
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
            ACTION_TOGGLE -> if (PlayerState.ui.value.active) pausePlayback() else resumeLast()
            ACTION_VOL_UP -> changeVolume(AudioManager.ADJUST_RAISE)
            ACTION_VOL_DOWN -> changeVolume(AudioManager.ADJUST_LOWER)
            ACTION_LEVEL -> applySoundSettings()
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
        startStream()
    }

    @OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        val processor = loudness
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf<AudioProcessor>(processor))
                .build()
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AkasavaniPhoenicx/2.1")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        val p = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(http)
                    // Retry failed segment downloads more before giving up (weak mobile data).
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(8))
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // Keep more audio buffered so short network drops do not break the sound.
                    .setBufferDurationsMs(30_000, 90_000, 3_000, 8_000)
                    .build()
            )
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,   // handle audio focus: pause for calls, duck for navigation
            )
            .setHandleAudioBecomingNoisy(true)   // stop when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) = refreshState()
            override fun onIsPlayingChanged(isPlaying: Boolean) = refreshState()
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = refreshState()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
                ) {
                    main.post { pausePlayback() }
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Fell behind the live edge (for example after a call): jump to live.
                    p.seekToDefaultPosition()
                    p.prepare()
                    return
                }
                scheduleRetry("Stream error")
            }
        })
        return p
    }

    private fun refreshState() {
        val p = player ?: return
        when {
            p.playbackState == Player.STATE_ENDED -> scheduleRetry("Stream ended")
            p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ->
                setState(Status.BUFFERING, "Paused for call")
            p.isPlaying -> {
                retries = 0
                setState(Status.PLAYING)
            }
            p.playbackState == Player.STATE_BUFFERING -> setState(Status.BUFFERING)
        }
    }

    private fun startStream() {
        main.removeCallbacks(retryRunnable)
        try {
            applySoundSettings()
            val p = player ?: buildPlayer().also { player = it }
            val item = MediaItem.Builder().setUri(curUrl)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        // Never speed up or slow down live audio to chase the live edge:
                        // that time-stretching makes the voice warble and stutter.
                        .setMinPlaybackSpeed(1f)
                        .setMaxPlaybackSpeed(1f)
                        // Stay further behind live, so there is always audio buffered.
                        .setTargetOffsetMs(30_000)
                        .build()
                )
                .apply {
                    if (curUrl.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
                }.build()
            setState(Status.BUFFERING)
            p.setMediaItem(item)
            p.prepare()
            p.playWhenReady = true
        } catch (e: Exception) {
            scheduleRetry("Cannot open stream")
        }
    }

    /** Even sound mode, plus the clean-voice filter for AM stations. */
    private fun applySoundSettings() {
        loudness.mode = Prefs.levelMode(this)
        val isFm = Station("", curName, curUrl, "", "").isFmBand
        loudness.smooth = Prefs.clearAm(this) && !isFm
    }

    private fun scheduleRetry(why: String) {
        if (PlayerState.ui.value.status == Status.IDLE) return
        if (retries >= MAX_RETRIES) {
            setState(Status.ERROR, "$why – station may be off air")
            player?.stop()
            return
        }
        retries++
        setState(Status.BUFFERING, "Reconnecting ($retries)…")
        main.removeCallbacks(retryRunnable)
        main.postDelayed(retryRunnable, minOf(2000L * retries, 8000L))
    }

    /**
     * Pause: the radio stops but the player stays on the lock screen and in
     * the notification, ready to continue with one tap. Live radio cannot
     * really pause, so "play" reconnects to the live broadcast.
     */
    private fun pausePlayback() {
        main.removeCallbacks(retryRunnable)
        player?.let {
            it.playWhenReady = false
            it.stop()
        }
        setState(Status.PAUSED)
    }

    /** Volume buttons on the lock screen / notification: one step, with the phone's volume bar shown. */
    private fun changeVolume(direction: Int) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun stopPlayback() {
        main.removeCallbacks(retryRunnable)
        releasePlayer()
        setState(Status.IDLE)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releasePlayer() {
        player?.release()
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

    // ---- media session + notification ------------------------------------
    private fun updateSession() {
        val ui = PlayerState.ui.value
        val ps = when (ui.status) {
            Status.PLAYING -> PlaybackState.STATE_PLAYING
            Status.BUFFERING -> PlaybackState.STATE_BUFFERING
            Status.PAUSED -> PlaybackState.STATE_PAUSED
            Status.ERROR -> PlaybackState.STATE_ERROR
            Status.IDLE -> PlaybackState.STATE_STOPPED
        }
        val b = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            )
            .setState(ps, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            // Shown as the two side buttons of the lock-screen player: [Vol -]  [Play/Pause]  [Vol +]
            .addCustomAction(
                PlaybackState.CustomAction.Builder(CUSTOM_VOL_DOWN, "Volume down", R.drawable.ic_vol_down).build()
            )
            .addCustomAction(
                PlaybackState.CustomAction.Builder(CUSTOM_VOL_UP, "Volume up", R.drawable.ic_vol_up).build()
            )
        if (ui.status == Status.ERROR) b.setErrorMessage(ui.message)
        session.setPlaybackState(b.build())
        val art = artwork()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, curName)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, curName)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, curSub)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, curSub)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "AKASAVANI PHOENICX • Live")
                .putBitmap(MediaMetadata.METADATA_KEY_ART, art)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, art)
                .build()
        )
    }

    private fun artwork(): Bitmap {
        val st = StationRepo.get(this).firstOrNull { it.key == curKey }
        return Artwork.forStation(curName.ifEmpty { "Akashvani" }, st?.state.orEmpty())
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
            Status.PAUSED -> "Paused • tap play to continue"
            Status.ERROR -> ui.message
            Status.IDLE -> "Stopped"
        }
        val active = ui.active
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(curName.ifEmpty { getString(R.string.app_name) })
            .setContentText(text)
            .setContentIntent(content)
            .setOngoing(ui.status != Status.IDLE)
            .setShowWhen(false)
            .setLargeIcon(artwork())
            .setColorized(true)
            .setColor(0xFFFFB020.toInt())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(action(R.drawable.ic_vol_down, "Volume down", ACTION_VOL_DOWN, 3))
            .addAction(
                action(
                    if (active) R.drawable.ic_pause else R.drawable.ic_play,
                    if (active) "Pause" else "Play", ACTION_TOGGLE, 1
                )
            )
            .addAction(action(R.drawable.ic_vol_up, "Volume up", ACTION_VOL_UP, 4))
            .addAction(action(R.drawable.ic_close, "Close", ACTION_STOP, 2))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun action(icon: Int, title: String, act: String, req: Int) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), title, servicePi(act, req)).build()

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
        session.release()
        PlayerState.mutable.value = PlayerState.ui.value.copy(status = Status.IDLE, message = "")
        super.onDestroy()
    }
}

package org.phoenicx.akasavani;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.HashMap;
import java.util.Map;

/** Plays one live stream in the background with the sound leveler attached. */
public class RadioService extends Service {
    public static final String ACTION_PLAY = "org.phoenicx.akasavani.PLAY";
    public static final String ACTION_STOP = "org.phoenicx.akasavani.STOP";
    public static final String ACTION_TOGGLE = "org.phoenicx.akasavani.TOGGLE";
    public static final String ACTION_LEVEL = "org.phoenicx.akasavani.LEVEL";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_SUB = "sub";
    public static final String EXTRA_KEY = "key";

    public static final int ST_IDLE = 0, ST_BUFFERING = 1, ST_PLAYING = 2, ST_ERROR = 3;

    private static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 7;
    private static final int MAX_RETRIES = 6;

    // ---- simple shared state for the activity (same process) ---------------
    public interface Listener { void onRadioState(); }
    private static Listener listener;
    public static volatile int state = ST_IDLE;
    public static volatile String curName = "", curSub = "", curKey = "", curUrl = "";
    public static volatile String errorText = "";

    public static void setListener(Listener l) { listener = l; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private final Leveler leveler = new Leveler();
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private WifiManager.WifiLock wifiLock;
    private int retries = 0;
    private boolean noisyRegistered = false;
    private boolean pausedForFocus = false;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { stopPlayback(); }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) {
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "phoenicx:radio");
            wifiLock.setReferenceCounted(false);
        }
        createChannel();
        session = new MediaSession(this, "AkasavaniPhoenicx");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resumeLast(); }
            @Override public void onPause() { stopPlayback(); }
            @Override public void onStop() { stopPlayback(); }
        });
        session.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        // Always satisfy the foreground-service promise first.
        startForegroundCompat(buildNotification());
        if (ACTION_PLAY.equals(action)) {
            play(intent.getStringExtra(EXTRA_NAME), intent.getStringExtra(EXTRA_SUB),
                    intent.getStringExtra(EXTRA_KEY), intent.getStringExtra(EXTRA_URL));
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback();
        } else if (ACTION_TOGGLE.equals(action)) {
            if (state == ST_PLAYING || state == ST_BUFFERING) stopPlayback(); else resumeLast();
        } else if (ACTION_LEVEL.equals(action)) {
            if (player != null) leveler.apply(player.getAudioSessionId(), Prefs.levelMode(this));
        } else if (state == ST_IDLE) {
            stopPlayback();
        }
        return START_NOT_STICKY;
    }

    private void resumeLast() {
        if (curUrl != null && !curUrl.isEmpty()) play(curName, curSub, curKey, curUrl);
    }

    private void play(String name, String sub, String key, String url) {
        if (url == null || url.isEmpty()) return;
        curName = name == null ? "" : name;
        curSub = sub == null ? "" : sub;
        curKey = key == null ? "" : key;
        curUrl = url;
        retries = 0;
        Prefs.setLastStation(this, curKey);
        if (!requestFocus()) {
            setState(ST_ERROR, "Audio is busy (call in progress?)");
            return;
        }
        registerNoisy();
        if (wifiLock != null) wifiLock.acquire();
        startStream();
    }

    private void startStream() {
        main.removeCallbacks(retryRunnable);
        try {
            if (player == null) {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
                player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
                player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    @Override public void onPrepared(MediaPlayer mp) {
                        leveler.apply(mp.getAudioSessionId(), Prefs.levelMode(RadioService.this));
                        mp.start();
                        retries = 0;
                        setState(ST_PLAYING, "");
                    }
                });
                player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                        scheduleRetry("Stream error (" + what + "/" + extra + ")");
                        return true;
                    }
                });
                player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override public void onCompletion(MediaPlayer mp) {
                        // A live stream should never "finish": reconnect.
                        scheduleRetry("Stream ended");
                    }
                });
                player.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                    @Override public boolean onInfo(MediaPlayer mp, int what, int extra) {
                        if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) setState(ST_BUFFERING, "");
                        else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) setState(ST_PLAYING, "");
                        return false;
                    }
                });
                // Attach the leveler as early as possible on this session.
                leveler.apply(player.getAudioSessionId(), Prefs.levelMode(this));
            } else {
                player.reset();
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AkasavaniPhoenicx/1.0");
            player.setDataSource(this, Uri.parse(curUrl), headers);
            setState(ST_BUFFERING, "");
            player.prepareAsync();
        } catch (Exception e) {
            scheduleRetry("Cannot open stream");
        }
    }

    private final Runnable retryRunnable = new Runnable() {
        @Override public void run() { startStream(); }
    };

    private void scheduleRetry(String why) {
        if (state == ST_IDLE) return;
        if (retries >= MAX_RETRIES) {
            setState(ST_ERROR, why + " – station may be off air");
            releasePlayer();
            return;
        }
        retries++;
        setState(ST_BUFFERING, "Reconnecting (" + retries + ")…");
        main.removeCallbacks(retryRunnable);
        main.postDelayed(retryRunnable, Math.min(2000L * retries, 8000L));
    }

    private void stopPlayback() {
        main.removeCallbacks(retryRunnable);
        releasePlayer();
        abandonFocus();
        unregisterNoisy();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        setState(ST_IDLE, "");
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        stopSelf();
    }

    private void releasePlayer() {
        leveler.release();
        if (player != null) {
            try { player.reset(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
    }

    private void setState(int s, String err) {
        state = s;
        errorText = err == null ? "" : err;
        updateSession();
        if (s != ST_IDLE) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        }
        final Listener l = listener;
        if (l != null) main.post(new Runnable() { @Override public void run() { l.onRadioState(); } });
    }

    // ---- audio focus ------------------------------------------------------
    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) {
            if (player == null && !pausedForFocus) return;
            switch (change) {
                case AudioManager.AUDIOFOCUS_LOSS:
                    stopPlayback();
                    break;
                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                    // Phone call etc. Live radio cannot pause, so drop the stream.
                    pausedForFocus = true;
                    main.removeCallbacks(retryRunnable);
                    releasePlayer();
                    setState(ST_BUFFERING, "Paused (call)");
                    break;
                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                    if (player != null) player.setVolume(0.3f, 0.3f);
                    break;
                case AudioManager.AUDIOFOCUS_GAIN:
                    if (pausedForFocus) {
                        pausedForFocus = false;
                        startStream();
                    } else if (player != null) {
                        player.setVolume(1f, 1f);
                    }
                    break;
            }
        }
    };

    private boolean requestFocus() {
        int r;
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(focusListener)
                    .build();
            r = audio.requestAudioFocus(focusRequest);
        } else {
            r = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN);
        }
        return r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        pausedForFocus = false;
        if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
            audio.abandonAudioFocusRequest(focusRequest);
        } else {
            audio.abandonAudioFocus(focusListener);
        }
    }

    private void registerNoisy() {
        if (noisyRegistered) return;
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, f);
        noisyRegistered = true;
    }

    private void unregisterNoisy() {
        if (!noisyRegistered) return;
        try { unregisterReceiver(noisy); } catch (Exception ignored) { }
        noisyRegistered = false;
    }

    // ---- media session + notification --------------------------------------
    private void updateSession() {
        if (session == null) return;
        int ps;
        switch (state) {
            case ST_PLAYING: ps = PlaybackState.STATE_PLAYING; break;
            case ST_BUFFERING: ps = PlaybackState.STATE_BUFFERING; break;
            case ST_ERROR: ps = PlaybackState.STATE_ERROR; break;
            default: ps = PlaybackState.STATE_STOPPED;
        }
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(ps, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f);
        if (state == ST_ERROR) b.setErrorMessage(errorText);
        session.setPlaybackState(b.build());
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, curName)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, curSub)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Akashvani live")
                .build());
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private PendingIntent servicePi(String action, int req) {
        Intent i = new Intent(this, RadioService.class).setAction(action);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        if (Build.VERSION.SDK_INT >= 26) return PendingIntent.getForegroundService(this, req, i, fl);
        return PendingIntent.getService(this, req, i, fl);
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent open = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text;
        switch (state) {
            case ST_PLAYING: text = "Live • Even sound: " + Leveler.label(Prefs.levelMode(this)); break;
            case ST_BUFFERING: text = errorText.isEmpty() ? "Connecting…" : errorText; break;
            case ST_ERROR: text = errorText; break;
            default: text = "Stopped";
        }
        boolean active = state == ST_PLAYING || state == ST_BUFFERING;
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(curName.isEmpty() ? getString(R.string.app_name) : curName)
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(active)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .addAction(new Notification.Action.Builder(
                        active ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        active ? "Stop" : "Play", servicePi(ACTION_TOGGLE, 1)).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, "Close",
                        servicePi(ACTION_STOP, 2)).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1));
        return b.build();
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(retryRunnable);
        releasePlayer();
        abandonFocus();
        unregisterNoisy();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        if (session != null) session.release();
        state = ST_IDLE;
        final Listener l = listener;
        if (l != null) l.onRadioState();
        super.onDestroy();
    }
}

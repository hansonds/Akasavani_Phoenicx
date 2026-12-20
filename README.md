# AKASAVANI PHOENICX

Android app for live Akashvani (All India Radio): every station on
[akashvani.gov.in/radio/live.php](https://akashvani.gov.in/radio/live.php) in one clean, simple player.

## Features
- **All stations** (277): tabs for ★ Favourites, Malayalam, FM, National and All, with search.
- **Favourites**: tap ☆ on any station; only stations you choose appear there.
- **Malayalam** tab: every Malayalam AM and FM station, grouped into FM, AM and national channels.
- **One tap to play**: plays in the background with a media notification and
  lock-screen / Bluetooth controls; reconnects by itself if the stream drops.
- **Volume control** inside the app, with mute; it follows the phone's volume keys.
- **Even sound**: a broadcast-style loudness leveller inside the player's audio path
  (Off / Normal / Strong). It measures loudness like the ITU-R BS.1770 standard,
  looks 1 second ahead and turns ads down before you hear them, lifts quiet talk,
  and has a -1 dBFS peak limiter. In testing, an 18 dB jump between talk and ads
  came out within 1 dB.
- **Clear voice for AM stations**: removes hum, hiss and crackle (80 Hz high-pass, 6.8 kHz low-pass).
- Smooth look-ahead peak limiter, no time-stretching of live audio, large network buffer.
- **Settings** page (gear icon) for Even sound, Clear voice and station-list update, so nothing changes by accident.
- Big, easy volume control with − / + buttons.
- **Lock-screen player**: colourful station artwork, Volume − / Play-Pause / Volume + right on the lock screen and in the notification; Pause keeps the player there.
- Playback by Media3 ExoPlayer (reliable HLS, handles calls and headphone unplugging).
- Written in **Kotlin** with **Jetpack Compose** (Material 3).
- **Always-current links**: the station list refreshes from the official live page
  (fallback: github.com/codito/akashvani).

## Download
Latest APK: [Releases → latest](https://github.com/hansonds/Akasavani_Phoenicx/releases/latest).
Every push also builds `AkasavaniPhoenicx.apk` in GitHub Actions:
Actions → latest "Build APK" run → Artifacts.

Unofficial app. Streams belong to Prasar Bharati / Akashvani.
Made by Phoenicx — https://phoenicx.org

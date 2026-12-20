# AKASAVANI PHOENICX

Android app for live Akashvani (All India Radio): every station on
[akashvani.gov.in/radio/live.php](https://akashvani.gov.in/radio/live.php) in one clean, simple player.

## Features
- **All stations** (277): tabs for ★ Favourites, Malayalam, FM, National and All, with search.
- **Favourites**: tap ☆ on any station. On first launch every Malayalam station is added.
- **One tap to play**: plays in the background with a media notification and
  lock-screen / Bluetooth controls; reconnects by itself if the stream drops.
- **Volume control** inside the app, with mute; it follows the phone's volume keys.
- **Even sound**: keeps ads and programmes at the same loudness (Off / Normal / Strong).
  Uses Android's DynamicsProcessing effect: a slow full-band leveler, make-up gain
  and a -1 dBFS peak limiter. Android 9+.
- Written in **Kotlin** with **Jetpack Compose** (Material 3).
- **Always-current links**: the station list refreshes from the official live page
  (fallback: github.com/codito/akashvani).

## Download
Latest APK: [Releases → latest](https://github.com/hansonds/Akasavani_Phoenicx/releases/latest).
Every push also builds `AkasavaniPhoenicx.apk` in GitHub Actions:
Actions → latest "Build APK" run → Artifacts.

Unofficial app. Streams belong to Prasar Bharati / Akashvani.
Made by Phoenicx — https://phoenicx.org

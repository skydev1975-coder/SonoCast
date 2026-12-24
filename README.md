# SonoCast

**[⬇ Download SonoCast 1.3.22 (APK)](https://github.com/skydev1975-coder/SonoCast/releases/download/v1.3.22/SonoCast1.3.22.apk)**  ·  [Release notes](https://github.com/skydev1975-coder/SonoCast/releases/latest)  ·  [Website](https://antiripple.github.io/apps/sonocast.html)

Sends **any** app's audio on your Android phone (SimpMusic, Spotify, YouTube, games…) to a Sonos Play:1 (or any Sonos) on your Wi-Fi, with a 5-band EQ + preamp.

**Free forever.** No ads, no license key, no account, no trial, no expiry. The app never stops working and nothing is locked behind payment. Donations are optional and unlock nothing.

## How it works
1. Android's playback-capture API grabs everything playing as media (Android 10+).
2. The EQ is applied on the phone.
3. The phone runs a tiny web server (`http://<phone-ip>:8899/stream.wav`), and the Sonos is told to play it as a stream.

## Build the APK
**GitHub (no Android Studio needed):** push this repo — the "Build APK" action runs automatically. Open the run in the **Actions** tab → download **SonoCast-apk** → unzip → copy the `.apk` to your phone and install it. You'll need to allow installs from unknown sources.

**Android Studio:** open the folder, then *Build → Build APK(s)*.

Releases are signed with the author's personal key, so new versions install over old ones. A build you make yourself has a different signature, so Android treats it as a separate install.

## Use
1. Open SonoCast. It scans for speakers, or you can type the speaker's IP. Find the IP in the Sonos app under *Settings → System → About My System*.
2. Tap the speaker, then **START CASTING**.
3. Allow the audio permission. Android shows an "audio share" style prompt (it may say record/cast screen). Choose **Entire screen**: only sound is shared.
4. Play music in any app. Control it from the notification: Vol −, Vol +, Reconnect, Stop.

## Notes
- **Made for music.** Video will be about 2 seconds behind the picture. That is how Sonos works, not an app problem.
- Choppy sound? Raise **Smoothness** in the app (higher = steadier, slightly more delay).
- Phone volume buttons change the Sonos volume while casting.
- Expect about 2 s of delay, because Sonos buffers streams. That's fine for music, not for video lip-sync.
- Apps that opt out of capture (some banking or DRM video apps) won't be heard. Music apps generally allow it.
- A stereo-paired or grouped Play:1 is handled: the stream goes to the group's coordinator automatically.
- One stream can last up to about 6.7 hours. If it ends, tap **Reconnect** in the notification.
- Phone and Sonos must be on the same Wi-Fi network.
- **A quick sound blip when you open certain apps?** That's Android, not SonoCast. When some apps launch (Reddit, for example), Android pauses audio capture for about a second. Any app that shares phone audio can run into it, and other Sonos streaming apps do the same. Your music picks back up on its own right after.

## Volume keys in any app (setup)
Some music apps grab the volume keys. The optional "SonoCast volume keys" switch fixes that.
1. Settings > Apps > **SonoCast** > **Permissions** > top-right three dots > **Allow restricted settings** (Samsung blocks installed apps until you do). The in-app button opens this page for you.
2. Settings > Accessibility > Installed apps > **SonoCast volume keys** > **On** > **Allow**.
3. If it asks how to start the function, tap **Cancel**. No shortcut is needed.

Screenshots of each step are in `docs/screenshots/`.

## Support and donations
SonoCast is free forever. If you like it, you can say thanks (optional, unlocks nothing):
- Buy me a coffee: https://buymeacoffee.com/skydev1975n
- Card donation (Square): https://square.link/u/V0XEInQx
- Bitcoin: `3KTYCLkBbWiJEiszsNtQheNNH8Gmxtk2LE`

Questions, bugs or ideas: https://github.com/skydev1975-coder/SonoCast/issues/new

**[Get more apps on App Hub](https://antiripple.github.io/hub/)**

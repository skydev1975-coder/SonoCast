# SonoCast HANDOFF (v1.3.23, versionCode 41)

Latest: 1.3.23 = "Silence phone while casting" now starts OFF (phone keeps playing if the Sonos restarts its stream); 1.3.22 = Heard it in the visible notification buttons; 1.3.21 = Volume keys button text fixed, ON options highlighted; 1.3.20 = VPN hint when the scan finds no Sonos; 1.3.19 = log diagnostics + "Heard it" notification button (no sound changes); 1.3.18 = Music app + Speakers above START CASTING; 1.3.16 = fewer sensitive permissions. Before that, 1.3.15 = new main-screen order (Look chip in header, cast + volume + EQ on top), Radio stream mode removed. Open issue: ~1 s audio blip when some apps open (Reddit); same happens with another Sonos streamer, so it is Android's capture, documented in README.

Personal Android app (com.sky75.sonocast, repo skydev1975-coder/SonoCast). Captures phone audio
(AudioPlaybackCapture + MediaProjection) and streams it to a Sonos Play:1 "Media Room" (192.168.1.214), with EQ.
Phone: Samsung SM-S911U, Android 17 (API 37). Goals: free forever, no license/ads, more reliable than SonosTube.

## User rules
- Test before giving files. Short paste-ready release notes after EVERY change (and update CHANGELOG.md).
- Name APKs with the version: SonoCast1.3.4.apk.
- Keep in-app text short and simple. Debug log stays in the app until final release.

## Build (no Google SDK)
- tools/build_apk.sh uses aapt2, javac --release 8 against android-23.jar, dalvik-exchange, zipalign, apksigner.
- Run it from anywhere: it finds the project from its own location and uses the stubs in tools/stubs2.
- Run with env VNAME and VCODE. Output: apkbuild/SonoCast.apk. Copy it to SonoCast<version>.apk, then verify:
  aapt2 dump badging <apk> and apksigner verify <apk>.
- Signing key: app/sonocast.jks (pass "sonocast", alias sonocast). The SAME key is needed or the phone refuses to update in place.
- No lambdas (anonymous classes only). Check javap for invokedynamic = 0. Use literal constants for stubbed classes.
- Bump VERSION_NAME in AppState.java and versionCode/versionName in app/build.gradle.

## Key design
- Capture: CastService.startCapture (AudioRecord buffer >= 1 s), WavStreamServer buffer default 1500 ms.
- Capture stalls (read gaps > 150 ms) happen when Android reconfigures audio as apps open/close.
- Volume keys: MediaSession + VolumeProvider is unreliable when a music app is in the foreground. Optional
  accessibility helper SonoKeyService (needs "Allow restricted settings" on Samsung) consumes volume keys while casting.
- Phone mute (OFF by default since 1.3.23; user can turn it ON): STREAM_MUSIC set to 0 after 0.8 s of loud music. The 1 s re-silence guard in keepAlive is OFF since 1.3.4.
- Status: "Streaming to X" only once Sonos is PLAYING with clients>0 (8 s hold), else "Connecting to X...".
- Sonos poll SocketTimeouts (3-4 s replies) are the Play:1/Wi-Fi being slow; they do not interrupt audio.

## What failed (do not repeat blindly)
- 1.2.7/1.2.8: frequent MediaSession refresh (keepAlive + reclaim on every playback event) caused many capture stalls. Removed in 1.2.9.
- 1.3.2: auto-reopen of AudioRecord after repeated stalls BROKE streaming. Reverted in 1.3.3.
- 1.3.1 logs: stalls of 1-1.5 s that never recovered after another app made a sound (Firefox open) and began right after
  "phone volume rose, silenced again". 1.3.4 turns that guard off and mutes after 0.8 s again.

## Open items
- Confirm 1.3.4 removes the Firefox pause. Reddit may still give one small pause when it loads (Android audio reshuffle).
- User has not confirmed the "Volume keys in any app" helper is ON.
- Maximize/minimize bug reported earlier, unconfirmed.
- Idea: Windows port "Sono_Win" (WASAPI loopback, Python script, click-button GUI, themed icon, tray icon with right-click menu, no .exe).
- iOS is not feasible (dropped).
- Every release: the user creates the GitHub Release (tag vX.Y.Z, APK attached); then update the Download line at the top of README.md and the SonoCast page on antiripple.github.io to that release APK link.

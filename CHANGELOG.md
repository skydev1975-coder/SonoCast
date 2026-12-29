# Changelog

## 1.3.23
- "Silence phone while casting" now starts OFF, so the phone keeps playing if the Sonos restarts its stream. You can still turn it ON in the app. (If you set it before, your choice is kept.)

## 1.3.22
- The "Heard it" button is now one of the three visible notification buttons (Vol −, Vol +, Heard it). Stop and Reconnect moved to the expanded notification.
- Crash screen now says "send it to the developer".

## 1.3.21
- Fixed: the "Volume keys in any app" button was blank until another button was tapped. It now always shows ON or "tap to turn on".
- Active options (Silence phone, Background running, Volume keys) are now highlighted so they no longer all look grey.

## 1.3.20
- If the scan finds no Sonos while a VPN is on, the app now says so: "VPN is on, it can hide the Sonos". The scan result is also written to the log. Nothing else changed.

## 1.3.19
- Better log for tracking down audio glitches. Nothing about the sound itself changed, and there are no new permissions.
- New "Heard it" button in the casting notification: tap it when you hear a glitch and the log notes that exact moment.
- The log now also records Wi-Fi signal and speed, battery saver, heat, battery, and which phone sounds start or stop around each swap or stall.

## 1.3.18
- Music app and Speakers now sit right above START CASTING, so you pick them before you start. Volume, equalizer and the other options stay below.
- Fixed: the small "♪ app → speaker" line inside the START CASTING button was hidden behind the button. It shows now.

## 1.3.17
- The START CASTING button now shows what will cast, in a small line inside it: "♪ SimpMusic → Media Room". Look only; nothing else changed.

## 1.3.16
- Fewer sensitive permissions, to stay clean in security scans: removed "ignore battery optimizations" (the Battery button now opens the system battery screen instead) and turned off app backup.

## 1.3.15
- New main screen order: Look is now a button in the header, in front of the SonoCast title (tap to switch Graphite / Paper / Harbor). START CASTING, Sonos volume and the equalizer are at the top. Music app, speakers, options and support are below.
- Removed "Stream mode: Radio". It made the Sonos restart the stream every few seconds. SonoCast always uses the Standard stream.
- README: added a note that a short sound blip when some apps open (Reddit, for example) comes from Android, not from SonoCast.

## 1.3.14 (test build)
- Only your music app's music is streamed. Sounds from every other app, and the music app's own non-music sounds, are left out. The phone stays silenced as before.
- The debug log now says which filter is in use ("capture filter").

## 1.3.13 (test build)
- After a gap the sound resumes after 0.2 s of audio (was 1.5 s), so each gap is as short as possible.
- Keeps the 4 s capture buffer and the stall log lines.

## 1.3.12 (test build)
- After a gap the sound resumes with a 1.5 s cushion (was 0.5 s), so the usual 1-second stall is hidden.
- The capture buffer is now 4 s (was 1 s), so a freeze does not lose audio.
- The debug log now shows if audio during a stall was lost or only delayed ("capture ring", "lag", "after stall").

## 1.3.11
- Three looks to choose from (new LOOK card, near the bottom): Graphite (grey, black, white), Paper (warm light) and Harbor (deep blue). The neon look is gone.
- Removed the sleep timer button and its code.

## 1.3.10
- Music app list now shows only music players first (apps with a media player service, plus known music apps). Other apps are hidden behind "Not listed? Show all other apps"

## 1.3.9
- After an audio stall the stream resumes after 0.5 s of audio instead of waiting for the whole Smoothness cushion (a 1 s stall used to cost about 3 s of silence)
- Volume bar is back on

## 1.3.8
- Test build: on-screen volume bar turned off, to check whether it causes the audio stalls

## 1.3.7
- Volume keys now show a small on-screen Sonos volume bar (Android hides its own bar when the helper takes the keys)
- Volume keys guide step 2 now says Accessibility > Installed apps > SonoCast volume keys

## 1.3.6
- Volume keys guide step 1 now opens SonoCast's App permissions page directly (the three-dot menu with "Allow restricted settings" is there, not on the main App info page)

## 1.3.5
- Volume keys button now opens a short 2-step guide: step 1 opens SonoCast's App info (where "Allow restricted settings" lives), step 2 opens Accessibility. Before, it only opened Accessibility, where the switch stayed greyed out

## 1.3.4
- Back to the 1.2.4 phone-mute behavior (mute after 0.8 s of music, no 1-second re-mute guard) to stop pauses when apps like Firefox or Reddit load. Keeps the newer status text, tips and volume-key helper

## 1.3.3
- Reverted the 1.3.2 capture auto-reopen (it stopped streaming). Behaves like 1.3.1 again

## 1.3.1
- One-time prompt after the first successful cast offering the "Volume keys in any app" switch

## 1.3.0
- Status no longer flashes "Streaming to…" while connecting. It shows "Connecting… waiting for the Sonos or your network" until playback is confirmed, and ignores short blips afterwards

## 1.2.9
- Fixed: sound breaking up while switching between apps (1.2.7 and 1.2.8 refreshed the volume-key link too often)

## 1.2.8
- New optional switch "Volume keys in any app": the phone's volume buttons control the Sonos while another app is open or the screen is off
- Without it, a volume-up press that reaches the phone is passed on to the Sonos

## 1.2.7
- Volume keys keep working while a music app's player or playlist is on screen: SonoCast now reclaims them every second and the moment another app changes sound
- Debug log records each volume key press
- Phone is silenced faster at the start (0.3 s) and again within 1 s if its volume rises, so no sound leaks from the phone speaker

## 1.2.6
- Small "ⓘ Made for music" tap-to-read tip about the 2-second Sonos delay on video
- One short line about it in the first-time setup

## 1.2.5
- About card and README now state plainly: free forever, no ads, no license, no expiry

## 1.2.4
- Default smoothness is now Smooth (1.5 s) so short audio freezes while switching apps are not heard
- Capture buffer enlarged to 1 s to ride out freezes

## 1.2.3
- Debug log now records when other apps start or stop playing sound, to match against capture freezes

## 1.2.2
- Fixed: after Stop, a late status check could try to restart playback
- First "play" command retries once and waits longer for a slow speaker
- Debug log records slow Sonos replies and slow volume sends

## 1.2.1
- Volume buttons: instant on-screen change, fast presses merged into one command, no more waiting behind other speaker traffic
- Silent pauses no longer counted as capture stalls

## 1.2.0
- New MUSIC APP card at the top: pick the app whose sound goes to the Sonos (music apps listed first, SimpMusic pre-selected)
- Far fewer prompts before casting; battery setting moved to a button
- App list loads in the background

## 1.1.3
- Built-in debug log (About card: Share / Copy / Clear) for bug reports

## 1.1.2
- Capture diagnostics: mode, level, stalls, errors

## 1.1.1
- New "Capture only: <app>" option: SonoCast hears just your music app, so videos and sounds from other apps no longer cause dropouts

## 1.1.0
- Phone volume buttons now control the Sonos even with the screen off or while another player is open
- Phone speaker is silenced while casting (auto-reverts if a phone silences the share too)
- 10 new EQ presets + "My preset" save slot
- Stream quality readout (44.1 kHz / 16-bit / stereo) and Wi-Fi speed
- Update check (GitHub releases) with in-app banner
- About & support card: donations, GitHub, bug/suggestion link
- "Audio share" explainer before Android's prompt
- Party mode: cast to several Sonos in sync, per-speaker volume
- Quick Settings tile, sleep timer, battery-optimization prompt

## v1.0.3 — 2026-12-05
- Fixed: choppy sound. Audio is now buffered before it reaches the Sonos, with an adjustable Smoothness setting (Low delay / Balanced / Smooth / Extra smooth).
- New: phone volume buttons control the Sonos while casting, including with the screen off.
- Volume slider and notification buttons are kept, and now stay in sync with the Sonos.
- Wording: the "screen share" tip is now "Audio share".
- Wi-Fi is kept in high-performance mode while casting.

## v1.0 — 2026-12-05
- First release: captures all media audio on the phone and streams it to a Sonos speaker over Wi-Fi.
- Auto-discovers Sonos speakers, or takes a manual IP; stereo pairs and groups are routed to the coordinator.
- 5-band EQ (60 Hz – 14 kHz) + preamp, with presets (Flat, Bass Boost, Rock, Loudness, Vocal, Treble) and a soft limiter so boosts don't distort.
- Sonos volume slider in the app.
- Notification controls: Vol −, Vol +, Reconnect, Stop.
- Neon speaker app icon.
- GitHub Actions workflow builds a signed APK on every push.

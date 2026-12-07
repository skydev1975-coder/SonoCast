# Changelog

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

l# Manual TV testing checklist

Run this on each target before release. Suggested matrix:

| Target | Notes |
|---|---|
| Android TV emulator (API 34, 1080p) | Android Studio → Device Manager → *Television* → "Television (1080p)" |
| Google TV emulator (API 34+) | Device Manager → *Television* → "Google TV (4K)" |
| Real Android TV (e.g. Sony/Philips/TCL, Android 11–14) | Ethernet **and** Wi-Fi |
| Real Google TV (Chromecast with Google TV, Google TV Streamer) | Android 12–14 |
| Android TV box (Nvidia Shield, Xiaomi Mi Box, Onn) | Test a box with a weak decoder |
| Android 17 / API 37 device | Local-network permission flow |

The phone and TV must be on the **same** Wi-Fi/LAN. Guest networks and "AP/client isolation" block both discovery and connections.

**Emulator tip:** the emulator sits behind NAT, so phones can't reach it directly. Forward the port with `adb forward tcp:8088 tcp:8088` and run `python tools/cast_sender.py --host 127.0.0.1 …` from the PC. mDNS discovery can't be tested on an emulator, so use a real TV for that.

## 1. Install & launch
- [ ] App appears in the TV launcher (Apps row) with the banner, not just in Settings → Apps.
- [ ] Launch with the remote; no crash; home screen fills the screen with no overscan clipping (check corners on a real TV).
- [ ] On API 37: local-network permission prompt appears; "Allow" works with the D-pad. After denying, the warning banner shows and "Allow" opens the prompt or app settings.

## 2. Home screen & remote
- [ ] "Ready to Cast" state shows receiver name, QR code, 6-digit code, countdown, IP and port.
- [ ] Code rotates when the countdown ends; QR updates too.
- [ ] D-pad moves focus to Settings; focus is clearly visible (scale + white border).
- [ ] Back on home exits the app; the receiver stops (phone sees `DISCONNECTED receiver_stopped`).
- [ ] Unplug network / switch Wi-Fi off → "No network connection"; reconnect → back to Ready, IP updated.

## 3. Discovery
- [ ] Phone app lists the TV within ~5 s by name.
- [ ] Rename TV in Settings → phone list updates (after re-browse) and shows one entry, not two.
- [ ] Two receivers with the same name show as two entries (distinct `id`).
- [ ] Change port in Settings → server restarts on the new port and the advertisement updates.

## 4. Pairing & security
- [ ] Scan QR with the phone app → pairs without typing.
- [ ] Manual code entry works; wrong code shows an error; 3 wrong attempts drops the socket.
- [ ] After pairing, kill and reopen both apps → phone reconnects **without** a code.
- [ ] Settings → Reset pairing → phone is disconnected and must pair again.
- [ ] Settings → Disconnect all devices → phone disconnected, can reconnect with token.
- [ ] `tools/cast_sender.py … raw '{"version":1,"type":"EXEC"}'` → `UNSUPPORTED_COMMAND`; `play file:///…` → `INVALID_URL`.
- [ ] 5th phone socket is refused with `1013`.

## 5. Playback — video
- [ ] MP4 (H.264/AAC) from the phone's local server, with seeking (requires Range support).
- [ ] WebM (VP9), MKV (H.264/HEVC) — note device codec limits; unsupported shows a clear error.
- [ ] HLS (`.m3u8`) and DASH (`.mpd`) over https; live stream shows "LIVE" instead of a duration.
- [ ] 4K HEVC / HDR on capable TVs.
- [ ] Select shows controls; controls auto-hide after 5 s while playing; stay while paused.
- [ ] Left/Right with hidden controls seeks ±10 s; focused seek bar + Left/Right seeks.
- [ ] Remote media keys: Play/Pause, FF/RW, Next/Previous.
- [ ] Subtitles (sidecar VTT/SRT and embedded) appear and can be switched/turned off.
- [ ] Multiple audio tracks can be selected.
- [ ] Back → "Stop casting?" dialog: Keep watching resumes; Stop returns home; phone stays connected.
- [ ] Phone `PAUSE/RESUME/SEEK/SET_VOLUME/SET_SPEED/STOP` all reflect on TV within ~0.5 s.
- [ ] STATUS updates arrive ~1/s while playing, immediately on pause/seek/end.

## 6. Playback — music & photos
- [ ] Audio shows artwork, title, artist, album, progress; queue auto-advances; Previous restarts after 3 s.
- [ ] JPEG/PNG/WebP photo shows full-screen; Fit → Fill → Zoom 2× cycles; panning with arrows in zoom.
- [ ] Photo queue: Left/Right moves between photos; slideshow plays/pauses; ends on last photo.
- [ ] 40+ MP photo doesn't crash (downsampled).

## 7. Errors & network resilience
- [ ] 404 URL → error shown within ~3 s with Retry / Stop.
- [ ] Turn off phone Wi-Fi mid-video → buffering → retries → "Can't reach the media server" after ~15 s; Retry works when back.
- [ ] Phone app killed mid-cast → TV keeps playing (if already buffered) and shows "… disconnected" notice when idle.
- [ ] Media server very slow → "took too long to load" after 45 s.

## 8. Lifecycle
- [ ] Home button during **video** → video pauses; receiver stops; reopening restores state and phone can reconnect.
- [ ] Home button during **music** → music continues; system media controls/notification work; phone can still control; when music stops the receiver shuts down.
- [ ] TV screen off/standby during video → paused; wake → app resumes correctly.
- [ ] Screensaver does not start during playback with "Keep screen awake" on; does start when paused.
- [ ] Force-stop the app, reopen → receiver id unchanged; paired phones still reconnect.
- [ ] Rotate through Settings → Developer options → "Don't keep activities" → no crash on return.

## 9. Ads
- [ ] With "Show promotions" on: TIP card appears on home, never on the player.
- [ ] With it off: no ad slot rendered.
- [ ] No network requests for ads happen with the default house provider (verify with a proxy).

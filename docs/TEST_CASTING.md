# TV Caster — Casting & Routing Test Plan

Run these checks on a physical Android phone (API 26+) on the same Wi-Fi network as a Google Cast device (e.g., Airtel Xstream) and, where available, a DLNA MediaRenderer TV.

## 1. Discovery & Permissions
1. Tap the top-bar **Cast** icon on Android 13+.
   - **Expected:** Pre-prompt dialog explains why Nearby Wi-Fi devices permission is needed; granting opens `DevicePickerSheet` showing the scanning spinner and discovered Google Cast / DLNA TVs with protocol labels (`Google Cast`, `DLNA`).
   - **Denial path:** Denying shows an explanation dialog with **Open Settings** leading to App Details.
2. Close `DevicePickerSheet` without selecting a TV.
   - **Expected:** Active discovery stops (`MediaRouter` callback removed, DLNA `MulticastLock` released).

## 2. Direct MP4 Cast
1. Open a page with an unrestricted MP4 stream and press play.
2. Keep **Route video through phone** switched **OFF**.
3. Tap the glowing icon -> tap the MP4 row -> select Airtel Xstream.
   - **Expected:** TV plays the video; top-bar cast icon turns filled cyan; `MiniController` and `ControllerSheet` show `"Direct"`, seek bar updates every 1 s, and Play/Pause, ±10 s seek, volume slider, and Stop work.

## 3. HLS Without CORS & Fallback Retry
1. Open a site serving an `.m3u8` stream without `Access-Control-Allow-Origin` headers.
2. Notice the amber routing suggestion banner in `SourcesSheet`.
3. First try with **Route video through phone** **OFF**:
   - **Expected:** When the Cast receiver rejects the stream due to CORS, a snackbar displays `"Couldn't play directly. Try routing through the phone?"` with **Retry**.
4. Tap **Retry** (or switch **Route video through phone** **ON** and tap the source):
   - **Expected:** `ProxyService` starts (`mediaPlayback` foreground notification + MediaSession), TV loads `http://<phone-wifi-ip>:<port>/s/<token>`, controller shows `"Via phone"`, and HLS plays smoothly.

## 4. Header-Protected Stream (`Referer` / `Cookie`)
1. Open a site whose CDN requires `Referer` and/or session `Cookie` headers (returns HTTP 403 otherwise).
2. Cast with **Route video through phone** **ON**.
   - **Expected:** `ProxyServer` attaches captured `Referer`, `Origin`, `User-Agent`, and `Cookie` headers via OkHttp; TV plays and seeks cleanly with HTTP `206 Partial Content`.

## 5. Screen Off (10 Minutes) & Notification Controls
1. Start a phone-routed cast and tap **Allow** on the battery-optimization exemption prompt (test both Allow and Skip).
2. Turn the phone screen off for 10 minutes.
   - **Expected:** Playback continues uninterrupted (`WakeLock` + high-perf `WifiLock` held).
3. From the lock screen / notification shade, tap **Pause**, **Play**, and **Stop**.
   - **Expected:** TV responds and `ControllerSheet` stays synced; **Stop** stops playback, clears tokens, and dismisses `ProxyService`.
4. Swipe the app away from Recents while casting via phone.
   - **Expected:** Casting keeps running until stopped from the notification.

## 6. Network Traps (VPN & Guest Wi-Fi)
1. Enable a VPN on the phone and open `DevicePickerSheet`.
   - **Expected:** If discovery/routing fails, help text (`Not seeing your TV?`) points out VPN and guest Wi-Fi isolation.
2. Disable Wi-Fi while starting a routed cast or mid-stream.
   - **Expected:** Friendly error indicates missing/lost Wi-Fi with a **Wi-Fi** settings action.

## 7. Subtitles (`.vtt` and `.srt`)
1. Open a video page with `.vtt` and `.srt` tracks.
2. Cast with **Route video through phone** **ON**.
3. Open `ControllerSheet` -> tap **Subtitles** -> select the `.srt` track.
   - **Expected:** `ProxyServer` converts `.srt` to `WEBVTT` on the fly with `Content-Type: text/vtt` and CORS headers; subtitles appear on the TV.

## 8. DLNA TV (MP4 & Experimental HLS)
1. Ensure a DLNA renderer is on the same Wi-Fi network -> open `DevicePickerSheet`.
   - **Expected:** Device shows with `DLNA` label.
2. Cast an MP4 (with default `"Always proxy DLNA streams"` ON):
   - **Expected:** Plays via `ProxyServer`; Play, Pause, Seek (`REL_TIME`), Volume, 1 s polling, and Stop work.
3. Enable **HLS for DLNA TVs (Experimental)** in **Settings** and cast an unencrypted/AES-128 HLS stream to the DLNA TV:
   - **Expected:** `ProxyServer` serves `/dlna-ts/{token}` as continuous `video/mp2t` and logs the experimental stream.

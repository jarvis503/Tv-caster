# TV Caster — Full Manual Test Checklist

Use this checklist on a physical Android phone (API 26+) on the same Wi-Fi network as a Google Cast device (e.g., Airtel Xstream) and, if available, a DLNA TV.

## 1. First Run & Permissions
- [ ] Launch app after fresh install: onboarding screen explains app, Wi-Fi usage, and notification permission; "Skip" works.
- [ ] Adaptive TV+play launcher icon renders cleanly (including themed monochrome icon on Android 13+).

## 2. Browser Core & Tabs
- [ ] Home page displays search bar, bookmarks (or 8 default shortcuts), "Most visited", and "Recent videos".
- [ ] Entering a URL vs search query works; search engine dialog switches Google / DuckDuckGo / Bing.
- [ ] Open multiple tabs, switch tabs, close tabs, restart app -> open tab URLs restore when "Restore open tabs" is ON.
- [ ] Desktop mode, User agent (Android/Desktop/iPhone), Find on page, Share, and "Add to home screen" work.
- [ ] Tapping a pinned home-screen shortcut launches TV Caster directly to that URL.
- [ ] Disconnecting internet shows the error screen with a working **Retry** button.
- [ ] System back goes back in WebView history -> closes tab -> exits.

## 3. Ad & Pop-up Blocking
- [ ] Ad hosts in `assets/blocklist_hosts.txt` return empty 204 responses without loading.
- [ ] Unrequested `window.open` / `target="_blank"` pop-ups are denied; cross-host non-gesture redirects show `"Redirect blocked"` with **Allow**.
- [ ] "Report ad" adds the suggested host to custom blocked hosts; Settings imports hosts from URL and local file.

## 4. Video Detection, Audio Tracks, Ranking & Fallback
- [ ] On a site with video, pressing play illuminates `GlowIcon` with count badge; tapping without sources shows `"Press play on the video first"` + `"Search page for videos"`.
- [ ] Detected sources probe in the background (`Checking` -> `Verified` or `Failed`), flag `< 30 s` / tiny ads under `"Probably ads"`, group duplicates under `"+N links"`, and rank verified best quality above Adaptive with **Play best**.
- [ ] On multi-audio HLS/DASH streams, `"Audio: <language>"` chip opens the audio picker and respects **Preferred audio language** in Settings.
- [ ] When a source fails or stalls for 15 s, fallback tries opposite route then next best source (`"Trying source X of Y..."` + **Cancel**), never looping, and shows `"None of the sources played"` summary if all fail.

## 5. Casting (Google Cast & DLNA) & Proxy
- [ ] Tapping Cast prompts for `NEARBY_WIFI_DEVICES` with rationale; denial offers **Open Settings**.
- [ ] Airtel Xstream appears in `DevicePickerSheet`; casting works directly and via `"Route video through phone"`.
- [ ] Direct cast failure offers `"Couldn't play directly. Try routing through the phone?"` with **Retry**.
- [ ] Routed casting starts `ProxyService` (`mediaPlayback`), keeps playing with screen off for 10 min, and notification controls work.
- [ ] Switching audio while casting uses `setActiveMediaTracks` or automatically reloads routed HLS with `"Switching audio..."`.
- [ ] DLNA TV appears with `DLNA` label, plays via proxy, and hides audio picker.

## 6. In-App Player & Subtitles
- [ ] "Play on phone" opens Media3 ExoPlayer with saved headers (`Referer`, `Cookie`, `User-Agent`).
- [ ] Double-tap left/right seeks ±10 s; vertical drag left/right adjusts brightness/volume; speed, audio, subtitles, aspect ratio, and PiP work.
- [ ] Adding local `.srt`/`.vtt` via SAF or URL works in both Player and Cast (`.srt` converted to WebVTT); subtitle style and ±100 ms offset apply cleanly.
- [ ] **"Cast this"** hands current source and position from Player to TV casting.

## 7. Library, Queue & Downloads
- [ ] Star icon saves/removes bookmarks; Library Bookmarks tab supports rename, swipe-delete, and multi-select delete.
- [ ] History groups by day, searches, and clears by range or all.
- [ ] Adding to Queue / Playlist persists across restarts; Queue auto-advances on playback end with 3 s cancelable `"Next: ..."` snackbar.
- [ ] Downloading MP4/HLS runs in `DownloadService` (`dataSync`), pauses/resumes with `Range`, joins AES-128 HLS to `.ts`, and saves into `Movies/TV Caster` in Gallery.
- [ ] DRM streams are flagged red and blocked cleanly in both Cast and Download.

## 8. Settings, Privacy & Release Build
- [ ] Tapping version 7 times in Settings -> About toggles Debug menu visibility; Debug is hidden by default in release builds.
- [ ] "Exit and erase everything" clears cache, cookies, storage, history, tabs, and exits.
- [ ] GitHub Actions workflow passes unit tests and outputs `TVCaster-apk`.

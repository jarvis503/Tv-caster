# TV Caster Progress

## Prompt 1 of 3 (Foundation, Browser, Detection, Blocking)
- Project setup (`com.tvcaster.app`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, Gradle Kotlin DSL + `libs.versions.toml`, `AppContainer` DI).
- Material 3 design system (`ui/theme`), reusable components (`GlowIcon`, `SourceRow`, `DeviceRow`, `MiniController`, `EmptyState`, `AppBottomSheet`).
- Multi-tab WebView browser core (`TabManager`, `WebViewFactory`, `TVWebViewClient`, `TVChromeClient`, `WebViewHost`), URL bar, home page, tabs sheet.
- Video detection engine (`RequestSniffer`, `JsBridge` iframe + `MutationObserver`, `HlsParser`, `DrmDetector`, `DetectionRepository`).
- Ad & pop-up blocking (`HostBlocker`, `PopupGuard`, `"Report ad"`), plus `DebugScreen`.

## Prompt 2 of 3 (Casting, Phone Routing, DLNA)
- Google Cast (`CastOptionsProvider`, `GoogleCastTarget`, `MediaRouter` picker-scoped discovery, `SessionManagerListener`, `RemoteMediaClient`, `NEARBY_WIFI_DEVICES` rationale/settings flow).
- Ktor CIO `ProxyServer` (`Range`/`206`, CORS, per-session tokens, `HlsRewriter`, `SubtitleConverter`, `/f/{token}` local file streaming) and `ProxyService` (`mediaPlayback` foreground service, `WakeLock`, high-perf `WifiLock`, `MediaSessionCompat`).
- `ControllerSheet` (route badge, buffering, elapsed/remaining toggle, ±10 s, volume, subtitle picker, stop) and `DlnaTarget` (SSDP `M-SEARCH`, XML parsing, SOAP control, optional experimental HLS->TS muxer).

## Prompt 3 of 3 (Library, Player, Audio, Fallback, Downloads, Settings, Polish, CI)
- **Step 1 (Room & Library):** Implemented `AppDatabase` (`BookmarkEntity`, `HistoryEntryEntity`, `PlaylistEntity`, `PlaylistItemEntity`, `DownloadItemEntity`), DAOs, `LibraryRepository`, full 4-tab `LibraryScreen` (swipe/multi-select delete, rename, day-grouped searchable history, playlist/queue reorder + Cast all + Reopen page), home-page bookmarks/most-visited/recent-videos rows, pinned shortcuts (`ShortcutManagerCompat`), custom home page URL, and 3 s cancelable Queue auto-advance snackbar.
- **Step 2 & 3 (In-app Player & Subtitles):** Implemented Media3 `ExoPlayer` (`1.11.1`) in `PlayerScreen` / `PlayerViewModel` with `DefaultHttpDataSource` header forwarding, gesture seek/brightness/volume, speed, aspect ratio, PiP, keep-screen-on, DRM blocking, `"Cast this"` handoff with current position, SAF/URL subtitle import, `SubtitleOffsetHelper` (±100 ms shifts), and Cast `TextTrackStyle` syncing.
- **Step 3b (Audio Track Selection):** Added `AudioTrack` parsing in `HlsParser` (`#EXT-X-MEDIA:TYPE=AUDIO`) and `DashParser` (audio `AdaptationSet`), `SourceRow` audio chip & picker, ExoPlayer `TrackSelectionOverride`, Google Cast `activeTrackIds` / `setActiveMediaTracks` + routed HLS `"switch by reload"` fallback in `HlsRewriter` (`DEFAULT=YES,AUTOSELECT=YES`), DLNA audio picker hiding, and `Preferred audio language` setting.
- **Step 3c (Source Verification, Ranking & Fallback):** Added `SourceProber` (max 3 concurrent probes, `Range: bytes=0-1023` MP4 check, HLS playlist + first segment probe, DASH parse, duration & ad detection), `SourceRanker` (duplicate grouping, verified/quality ranking, `"Best source"`, `"Probably ads"`, `"Other sources"`), `"Play best"`, and `CastFallbackController` (max 6 attempts, 15 s timeout, loop guard, per-session failure memory, failure summary dialog).
- **Step 4 (Downloads):** Implemented `DownloadManagerWrapper`, `HlsDownloader` (AES-128 + segment joiner to `.ts`), `DownloadService` (`foregroundServiceType="dataSync"`, pause/resume/cancel notification, max 2 concurrent), `MediaStore` saving to `Movies/TV Caster`, and WebView `DownloadListener` confirmation.
- **Step 5 & 6 (Settings & Polish):** Completed all Settings sections, URL/file hosts import, 7-tap version Debug unlock (hidden in release by default), skippable `OnboardingScreen`, monochrome + amber/navy adaptive icon, WebView load error view with retry, and `strings.xml`.
- **Step 7 & 8 (Release, CI & Tests):** Configured release R8/resource shrinking + ProGuard rules + env/property keystore signing (debug fallback), `.github/workflows/build.yml`, [docs/RELEASE.md](file:///c:/Users/yadav/OneDrive/Desktop/Caster/docs/RELEASE.md), [README.md](file:///c:/Users/yadav/OneDrive/Desktop/Caster/README.md), [docs/TEST_CHECKLIST.md](file:///c:/Users/yadav/OneDrive/Desktop/Caster/docs/TEST_CHECKLIST.md), and unit tests (`AudioTrackParserTest`, `SourceRankingAndFallbackTest`, `LibraryRepositoryTest`, `HlsDownloaderTest`).

## Ambiguous decisions made
1. **Media3 & Ktor/Room versions:** Used Media3 `1.11.1`, Robolectric `4.18.1`, and `androidx.test:core-ktx:1.7.0` with `compileSdk = 36` / `targetSdk = 36`.
2. **Subtitle timing offset (`SubtitleOffsetHelper`):** Shifts external VTT/SRT cue timestamps into a cached `.vtt` file and reloads MediaItem at the active playback position so ±100 ms offsets work cleanly without custom ExoPlayer renderers. (Embedded in-stream HLS/DASH subtitle tracks play at stream native timing.)
3. **CI Gradle wrapper fallback:** `.github/workflows/build.yml` runs `gradle wrapper --gradle-version 9.6.0` if `./gradlew` is not yet committed, so pushing the workspace directly still builds cleanly on GitHub Actions.
4. **Release Debug menu:** `debugUnlocked` defaults to `BuildConfig.DEBUG` (`false` in release) and can be toggled by tapping the app version 7 times in Settings -> About.

## Known issues / unverified steps
- **Local build & unit tests not yet executed:** This machine currently has no JDK (`java`), Gradle, Android SDK, or Git installed (`java`, `gradle`, `adb`, and `git` were not found on `PATH` or standard Windows directories).
- `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, and `./gradlew assembleRelease` have **not** been run locally yet.

## Ideas for later
- Private / incognito browsing tabs (optionally backed by GeckoView for stronger anti-fingerprinting).
- OpenSubtitles hash/title search integration.
- Native receivers for Roku (ECP), Amazon Fire TV (Fling), and Apple AirPlay.
- Automatic chapter/intro skip markers and background WebView pre-warming controls.

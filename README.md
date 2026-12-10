# TV Caster

An Android browser built with Kotlin and Jetpack Compose that detects videos on websites and casts them to Google Cast or DLNA TVs—with zero ads, zero trackers, and all features free.

## Features
- **Multi-tab browser:** Persistent tabs, customizable home page, search engine selector (Google, DuckDuckGo, Bing), user-agent switching (Android, Desktop, iPhone), find on page, fullscreen landscape video, and "Add to home screen" shortcuts.
- **Smart video detection:** Network request sniffing + iframe-capable JavaScript bridge (`MutationObserver`), HLS/DASH parsing, DRM detection, multi-audio track parsing, background stream verification, ad filtering, duplicate grouping, and automatic fallback across sources and routes.
- **Google Cast & DLNA:** Direct TV playback or phone-routed Ktor CIO HTTP proxy (forwards `Referer`, `Origin`, `User-Agent`, `Cookie`, adds CORS headers, rewrites HLS playlists & audio defaults, converts `.srt` subtitles to WebVTT on the fly) inside a `mediaPlayback` foreground service with lock-screen media controls.
- **Built-in phone player:** Media3 ExoPlayer with gesture controls (double-tap seek, brightness/volume swipes), playback speed, audio & subtitle track pickers, subtitle styling & timing offset, PiP, and seamless handoff to TV casting.
- **Library & downloads:** Room-backed Bookmarks, History (grouped by day, searchable), Playlists & Queue (with auto-advance), and an OkHttp downloader (`dataSync` foreground service) saving MP4/WebM and joined AES-128 HLS `.ts` videos into `Movies/TV Caster`.
- **Ad & pop-up blocking:** Hosts-file + custom domain blocklist (with URL/file import), pop-up/redirect guard, and one-tap "Report ad".

## Architecture
- Package: `com.tvcaster.app` · `minSdk = 26` · `compileSdk = 36` · `targetSdk = 36`
- Single Activity (`MainActivity`), Compose Navigation, MVVM with `StateFlow`, manual DI (`AppContainer`).

## Build & Test
Requirements: JDK 17+, Android SDK (Platform API 36), Gradle 9.6.0.

```bash
gradle wrapper
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease
```

See [docs/MASTER_PLAN.md](docs/MASTER_PLAN.md), [docs/RELEASE.md](docs/RELEASE.md), and [docs/TEST_CHECKLIST.md](docs/TEST_CHECKLIST.md).

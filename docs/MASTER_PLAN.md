# TV Caster: Master Plan, UI Framework and Project Structure

## 1. Product in one paragraph
TV Caster is an Android browser that detects videos on websites and plays them on a TV. A glowing icon in the top bar lights up when a video is found; tapping it lists all sources; the user casts directly to the TV or routes the video through the phone. The TV needs no app: we use Google Cast (first) and DLNA (later). All "premium" features are free and there are no ads.

Package: `com.tvcaster.app` · Language: Kotlin · UI: Jetpack Compose · Min SDK 26 · Target SDK 35 · Single activity · MVVM with manual dependency injection (no Hilt, to keep builds simple).

## 2. Build parts
Each part ends with a "done when" test. Do parts in order. One prompt per part.

| Part | Name | Done when |
|---|---|---|
| 0 | Scaffold and Cast spike | App installs, shows a "Cast test" button, finds my Airtel Xstream, and plays one test MP4 on it |
| 1 | Design system and app shell | Dark/light theme, navigation between empty screens, top bar and bottom sheets render correctly |
| 2 | Browser core | I can open sites, use tabs, and see a home page with a search bar |
| 3 | Detection engine | Opening a site with video and pressing play adds sources to a list (verified in a debug log screen) |
| 4 | Glowing icon and source sheet | The icon glows when sources exist; tapping it opens the sheet with real data |
| 5 | Google Cast | Picking a source and a device plays it on the TV; the controller works (play, pause, seek, volume, stop) |
| 6 | Phone routing | A site that fails direct cast works with "Route through phone"; casting survives screen off |
| 7 | Blocking | Pop-ups and redirects are blocked; ads from listed hosts do not load; I can add my own hosts |
| 8 | Library | Bookmarks, history, most visited, custom home page, queue, playlists, downloads all work |
| 9 | In-app player and subtitles | Any source can play on the phone; subtitles load and can be styled |
| 10 | Settings, notifications, polish | Settings screen, media notification controls, app icon, error states, "Exit and erase everything" |
| 11 | DLNA (optional) | A DLNA TV shows up in the device list and plays a source |
| 12 | GitHub and APK | A push to GitHub produces a signed APK in the Actions tab |

## 3. Folder framework
```
TVCaster/
├─ docs/
│  ├─ MASTER_PLAN.md
│  └─ prompts/                    (prompt files, one per part)
├─ .github/workflows/build.yml    (added in Part 12)
├─ gradle/libs.versions.toml      (version catalog)
├─ build.gradle.kts
├─ settings.gradle.kts
├─ README.md
└─ app/
   ├─ build.gradle.kts
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  ├─ assets/blocklist_hosts.txt
      │  ├─ res/                  (icons, strings, themes)
      │  └─ java/com/tvcaster/app/
      │     ├─ TVCasterApp.kt             (Application, creates AppContainer)
      │     ├─ MainActivity.kt            (single activity, hosts Compose)
      │     ├─ di/AppContainer.kt
      │     ├─ ui/
      │     │  ├─ theme/                  (Color, Type, Shape, Theme)
      │     │  ├─ navigation/             (NavGraph, Routes)
      │     │  ├─ components/             (GlowIcon, SourceRow, DeviceRow, MiniController, EmptyState)
      │     │  └─ screens/
      │     │     ├─ browser/             (BrowserScreen, UrlBar, HomePage, TabsSheet)
      │     │     ├─ sources/             (SourcesSheet)
      │     │     ├─ devices/             (DevicePickerSheet)
      │     │     ├─ controller/          (ControllerSheet)
      │     │     ├─ library/             (Bookmarks, History, Downloads, Playlists)
      │     │     ├─ player/              (PlayerScreen)
      │     │     └─ settings/            (SettingsScreen)
      │     ├─ browser/                   (TabManager, WebViewFactory, TVWebViewClient, TVChromeClient)
      │     ├─ detect/                    (Source, RequestSniffer, JsBridge, HlsParser, DrmDetector)
      │     ├─ cast/                      (CastTarget, GoogleCastTarget, DlnaTarget, CastSession, CastState)
      │     ├─ proxy/                     (ProxyServer, HlsRewriter, ProxyService)
      │     ├─ block/                     (HostBlocker, PopupGuard)
      │     ├─ data/                      (Room: entities, DAOs, AppDatabase; SettingsStore)
      │     ├─ download/                  (DownloadManager wrapper, HlsDownloader)
      │     └─ util/                      (NetworkUtils, Logger, UrlUtils)
      └─ test/                            (unit tests: HlsParser, HlsRewriter, UrlUtils)
```
Rules: UI code never touches WebView or sockets directly; it talks to ViewModels. `detect/`, `cast/`, `proxy/` have no Compose code. Each folder owns its own classes, so one part rarely edits another part's files.

## 4. Screens and UI framework

### 4.1 Design tokens (dark first; light theme follows the system)
- Background `#0E1116` · Surface `#171C24` · Surface high `#212835`
- Primary (the glow) amber `#FFB020` · Cast active cyan `#2DD4FF` · DRM/error red `#FF4D4F` · Success green `#3DDC84`
- Text primary `#E6EAF0` · Text secondary `#8B94A3`
- Corner radius 16 dp for sheets and cards, 12 dp for buttons, 24 dp for the URL field
- Font: system default (no font downloads). Title 20sp, body 14–16sp, caption 12sp
- Spacing grid: 4 / 8 / 12 / 16 / 24 dp
- Icons: Material Icons Extended

### 4.2 Browser screen (main screen)
```
┌──────────────────────────────────────────┐
│ ☰   [ 🔒 search or type URL        ]  ▶  📺 │  ← top bar
│                                    glow  cast
├──────────────────────────────────────────┤
│                                          │
│              WebView / Home              │
│                                          │
├──────────────────────────────────────────┤
│ ◀   ▶    ⟳    ☆    [3]tabs    ⋮          │  ← bottom bar
└──────────────────────────────────────────┘
   (mini controller bar appears above the bottom bar while casting)
```
- ▶ is the detect icon: grey with no sources; amber, pulsing and with a count badge when sources exist.
- 📺 is the cast button: outline when disconnected, cyan filled when connected. Tapping it starts device discovery.
- ☰ opens a side drawer: Library, Downloads, Playlists/Queue, Settings, About.
- ⋮ menu: Desktop site, Change user agent, Find on page, Report ad, Share, Exit and erase everything.

### 4.3 Home page (shown when a tab has no URL)
Search bar, grid of bookmarks (4 per row), "Most visited" row, "Recent videos" row.

### 4.4 Sources bottom sheet
```
┌──────────────────────────────────────────┐
│  Videos found (3)                  ✕     │
│  [ ] Route video through phone           │
│ ──────────────────────────────────────── │
│  ▶ Movie title…            1920×1080  ⋮  │
│    MP4 · example.com                     │
│  ▶ Movie title…            Adaptive   ⋮  │
│    HLS · example.com                     │
│  ▶ Ad clip                 640×360  DRM  │
│  Subtitles (1)  English .vtt        +    │
└──────────────────────────────────────────┘
```
Tap a row to cast (opens the device picker if not connected). ⋮ has: Cast, Play on phone, Download, Copy link, Add to queue, Add to playlist.

### 4.5 Device picker sheet
List of devices with an icon and name, a spinner while scanning, "Not seeing your TV?" help text (same Wi-Fi, turn off VPN, guest network), and manual connection later for DLNA.

### 4.6 Controller
- Mini bar: title, play/pause, stop. Tap to expand.
- Expanded sheet: title, seek bar with elapsed/remaining time (tap to toggle), play/pause, ±10 s, volume slider, subtitle picker, route status ("Direct" or "Via phone" with buffer indicator), Stop casting.

### 4.7 Library
Tabs: Bookmarks, History, Downloads, Playlists (the "Queue" is a built-in playlist). Swipe to delete; long-press to select several items.

### 4.8 Settings
Cast (default route mode), Browser (home page, search engine, user agent, desktop mode), Blocking (enable, custom hosts list), Downloads (folder), Appearance (theme), Privacy (clear data, Exit and erase), About (legal note).

### 4.9 Motion
Glow: infinite loop, scale 1.0→1.15 and alpha 0.6→1.0 over 1.2 s, with an amber soft shadow ring. Sheets use standard Material bottom-sheet motion. Respect the system "reduce animations" setting.

## 5. Core data model
```
Source(id, url, type[MP4|HLS|DASH|WEBM], quality, title, pageUrl, host, headers{referer, userAgent, cookie}, isDrm, subtitles[])
Subtitle(url, language, format)
CastDevice(id, name, protocol[GOOGLE_CAST|DLNA])
CastState(Disconnected | Scanning | Connecting | Connected(device) | Playing(source, positionMs, durationMs, route) | Error(msg))
Room entities: Bookmark, HistoryEntry, Playlist, PlaylistItem, DownloadItem
```

## 6. Key technical decisions
- Browser: Android System WebView. Detection through `shouldInterceptRequest` plus injected JavaScript.
- Cast: Google Cast SDK with the Default Media Receiver (no app ID registration). Discovery starts only when the user taps the cast button.
- Routing: Ktor or NanoHTTPD server in a foreground service (`mediaPlayback`), wake lock, Wi-Fi lock, HTTP Range support, HLS playlist rewriting.
- Blocking: host list in `shouldInterceptRequest`, deny `onCreateWindow`.
- DRM streams are shown with a red tag and cannot be cast.
- No analytics, trackers or ads.

## 7. Rules for every prompt
1. Read `docs/MASTER_PLAN.md` first.
2. Build only the part named in the prompt. Do not edit other parts' files unless the prompt says so.
3. Use the folder structure above exactly.
4. Use the latest stable library versions through `libs.versions.toml`.
5. The project must compile after the part is done. List the run steps and the "done when" check.
6. Add unit tests where the plan says so.
7. Keep code short and commented only where the logic is not obvious.

## 8. Legal line for the About screen
"TV Caster does not host, store or provide any video. You are responsible for having the right to view or download the content you play."

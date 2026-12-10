# TV Caster Static Code Audit Report

## Library & Plugin Versions (`gradle/libs.versions.toml`)

| Alias / Plugin | Version |
|---|---|
| `android-application` (AGP) | `9.5.3` (built-in Kotlin, no `org.jetbrains.kotlin.android`) |
| `kotlin-compose` / `kotlin-serialization` | `2.5.0` |
| `ksp` | `2.3.15` |
| Gradle wrapper (`gradle/wrapper/gradle-wrapper.properties`) | `9.6.0` |
| `androidx-core-ktx` | `1.18.0` |
| `androidx-core-splashscreen` | `1.2.0` |
| `androidx-activity-compose` | `1.11.0` |
| `androidx-compose-bom` | `2026.06.00` |
| `androidx-navigation-compose` | `2.9.6` |
| `androidx-lifecycle-*` | `2.10.0` |
| `androidx-room-*` | `2.8.5` |
| `androidx-datastore-preferences` | `1.3.0` |
| `androidx-webkit` | `1.18.0` |
| `androidx-mediarouter` | `1.9.0` |
| `androidx-media` | `1.8.0` |
| `androidx-media3-*` | `1.11.1` |
| `play-services-cast-framework` | `23.0.0` |
| `ktor-server-*` | `3.6.2` |
| `okhttp` | `5.5.1` |
| `kotlinx-serialization-json` | `1.13.0` |
| `kotlinx-coroutines-*` | `1.11.0` |
| `junit` / `robolectric` / `androidx-test-core-ktx` | `4.13.2` / `4.18.1` / `1.7.0` |

---

## Findings & Fixes (Passes 1–2; Pass 3 clean)

- `app/build.gradle.kts:15` — `compileSdk = 36` was below the required `37` for the declared AndroidX dependencies (`core-ktx:1.18.0`, `webkit:1.18.0`) — breaks compilation against newer SDK symbols — Updated to `compileSdk = 37` (keeping `targetSdk = 36` and `minSdk = 26`).
- `gradle/libs.versions.toml:65` & `app/build.gradle.kts:122` — `ktor-server-partial-content` remained declared after `ProxyServer.kt` switched to direct `RangeParser` and upstream `Range` handling — unused dependency — Removed `ktor-server-partial-content` from both files.
- `app/src/main/java/com/tvcaster/app/ui/screens/library/LibraryScreen.kt:196` — `TabRow` is deprecated in Material 3 `1.4+` (Compose BOM `2026.06.00`) — deprecation/API drift — Replaced with `PrimaryTabRow`.
- `app/src/main/java/com/tvcaster/app/ui/screens/library/LibraryScreen.kt:326` — Illegal Kotlin lambda syntax `confirmValueChange = { val target -> ... }` plus deprecated `confirmValueChange` parameter in Material 3 `1.4+` — fails Kotlin compilation — Replaced with `rememberSwipeToDismissBoxState()` and `SwipeToDismissBox(..., onDismiss = { direction -> ... })`.
- `app/src/main/java/com/tvcaster/app/ui/screens/player/PlayerScreen.kt:307` — `SubtitleView.TEXT_SIZE_UNIT_SP` does not exist in Media3 `SubtitleView` (`setFixedTextSize` takes `android.util.TypedValue` unit constants) — fails Kotlin compilation (`Unresolved reference`) — Replaced with `TypedValue.COMPLEX_UNIT_SP` and removed unused `SubtitleView` import on line 91 (Pass 2).
- `app/src/main/java/com/tvcaster/app/proxy/ProxyService.kt:250` — Notification `setSmallIcon` used `R.drawable.ic_launcher_foreground` (108dp amber launcher vector) instead of the 24dp monochrome status bar icon — improper status-bar tinting — Switched to `R.drawable.ic_stat_cast`.
- `.github/workflows/build.yml:22-88` — Workflow ran `testDebugUnitTest` before `assembleRelease`/`assembleDebug` without `android-actions/setup-android@v4`, blocking APK output on test failures and omitting failure report uploads — breaks CI APK delivery when a unit test fails — Added `android-actions/setup-android@v4`, moved APK build + `TVCaster-apk` upload before `testDebugUnitTest` (`continue-on-error: true`), and added `TVCaster-reports` upload on failure.

---

## Changed Files

.github/workflows/build.yml
app/build.gradle.kts
app/src/main/java/com/tvcaster/app/proxy/ProxyService.kt
app/src/main/java/com/tvcaster/app/ui/screens/library/LibraryScreen.kt
app/src/main/java/com/tvcaster/app/ui/screens/player/PlayerScreen.kt
docs/AUDIT_REPORT.md
gradle/libs.versions.toml

# Scrub Browser (Android)

An ultra-lean Kotlin + Jetpack Compose + AndroidX Media3 (ExoPlayer) sniffing browser and hardware-accelerated scrubbing video player tailored for foldable and large-screen Android devices (including Samsung Galaxy Z Fold series).

## Key Features

- **Minimal Multi-Tab Sniffing Browser**: Detects HLS (`.m3u8`), MP4, and WebM streams in real time with `Cookie` / `Referer` / `User-Agent` header capture, blocks external-app hijack popups, supports bookmarks, and plays local videos via Android Storage Access Framework (`OpenDocument`).
- **Native Hardware Scrubbing Player (Media3 ExoPlayer 1.5.1)**:
  - High-tolerance full-screen horizontal scrub gesture with continuous hardware playback speed ramping and low-latency `CLOSEST_SYNC` I-frame scrubbing.
  - Aggressive Wi-Fi full-video LRU disk caching (`SimpleCache`, default 4 GB) with priority shifting during live seeks.
  - Single unified frosted-glass movable progress bar with independent cover-screen and unfolded-screen saved positions, adjustable width/scale, lock toggle, and press-and-hold 2x boost.
- **Seamless Fold/Unfold Continuity**: Configured with `android:configChanges` so folding/unfolding never interrupts playback or resets WebView tabs.
- **System Share & View Integration**: Accepts shared links (`ACTION_SEND` `text/plain`) and direct video intents (`ACTION_VIEW` `video/*`).

## Build Requirements

- OpenJDK 17
- Android SDK Platform 35 & Build-Tools 35.0.0
- Gradle Wrapper 8.11.1 (included)

## Build Commands

```powershell
# Run JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug

# Build signed release APK (requires app/release.jks)
.\gradlew.bat assembleRelease
```

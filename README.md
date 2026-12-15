<div align="center">

# spotUI Android — v2.5.8 (`202611280`)

### Expressive Jetpack Compose Spotify, YouTube Music, Lossless Audio & CODM Music-to-Mic Studio — Android 8–17 Ready

[![GitHub Stars](https://img.shields.io/github/stars/lfisher447-afk/SpotUi-Offical?style=for-the-badge&color=F5B841&logo=github)](https://github.com/lfisher447-afk/SpotUi-Offical/stargazers)
[![GitHub Forks](https://img.shields.io/github/forks/lfisher447-afk/SpotUi-Offical?style=for-the-badge&color=5C8DF6&logo=github)](https://github.com/lfisher447-afk/SpotUi-Offical/network/members)
[![Latest Release](https://img.shields.io/github/v/release/lfisher447-afk/SpotUi-Offical?style=for-the-badge&color=1ED760&label=Release)](https://github.com/lfisher447-afk/SpotUi-Offical/releases/latest)
[![Total Downloads](https://img.shields.io/github/downloads/lfisher447-afk/SpotUi-Offical/total?style=for-the-badge&color=E87A24)](https://github.com/lfisher447-afk/SpotUi-Offical/releases)
[![Android SDK](https://img.shields.io/badge/Android-API%2026%E2%80%9336%20%7C%20Android%2017%20Ready-1ED760?style=for-the-badge&logo=android&logoColor=white)](https://github.com/lfisher447-afk/SpotUi-Offical)
[![Media3](https://img.shields.io/badge/Media3-1.11.0-3B82F6?style=for-the-badge)](https://github.com/lfisher447-afk/SpotUi-Offical)
[![CI Workflow](https://img.shields.io/github/actions/workflow/status/lfisher447-afk/SpotUi-Offical/release-apk.yml?style=for-the-badge&label=CI%20Build)](https://github.com/lfisher447-afk/SpotUi-Offical/actions)

> **Enjoying SpotUI? Give the repository a [Star on GitHub](https://github.com/lfisher447-afk/SpotUi-Offical) — it directly boosts visibility, helps other Android audiophiles discover the project, and fuels faster releases!**

**SpotUI (`com.music.spotui`) is a full-stack Kotlin & Jetpack Compose Android audio platform powered by Media3 `1.11.0`, an Eclipse MrBean (`org/eclipse/jetty` + `JettyMrbeanRuntime`) Pure WebView / Native WebView / Cookie Auth Browser Engine (`SpotifyNativeWebActivity` + persistent Bookmarks), Eclipse MrBean Turbo 8x HTTP/2 multi-range downloads (`1–10` concurrent tracks), embedded APK-native `yt-dlp` (`0.18.1`) + FFmpeg extraction, a True 8D Binaural Orbit & Holographic Soundstage DSP engine (`ORBIT_360` / `PENDULUM_SWEEP` / `HOLOGRAPHIC_STATIC` with Woodworth ITD & `AudioOffloadMonitor`), a modular 57-Feature CODM Music-to-Mic f0xygen/AxManager Bridge v3.5.0 (`SpotUI-CODM-MicBridge-v3.5.zip` with `BridgeAudioProbe`, `BridgeDspRack`, `BridgeTranslatorRelay :8766`, 6 modular `.sh` scripts & full Non-Root ADB UID 2000 + in-app companion support), a High-Accuracy Live Game Audio Translator (`AUTO_SMART`: f0xygen Relay -> MediaProjection -> Mic + `Vosk 0.3.75` + `ML Kit 17.0.6` + GTX `qca` + Lingva), real Spotify & YouTube Music Playlist Sync, a 12-Channel Redacted Logger (`Copy Logs`), NovaAc v8 AEAD archives, and a `WindowMetrics`-clamped M3 Expressive Floating Studio.**

[User Guide & Highlights](#user-guide--key-features) · [What's New in v2.5.8](#whats-new-in-v258-202611280) · [Complete Library & SDK Inventory](#complete-library--sdk-inventory) · [17 Integrated Modules](#17-integrated-modules--submodules) · [Architecture](#project-architecture--module-map) · [Build & CI](#build--release-workflows) · [Permissions](#permissions-overview) · [Version History](#version-history)

</div>

---

## Package Identity & Build Baseline

| Item | Current Value |
| :--- | :--- |
| **Application ID** | `com.music.spotui` (`com.music.spotui.debug` for debug builds) |
| **Version Name** | `2.5.8` |
| **Build Version Code** | `202611280` (auto-incremented by GitHub run number in CI) |
| **SDK Range** | `minSdk 26` (Android 8.0) · `compileSdk / targetSdk 36` (`buildToolsVersion 36.0.0`) · Hardened for **Android 17 (API 37) / One UI 9.0** |
| **Toolchain** | Java `21` · Kotlin `2.2.0` · AGP `8.13.2` · KSP `2.2.0-2.0.2` · Hilt `2.57.1` · Compose BOM `2025.05.01` · Material 3 `1.4.0` |
| **Media Engine** | AndroidX Media3 `1.11.0` (`ExoPlayer`, `MediaLibraryService`, `DASH`, `OkHttpDataSource`, `WorkManager`) |
| **CODM Mic Bridge v3.5** | **f0xygen (`com.foxygen.manager`) / AxManager (`com.fhrz.axeron`) / Non-Root ADB (UID 2000) & In-App Companion** `SpotUI-CODM-MicBridge-v3.5.zip` (`MicBridgeDaemon` v3.5.0, `BridgeAudioProbe`, `BridgeDspRack`, `BridgeTranslatorRelay :8766`, **57** engine features, 6 modular `.sh` scripts under `modules/`, Pause Silence Keep-Alive, dual Mic-Holder + Audio-Outputting probe, Manual Connect) |
| **Live Game Translator** | **`AUTO_SMART` Capture** (`f0xygen Relay :8766` -> `AudioPlaybackCaptureConfiguration` -> Mic) + **Vosk `0.3.75`** + **ML Kit Language ID `17.0.6`** (`detectLanguageWithConfidence`) + GTX `qca` + Lingva failover + HTML entity decode + MyMemory quality filter + 15-lang CODM Lexicon |
| **Stream Extraction** | Dual-path **InnerTube** (`MWEB`/`ANDROID_MUSIC`/90s circuit breaker + `NewPipeExtractor v0.26.3`) + **Embedded `youtubedl-android 0.18.1` + FFmpeg** (`YtDlpEngine`) + **SpotiFlac** magic-byte verification |
| **Auth & MrBean Jetty** | **Eclipse MrBean (`JettyMrbeanRuntime` + 52 `/org/eclipse/jetty/**` assets)** + **Turbo 8x HTTP/2 (`ConnectionPool` 32 / `128` dispatcher)** · Pure WebView (`AuthBrowserEnginePanel`), `SpotifyNativeWebActivity` & Cookie Import (`sp_dc`) |
| **Audio DSP Engine** | **True 8D Binaural Soundstage** (`ORBIT_360` / `PENDULUM_SWEEP` / `HOLOGRAPHIC_STATIC`, `0.06–0.45 Hz`, Woodworth ITD, M/S + Haas + Schroeder reverb, live `liveAzimuthDeg`) + **Harmonic & Dynamics Processor** + **7-Band EQ & Custom JSON Slots** + **`AudioOffloadMonitor`** |
| **Auto-Updater** | MrBean Multi-Range APK Transfer + SHA-256 Verification + Native **Android `PackageInstaller` Session API** (`UpdateInstallReceiver`) |
| **Module Suite** | **17** integrated SpotUI modules (**10** `modules/app/libs` submodules + **7** core engine/UI modules) hot-configurable in **Settings -> System** |
| **Archive Engine** | **NovaAc v8** Multi-MB/s Single-Pass Streaming (`Fast`: 4 MiB I/O · 2 MiB AEAD · Zero-Deflate) |
| **Diagnostics** | `DevConsoleManager` **12-Channel** Token/Cookie-Redacted Telemetry (`1,500`-entry ring buffer + `Copy Logs`) · `PlaybackDiagnosticsEngine` · `MicBridgeController` 320-entry categorized IPC logs · **21-Point** Health Scanner |
| **Repository** | [lfisher447-afk/SpotUi-Offical](https://github.com/lfisher447-afk/SpotUi-Offical) |
| **License & Trademarks** | See `LICENSE`. Spotify is a trademark of Spotify AB; users and developers are responsible for respecting provider terms and local law. |

---

## User Guide & Key Features

### Getting Signed In (Eclipse MrBean Jetty, Pure WebView / Native WebView & Cookie Auth)
1. **Focused 3-Mode SpotUI Auth Studio (`ui/screens/SpotifyLogin/{page,module,helper,webview}/` + `org.eclipse.Mrbean.jetty.JettyMrbeanRuntime`)**:
   - **Eclipse MrBean Jetty Runtime (`JettyMrbeanRuntime` + 52 `/org/eclipse/jetty/**` assets)**: Bundles authentic Eclipse Jetty MBean descriptors, MIME types (`mime.properties`), character-encoding tables (`encoding.properties`), HTTP/WebView UA profiles (`useragents`), and live sub-resource acceleration integrated directly into `WebViewKit`, `LoginWebViewClient`, `AuthWebStudioEngine`, `AuthBrowserEnginePanel`, and `SpotifyNativeWebActivity`.
   - **Pure WebView & Native WebView Sign-In (`SpotifyNativeWebActivity` & `AuthBrowserEnginePanel`)**: Built-in Chromium Auth Browser Engine with multi-tab SSO popup spawning (`onCreateWindow`), editable **Omnibox URL / Search Bar**, Find-in-Page, User-Agent profiles (`Desktop`, `Mobile`, `System`), Incognito mode, browsing history, live Cookie/Session Inspector, persistent Bookmarks, and instant capture into `Spotify.kt` / `SpotifyAuth`.
   - **Direct Cookie (`sp_dc` / JSON) & Multi-Platform Playlist Sync (`SpotifySync` / `SpotifyPendingWrites` + `YouTubeMusicSync`)**: Import `sp_dc` / Cookie-Editor JSON / YTM cookies / Deezer `arl` directly; flush pending Spotify saves/playlist writes (`SpotifyPendingWrites.flushPendingWrites`), verify/sync Spotify playlists & Liked Songs, and run resilient retry-backed YouTube Music playlist sync & inline playlist URL/ID imports (`YouTubeMusicSync.importPlaylistUrl` + `OwnLibraryChanges`).
2. **Stream Extraction & Lossless Mirrors (`YtDlpEngine`, `InnerTube`, `SpotiFlac`)**:
   - **Resilient InnerTube + Embedded APK-Native `yt-dlp`**: Combines InnerTube (`MWEB`, `ANDROID_MUSIC`, `2026` presets, 90s per-client circuit breakers, HTTP 429/5xx backoff, HTML `VISITOR_DATA` fallback) and `NewPipeExtractor` with an embedded on-device **`youtubedl-android 0.18.1` + FFmpeg** runtime (`YtDlpEngine`), plus exact 11-character YouTube/Shorts/Music URL routing.
   - **Lossless Mirrors & SpotFlac Verification (`SpotiFlac.verifyLosslessPipeline()`)**: Configure **Lossless Provider Priority**, **Solo Primary Mode**, SpotFlac magic-signature verification (`fLaC` / `ftyp` / `<MPD>`), Deezer ARL Blowfish decryption, custom mirror ping, DoH presets, rotating proxies, and PoToken toggles.

### Playing, CODM f0xygen Bridge v3.5, True 8D DSP & Live Game Translation
- **Organized Settings Studio (`Audio`, `Bridge`, `Translate`, `Turbo`, `System`, `Style`, `All`)**: Luminous Material 3 Expressive surfaces with adaptive phone chips / tablet `NavigationRail`, fuzzy search + Quick Jump chips, live telemetry status pills (`DSP: True 8D On`, `f0xygen: Live/Armed/Standby/v3.5`), custom adaptive launcher artwork, tactile `SoundPool` UI chimes, and `EqualizerProfileStore` JSON slots.
- **CODM & f0xygen Music-to-Mic Bridge v3.5.0 (`Settings -> Bridge` & `SpotUI-CODM-MicBridge-v3.5.zip`)**:
  - Modularized Java daemon (`MicBridgeDaemon` v3.5.0, `BridgeAudioProbe`, `BridgeDspRack`, `BridgeTranslatorRelay :8766`) plus **6 POSIX `.sh` modules** under `ax_module/modules/` (`env_detect.sh`, `probe_audio.sh`, `ipc_ctl.sh`, `watchdog.sh`, `export_logs.sh`, `nonroot_adb_setup.sh`) and a 4-tab WebUI.
  - **Full Non-Root & Root Support**: Runs across **Non-Root ADB (`shizuku`/ADB UID `2000` via `nonroot_adb_setup.sh`)**, in-app Companion Fallback (AudioFocus + MediaSession + `AudioRecordingConfiguration` watcher when daemon is offline), f0xygen (`com.foxygen.manager`), AxManager (`com.fhrz.axeron`), KernelSU, and Magisk.
  - **Fixes Pause Mic Drops & Dual Audio Probe**: Pumps low-level TPDF-dithered `keepalive_silence` frames across `r_submix` on pause so CODM squad voice never starves, monitors both **Mic Held By** (which app opened `RECORD_AUDIO` / `MODE_IN_COMMUNICATION`) and **Actual Audio Outputting?** (real RMS / active playback track telemetry), exposes **57 configurable engine & DSP variables**, supports **1-Tap Manual CODM** connect + installed app picker, and streams `16 kHz` mono PCM to the Translator over `127.0.0.1:8766`.
- **True 8D Binaural Soundstage, Harmonic/Dynamics & `AudioOffloadMonitor`**:
  - Select between **`360° Smooth Orbit` (`ORBIT_360`)**, **`Pendulum Stage Sweep` (`PENDULUM_SWEEP`)**, and **`Holographic Static` (`HOLOGRAPHIC_STATIC`)** with adjustable orbit speed (`0.06–0.45 Hz`), real Woodworth spherical-head ITD (`0..0.68 ms`), pinna filtering, M/S + Haas + Schroeder reverb, live `liveAzimuthDeg` radar canvas feedback, soft-knee compressor/warm saturation (`HarmonicAndDynamicsProcessor`), and automatic `AudioOffloadMonitor` bypass guards.
- **Independent In-App Volume (`0–100%`) & `WindowMetrics`-Clamped Floating Studio (`MediaAccessibilityService`)**:
  - Adjusts internal ExoPlayer PCM gain without mutating OS media volume.
  - Jetpack Compose Material 3 Expressive Floating Studio (`TYPE_ACCESSIBILITY_OVERLAY`) with responsive `BoxWithConstraints` header, pinned quick-tabs (`Player`, `Queue`, `EQ`, `3D`, `Tools`, game/capture-unlocked `Translate`), corner-drag resizing, `WindowMetrics` + `WindowInsets` (`systemBars | displayCutout`) safe-bounds clamping across rotations/foldables, and haptic feedback.
- **High-Accuracy Live Game Audio Voice Translator (`GameVoiceTranslatorEngine` + `MultiEngineTranslationRouter`)**:
  - **`AUTO_SMART` Capture Pipeline**: Automatically prioritizes **f0xygen PCM Relay (`127.0.0.1:8766`)** -> **MediaProjection (`AudioPlaybackCaptureConfiguration`)** -> Mic fallback without hijacking squad mic.
  - **Confidence-Gated Accuracy**: Uses `TranslationApi.detectLanguageWithConfidence`, GTX `dj=1&dt=qca` spellcheck, multi-mirror Lingva failover, HTML entity decoding, MyMemory synthetic-warning quality filtering, ASR stutter scrubbing, and a 15-language CODM/Arabizi `GamingCalloutLexicon`.
- **Home Screen Widgets & Background Mini-Notification**: `2x2` Compact & `4x2` Expanded Glance widgets, **Android Auto**, and broadcast-only Exit Play/Pause Mini-Notification.

### Downloading & Managing Offline Libraries
- **Turbo 8x Multi-Track Downloads (`1–10` Songs Simultaneously, `5` Default)**: Adjust active concurrency (`1–10` tracks), parallel HTTP `206` range workers (`1–8` slices kicking in for files >= 512 KiB), and `64 KiB – 1 MiB` (`512 KiB` default) I/O buffers backed by a `32`-socket keep-alive pool (`128` max requests) and live current/peak MB/s tracking.
- **Public Music Export (`Music/spotui/`) & NovaAc v8**: Zero-permission `MediaStore` export into `Music/spotui/` with **Verify & Repair** container sniffing, plus tamper-proof Header-Bound AEAD `.novaac` archives (`4 MiB` I/O Fast Mode).

### In-App Automatic Updates
- Go to **Settings -> System -> Updates -> Check for Updates** (or wait for startup **UpdatePrompt**).
- Stream GitHub Release APKs directly via **MrBean HTTP/2 multi-range slices**, verify SHA-256 + signing key metadata, and install in-place via Android's **`PackageInstaller` Session API**.

---

## What's New in v2.5.8 (`202611280`)

1. **f0xygen & CODM Mic Bridge v3.5.0 (`MicBridgeDaemon`, `BridgeAudioProbe`, `BridgeDspRack`, `BridgeTranslatorRelay` + 6 `.sh` Modules)**:
   - Modularized Java bridge (`app/src/main/bridge/com/spotui/bridge/`) compiled into `bridge.dex` v3.5.0 with **57 live engine & DSP parameters** and 6 POSIX `.sh` scripts under `ax_module/modules/` (`env_detect.sh`, `probe_audio.sh`, `ipc_ctl.sh`, `watchdog.sh`, `export_logs.sh`, `nonroot_adb_setup.sh`).
   - Added full **Non-Root ADB (`UID 2000`) & In-App Companion** execution support, dual **Mic Held By + Actual Audio Outputting?** telemetry, 1-Tap **Manual CODM** override & app picker, background **Watchdog Supervisor**, and a `16 kHz` PCM **Translator TCP Relay (`127.0.0.1:8766`)**.
2. **True 8D Binaural Orbit & Holographic DSP + Responsive Floating Studio**:
   - Upgraded `SpatialWideningAudioProcessor` with selectable `ORBIT_360`, `PENDULUM_SWEEP`, and `HOLOGRAPHIC_STATIC` motion modes, `0.06–0.45 Hz` speed slider, Woodworth ITD, M/S + Haas + Schroeder reverb, and live `liveAzimuthDeg` radar visualizations in both Settings and the Floating Studio (`FloaterSpatial8dOrbitRadarCanvas`).
   - Overhauled `MediaAccessibilityService` & `FloaterComposeContent` with `WindowMetrics` + `displayCutout` safe-bounds clamping, responsive `BoxWithConstraints` header bars, live 8D/f0xygen status chips, Manual CODM & Probe buttons, and f0xygen relay status in `Translate`.
3. **Eclipse MrBean (`org/eclipse/jetty`) + Pure WebView / Cookie Auth, Accurate Translator, Playlist Sync & 12-Channel Logger**:
   - Embedded 52 `/org/eclipse/jetty/**` assets + `JettyMrbeanRuntime` into SpotUI's WebView / Native WebView (`SpotifyNativeWebActivity`) and Cookie login flows.
   - Upgraded `GameVoiceTranslatorEngine` (`AUTO_SMART` `f0xygen Relay -> MediaProjection -> Mic`) & `MultiEngineTranslationRouter` (confidence-gated detection, GTX `qca`, HTML entity decoding, MyMemory quality filtering).
   - Upgraded `YouTubeMusicSync` (`withRetry` backoff, cycle-safe playlist traversal, `OwnLibraryChanges`) & Settings **Spotify + YTM Native Playlist Sync** card (`SpotifyPendingWrites` flush + inline URL import), plus a **12-channel** redacted `DevConsoleManager` logger with 1-tap `Copy Logs`.

### Earlier v2.5.7 Highlights (`202611270`)

1. **Full SpotUI Auth Browser Engine with Persistent Bookmarks & History (`AuthBrowserEnginePanel` + `LoginBrowserBookmarkStore`)**:
   - Transformed the embedded Spotify login WebView into a full multi-tab Chromium browser engine with Back/Forward/Reload/Home navigation, editable Omnibox URL & search bar, Find-in-Page, User-Agent profiles (`Desktop`/`Mobile`/`System`), multi-window SSO popup tabs, Incognito mode, Zoom (`85–115%`), browsing history, live Cookie/Session Inspector (`sp_dc`, `sp_key`, YTM `SAPISID`, Deezer `arl`), and persistent Bookmarks (1-tap star, pinned quick-bar, folders, custom CRUD, JSON import/export).
2. **GitHub Actions CI Release Build Fix (`.gitignore` `models/` Anchoring)**:
   - Anchored `/models/` and `vosk-model*/` in `.gitignore` so Kotlin `src/**/models/` packages across `:simpmusic`, `:shazamkit`, `:spotify`, `:innertube`, `:kugou`, `:lrclib`, and `:lastfm` are always committed and compiled cleanly in GitHub Actions (`:app:assembleRelease`).
3. **Live Internal Game Audio Voice Translator & Multi-Engine Suite (`com.music.spotui.translator.*`)**:
   - Implemented `MediaProjection` + `AudioPlaybackCaptureConfiguration` internal game audio capture (excluding SpotUI UID) with offline **Vosk (`0.3.75`)** speech recognition, **ML Kit Language ID (`17.0.6`)**, `GamingCalloutLexicon`, 7 configurable translation engines in **Settings -> Translate**, and a click-through `TYPE_ACCESSIBILITY_OVERLAY` caption pill with 4-second silence auto-hide and pinned Floater tabs (`layout_mini_player.xml`).
4. **Stationary Advanced 8D Audio, Audio Offload Guard & Pro Audio Expansion (`v2.5.6`–`v2.5.7`)**:
   - Reworked 8D audio into non-orbiting **Stationary Advanced 8D** presets (`SpatialSoundstagePresets`), added `AudioOffloadMonitor`, `HarmonicAndDynamicsProcessor`, `EqualizerProfileStore` (custom slots + JSON), `PlaybackDiagnosticsEngine`, DJ Crossfade curves, Finish-Track Sleep Timer, Track Bookmarks, `SpotiFlac` magic-signature verification, and Winter Noel branding.

### Earlier v2.5.5 Highlights (`202611245`)

1. **Spotify WebView Anti-Bot Shield, Client Hints Alignment & Auto-Capture (`SpotifyLogin/{page,module,helper}/`)**:
   - Eliminated `"Oops! Something went wrong"` anti-bot blocks by matching default `SYSTEM_DEFAULT` User-Agent with `Sec-CH-UA` Client Hints, stripping `X-Requested-With` package identification via `WebSettingsCompat`, removing native JS prototype overrides that tripped reCAPTCHA Enterprise, wiping stale cookies/`WebStorage` prior to load, and handling in-app SSO popups cleanly into `Spotify.kt` (`SpotifyAuth`) + `SpotifyLoginPipeline` + YouTube-style **Sync All**.
2. **Complete Auto-Updater Pre-Flight Signing Check & Persistent CI Keystore (`tools/setup-keystore.sh`)**:
   - Fixed `UpdateChecker.extractSigningMetadata()` regex so GitHub Release markdown (`**Signing Key ID:** \`...\``) parses accurately before downloading, preventing unexpected `Signing key mismatch` blocks.
   - Added shared `tools/setup-keystore.sh` and `tools/verify-keystore.sh`, whitelisted `!debug.keystore.base64` in `.gitignore`, pinned `buildToolsVersion = "36.0.0"` across all Android modules, and synchronized `release-apk.yml` + `tools/build-release-apk.sh`.
3. **Material 3 Expressive Floater Studio & Game-Only Live Translation Bubble (`MediaAccessibilityService`)**:
   - Rebuilt the Accessibility Floater cleanly in Jetpack Compose with Material 3 Expressive transport controls, collapsible navigation rail (`MEDIA`, `SOUND`, `PRO`, plus conditional `GAME`), live `Player`/`Queue`/`EQ`/`3D`/`Tools`/`Translate` tabs, `0–100%` In-App Volume slider, bottom-left & bottom-right corner-drag resizing, and tactile vibration.
   - Added foreground game detection (`GameTranslatorEngine`) unlocking `Translate` **only inside games** and projecting a Top-Left auto-detect-to-English live teammate translation bubble with adjustable width (`160–420 dp`), text size (`11–24 sp`), opacity (`55–98%`), drag positioning, and corner resizing.
4. **Embedded APK-Native `yt-dlp` (`0.18.1`) + FFmpeg, InnerTube Hardening, Turbo 8x MrBean & 8-Channel DevConsole (`v2.5.3`–`v2.5.5`)**:
   - Bundled on-device `youtubedl-android 0.18.1` + FFmpeg (`YtDlpEngine`) alongside InnerTube (`MWEB`/`ANDROID_MUSIC`/`2026` presets, 90s per-client circuit breakers, HTTP 429/5xx exponential backoff, HTML `VISITOR_DATA` fallback, `NewPipeExtractor`).
   - Expanded `DevConsoleManager` (`8` channels, `2,000`-entry ring buffer), **21-point** `SystemHealthChecker`, **17 integrated modules**, `EqPresetCatalog`, Turbo 8x MrBean (`32` sockets, `8` `206` slices, `5` default concurrent downloads up to `10`), and enhanced `SpatialWideningAudioProcessor`.

---

## Complete Library & SDK Inventory

All versions below are defined directly in `gradle/libs.versions.toml` and `app/build.gradle.kts`:

### Core Language, Build & Concurrency
| Library / Tool | Version | Purpose |
| :--- | :--- | :--- |
| **Kotlin (`android`, `jvm`, `compose`, `serialization`)** | `2.2.0` | Primary language, Compose compiler plugin, `@Serializable` navigation & API models |
| **Android Gradle Plugin (AGP)** | `8.13.2` | Multi-module Android build toolchain (`compileSdk 36`, `targetSdk 36`, `minSdk 26`) |
| **KSP (`com.google.devtools.ksp`)** | `2.2.0-2.0.2` | Annotation processing for Hilt & Room |
| **Kotlinx Coroutines (`android`, `guava`, `play-services`)** | `1.11.0` | Structured async concurrency, Media3 `ListenableFuture` bridging & Task interop |
| **Kotlinx Serialization JSON** | `1.8.1` | Zero-reflection JSON parsing for Spotify, InnerTube, Lyrics & navigation routes |
| **Core Library Desugaring (`desugar_jdk_libs_nio`)** | `2.1.5` | Java `java.time` & NIO APIs backported cleanly to Android 8.0+ (API 26+) |
| **Concurrent Futures KTX (`androidx.concurrent`)** | `1.2.0` | Clean suspend-bridging for callback & executor-based Android APIs |

### UI, Design, Widgets & WebView
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| **Jetpack Compose BOM (`androidx.compose:compose-bom`)** | `2025.05.01` | Material Design 3 (`material3 1.4.0`), UI (`ui`, `graphics`, `tooling-preview`), Runtime LiveData, & Material Icons Extended |
| **AndroidX Core KTX (`androidx.core:core-ktx`)** | `1.16.0` | WindowInsets, `ContextCompat`, `IntentCompat`, FileProvider & MediaStore helpers |
| **AndroidX Lifecycle (`lifecycle-runtime-ktx` & `-compose`)** | `2.9.1` | Lifecycle-aware `StateFlow` collection (`collectAsStateWithLifecycle`) |
| **AndroidX Activity Compose (`activity-compose`)** | `1.10.1` | `enableEdgeToEdge()`, `BackHandler`, & `rememberLauncherForActivityResult` |
| **Navigation Compose (`navigation-compose`)** | `2.9.0` | Adaptive single-activity navigation across Home, Search, Library, Downloads, Player, Settings & DevConsole |
| **AndroidX WebKit & Browser (`webkit` / `browser`)** | `1.14.0` / `1.8.0` | Hardened WebView auth flows for Spotify & YouTube Music with Client Hints alignment & Custom Tabs handoff |
| **Jetpack Glance (`glance-appwidget`, `glance-material3`)** | `1.1.1` | Material 3 `2x2` Compact and `4x2` Expanded Home Screen music widgets |
| **Glide (`com.github.bumptech.glide:glide` & `:compose`)** | `4.16.0` / `1.0.0-beta01` | High-speed artwork loading, caching, and zoomable release markdown images |
| **AndroidX Core SplashScreen** | `1.0.1` | Seamless cold-start splash transition |
| **AndroidX Palette KTX** | `1.0.0` | Dynamic color extraction from album art into Theme Studio & Player halos |

### Dependency Injection, Persistence & Background Scheduling
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| **Dagger Hilt (`hilt-android`, `hilt-android-compiler`)** | `2.57.1` | Application & ViewModel dependency injection |
| **Hilt Navigation & Work (`hilt-navigation-compose`, `hilt-work`)** | `1.2.0` | Navigation-scoped ViewModels & custom `HiltWorkerFactory` initialization |
| **AndroidX Room (`room-runtime`, `room-ktx`, `room-compiler`)** | `2.7.1` | Offline tracks, playlists, listening history, cached metadata & search history SQLite database |
| **AndroidX WorkManager (`work-runtime-ktx`)** | `2.11.2` | Scheduled periodic YouTube Music library sync & resilient background workers |

### Media3 Audio & Playback Stack
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| **Media3 ExoPlayer (`media3-exoplayer`)** | `1.11.0` | Core audio playback pipeline hosting SpotUI's custom `AudioProcessor` DSP chain |
| **Media3 DASH (`media3-exoplayer-dash`)** | `1.11.0` | Adaptive DASH audio streaming & FLAC segment handling |
| **Media3 Session (`media3-session`)** | `1.11.0` | `MediaLibraryService`, Lockscreen / Samsung Now Bar media session & Android Auto browse tree |
| **Media3 UI (`media3-ui`)** | `1.11.0` | `PlayerView` surface for looping Spotify Canvas videos |
| **Media3 OkHttp DataSource (`media3-datasource-okhttp`)** | `1.11.0` | Pooled HTTP/2 ExoPlayer transport paired with `MrbeanMediaDataSource` |
| **Media3 WorkManager (`media3-exoplayer-workmanager`)** | `1.11.0` | Background Media3 download/prefetch integration |

### Networking, Extraction, Compression & Logging
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| **OkHttp (`okhttp` & `okhttp-dnsoverhttps`)** | `5.0.0-alpha.12` | Pooled HTTP/2 connections, multi-range APK/track downloads & DNS-over-HTTPS (DoH) |
| **Ktor Client (`core`, `cio`, `okhttp`, `content-negotiation`, `encoding`, `serialization-json`)** | `3.5.1` | Async multi-platform HTTP clients for InnerTube, Spotify Canvas, LRCLIB, SimpMusic, KuGou & ShazamKit |
| **NewPipeExtractor (`TeamNewPipe/NewPipeExtractor`)** | `v0.26.3` | Signature deobfuscation & fallback YouTube stream extraction |
| **Embedded yt-dlp + FFmpeg (`io.github.junkfood02.youtubedl-android`)** | `0.18.1` | On-device APK-native `library` + `ffmpeg` runtime for primary/fallback stream resolution & live extractor updates |
| **Brotli (`org.brotli:dec`)** | `0.1.2` | Brotli response decompression in network modules |
| **Timber (`com.jakewharton.timber:timber`)** | `5.0.1` | Structured logging integrated into `DevConsoleManager` |
| **Eclipse MrBean (`org.eclipse.Mrbean.*`)** | Embedded | `32`-socket HTTP/2 `ConnectionPool` (`128` dispatcher), TTL DNS cache, up to `8` `FileChannel` `206` slices, `1 MiB` buffers & NovaAc v8 controller |

### On-Device Speech, Machine Learning & Testing Stack
| Library / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| **Vosk Android (`com.alphacephei:vosk-android`)** | `0.3.75` | Pure-Gradle offline streaming ASR for internal game voice capture (`filesDir/vosk-model`) |
| **JNA (`net.java.dev.jna:jna`)** | `5.14.0` | Native ABI bridge required by Vosk Android offline recognition |
| **Google ML Kit Translate (`com.google.mlkit:translate`)** | `17.0.3` | Offline, API-key-free on-device lyric & game caption translation |
| **Google ML Kit Language ID (`com.google.mlkit:language-id`)** | `17.0.6` | Automatic spoken & lyric language detection |
| **JUnit / Robolectric / AndroidX Test / Espresso** | `4.13.2` / `4.14.1` / `1.6.1` / `3.6.1` | Multi-module JVM & Robolectric SDK 35 automated test suite |

---

## 17 Integrated Modules & Submodules

### `modules/app/libs` — 10 Submodules

| Module | Gradle Path | Role in SpotUI | Configurable In Advanced Settings |
| :--- | :--- | :--- | :--- |
| **Spotify** | `:spotify` (`/spotify` & `modules/app/libs/spotify`) | GraphQL home/search/playlists, Canvas MP4 videos, OAuth/WebView token exchange & SpotiFlac 6x DASH-FLAC lossless mirrors (HTTP/2 OkHttp pool) | Enable toggle + Lossless Provider priority |
| **InnerTube** | `:innertube` (`/innertube` & `modules/app/libs/innertube`) | YouTube & YT Music stream resolution, 90s circuit breaker, `MWEB`/`ANDROID_MUSIC` presets, PoToken, DoH, rotating proxies & library sync | Enable toggle + DoH / Proxy / PoToken controls |
| **LRCLIB** | `:lrclib` (`modules/app/libs/lrclib`) | Keyless millisecond-synced LRC database with relaxed duration matching (Ktor CIO `maxConnectionsCount = 64`) | Enable toggle + waterfall priority `#1–#5` |
| **BetterLyrics** | `:betterlyrics` (`modules/app/libs/betterlyrics`) | TTML XML parser & word-by-word synced karaoke timing (OkHttp HTTP/2 pool) | Enable toggle + waterfall priority `#1–#5` |
| **SimpMusic** | `:simpmusic` (`modules/app/libs/simpmusic`) | YouTube Video-ID aligned community synced lyrics API (Ktor CIO `maxConnectionsCount = 48`) | Enable toggle + waterfall priority `#1–#5` |
| **Paxsenix** | `:paxsenix` (`modules/app/libs/paxsenix`) | Multi-source lyrics relay (Apple Music, Musixmatch, NetEase, Spotify) (OkHttp HTTP/2 pool) | Enable toggle + Multi-endpoint vs AMP-only + priority |
| **KuGou** | `:kugou` (`modules/app/libs/kugou`) | High-coverage CJK & international LRC lyrics provider (Ktor `HttpTimeout` + pooled HTTP) | Enable toggle + Traditional Chinese toggle + priority |
| **Last.fm** | `:lastfm` (`modules/app/libs/lastfm`) | Live `updateNowPlaying`, auto-scrobbling & track love sync (OkHttp HTTP/2 pool) | Enable toggle, Mobile session sign-in, Scrobble threshold slider |
| **ShazamKit** | `:shazamkit` (`modules/app/libs/shazamkit`) | Acoustic signature recognition queue, backoff & rate-limited cache (Ktor CIO `maxConnectionsCount = 32`) | Enable toggle, Queue telemetry, Clear Cache action |
| **Fastlane** | `modules/app/libs/fastlane` | Release notes, changelog metadata & release track channel definitions | Production / Beta / Nightly track selector |

### Core Engine & Studio Modules (`SpotuiModuleId`)

| Module ID | Package / Artifact | Role in SpotUI |
| :--- | :--- | :--- |
| **`YTDLP`** | `io.github.junkfood02.youtubedl-android` (`YtDlpEngine`) | Embedded APK-native `yt-dlp 0.18.1` + FFmpeg stream extractor with primary toggle & live binary updates |
| **`MRBEAN_ENGINE`** | `org.eclipse.Mrbean.client` | `32`-socket HTTP/2 `ConnectionPool`, TTL DNS cache & Turbo 8x multi-range downloader (`1–10` concurrent tracks) |
| **`MEDIA3_DSP`** | `com.music.spotui.audio` | 64-bit Biquad 7-Band EQ (`EqPresetCatalog`), Haas 3D Spatializer, Pinna HRTF, 8D Orbit & Soft Limiter |
| **`FLOATER_A11Y`** | `com.music.spotui.accessibility` | Material 3 Expressive Floater Studio with collapsible sidebar, 6 tabs (conditional Game `Translate`), Top-Left translation bubble, In-App Volume & corner resize |
| **`NOVAA_ARCHIVE`** | `com.music.spotui.data.export` | Single-pass AEAD encrypted library & lossless track backup vault (`NovaAc v8`) |
| **`GLANCE_WIDGETS`** | `com.music.spotui.widget` | Jetpack Glance `2x2` & `4x2` home screen player widgets synced via `PlaybackService` |
| **`ANDROID_AUTO`** | `com.music.spotui.ui.notification` | Browsable Android Auto catalog, One UI Now Bar & Media3 `MediaLibraryService` session |

---

## Project Architecture & Module Map

```text
SpotUi-Offical/
├── app/                                      # Main Android application module (:app)
│   ├── src/main/bridge/com/spotui/bridge/    # Modular bridge Java daemon compiled to bridge.dex v3.5.0:
│   │                                         # MicBridgeDaemon, BridgeAudioProbe, BridgeDspRack, BridgeTranslatorRelay (:8766)
│   ├── src/main/assets/
│   │   ├── ax_module/                        # SpotUI-CODM-MicBridge-v3.5.zip source (module.prop, service.sh, action.sh, webroot/)
│   │   │   └── modules/                      # 6 POSIX .sh scripts (env_detect, probe_audio, ipc_ctl, watchdog, export_logs, nonroot_adb_setup)
│   │   └── org/eclipse/jetty/                # 52 Eclipse Jetty MBean, MIME, Encoding, UA & HTTP assets (Eclipse MrBean)
│   ├── src/main/java/com/music/spotui/
│   │   ├── accessibility/                    # MediaAccessibilityService (WindowMetrics-clamped M3 Floater Studio, corner resize & haptics),
│   │   │                                     # GameTranslatorEngine, FloaterComposeContent, FloaterPanels, FloaterUiState, OverlayLifecycleOwner
│   │   ├── audio/                            # SpatialWideningAudioProcessor (True 8D ORBIT_360 / PENDULUM_SWEEP / HOLOGRAPHIC_STATIC + Woodworth ITD),
│   │   │                                     # SpotuiDspAudioProcessor, HarmonicAndDynamicsProcessor, AudioOffloadMonitor, EqPresetCatalog, BiquadFilter
│   │   ├── data/
│   │   │   ├── api/                          # Api, ModuleLibsBridge (all 17 modules), LyricsApi, SpotifySync, SpotifyPendingWrites, TranslationApi
│   │   │   ├── bridge/                       # MicBridgeController (IPC + in-app non-root fallback), AxModulePackager (v3.5 zip builder)
│   │   │   ├── export/                       # NovaAcExportManager (single-pass 4 MiB / 2 MiB AEAD streaming)
│   │   │   ├── preferences/                  # SettingsPref, ProAudioPreferences, ModuleAndExperiencePref, DownloadPref
│   │   │   ├── update/                       # UpdateChecker, UpdateDownloader (MrBean multi-range + PackageInstaller), UpdateInstallReceiver
│   │   │   └── youtube/                      # YouTubeMusicSync (retry backoff, cycle-safe traversal, URL quick import & OAuth PKCE)
│   │   ├── translator/                       # GameVoiceTranslatorEngine (AUTO_SMART f0xygen Relay -> MediaProjection -> Mic),
│   │   │                                     # MultiEngineTranslationRouter (GTX qca + Lingva + MyMemory quality filter), GamingCalloutLexicon
│   │   ├── ui/
│   │   │   ├── navigation/                   # AdaptiveNavigation (BottomBar / Rail / TopTabs / Sidebar), Routes, MyNavHost
│   │   │   ├── screens/SpotifyLogin/         # Focused WebView / Native WebView (SpotifyNativeWebActivity) & Cookie Auth flow
│   │   │   └── screens/                      # Home, Search, Library, Downloads, Player, Settings (5-tab/rail), DevConsole
│   │   └── util/                             # DevConsoleManager (12 redacted channels, 1,500 entries, Copy Logs), SystemHealthChecker
│   ├── src/main/java/org/eclipse/Mrbean/     # Embedded Eclipse MrBean HTTP/2, Multi-Range Download, NovaAc & Jetty Runtime
│   │   ├── client/                           # MrbeanDownloadClient, MrbeanMediaDataSource, MrbeanNetworkSettings, MrbeanNovaAcController
│   │   └── jetty/                            # JettyMrbeanRuntime (52 /org/eclipse/jetty/** asset loader, MBean/MIME/UA/HTTP accelerator)
│   └── src/main/res/xml/                     # accessibility_service_config.xml, adaptive icon & widget configs
├── spotify/ & innertube/                     # Core root Gradle modules (:spotify, :innertube)
├── modules/app/libs/                         # Extended submodule suite (betterlyrics, kugou, lastfm, lrclib,
│                                             # paxsenix, shazamkit, simpmusic, fastlane, spotify, innertube)
├── tools/                                    # setup-keystore.sh, verify-keystore.sh, build-release-apk.sh & archive verification utilities
└── .github/workflows/                        # release-apk.yml (CI APK build + apksigner + SHA-256 + GitHub Release)
```

---

## Build & Release Workflows

### Option A — Automated GitHub Actions (`.github/workflows/release-apk.yml`)
1. Push a commit to `main`/`master`, push a tag matching `v*` (e.g., `git tag v2.5.8 && git push origin v2.5.8`), or manually trigger **Actions -> Build & Publish Release APK -> Run workflow**.
2. **Default Fast Builds (`skip_tests: true` by default)**: Tag/branch builds and default manual dispatches skip unit tests so release APKs build quickly and reliably. To run `:spotify:test`, `:innertube:testDebugUnitTest`, and `:app:testDebugUnitTest`, trigger **Run workflow** manually and **uncheck** `Skip unit tests`.
3. **Persistent Signing Key Resolution (Prevents `Signing key mismatch`)**: Android requires every in-place update APK to use the exact same signing certificate as the installed build (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Both CI and local builds call `tools/setup-keystore.sh`, resolving `debug.keystore` in strict priority order:
   1. **GitHub Actions Secret (`SIGNING_KEYSTORE_BASE64` or `DEBUG_KEYSTORE_BASE64`)** — Recommended so all CI builds share one consistent key even across branches/forks (`cat debug.keystore.base64` or `base64 -w0 debug.keystore`).
   2. **Committed `debug.keystore.base64`** in the repository root (whitelisted in `.gitignore`; signing certificate short ID: `3e079b97f0…`). Ensure `debug.keystore.base64` is committed & pushed to GitHub!
   3. **Ephemeral `keytool` fallback** (only if both above are missing — emits a CI warning and prints a notice in the release notes because a one-off key cannot update over previous releases in-place).
4. CI builds `:app:assembleRelease`, verifies signatures with `apksigner` and `tools/verify-keystore.sh`, prints the **Signing Key ID** and **APK SHA-256** in the build summary & release notes, uploads build artifacts, and publishes **`SpotUI-v2.5.8-release.apk`** + **`.sha256`** to **GitHub Releases**.

> **Fixing `Signing key mismatch` from an older build:** If your currently installed APK was signed with an earlier ephemeral key (different SHA-256 prefix than the new release), back up your library/settings in **Settings -> System -> Backup**, tap **Uninstall Old App** (or uninstall SpotUI once), and install the newly downloaded APK from `Downloads/SpotUI/`. Once installed with a persistent `SIGNING_KEYSTORE_BASE64` secret or `debug.keystore.base64`, all subsequent releases update cleanly in-place via Android `PackageInstaller`.

### Option B — Local Release Script (`tools/build-release-apk.sh`) or Gradle
Requires **JDK 21** and **Android SDK Platform 36 (`build-tools 36.0.0`)**:

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-21
bash tools/verify-keystore.sh
bash tools/build-release-apk.sh
```

Or compile modules, run all unit/Robolectric tests, and build the signed release APK directly:

```bash
./gradlew :simpmusic:compileKotlin :shazamkit:compileKotlin :spotify:compileKotlin --continue
./gradlew :spotify:test :innertube:testDebugUnitTest :app:testDebugUnitTest --console=plain
./gradlew :app:assembleRelease --console=plain
```

Outputs `dist/SpotUI-v2.5.8-release.apk` and `dist/SpotUI-v2.5.8-release.apk.sha256`.

> **Signing Notice:** The checked-in `sharedDebug` signing config enables seamless in-place sideload & `PackageInstaller` upgrades across builds (`app/build.gradle.kts`). Always substitute a private release keystore before public store distribution, and never commit account cookies, ARLs, OAuth secrets, or private keys.

---

## Permissions Overview

SpotUI adheres to least-privilege and Google Play Creator Program compliant Android permission practices:
- **Network & Background Playback**: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- **Audio, Bluetooth, Speech & Tactile Feedback**: `MODIFY_AUDIO_SETTINGS`, `RECORD_AUDIO` (requested cleanly at runtime only when enabling Game-Only Live Teammate Translation inside the Floater), `BLUETOOTH` (`maxSdkVersion 30`), `BLUETOOTH_CONNECT`, `VIBRATE`.
- **Local Audio & Public Downloads**: `READ_MEDIA_AUDIO` (API 33+) / `READ_EXTERNAL_STORAGE` (`maxSdkVersion 32`) for scanning local audio playback; `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion 28`) for pre-Scoped-Storage `Music/spotui/` export (Android 10+ uses zero-permission `MediaStore`).
- **In-App PackageInstaller Updates**: `REQUEST_INSTALL_PACKAGES` (used exclusively when the user confirms downloading & installing an updated GitHub Release APK in-app).
- **Optional Floating Mini-Player Service**: `BIND_ACCESSIBILITY_SERVICE` on `MediaAccessibilityService` with `canRetrieveWindowContent="false"` and `isAccessibilityTool="true"` — reads **zero** screen content, detects foreground game packages only to reveal the Game Translate tab, and renders Jetpack Compose M3 Expressive overlays.

---

## Version History

| Version | Code | Highlights |
| :--- | :--- | :--- |
| **v2.5.8** | `202611280` | **f0xygen Mic Bridge v3.5.0 (57 Features, Non-Root UID 2000 & Relay `:8766`), True 8D Orbit DSP, Eclipse MrBean Jetty (`org/eclipse/jetty`), Accurate `AUTO_SMART` Translator, Native Playlist Sync, 12-Channel Redacted Logger & `WindowMetrics` Floating Studio**: Modularized Java daemon (`MicBridgeDaemon`, `BridgeAudioProbe`, `BridgeDspRack`, `BridgeTranslatorRelay :8766`) + 6 POSIX `.sh` scripts under `ax_module/modules/`, dual Mic-Holder & Audio-Outputting probe, pause `keepalive_silence`, 1-tap Manual CODM, and full Non-Root ADB/Companion support; True 8D Binaural DSP (`ORBIT_360` / `PENDULUM_SWEEP` / `HOLOGRAPHIC_STATIC`) with Woodworth ITD & live radar azimuth feedback; bundled 52 `/org/eclipse/jetty/**` assets + `JettyMrbeanRuntime` for Pure WebView / Native WebView / Cookie login; upgraded `AUTO_SMART` Translator (`f0xygen Relay -> MediaProjection -> Mic`, GTX `qca`, Lingva failover, HTML entity decode, MyMemory filter); hardened Spotify (`SpotifyPendingWrites`) & YouTube Music (`withRetry` + URL import) Playlist Sync; 12-channel redacted `DevConsoleManager` with `Copy Logs`; `WindowMetrics`-clamped responsive Floating Studio; removed deprecated broadcast patterns. |
| **v2.5.7** | `202611270` | **Full Auth Browser Engine + Bookmarks, Live Internal Game Audio Translator, Pro Audio DSP & CI `models/` Fix**: Rebuilt Spotify Login WebView into a multi-tab Auth Browser Engine with omnibox URL/search bar, Back/Forward/Reload/Home, Find-in-Page, User-Agent profiles, Incognito mode, browsing history, live Cookie/Session Inspector, and persistent Bookmarks (1-tap star, pinned quick-bar, folders, custom CRUD, JSON import/export); anchored `/models/` & `vosk-model*/` in `.gitignore` so `:simpmusic`, `:shazamkit`, and `:spotify` models packages always track in git and compile cleanly in GitHub Actions; integrated `MediaProjection` `AudioPlaybackCapture` live game voice translation (Vosk + ML Kit + 7 engines), click-through Floater caption pill with 4s silence auto-hide, pinned Floater tabs (`layout_mini_player.xml`), `AudioOffloadMonitor`, `HarmonicAndDynamicsProcessor`, Custom EQ slots, Playback Diagnostics, and full README overhaul. |
| **v2.5.6** | `202611260` | **Winter Noel Edition — Stationary Advanced 8D Audio, SpotFlac Verification, In-Game Translator & Adaptive Settings**: Replaced orbiting 8D panning with stationary Advanced 8D Holographic Binaural externalization; added `SpotiFlac` magic-signature verification lab, searchable adaptive rail Settings, Winter Noel Christmas countdown, Cyber Prism launcher icon, tactile `SoundPool` chimes, and exact YouTube URL routing. |
| **v2.5.5** | `202611245` | **Spotify WebView Anti-Bot Shield, Persistent CI Keystore Auto-Updater, M3 Expressive Floater & Game-Only Translator**: Fixed Spotify WebView `Sec-CH-UA` Client Hints mismatches & prototype tampering triggers, stripped `X-Requested-With` package leaks, wiped stale cookies/`WebStorage` before login, and unified SSO popups into `Spotify.kt` + Library Sync All; fixed `UpdateChecker.extractSigningMetadata` markdown parsing for pre-flight signing compatibility checks; added `tools/setup-keystore.sh` + `tools/verify-keystore.sh`, whitelisted `!debug.keystore.base64` in `.gitignore`, pinned `buildToolsVersion = "36.0.0"`, updated Fastlane metadata, and aligned 17-module / 21-point telemetry. |
| **v2.5.4** | `202611234` | **Unified `SpotifyLogin/{page,module,helper}/`, Material 3 Expressive Floater Studio, Game-Only Live Translation Bubble, Embedded `yt-dlp` + FFmpeg & InnerTube Hardening**: Consolidated all Spotify, YouTube Music Web, and Deezer login screens/helpers/modules under `ui/screens/SpotifyLogin/{page,module,helper}/` with `Spotify.kt` (`SpotifyAuth`) + hardened `SpotifyWebViewAdapter` and YouTube-style **Sync All**; rebuilt `MediaAccessibilityService` in Jetpack Compose with Material 3 Expressive transport controls, collapsible rail (`MEDIA`, `SOUND`, `PRO`, conditional `GAME`), 6 live tabs (`Player`, `Queue`, `EQ`, `3D`, `Tools`, game-only `Translate`), `0–100%` In-App Volume slider, corner-drag resizing, tactile vibration, and a Top-Left adjustable auto-detect-to-English live teammate translation bubble; bundled on-device `youtubedl-android 0.18.1` + FFmpeg (`YtDlpEngine`) with primary extraction toggle & live binary updater; added XOR TOTP v61 secret extraction + Auto-Recover for HTTP 400/402/403, 90s per-client InnerTube circuit breakers, HTTP 429/5xx backoff, `MWEB`/`ANDROID_MUSIC`/`2026` presets, HTML `VISITOR_DATA` fallback, `NewPipeExtractor` activation, `EqPresetCatalog`, 17-module telemetry & 21-point `SystemHealthChecker`. |
| **v2.5.3** | — | **Material 3 Expressive Overhaul, Side-Tab Settings, Turbo 8x MrBean & 2,000-Entry Logger**: Introduced Material 3 Expressive surfaces, animated `NavigationRail` side-tab Settings, upgraded `Home`/`Downloads`/Mini-Player cards, Turbo 8x MrBean (`32` keep-alive sockets, `128` dispatcher, `5` default concurrent downloads up to `10`, up to `8` parallel HTTP `206` slices >= 512 KiB, `512 KiB`–`1 MiB` buffers, peak MB/s meter), haptic Floater corner-drag resizing, Haas/Early Reflections/Pinna/8D Spatializer audibility overhaul, and an 8-channel `2,000`-entry `DevConsoleManager`. |
| **v2.5.2** | `202611232` | **MrBean Turbo 1–10 Multi-Range Downloader, 3D Spatial Soundstage v2 & Native PackageInstaller Updater**: Rebuilt Eclipse MrBean networking with HTTP/2 multiplexing (`ConnectionPool` 24 / `Dispatcher` 96), 5-min TTL DNS cache, `1–6` parallel HTTP `206` `FileChannel` byte-range slices, `64–512 KB` buffer selection, async cover/lyrics prefetch, live MB/s telemetry, hot-scalable `1–10` concurrent song downloads, and 6x parallel SpotiFlac DASH-FLAC segments; unified HTTP/2 & CIO endpoint pooling across all submodules and app HTTP helpers; upgraded the in-app auto-updater to MrBean multi-range transfers + Android's native `PackageInstaller` Session API (`UpdateInstallReceiver` + progress/status callbacks); rebuilt 3D Spatial Audio with cascaded Schroeder all-pass decorrelation, sub-120 Hz mono-bass anchor, Woodworth spherical-head HRTF + Pinna elevation filter, 8D Binaural Orbit LFO, Correlation Guard & Android 13–17 Spatializer telemetry; hardened `MediaAccessibilityService` for Android 17 & One UI 9.0. |
| **v2.5.1** | `202611221` | **In-App Auto-Update Downloader, Spotify HTTP 402/400 Hardening & BT SCO/A2DP Fix**: Initial direct in-app release downloader + SHA-256 verification, dual-profile Bluetooth A2DP vs HFP/SCO fix, clean Spotify WebView login URL & HTTP 402/400 Auto-Recover, TOTP caching + raw Gist mirror fallback, and `#session` token seeding. |
| **v2.5.0** | `202611220` | **Expressive Suite, Multi-MB/s NovaAc & 10-Module Integration**: Added `NewPlayerLayout` (`v2.5`) + Legacy UI toggle; procedural PCM Tactile UI Sound Engine; first-login & post-update Patch Notes modal; auto-location Live Home Clock card; all 10 `modules/app/libs` submodules wired in Advanced Settings; DevConsole `BT & Faults` + 20-point Health check; Search screen quick Add-to-Playlist fix; NovaAc Fast Mode 4 MiB / 2 MiB AEAD zero-deflate multi-MB/s overhaul. |
| **v2.4.0** | `202611210` | **Pro Audio DSP, Non-OS In-App Volume & Native YouTube Sync**: Fixed offline downloaded playback (`SimpleCache` bypass + CBR seek + Verify & Repair), independent `0–100%` In-App Volume slider, 16/24/32-bit/Float PCM Spatial + EQ processors, broadcast-only Exit Mini-Notification, and paginated native YouTube Music playlists/Liked Music/albums sync. |
| **v2.3.0** | `202611180` | **Thanksgiving Harvest Update**: Synchronous foreground service promotion, Bluetooth-safe in-process 3D Spatial/EQ routing, fixed `Music/spotui` MediaStore export & auto-export, Thanksgiving Countdown Banner & adaptive/monochrome icons. |
| **v2.2.0** | `202610108` | **Playback Resurrection & 18-Point Health Scanner**: Fixed Samsung One UI Now Bar desync, rebuilt 7-band Biquad DSP, Lossless Provider Priority + Solo Primary, Deezer ARL Blowfish decryption, Search filters, A-B Loop, Sleep Timer & 18-point Health Scanner. |
| **v2.1.7** | `202610107` | **Auth & Network Controls**: Harvest Gold preset, `PlaybackAuthState` & `AuthSessionStore`, DoH/proxy/PoToken controls, Speed/Pitch/Skip Silence tuning, manual update checker & `CrashReportPrompt`. |
| **v2.1.6** | `202610106` | Dual-mode Chrome-UA Spotify WebView login, 1-tap `sp_dc` cookie login, external browser handoff, guest mode & WebView recovery. |
| **v2.1.5** | `202610105` | NovaAc v8 Header-Bound AEAD encryption, `MrbeanNovaAcController` v8, LRCLIB millisecond lyric sync & M3 corner scaling. |
| **v2.1.0** | `202610100` | NovaAc v6 64 KiB framed AEAD engine & MrBean transport telemetry. |
| **v2.0.0** | `202609200` | Upgraded Media3 to `1.11.0`, unified MrBean Media3 transport, Google OAuth YouTube playlist sync, Theme Studio & NovaAc v5 container integrity. |
| **v1.5.1–1.9.9** | — | Timed LRC parser, sequential playlist downloads, 5-band EQ, software spatializer, collapsible settings, persistent `AppDiagnostics`, Android Auto & full-audio NovaAc. |

---

<div align="center">

## Support SpotUI — Star History

[![Star History Chart](https://api.star-history.com/svg?repos=lfisher447-afk/SpotUi-Offical&type=Date)](https://star-history.com/#lfisher447-afk/SpotUi-Offical&Date)

**If SpotUI helped your Android listening setup, please click the Star button at the top right of [lfisher447-afk/SpotUi-Offical](https://github.com/lfisher447-afk/SpotUi-Offical)!**

</div>

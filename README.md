# Jellyfin for Android — YouTube-Style Fork

[![GitHub Release](https://img.shields.io/github/v/release/xom11/jellyfin-android-youtube?label=Release&color=059669)](https://github.com/xom11/jellyfin-android-youtube/releases/latest)
[![Obtainium](https://img.shields.io/badge/Get%20it%20on-Obtainium-7EE2A8?logo=android&logoColor=0B1F14)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/xom11/jellyfin-android-youtube)
[![Custom Build](https://github.com/xom11/jellyfin-android-youtube/actions/workflows/custom-build.yaml/badge.svg?branch=custom)](https://github.com/xom11/jellyfin-android-youtube/actions/workflows/custom-build.yaml)
[![Based on Jellyfin Android](https://img.shields.io/badge/Upstream-Jellyfin%20Android%20v2.7.3-00A4DC)](https://github.com/jellyfin/jellyfin-android)
[![License: GPL-2.0](https://img.shields.io/badge/License-GPL--2.0-blue.svg)](LICENSE.md)

A **YouTube-style fork of [Jellyfin for Android](https://github.com/jellyfin/jellyfin-android)** that upgrades the integrated **ExoPlayer (AndroidX Media3)** video player with a **floating corner mini-player**, **YouTube-style segmented chapter timeline with live scrubber previews and a chapter list sheet**, and **Morphe / YouTube-style playback speed swipe gestures (`0.25x`–`4.0x`) + `2x` hold-to-speedup** — turning your self-hosted Jellyfin server into a smooth, YouTube-like Android viewing experience.

> **Unofficial community fork.** Based on official Jellyfin for Android `v2.7.3` (`release-2.7.z`). Not affiliated with Jellyfin or YouTube.

## Why This Fork?

Official Jellyfin for Android is great for movies and TV shows, but if you use Jellyfin like a **self-hosted YouTube app** (watching long-form videos, lectures, podcasts, archived YouTube channels, or chaptered media), several everyday mobile player ergonomics are missing. This fork adds them natively inside ExoPlayer without breaking Jellyfin compatibility.

| Capability | Official Jellyfin Android (`v2.7.3`) | This YouTube-Style Fork |
| --- | --- | --- |
| **Mini-player while browsing** | Pressing Back closes playback | **Floating corner mini-player** over WebView browsing with YouTube gestures & pinch-to-resize |
| **Chapter timeline** | Flat seek bar with small chapter markers | **Segmented chapter progress bar** with chapter gaps, expanding active segment & boundary haptics |
| **Scrubber preview** | Trickplay tiles only | **Live scrubber preview bubble** with Trickplay tiles (or chapter thumbnail fallback), timestamp & chapter title |
| **Chapter list navigation** | Not available | **Tappable current-chapter pill** opening an interactive **Chapters sheet** with thumbnails & timestamps |
| **Playback speed gesture** | Popup menu only | **Top-zone horizontal swipe** (`0.25x`–`4.0x`) with configurable step (`0.05x`/`0.1x`/`0.25x`) & sensitivity |
| **3-zone vertical swipe & Shorts** | Single-clip portrait playback; left/right half gestures | **3 vertical zones** across **Shorts and long videos** (**Left** Brightness, **Center** up/down Next/Prev video, **Right** Volume) + **top-zone Speed swipe**, Shorts HUD & **Auto-play next** (`v2.7.3-custom.8`) |
| **Auto-play next & loop control** | Advances or stops by media queue | **Auto-play next video** setting + **player toolbar quick toggle**, plus **Loop Shorts when auto-next is off** (`v2.7.3-custom.8`) |
| **Edge-swipe back gesture** | Middle-left 200dp dead zone (WebView gesture exclusion) | **Full left & right edge back** across browsing, player, Shorts & settings (`v2.7.3-custom.7`) |
| **Remember playback speed** | Resets between videos | **Persists speed across videos** (toggleable in settings) |
| **Long-press hold speedup** | `3x` speed | **`2x` speed** (YouTube / Morphe parity) |
| **Localization for new UI** | — | Full **English** and **Vietnamese (`vi`)** strings |

## YouTube-Style Features

All enhancements work inside the **Integrated player (ExoPlayer)** — the default player in Jellyfin for Android.

### 1. Floating Corner Mini-Player
- **Minimize on Back or chevron tap:** Press Android Back or tap the downward chevron (`⌄`) in the fullscreen player toolbar to collapse the video into a rounded corner mini-player while continuing to browse, search, or pick your next video in Jellyfin underneath.
- **Smooth GPU transitions:** Uses ExoPlayer `texture_view` hosted in a dedicated overlay container above the WebView for crisp corner clipping and smooth zoom animations.
- **Full YouTube-style gestures:**
  - **Drag horizontally** along the bottom to snap cleanly to the bottom-left or bottom-right corner.
  - **Fling or drag past the screen edge** (`≥ 35%` overflow) to dismiss playback.
  - **Swipe down** on the mini-player to shrink, fade, and dismiss.
  - **Swipe up** (or tap the expand icon) to zoom smoothly back to fullscreen.
  - **Two-finger pinch** to resize the mini-player (`0.75x`–`1.45x` scale).
- **Auto-hiding mini controls:** Tap the mini-player to toggle the title bar, rewind, play/pause, fast-forward, live playback speed badge, expand, close button, and bottom progress bar.

### 2. Segmented Chapter Bar, Scrubber Preview & Chapter Sheet
- **YouTube-style segmented timeline:** Replaces ExoPlayer's flat seek bar with distinct chapter segments separated by clean gaps. While scrubbing, the hovered chapter segment expands smoothly and triggers subtle haptic feedback as you cross chapter boundaries.
- **Scrubber preview bubble:** Displays Trickplay frame previews (or falls back automatically to Jellyfin chapter thumbnail images when Trickplay isn't enabled), formatted timestamp, and the active chapter title directly above the scrubber.
- **Interactive Chapters sheet:** Displays the active chapter title in a tappable pill on the player controls. Tap it to open a scrollable **Chapters** list with thumbnails, titles, timestamps, and an active-chapter highlight — tap any entry to jump straight there.

### 3. Morphe / YouTube-Style Playback Speed Gestures
- **Top-zone horizontal swipe for speed:** Swipe left/right across the top 30% of the player (below a `40dp` top-edge dead zone so it never conflicts with the Android notification shade) to step playback speed smoothly from **`0.25x` to `4.0x`** with a live HUD overlay, progress indicator, and haptic ticks.
- **Tunable precision:** Pick your preferred **step size** (`0.05x`, `0.1x` default, or `0.25x`) and **swipe sensitivity** (`Fast` `10dp` Morphe default, `Medium` `18dp`, or `Precise` `28dp`).
- **Remember playback speed:** Keeps your chosen speed across videos (enabled by default; turning it off resets speed to `1.0x`).
- **`2x` hold-to-speedup:** Long-pressing anywhere on the video temporarily plays at **`2.0x`** with haptic feedback and a `2.0x` overlay — matching YouTube instead of upstream's `3.0x`.

### 4. YouTube Shorts & 3-Zone Vertical Swipe Controls (`v2.7.3-custom.8`)
- **3 vertical zones on Shorts and long videos:** With **Center swipe to switch videos** enabled, both **Shorts and regular videos** use 3 vertical gesture zones — **left 25%** for **Brightness**, **center 25%–75%** swipe up/down for **Next / Previous video** (with a top live swipe hint pill, boundary damping, and velocity fling detection), and **right 25%** for **Volume** — alongside **top 30% horizontal swipe** for **Speed (`0.25x`–`4.0x`)** and lower 70% horizontal swipe for seeking.
- **Automatic Shorts detection:** Portrait clips (`width/height <= 0.85`) up to `185s` open in full portrait Shorts mode with sibling Short queue discovery when launched individually.
- **Auto-play next video & quick toggle:** Control automatic queue advancement via **Auto-play next video** in Settings or the **Auto-play next** quick toggle in the player toolbar (`Auto-play next: ON` / `OFF`). On Shorts, **Loop Shorts when auto-next is off** repeats the current Short whenever auto-play next is disabled or at the end of the queue.
- **Direct Shorts HUD buttons:** Right-rail buttons provide one-tap Prev/Next Short, inline Speed (`− | value | +`, tap to reset `1.0x`) & Brightness (`− | value | +`, tap to reset `Auto`) quick-adjusters, Loop / Auto-next toggle, and full controls access.

## Download & Install

Requires **Android 5.0+ (API 21)** and a Jellyfin server.

### Option 1: GitHub Releases (Direct APK)
Download the latest APK from [GitHub Releases](https://github.com/xom11/jellyfin-android-youtube/releases/latest) (SHA-256 checksums are included in `SHA256SUMS.txt`).

### Option 2: Obtainium (Recommended for Auto-Updates)
Install and track updates automatically with [Obtainium](https://github.com/ImranR98/Obtainium):

[![Get it on Obtainium](https://img.shields.io/badge/Get%20it%20on-Obtainium-7EE2A8?logo=android&logoColor=0B1F14)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/xom11/jellyfin-android-youtube)

### Which APK should I install?

| APK File | Package ID | Chromecast | Install Notes |
| --- | --- | --- | --- |
| `jellyfin-android-v*-proprietary-release.apk` **(Recommended)** | `org.jellyfin.mobile` | Yes | Optimized & signed with this fork's key. Uninstall official Jellyfin (Play Store / F-Droid) first if already installed. |
| `jellyfin-android-v*-proprietary-debug.apk` | `org.jellyfin.mobile.debug` | Yes | Installs **side-by-side** alongside the official Jellyfin app without uninstalling it. |

*(Need a Chromecast-free `libre` build? See [Build from Source](#build-from-source) below.)*

## Player Settings Reference

Configure all fork options inside the app under **Settings → Client Settings → Video player (Integrated player / ExoPlayer)**:

| Setting | Default | Options / Behavior |
| --- | --- | --- |
| **Center swipe to switch videos** | Enabled | 3 vertical zones on Shorts and videos: left for brightness, center up/down to switch video, right for volume (top horizontal swipe adjusts speed) |
| **Auto-play next video** | Disabled (synced with player toolbar) | Automatically switches to the next Short or video when playback finishes; also toggleable via the player toolbar icon |
| **Loop Shorts when auto-next is off** | Enabled | Repeats the current Short when auto-play next is disabled or at the end of the queue |
| **Mini-player on back** | Enabled | Minimizes video to a floating corner mini-player when pressing Back |
| **Top swipe playback speed** | Enabled | Horizontal swipe in the top 30% of the player adjusts speed (`0.25x`–`4.0x`) |
| **Speed swipe step size** | `0.1x` | `0.05x` (fine), `0.1x` (balanced), `0.25x` (quick) |
| **Speed swipe sensitivity** | `Fast (10dp)` | `Fast (10dp, Morphe default)`, `Medium (18dp)`, `Precise (28dp)` |
| **Remember playback speed** | Enabled | Keeps your selected playback speed across videos |
| **Press and hold to speed up** | Enabled | Long-press plays at **`2.0x`** while held |

## Build from Source

### Prerequisites
- Android SDK (`compileSdk 36`, `minSdk 21`)
- JDK matching [`.tools-versions`](.tools-versions)

### Commands

```sh
git clone https://github.com/xom11/jellyfin-android-youtube.git
cd jellyfin-android-youtube

# Run unit tests (including SpeedSwipeHelperTest, MiniPlayerHelperTest, ChapterTimelineGeometryTest), detekt, and lint
./gradlew test detekt lint

# Build debug APK (side-by-side package org.jellyfin.mobile.debug)
./gradlew assembleProprietaryDebug

# Build Chromecast-free libre release APK
./gradlew assembleLibreRelease

# Install debug build directly to a connected device/emulator
./gradlew installProprietaryDebug
```

## FAQ

**Can I use this to make Jellyfin feel like a self-hosted YouTube app on Android?**
Yes. That is the core purpose of this fork: pairing your self-hosted Jellyfin library (including archived YouTube channels, podcasts, or tutorials with chapters and Trickplay enabled) with YouTube's mobile player UX — floating mini-player while browsing, segmented chapter scrubbing with previews, chapter sheet, `2x` hold-to-speedup, and swipe-to-adjust speed.

**Can I install this alongside the official Jellyfin Android app?**
Yes — install the `*-proprietary-debug.apk` build (`org.jellyfin.mobile.debug`). If you prefer the smaller optimized `*-proprietary-release.apk` (`org.jellyfin.mobile`), uninstall the official Jellyfin app first because Android does not allow updating an app with a different signing certificate.

**Why aren't chapters or thumbnail previews showing on some videos?**
Chapter segments and the Chapters sheet require embedded chapter metadata (or Jellyfin chapter info) on the media item. Frame-by-frame scrubber previews use Jellyfin's **Trickplay** feature (enabled per library in Jellyfin Server Dashboard); when Trickplay isn't available, the scrubber automatically falls back to Jellyfin chapter thumbnail images if present.

**How does this fork track upstream Jellyfin releases?**
Upstream `master` is kept clean for reference, while all fork changes live on the default `custom` branch (currently rebased on Jellyfin for Android `v2.7.3`).

## Upstream & License

This project is a fork of **[Jellyfin for Android](https://github.com/jellyfin/jellyfin-android)**, part of the [Jellyfin Project](https://jellyfin.org). Full credit for the base Android client, WebView integration, downloads, Chromecast support, and core ExoPlayer architecture belongs to the Jellyfin contributors.

Licensed under the **GNU General Public License v2.0** — see [LICENSE.md](LICENSE.md) for details.

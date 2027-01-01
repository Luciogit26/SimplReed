# SimplReed

> **Simple. — *Simple is beautiful.***
>
> *Part of the **Simple.** collection (together with **SimpleAvc**): single-purpose, offline, ad-free tools inspired by the classic Unix philosophy — do one thing and do it well.*

**SimplReed** is a lightweight, 100% offline, ad-free Android comic & eBook reader built with **Kotlin + Jetpack Compose** and designed to run smoothly even on 4 GB RAM tablets (tested on Samsung Galaxy Tab A9+, Android 15 / One UI 7).

---

## Features / Funzionalità

- **Zero Ads, Zero Trackers, Zero Permissions Bloat:** 100% offline, no internet permission required.
- **Direct USB OTG Support (Android SAF):**
  - **PDF:** zero-copy streaming via `ParcelFileDescriptor` + native Android `PdfRenderer` (0 MB copied to internal storage even for 170+ MB scanned comics).
  - **CBR / CB7 (RAR4, RAR5, 7z):** native `arm64-v8a` on-demand single-page decoding via `7-Zip-JBinding` (plus automatic ZIP fallback for misnamed `.cbr` archives).
  - **CBZ:** fast random-access image archive decoding.
  - **EPUB & TXT:** lightweight `java.util.zip` + `Jsoup` chapter reader with adjustable font size (`A-` / `A+`).
- **Library (Biblioteca):**
  - Import entire folders (including USB OTG drives) recursively up to 3 levels.
  - Search by title, quick format filters (`All`, `Comics`, `PDF`, `eBook`, `Favorites ★`), reading progress bar, and automatic resume from the last page read.
- **Bookmarks (Segnalibri):**
  - Save/remove bookmarks with optional custom notes and jump to any bookmarked page in one tap.
- **Smooth Tablet UX:**
  - Horizontal finger swipe to turn pages, double-tap `2x`/`1x` zoom, two-finger pinch-to-zoom & pan, single-tap immersive fullscreen, fast page slider, and optional **Guided View** (panel-by-panel navigation with zero ML models).
  - Full Android 15 Edge-to-Edge safe insets support.

---

## Installation / Installazione su Android

1. Download the latest `SimplReed-*-arm64.apk` from [GitHub Releases](https://github.com/Luciogit26/SimplReed/releases/latest).
2. **Android / Google Play Protect warning (normal for GitHub APKs):**
   - Since the APK is distributed directly via GitHub (outside Google Play), Android may say it doesn't recognize the developer.
   - Tap **"More details" → "Install anyway"** *(in italiano: **"Altri dettagli" → "Installa comunque"**)*.

## Build from Source

Requirements: **JDK 17**, **Android SDK (API 35)**, **Gradle 8.11+**.

```bash
gradle :app:assembleRelease
```

The `arm64-v8a` APK will be generated at:
`app/build/outputs/apk/release/app-release.apk`

---

## License

MIT License — see [LICENSE](LICENSE).

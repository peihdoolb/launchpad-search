# Launchpad Lite (App Search Only)

Ultra-lightweight fork of `launchpad-search` stripped down to a single pure-Java `Activity` for instant app search and launch.

## Features
- Opens a minimal top-aligned search bar with the keyboard immediately focused.
- Searches installed launcher apps from 1 character with Vietnamese/Unicode accent folding (`đ`/`Đ` supported) and multi-tier ranking (prefix, word boundary, substring, fuzzy subsequence, package name).
- Tap any result or press Enter/Go/Search to launch the top match immediately.

## Stripped & Optimized
- **Removed**: all plugins (calculator, contacts, shortcuts, settings search, web search, suggestions, unit conversion, external AIDL plugins), Room database, OkHttp, Lottie, CircleImageView, Material/AndroidX, Kotlin/KSP runtime, Settings UI, QS Tile, Voice Interaction/Assistant services, widgets, receivers, backup rules, tests, and all raster images/XML layouts.
- **Zero dependencies**: pure Android framework Java (`android.app.Activity`, `minSdk 21`, `targetSdk 35`), R8 + `isShrinkResources = true`.
- **Minimum RAM**:
  - `android:hardwareAccelerated="false"` (avoids RenderThread/EGL/GPU cache allocation).
  - Zero XML layout inflation, zero animations, zero app icon bitmaps (plain text rows only).
  - Zero-allocation parallel `String[]` app index + pooled `TextView` rows (`MAX_RESULTS = 15`) + height-capped `ScrollView` (40% screen height).
  - Calls `finishAndRemoveTask()` and `System.exit(0)` on close so cached background RAM drops to 0.
- **Permissions**: only `QUERY_ALL_PACKAGES` (no internet, no contacts).

## Build
Release APKs are built and signed automatically by GitHub Actions (`.github/workflows/release.yml`) on every push to `dev` or `main` and published under **Releases** and **Actions artifacts**.

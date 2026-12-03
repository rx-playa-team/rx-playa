<div align="center">

![RX Playa Banner](Banner.png)

# RX Playa

**Native Android music player with a Liquid Glass UI, RX Wave infinite radio, and multi-source streaming**

[![Русский](https://img.shields.io/badge/lang-%D0%A0%D1%83%D1%81%D1%81%D0%BA%D0%B8%D0%B9-blue.svg)](README.md)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84.svg)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-Multiplatform%20%2B%20Compose-7F52FF.svg)](shared/build.gradle.kts)

</div>

---

## Overview

**RX Playa** (`com.rentalx.playa`) is a native Android music player combining a **Liquid Glass** visual system (real-time refraction, frosted surfaces, and adaptive artwork palettes), **RX Wave** infinite radio, multi-source streaming (**YouTube Music**, **Yandex Music**, **VK Music**, **SoundCloud**, **FlashMusic**, **WebDAV / SMB**, and local folders), and a Hi-Res audio pipeline with **Bit-Perfect USB DAC** output.

---

## Key Features

### Liquid Glass Engine & Hybrid Device Classifier
- **Three quality tiers (`FULL` / `LITE` / `FALLBACK`):**
  - `FULL` — full refraction (`RuntimeShader` / Backdrop) and balanced blur for 2022+ flagships and sub-flagships (Samsung S22+, Pixel 7–10, modern Snapdragon / Dimensity / Exynos / Tensor).
  - `LITE` — crisp refraction and frosted glass without heavy blur for 2020–2021 flagships and standard mid-range devices.
  - `FALLBACK` — low-overhead translucent surfaces for budget GPUs, `<= 4 GB` RAM, software renderers, and API < 31.
- **Hybrid 0–100 Hardware Scoring:** evaluates GPU renderer, SoC, OEM model, RAM, and Android API level (`GlassCapabilities`), displayed in **Settings → Performance** as `score/100 · GPU`.
- **Quiet Runtime Adaptive Guard (`AUTO`):** monitors `POWER_SAVE`, `THERMAL >= SEVERE`, and `FrameMetrics` jank (`> 25%` across two consecutive 90-frame windows), seamlessly stepping down `FULL → LITE` and recovering after 4 clean windows.
- **Telegram-Style Predictive Back:** interactive back-swipe gestures showing a live preview of the destination page.

### Playback & RX Wave
- **RX Wave:** continuous track-, artist-, genre-, or mood-driven radio with configurable deduplication memory and queue refill thresholds. Playing any track from search or detail pages automatically seeds a matching wave.
- **Audio Pipeline & DSP:**
  - **Bit-Perfect USB DAC** output (up to 32-bit / 384 kHz PCM bypassing the Android mixer).
  - **10-band Dynamic & Manual Equalizer** with presets, L/R balance, contour, and tilt.
  - **SmartFade Automix** & crossfade, **Skip Silence**, LUFS loudness normalization, **Spatial Audio / Dolby Atmos**, and pitch-preserved playback speed.
- **Lyrics:** synced lyrics (LRCLIB, Musixmatch, and more), timing offset controls, and [lyrics translation](docs/LYRICS_TRANSLATION.md).

### Sources & Social Listening
- **Multi-Source Search & Libraries:** YouTube Music, Yandex Music (including My Wave sync & playlist import), VK Music, SoundCloud, [FlashMusic](docs/FLASHMUSIC.md), WebDAV, SMB, and local media.
- **Listen Together:** synchronized listening rooms via invite code or QR link with host controls and capacity management.
- **Offline & Cache:** batch download manager, SAF folder picker, downloaded playlist sync, and configurable cache limits.
- **Modular Settings:** 6 organized categories with instant search, built-in VLESS proxy probing, and Zapret integration.

---

## Building & Testing

### Prerequisites
- **JDK 21** (recommended; bytecode targets Java 17)
- **Android SDK** (`compileSdk = 37`, `targetSdk = 36`, `minSdk = 26`)

### Gradle Commands
```bash
# Run unit tests across all modules (shared, sharedUi, app)
./gradlew :shared:jvmTest :sharedUi:jvmTest :app:testProdDebugUnitTest --no-daemon

# Build universal Debug APK (prod flavor)
./gradlew :app:assembleProdDebug --no-daemon

# Build Release APK (prod flavor)
./gradlew :app:assembleProdRelease --no-daemon
```

The universal Debug APK is output to:
`app/build/outputs/apk/prod/debug/app-prod-universal-debug.apk`

---

## Documentation

- [Architecture Overview](docs/ARCHITECTURE.md) — modules (`:app`, `:shared`, `:sharedUi`, native C++ / Go sidecars), Liquid Glass, audio pipeline, and navigation.
- [FlashMusic Integration](docs/FLASHMUSIC.md) — self-hosted source setup and endpoints.
- [Lyrics Translation](docs/LYRICS_TRANSLATION.md) — how lyrics translation works.
- [Additional Information](ADDITIONAL.md) — licensing, privacy/network behavior, third-party credits, and FAQ.
- [Contributing Guide](CONTRIBUTING.md) and [Code of Conduct](CODE_OF_CONDUCT.md).

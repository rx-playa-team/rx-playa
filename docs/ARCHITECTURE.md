# RX Playa Architecture

## 1. Module Layout

```
rx-playa/
├── app/                # Android app (com.rentalx.playa), Media3 service, Liquid Glass, Settings, C++ JNI
├── shared/             # Kotlin Multiplatform domain models, source registries, API clients, RX Wave
├── sharedUi/           # Compose Multiplatform shared screens (Home, Library, Explore, Search, Player drawers)
└── docs/               # Architecture & subsystem documentation
```

- **`:app`** owns `MainActivity`, ExoPlayer/Media3 playback, Bit-Perfect USB DAC output, native C++ DSP/resampler bindings, Liquid Glass rendering (`GlassCapabilities`, `GlassNavBar`, `FloatingBottomBar`, `MiniPlayer`), the 6-category Settings UI, and Android-specific integrations (Android Auto, Cast, SAF downloads, VLESS/Zapret).
- **`:shared`** contains KMP-compatible models (`Song`, `HomeShelf`, `ShelfItem`, `DetailPage`), source clients, queue/wave state, and lyrics providers.
- **`:sharedUi`** contains Compose Multiplatform screens and player drawers (`HomeScreen`, `LibraryScreen`, `ExploreScreen`, `SearchScreen`, `SpeedSheet`, `AudioOutputSheet`, `LyricsOffsetSheet`, `LyricsProviderSheet`, `ListenTogetherMembersSheet`).

---

## 2. Liquid Glass & Hybrid Device Classifier

`GlassCapabilities` (`app/.../ui/components/GlassCapabilities.kt`) separates **hardware capability** from **runtime stability**:

1. **Static Hardware Assessment (`evaluate`):**
   - Scores GPU renderer (`scoreGpu`: Adreno 7xx/8xx, Immortalis-G7xx/G9xx, Mali-G710+, Xclipse 530/540/9xx, PowerVR DXT-48-1536), SoC (`scoreSoc`), OEM model family (`scoreOemModel`, e.g., Samsung Galaxy S22+ -> `FULL`, S20/S21 -> `LITE`, Pixel 7–10 -> `FULL`, Pixel 6 -> `LITE`), RAM, and Android API level into a `0–100` score and a `GlassTier` (`FULL`, `LITE`, `FALLBACK`).
   - Hard gates: API < 31, `isLowRamDevice`, software renderers (`SwiftShader`/`llvmpipe`), `<= 4 GB` RAM, or legacy budget GPUs force `FALLBACK`.
2. **Quality Modes (`GlassQualityMode`):**
   - `AUTO`: uses the hardware tier and enables `RuntimeGuardController`.
   - `FULL`: refraction (`RuntimeShader` / Backdrop) + balanced blur.
   - `LITE`: crisp refraction + frosted glass without heavy blur.
   - `OFF` (`FALLBACK`): low-overhead translucent surfaces.
3. **Quiet Runtime Adaptive Guard (`RuntimeGuardController`):**
   - Active only in `AUTO` mode when `FULL` is selected.
   - Steps down `FULL → LITE` on `POWER_SAVE`, `THERMAL >= SEVERE`, or `FrameMetrics` jank `> 25%` across 2 consecutive 90-frame windows (after a 10s warmup).
   - Recovers `LITE → FULL` after 4 consecutive clean windows (`<= 10%` jank) with normal thermal/power state.

---

## 3. Playback, Audio Pipeline & RX Wave

- **Playback Engine:** Media3 / ExoPlayer with custom `AudioTrack` / Bit-Perfect USB DAC routing (`BitPerfectOutput`), supporting up to 32-bit / 384 kHz PCM.
- **DSP & Transitions:** 10-band Dynamic/Manual EQ, SmartFade Automix, Crossfade, Skip Silence, LUFS loudness normalization, Spatial Audio / Dolby Atmos, and pitch-corrected playback speed. DSP is cleanly bypassed when Bit-Perfect USB DAC is active.
- **RX Wave:** Continuous radio engine (`RX Wave`) seeded from the active track, artist, or mood, with configurable deduplication memory (`waveDedupCount`) and queue refill threshold (`waveRefillThreshold`).

---

## 4. Navigation & Predictive Back

- Top-level navigation across **Home**, **Favorites**, **Library**, **Explore**, and **Search** via the floating `GlassNavBar` + `MiniPlayer` bar.
- Sub-pages (`DetailScreen`, `HistoryScreen`, `AccountAndScrobblingScreen`, `SourcesScreen`, `EqualizerScreen`, `ListenTogetherScreen`, `SettingsSheet`) sit on an interactive back stack with **Telegram-style predictive back gestures** rendering a live preview of the underlying destination page during the swipe.

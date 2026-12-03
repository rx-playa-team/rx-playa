# Additional Information

## Licensing & Third-Party Components

RX Playa builds on open-source libraries and protocols including:
- **Jetpack Compose & Compose Multiplatform** — declarative UI across `:app` and `:sharedUi`.
- **Media3 / ExoPlayer** — core media playback, caching, and session management.
- **Backdrop / Haze & AGSL `RuntimeShader`** — Liquid Glass refraction and frosted surfaces.
- **Coil 3** — asynchronous image loading and artwork palette extraction.
- **Native C++ / Go sidecars** — DSP, Bit-Perfect USB DAC output, Listen Together networking, and translation helpers.

Refer to Gradle dependency manifests (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `shared/build.gradle.kts`) for exact versions and licenses.

## Network & Privacy Behavior

- **Direct Source Connections:** Account credentials, OAuth tokens, and cookies (YouTube Music, Yandex Music, VK Music, SoundCloud, Last.fm, ListenBrainz, WebDAV, SMB, FlashMusic) are stored locally on-device and sent only to their respective configured endpoints.
- **Optional Proxy / Bypass:** Built-in VLESS proxy and Zapret tools are strictly opt-in and inactive unless explicitly configured by the user in **Settings → Performance / System**.
- **No Built-in Analytics:** RX Playa does not collect telemetry or third-party analytics.

## FAQ

**Why does Settings → Performance show a score out of 100 and a GPU name?**  
`GlassCapabilities` runs a hybrid hardware assessment (GPU renderer, SoC, OEM model, RAM, Android API) to pick the best default Liquid Glass tier (`FULL`, `LITE`, or `FALLBACK`). In `AUTO` mode, a quiet runtime guard can temporarily step down `FULL → LITE` during battery saver, thermal throttling, or sustained frame drops.

**Where are offline downloads stored?**  
By default, compatible exports are saved under `Music/RX Playa` (or a custom SAF directory chosen in **Settings → Downloads & Local**).

**Why are EQ, Speed, and Loudness bypassed when Bit-Perfect USB DAC is active?**  
Bit-Perfect mode routes raw PCM directly to the USB DAC hardware to preserve bit-exact fidelity without resampling or software DSP.

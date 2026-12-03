# Contributing to RX Playa

Thank you for contributing to **RX Playa**!

## Development Environment

- **JDK:** 21 (`JAVA_HOME` pointing to JDK 21; Gradle targets JVM 17 bytecode).
- **Android SDK:** `compileSdk = 37`, `targetSdk = 36`, `minSdk = 26`.
- **Modules:**
  - `:app` — Android application (`com.rentalx.playa`), ExoPlayer/Bit-Perfect audio service, Liquid Glass components, Settings, and platform integrations.
  - `:shared` — Kotlin Multiplatform core models, repositories, API clients, and queue/wave logic.
  - `:sharedUi` — Shared Compose Multiplatform UI screens (`HomeScreen`, `LibraryScreen`, `ExploreScreen`, `SearchScreen`, player drawers).

## Coding Standards

- Follow Kotlin official style conventions and Jetpack Compose state-hoisting best practices.
- Keep UI strings localized in `app/src/main/res/values*/strings.xml` and `sharedUi/src/commonMain/composeResources/values*/strings.xml`.
  - Escape apostrophes (`\'`) in Android XML resources.
  - If you translate previously untranslated strings in a non-English locale, update the corresponding snapshot in `app/src/test/resources/untranslated/<locale>.txt`.
- Write or update unit tests for classifier, audio, or localization changes.

## Verification Before Opening a PR

Run the full test suite and verify the APK compiles cleanly:

```bash
./gradlew :shared:jvmTest :sharedUi:jvmTest :app:testProdDebugUnitTest :app:assembleProdDebug --no-daemon
```

## Reporting Issues

When reporting a bug, please include:
1. Device model, Android version, and GPU renderer (shown in **Settings → Performance**).
2. Steps to reproduce.
3. Relevant `logcat` excerpt or screenshots if visual.

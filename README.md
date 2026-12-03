<div align="center">

![RX Playa Banner](Banner.png)

# RX Playa

**Нативный Android-музыкальный плеер с интерфейсом Liquid Glass, бесконечным радио RX Wave и мультиисточниковым стримингом**

[![English](https://img.shields.io/badge/lang-English-blue.svg)](README.en.md)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84.svg)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-Multiplatform%20%2B%20Compose-7F52FF.svg)](shared/build.gradle.kts)

</div>

---

## О проекте

**RX Playa** (`com.rentalx.playa`) — нативный музыкальный клиент для Android, сочетающий визуальный язык **Liquid Glass** (динамическое преломление, матовое стекло, адаптивная работа с фоном обложек), **бесконечное радио RX Wave**, интеграцию с **YouTube Music**, **Яндекс Музыкой**, **VK Музыкой**, **SoundCloud**, **FlashMusic**, локальной библиотекой и **WebDAV / SMB**, а также аудиотракт уровня Hi-Res с поддержкой **Bit-Perfect USB DAC**.

---

## Ключевые возможности

### Визуальный движок Liquid Glass и гибридный классификатор
- **Три уровня качества (`FULL` / `LITE` / `FALLBACK`):**
  - `FULL` — полноценное преломление (`RuntimeShader` / Backdrop) и сбалансированное размытие для флагманов и субфлагманов 2022+ годов (Samsung S22+, Pixel 7–10, актуальные Snapdragon / Dimensity / Exynos / Tensor).
  - `LITE` — лёгкая рефракция и матовое стекло (frosted glass) без тяжёлого размытия для устройств 2020–2021 годов и среднего класса.
  - `FALLBACK` — полупрозрачные поверхности с минимальной нагрузкой на GPU для бюджетных устройств, экранов `<= 4 ГБ` ОЗУ и API < 31.
- **Гибридный скоринг (0–100):** оценка устройства по GPU, SoC, модели OEM, объёму RAM и версии Android (`GlassCapabilities`), отображаемая в **Настройки → Производительность** (`score/100 · GPU`).
- **Адаптивная защита в реальном времени (`AUTO`):** тихий фоновый мониторинг `POWER_SAVE`, перегрева (`THERMAL >= SEVERE`) и просадок `FrameMetrics` (`> 25%` jank на двух окнах по 90 кадров) с автоматическим понижением `FULL → LITE` и восстановлением после 4 чистых окон.
- **Жесты возврата в стиле Telegram:** предиктивный back-swipe с живым превью предыдущего экрана.

### Воспроизведение и RX Wave
- **RX Wave:** бесконечный радио-поток по треку, исполнителю, жанру или настроению с настраиваемой защитой от повторов и порогом дозагрузки очереди. При запуске любого трека из поиска или карточки автоматически подхватывается релевантная волна.
- **Аудиотракт и DSP:**
  - **Bit-Perfect USB DAC** (прямой вывод PCM до 32-bit / 384 kHz в обход системного микшера).
  - **10-полосный параметрический/динамический эквалайзер** с пресетами, балансом, контуром и наклоном.
  - **SmartFade Automix** и кроссфейд, **Skip Silence**, нормализация громкости (LUFS), **Spatial Audio / Dolby Atmos**, управление скоростью с сохранением тональности.
- **Тексты песен:** синхронизированные тексты (LRCLIB, Musixmatch и др.), сдвиг тайминга и [перевод текстов](docs/LYRICS_TRANSLATION.md).

### Источники и совместное прослушивание
- **Мультипоиск и потоки:** YouTube Music, Яндекс Музыка (включая синхронизацию «Моей волны» и импорт плейлистов), VK Музыка, SoundCloud, [FlashMusic](docs/FLASHMUSIC.md), WebDAV, SMB и локальные папки.
- **Listen Together:** совместные комнаты для синхронного прослушивания по коду или QR-ссылке с управлением вместимостью и правами хоста.
- **Офлайн и кэш:** менеджер пакетных загрузок, выбор папки (SAF), синхронизация скачанных плейлистов и ограничение кэша.
- **Модульные настройки:** 6 чётко разделённых категорий с живым поиском по параметрам, VLESS-прокси и поддержкой Zapret.

---

## Сборка и тестирование

### Требования
- **JDK 21** (рекомендуется; байткод таргетируется на Java 17)
- **Android SDK** (`compileSdk = 37`, `targetSdk = 36`, `minSdk = 26`)

### Команды Gradle
```bash
# Юнит-тесты всех модулей (shared, sharedUi, app)
./gradlew :shared:jvmTest :sharedUi:jvmTest :app:testProdDebugUnitTest --no-daemon

# Сборка универсального Debug APK (prod flavor)
./gradlew :app:assembleProdDebug --no-daemon

# Сборка Release APK (prod flavor)
./gradlew :app:assembleProdRelease --no-daemon
```

Готовый универсальный Debug APK сохраняется в:
`app/build/outputs/apk/prod/debug/app-prod-universal-debug.apk`

---

## Документация

- [Архитектура проекта](docs/ARCHITECTURE.md) — модули (`:app`, `:shared`, `:sharedUi`, native C++ / Go), Liquid Glass, аудиоконвейер и навигация.
- [Интеграция FlashMusic](docs/FLASHMUSIC.md) — подключение собственного сервера и форматы отдачи.
- [Перевод текстов песен](docs/LYRICS_TRANSLATION.md) — устройство подсистемы перевода текстов.
- [Дополнительная информация](ADDITIONAL.md) — лицензирование, приватность, сторонние компоненты и FAQ.
- [Руководство по участию в разработке](CONTRIBUTING.md) и [Кодекс поведения](CODE_OF_CONDUCT.md).

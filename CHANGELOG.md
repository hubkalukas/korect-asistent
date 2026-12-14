# Changelog — Korect Asistent

## v1.2.0 (2026-12-14)
- **Submarine Squad — dynamické zaměření tlačítka Boost z DOMu:** přesný střed tlačítka se čte z `getBoundingClientRect()` místo pevné pozice.
- **Bezpečnostní zpřísnění pro veřejný GitHub:**
  - Gemini API klíč se posílá v HTTP hlavičce `x-goog-api-key` místo URL parametru.
  - Debug Intent parametry (`test_mode`, `inspect_url`) jsou omezeny výhradně na `BuildConfig.DEBUG` a validované domény.
  - Odstraněny lokální uživatelské cesty z `gradle.properties` a `scripts/dev.ps1` (automatická detekce JDK a `adb`).
  - Doplněna **MIT licence**, **GitHub Actions CI workflow** (`.github/workflows/build-apk.yml`), právní disclaimer a čistý `.gitignore` bez binárních `.apk` v Git historii.

## v1.1.0 (2026-12-13)
- GPU snímání přes Android **`PixelCopy` API** pro hardwarově akcelerovaný HTML5 `<canvas>` / WebGL (ověřeno 299 ticků v zeleném poli v Robot Run aréně).
- Vestavěná 5-módová E2E testovací sada (`kahoot_test_suite.html`), vývojářský `Export DOM`, WebView remote debugging (`chrome://inspect`), `dev.bat` a `DEV_GUIDE.md`.
- Oprava SPA viditelnosti prvků (`isVisible`) a `WebView` `MATCH_PARENT` v Jetpack Compose.

## v1.0.0 (2026-12-13)
- První kompletní Android verze s `AccuracyPlanner` (chyby až na konec), Gemini 4-modelovým failover poolem, Android Keystore `AES-256-GCM`, HSV `MinigameVisionEngine`, nativním `TouchInjector` a Testovací laboratoří.

# Changelog — Korect Asistent

## v1.3.0 (2026-12-14)
- **Oprava klikání na reálném Kahootu:** Odpovědi se nyní klikají primárně **nativním Android `MotionEvent` dotykem (`isTrusted=true`)** přesně na střed souřadnic zvoleného tlačítka + plným JS `PointerEvent`/`MouseEvent` zálohováním a automatickým opakováním kliknutí po 1,6 s, pokud otázka zůstane na obrazovce.
- **Mnohem přesnější Gemini AI (včetně němčiny/angličtiny):** Vždy přikládá GPU `PixelCopy` screenshot a používá Chain-of-Thought (`reasoning` před `correctIndices`), vylepšené čtení textu otázky (už nebere pilulku „Quiz“ jako otázku) a seřazení všech 4 možností podle vizuální mřížky.
- **Plynulejší chození v aréně (Robot Run / Zelené pole):** Hybridní režim táhne prstem od pozice hráče do zelené bezpečné zóny a každých 420 ms obnovuje přímý tap na cíl + směrové klávesy (funguje pro tap-to-move, follow-finger i joystick).
- **Hraní na pozadí i při hraní za jiný profil:** Automatický režim **Picture-in-Picture (plovoucí mini-okno)** při přepnutí do jiné aplikace (např. Chrome / druhý profil) + **Foreground Service** (`KahootKeepAliveService`) s notifikací + JS `<canvas>` záloha pro CV při úplné minimalizaci.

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

# Korect Asistent (Android)

[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)](https://github.com/hubkalukas/korect-asistent/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](#hlavní-funkce)
[![License: MIT](https://img.shields.io/badge/License-MIT-4F46E5.svg)](LICENSE)

## ⬇️ [Stáhnout nejnovější APK (GitHub Releases)](https://github.com/hubkalukas/korect-asistent/releases/latest)

Nativní **Android (Kotlin + Jetpack Compose)** aplikace spojující autonomního **AI hráče ve `WebView`** (s GPU `PixelCopy` HSV počítačovým viděním a plánovačem cílové úspěšnosti) a plovoucí **Rohový Overlay (`MediaProjection` stealth asistent)** do jediné aplikace s jedním sdíleným Gemini API klíčem a společným úložištěm odpovědí.

---

## Hlavní funkce

- **Záložka AI Hráč (WebView + nativní `MotionEvent` + pozadí/PiP):**
  - Zadáš Game PIN (nebo odkaz), přezdívku a cílovou úspěšnost (%) — vše běží přímo v aplikaci včetně režimu na šířku (Landscape) a hraní na pozadí přes Picture-in-Picture + Foreground Service.
  - **Plánovač cílové úspěšnosti „chyby až na konec“ (`AccuracyPlanner`):** Od začátku odpovídá 100 % správně a plánované chyby nechává až na úplný konec kvízu.
  - **Real-time GPU počítačové vidění (`MinigameVisionEngine` + `PixelCopy`):** Robot Run se zeleným bezpečným polem (včetně halo filtru proti zeleným vánočním dárkům a klidného průzkumu mapy), automatické držení Boost tlačítka, *Treasure Trove*, *Tallest Tower*, *Submarine Squad*, *Color Kingdoms / Confidence*.
- **Záložka Rohový Overlay (sloučený `cerect asstent 2`):**
  - Plovoucí stealth rohové tlačítko přes jiné aplikace (`▲` červená, `◆` modrá, `●` žlutá, `■` zelená, `!` při chybě) s výběrem ze 4 rohů, průhledností, auto-skrytím a volitelnou rozbalovací kartou (potažením schovat + Kopírovat).
  - Automatická podpora rotace Portrait i Landscape při snímání přes `MediaProjection` + historie 30 skenů.
- **Pouze 1 API dotaz na otázku v Klasickém módu (`SharedQuizCoordinator`):**
  - V Klasik módu sdílí **AI Hráč** a **Rohový Overlay** tentýž jediný Gemini API dotaz (včetně čekání na probíhající dotaz a volitelného automatického rozsvícení rohu).
- **Robot Run — každý profil zvlášť nebo z úložiště (0 API):**
  - V Robot Runu se profily nemíchají; AI Hráč využívá perzistentní `MistakeMemory` (včetně okamžitého naučení odhalené zelené dlaždice z obrazovky „Špatně“) a Rohový Overlay využívá perzistentní `VisualAnswerCache` (64-bitový dHash otisk obrazovky).
- **Přesný Google Gemini failover pool & 2 šifrované klíče:**
  - `gemini-3.6-flash` → `gemini-3.8-flash` → `gemini-3.5-flash-lite` → `gemini-3.1-flash-lite` (klíč se posílá výhradně přes hlavičku `x-goog-api-key` a je šifrován v **Android Keystore `AES-256-GCM`**).
  - Volitelný **2. API klíč pro AI bota v Robot Runu**, takže při současném hraní za dva profily v Robot Runu na sebe AI bot a Rohový Overlay nikdy nečekají.
- **Úplný běh na pozadí bez mini-okna (`BackgroundWebViewHost`):**
  - Při přepnutí do Chromu nebo aplikace Kahoot běží AI bot 100 % na pozadí v neviditelné plné velikosti (včetně WebGL `preserveDrawingBuffer` pro Robot Run CV) i s opraveným dual-clickem pro malé PiP okno.

---

## Rychlá instalace (Android)

1. Stáhni nejnovější `.apk` ze sekce **[Releases](https://github.com/hubkalukas/korect-asistent/releases/latest)** a nainstaluj na telefon s Androidem 8.0+.
2. Otevři záložku **Nastavení**, vlož svůj vlastní klíč z [Google AI Studio](https://aistudio.google.com/apikey) a klikni na **Uložit klíč** → **Otestovat**.
3. Používej záložku **AI Hráč**, **Rohový Overlay**, nebo obojí současně (v Klasiku pouze 1 API dotaz na otázku!).

## Sestavení ze zdrojového kódu

```bash
# Vyžaduje JDK 17+ a Android SDK (API 36)
./gradlew testDebugUnitTest assembleRelease
```

Podrobný vývojářský postup a pomocný skript `dev.bat` najdeš v [DEV_GUIDE.md](DEV_GUIDE.md).

---

## Open-source licence a třetí strany

- Tento projekt je publikován pod licencí **[MIT](LICENSE)**.
- Využívá open-source knihovny **AndroidX**, **Jetpack Compose**, **Material3 / Material Icons** a **Kotlin** (licence **Apache-2.0**).

## Právní upozornění (Disclaimer)

Tento projekt je **neoficiální vzdělávací a výzkumný open-source projekt** zaměřený na demonstraci Android `WebView`, `MediaProjection`, GPU `PixelCopy`, HSV počítačového vidění a algoritmického plánování. Projekt **není žádným způsobem spojen, podporován ani sponzorován společnostmi Kahoot! ASA ani Google LLC**; všechny ochranné známky patří jejich příslušným vlastníkům. Autor nepodporuje podvádění ani porušování podmínek služeb třetích stran — používej aplikaci výhradně ve vlastních/autorizovaných kvízech na vlastní odpovědnost.

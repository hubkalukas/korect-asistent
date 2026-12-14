# Korect Asistent (Android)

[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)](https://github.com/hubkalukas/korect-asistent/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](#architektura)
[![License: MIT](https://img.shields.io/badge/License-MIT-4F46E5.svg)](LICENSE)

## ⬇️ [Stáhnout nejnovější APK (GitHub Releases)](https://github.com/hubkalukas/korect-asistent/releases/latest)

Nativní **Android (Kotlin + Jetpack Compose)** aplikace demonstrující propojení vestavěného `WebView`, **Google Gemini API**, real-time **HSV počítačového vidění přes Android GPU `PixelCopy`** a chytrého plánovače cílové úspěšnosti pro interaktivní kvízy a HTML5/Canvas minihry.

---

## Hlavní funkce

- **Vestavěný WebView hráč & HUD:** Zadáš Game PIN (nebo odkaz), přezdívku a cílovou úspěšnost (%) — vše běží přímo v jedné přehledné tmavé Material 3 aplikaci s 1-klik tlačítkem **Pauza / Ruční převzetí**.
- **Plánovač cílové úspěšnosti „chyby až na konec“ (`AccuracyPlanner`):**
  - Od začátku kvízu odpovídá AI na všechny otázky **100 % správně**.
  - Průběžně hlídá skutečný stav (`správně / špatně / celkem N`) a případné plánované chyby pro dosažení cílového procenta (např. 80 %) nechává až na úplný konec kvízu — díky tomu má rezervu proti nečekanému timeoutu.
  - Bezpečně rozlišuje `Scoreboard` od běžící otázky, takže nikdy nekliká předčasně na `Next`.
- **Real-time GPU počítačové vidění pro akční minihry (`MinigameVisionEngine` + `PixelCopy` + nativní `MotionEvent`):**
  - **Aréna se zelenou bezpečnou zónou (Robot Run / Safe Zone):** V HSV prostoru při ~15 FPS odděluje zelené bezpečné pole od červených laserů a plynule vede postavu nativními dotykovými gesty i směrovými klávesami (+ volitelný živý CV zaměřovač).
  - **Další podporované režimy:** *Treasure Trove* (detekce zlatých cílů mimo pasti), *Tallest Tower* (srovnání bloku na střed + vylepšení), *Submarine Squad* (dynamické zaměření tlačítka Boost z DOMu), *Color Kingdoms / Lost Pyramid / Chill Art / Confidence*.
- **Rychlý Google Gemini failover pool:** `gemini-3.5-flash-lite` → `gemini-3.1-flash-lite` → `gemini-3.6-flash` → `gemini-3.8-flash` (API klíč se posílá výhradně přes hlavičku `x-goog-api-key`).
- **Šifrované uložení API klíče:** Vlastní Google AI Studio klíč se ukládá lokálně přes **Android Keystore (`AES-256-GCM`)** — v kódu ani v repozitáři není žádný klíč.
- **Vestavěná Testovací laboratoř (funguje i offline bez API klíče):**
  - End-to-End WebView testovací sada **5 různých herních režimů** (`Quiz`, `True/False`, `Multi-Select`, `Type Answer`, obrázkové otázky + Canvas minihry).
  - Interaktivní offline aréna **Zelené pole & Laser** (klepnutím kamkoliv přesuneš zónu a sleduješ živou reakci CV enginu).
  - Simulátor strategie „chyby až na konci“ s vkládáním náhodných timeoutů.
- **Vývojářský `Export DOM`:** Jedním klepnutím v živém logu exportuje JSON strukturu aktuální stránky pro rychlou údržbu selektorů.

---

## Rychlá instalace (Android)

1. Stáhni nejnovější `.apk` ze sekce **[Releases](https://github.com/hubkalukas/korect-asistent/releases/latest)** a nainstaluj na telefon s Androidem 8.0+.
2. Otevři záložku **Nastavení**, vlož svůj vlastní klíč z [Google AI Studio](https://aistudio.google.com/apikey) a klikni na **Uložit klíč** → **Otestovat**.
3. V záložce **Test / Aréna** si můžeš ihned vyzkoušet všech 5 testovacích režimů i offline arénu.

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

Tento projekt je **neoficiální vzdělávací a výzkumný open-source projekt** zaměřený na demonstraci Android `WebView`, GPU `PixelCopy`, HSV počítačového vidění a algoritmického plánování. Projekt **není žádným způsobem spojen, podporován ani sponzorován společnostmi Kahoot! ASA ani Google LLC**; všechny ochranné známky patří jejich příslušným vlastníkům. Autor nepodporuje podvádění ani porušování podmínek služeb třetích stran — používej aplikaci výhradně ve vlastních/autorizovaných kvízech nebo ve vestavěné testovací laboratoři na vlastní odpovědnost.

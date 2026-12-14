# Korect Asistent — Vývojářský manuál (jak aplikaci dál rozvíjet)

Projekt je navržený modulárně, aby šel snadno rozšiřovat o nové Kahoot módy, upravovat DOM selektory při aktualizacích Kahootu a automaticky testovat na emulátoru.

## Architektura modulů

| Soubor | Role |
|---|---|
| `engine/AccuracyPlanner.kt` | Čistá matematika cílové úspěšnosti (chyby až na úplný konec + rezerva proti timeoutům). |
| `engine/KahootDomScripts.kt` | Veškerý JS pro `kahoot.it` (cookies, PIN, přezdívka, detekce fáze, `Export DOM`). **Sem se sahá, když Kahoot změní HTML.** |
| `engine/MinigameVisionEngine.kt` | Rychlý HSV počítačově-vizuální engine (zelené pole vs. červený laser, poklady, věž, ponorka). Čisté `IntArray` → plně unit-testovatelné. |
| `engine/TouchInjector.kt` | Nativní `MotionEvent` gesta (tap, plynulý joystick drag, hold-to-boost) přímo do `WebView`. |
| `engine/KahootBotController.kt` | Hlavní stavový automat + 420ms DOM smyčka + 15 FPS miniherní smyčka. |
| `data/GeminiQuizClient.kt` | Failover pool `gemini-3.5-flash-lite` → `3.1-flash-lite` → `3.6-flash` → `3.8-flash`. |
| `data/SecureKeyVault.kt` | Šifrování Gemini API klíče v Android Keystore (`AES-256-GCM`). |
| `assets/kahoot_test_suite.html` | Vestavěná E2E testovací sada 5 herních módů Kahootu běžící přímo ve WebView. |

## Rychlé příkazy (`scripts/dev.ps1`)

```powershell
# 1. Spustit všechny unit testy
.\scripts\dev.ps1 test

# 2. Otestovat a sestavit novou release APK (automaticky pojmenuje podle versionName)
.\scripts\dev.ps1 build

# 3. Nainstalovat a spustit v Android emulátoru (medium_phone)
.\scripts\dev.ps1 install-emu

# 4. Spustit automatický E2E test konkrétního Kahoot módu v emulátoru
.\scripts\dev.ps1 test-kahoot -Mode CLASSIC_ASSIGNMENT -TargetPct 80
.\scripts\dev.ps1 test-kahoot -Mode ROBOT_RUN_SAFE_ZONE -TargetPct 80
.\scripts\dev.ps1 test-kahoot -Mode TREASURE_TROVE -TargetPct 85
.\scripts\dev.ps1 test-kahoot -Mode TALLEST_TOWER -TargetPct 80
.\scripts\dev.ps1 test-kahoot -Mode SUBMARINE_SQUAD -TargetPct 90

# 5. Otevřít živý kahoot.it v režimu DOM diagnostiky + sledovat logy
.\scripts\dev.ps1 inspect-live
.\scripts\dev.ps1 logs
```

## Jak přidat nový herní mód Kahootu (3 kroky)
1. Spusť daný Kahoot v aplikaci, rozbal v horní liště **Log** a klikni na **Export DOM** — získáš JSON se všemi `[data-functional-selector]`, tlačítky a `<canvas>` prvky (zkopíruje se do schránky i do `logcat` pod tagem `KorectAsistentDOM`).
2. Přidej novou položku do `KahootGameMode` v `model/KahootModels.kt` a rozpoznávací pravidlo v `KahootDomScripts.INSPECT_DOM_JS`.
3. Pokud má mód vlastní canvas minihru, přidej analýzu do `MinigameVisionEngine.kt`, napiš k ní unit test do `MinigameVisionEngineTest.kt` a přidej scénář do `assets/kahoot_test_suite.html`.

## Ladění přes Chrome DevTools
V debug buildu je automaticky zapnuto `WebView.setWebContentsDebuggingEnabled(true)` — na počítači stačí otevřít `chrome://inspect/#devices` a lze živě krokovat JS i síťové požadavky přímo uvnitř Kahoot WebView.

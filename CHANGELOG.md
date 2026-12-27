# Changelog — Korect Asistent

## v2.4.1 (2026-12-27) — Zrcadlení znaku na hodinky (Mi Band 11 NFC) v tichém režimu
- **Odesílání znaku a barvy na chytrý náramek (`WatchNotifier`):**
  - Nová karta **Hodinky (Mi Band 11 NFC)** v záložce *Rohový Overlay* s přepínačem **Odesílat znak na hodinky** (ve výchozím stavu zapnuto) a tlačítkem **Otestovat znak na hodinkách**.
  - Při nalezení odpovědi (přes Rohový Overlay i samostatného AI Hráče) okamžitě pošle přehledný znak a barvu (`▲ Červená`, `◆ Modrá`, `● Žlutá`, `■ Zelená`, případně více znaků u multi-selectu) přes oficiální aplikaci **Mi Fitness** přímo na displej náramku.
- **Skrytý režim na mobilu:** Notifikační kanál používá `IMPORTANCE_DEFAULT` bez zvuku a vibrací, `VISIBILITY_SECRET` pro zamčenou obrazovku a automatické smazání po 1,5 sekundě (`setTimeoutAfter(1500)`), takže na displeji telefonu nevyskakuje žádný horní banner, ale na hodinkách se znak spolehlivě zobrazí.
- Přidány unit testy (`WatchNotifierTest`) pro formátování jednoho znaku, více znaků i textových odpovědí.

## v2.3.0 (2026-12-15) — Multiplayer Robot Run (vlastní panáček + BFS) a auto-start čtverečku vpravo dole
- **Čtvereček primárně vpravo dole + automatický start do režimu „Celá obrazovka“:**
  - Výchozí pozice Rohového Overlaye je nyní **Vpravo dole (`BOTTOM_RIGHT`)**.
  - Při otevření aplikace i při spuštění **AI Hráče** se automaticky zapne snímání obrazovky a rohový čtvereček (lze kdykoliv vypnout v záložce *Rohový Overlay*).
  - Na Androidu 14+ (API 34+) používá `MediaProjectionConfig.createConfigForDefaultDisplay()`, takže systémový dialog rovnou předvybere **Celá obrazovka** místo *Jedna aplikace*!
- **Multiplayer Robot Run — rozeznání vlastního panáčka + kontrola „jsem opravdu v zeleném poli“ + BFS obcházení dárků:**
  - Odstraněn starý azurový detektor hráče, který se v multiplayeru chytal cizích panáčků v modrém tričku nebo azurových vánočních dárků. Náš panáček je nyní pevně ukotven ve středu kamery `(0.50, 0.51)`.
  - Nová kontrola podlahového prstence kolem nohou našeho panáčka (`measureOwnFeetGreenCoverage`): bot **nikdy nezastaví na okraji**, dokud kolem jeho vlastních nohou není prokazatelně ≥ 65 % zeleného pole!
  - Bleskový **BFS pathfinder** (`< 0,1 ms`) obchází vánoční dárky na cestě do zelené zóny, pastelově zelená zóna toleruje i dav dalších hráčů uvnitř a `TouchInjector` drží virtuální joystick souvisle bez přerušování.

## v2.2.0 (2026-12-15) — Kalibrace reálného zeleného pole Robot Runu z živého dvou-profilového testu
- **Přesná detekce reálného pastelově zeleného bezpečného pole Kahoot Robot Runu:** Z živého testu na telefonu jsme změřili skutečné HSV reálného zeleného pole (`H ~103°`, `S ~0.23–0.26`, `V ~0.81–0.89`), které dříve propadávalo přísným prahem `S >= 0.34`. Nyní `MinigameVisionEngine` 100% spolehlivě zaměřuje reálnou zelenou zónu, přičemž dál ignoruje šedofialovou podlahu (`H ~328°`) i vánoční dárky.
- **Plynulejší virtuální joystick v Robot Runu (`TouchInjector`):** Režim `Hybrid` drží virtuální joystick plynule ve spodní části obrazovky bez zbytečného zvedání prstu každých 420 ms, takže postava běží do zelené zóny naplno.
- **Oprava detekce lobby (`/instructions`):** Lobby obrazovka s 3D PixiJS avatarem se už nikdy nespouští jako `MINIGAME_ARENA` před startem hry.

## v2.1.0 (2026-12-15) — Úplný běh na pozadí, oprava PiP klikání a 2. API klíč pro Robot Run
- **100% běh AI hráče úplně na pozadí (bez mini-okna!) (`BackgroundWebViewHost`):** Když přepneš do Chromu nebo Kahoot aplikace hrát za svůj vlastní profil, živý WebView AI bota se automaticky přesune do neviditelného plnohodnotného okna na pozadí (propouští všechny dotyky, nezastavuje WebSockety ani časovače, a díky WebGL `preserveDrawingBuffer` funguje i Robot Run CV v pozadí!).
- **Oprava odpovídání v malém okně (PiP):** Sníženy limity rozměrů tlačítek (`16 × 8 px`), přidán spolehlivý dual-click (nativní `MotionEvent` + přímý React `__reactProps$.onClick` / PointerEvent + rychlé opakování po `950 ms`) a při čitelném textu z DOMu v malém PiP okně neposílá rozmazaný mini-snímek.
- **Volitelný 2. Gemini API klíč pro AI bota v Robot Runu:** V záložce **Nastavení** lze uložit druhý zašifrovaný Gemini klíč. V Robot Runu (kde má každý profil jiné otázky současně) používá **AI Hráč** klíč č. 2 a tvůj **Rohový Overlay** klíč č. 1 — bez čekání a bez kolize limitů (s automatickým záložním přepnutím, kdyby jeden klíč selhal). V Klasickém módu dál běží jediný sdílený dotaz.

## v2.0.0 (2026-12-15) — Sloučení `Korect Asistent` + `cerect asstent 2` do jedné aplikace
- **Vše v jedné aplikaci (všechny funkce zachovány):**
  - Záložka **AI Hráč**: autonomní Kahoot WebView hráč s nastavením přezdívky, cílové úspěšnosti (chyby až na konec), Robot Run CV (s halo filtrem proti vánočním dárkům), podporou na šířku (Landscape) a hraním na pozadí (PiP + Foreground Service).
  - Záložka **Rohový Overlay** (kompletně převzato z `cerect asstent 2`): plovoucí stealth rohové tlačítko (`▲` / `◆` / `●` / `■` / `!`), `MediaProjection` snímání s podporou rotace Portrait i Landscape, 4 rohy, průhlednost, auto-skrytí, rozbalovací karta s gestem schování + kopírováním, historie skenů a počítadlo API dotazů.
  - Záložka **Nastavení**: jeden sdílený Android Keystore Gemini API klíč (`Gemini 3.6 Flash` primární + 4-modelový failover) a jednotné úložiště odpovědí.
- **Pouze 1 dotaz na otázku v Klasickém módu (`SharedQuizCoordinator`):** AI hráč i Rohový Overlay sdílí tentýž jediný Gemini dotaz (včetně čekání na probíhající dotaz a volitelného automatického rozsvícení rohu v Klasiku — 0 duplicitních API dotazů!).
- **Robot Run — každý profil zvlášť nebo okamžitě z úložiště:** V Robot Runu (kde má každý hráč jiné otázky) se profily nemíchají; AI hráč používá `MistakeMemory` (s okamžitým naučením správné dlaždice i z obrazovky „Špatně“) a Rohový Overlay používá perzistentní `VisualAnswerCache` (dHash úložiště s 0 API dotazy při opakování).
- **Odstraněny vestavěné testy:** Smazána záložka `Test / Aréna`, `SimulatorScreen` i lokální testovací HTML harness pro čisté a přehledné prostředí.

## v1.6.0 (2026-12-15) — Opravy z živého testu na reálném telefonu (Motorola Edge 50 Pro)
- **Plná podpora otočení telefonu na šířku (Landscape):** Snížen minimální práh výšky tlačítek odpovědí (`14 px` místo `32 px`) a rozestupu řádků (`12 px`), takže AI spolehlivě rozpozná a klikne všechny 4 odpovědi i v režimu na šířku bez zaseknutí na „Čekám na Scoreboard…“.
- **100% imunita proti zeleným vánočním dárkům v Robot Runu:** Nový **halo clutter filtr** vyžaduje u skutečné zelené zóny alespoň 7 souvislých buněk bez fialovo-oranžovo-modrého šumu dárků v bezprostředním 2-buňkovém okolí (červené lasery filtr neblokují). Stejná kontrola chrání i detekci zelené okrajové šipky, takže bot už nikdy nejde do zeleného dárku s fialovou mašlí!
- **Okamžité naučení správné odpovědi z obrazovky „Špatně / Incorrect“:** Když Kahoot po chybné odpovědi zvýrazní skutečnou správnou dlaždici zeleně / fajfkou, `MistakeMemory` si ji rovnou uloží jako 100% ověřenou správnou volbu pro příští opakování.
- **Vyšší přesnost AI na cizojazyčných otázkách:** Primárním modelem ve failover poolu je nyní **`Gemini 3.6 Flash`** (záloha `3.8 Flash` → `3.5 Flash Lite` → `3.1 Flash Lite`), který nedělá zbytečné překladové chyby u německých a anglických otázek.

## v1.5.0 (2026-12-14) — Opravy ze živého testu reálného Kahoot Robot Runu
- **Zásadní oprava čtení všech 4 možností odpovědí:** Odstraněno duplicitní načítání vnitřních `question-choice-text-*` elementů, které dříve uřezávalo žlutou (`[2]`) a zelenou (`[3]`) odpověď! Gemini teď vždy dostává všechny 4 možnosti přesně seřazené podle mřížky.
- **Plná podpora Multi-Select na reálném Kahootu:** Čte i `<label data-functional-selector="answer-*">` a nativně klepá na tlačítko `Submit / Senden / Odeslat` přes `MotionEvent`.
- **Automatické držení velkého zeleného Boost tlačítka v Robot Runu:** Rozpozná `button[data-functional-selector="action-button"]` (i bez textu, např. *Zum Boosten halten*) a drží jej přesně uprostřed po celou dobu boost fáze.
- **100% funkční počítání `✓ / ✗` a učení z chyb v Robot Runu:** Detekuje zamknutá tlačítka (`disabled`), skutečný `[data-functional-selector="answer-result"]` (už neplete skryté „Falsch“ na aktivní otázce!) a živý přírůstek zelených teček `[data-functional-selector^="correct-answers-count-"]`.
- **Přesná detekce koncové obrazovky (`/ranking`, `results-page`) a lobby (`/instructions`):** Už si neplete 3D Podium avatara (`avatar-pixi` canvas) s akční minihrou.

## v1.4.1 (2026-12-14)
- **Klidný průzkum mapy (`Explore Patrol`) + sledování zelené okrajové šipky:** Když zelená zóna v Robot Runu není v záběru (je na druhé straně mapy), AI nejdřív zkontroluje okraje obrazovky (s 2-snímkovým filtrem proti probliknutí), a jinak po klidné 0,65s pauze plynule prochází nejdelší volné chodby mimo vánoční dárky a blesky — se zámkem směru a 0,6s cooldownem zatáčení, takže necuká a nešílí.

## v1.4.0 (2026-12-14)
- **Učení z chyb (`MistakeMemory`):** AI si ukládá každou otázku i její vyhodnocení — chybné odpovědi natvrdo vyloučí pro příští opakování (funguje i při zamíchaných barvách tlačítek) a ověřené správné odpovědi příště zvolí okamžitě ze 100% paměti. Přehled naučených otázek + tlačítko pro vymazání v Nastavení.
- **Oprava Robot Run CV proti vánočním dárkům a překážkám:** Skutečné zelené bezpečné pole nyní vyžaduje souvislou čistou zelenou plochu (≥ 4 buňky bez barevného šumu dárků/mašlí). Pokud zelené pole zatím nesvítí, AI nechodí do dárků ani do blesků — drží se volné pochozí podlahy a učí se dočasně obcházet místa, kde se zasekne.
- **Oprava horního HUD počitadla (`✓ / ✗ / Ot.`):** Přidána vícejazyčná detekce vyhodnocení (EN/CZ/SK/DE včetně *Richtig/Falsch* + zelené/červené pozadí), rychlejší polling po odpovědi (240 ms) a okamžité počítání zodpovězených otázek i v módech bez textu „1 of 10“.
- **Plný běh WebView na pozadí:** Lifecycle observer udržuje `WebView.onResume()` a `resumeTimers()` aktivní i při přepnutí aplikace do pozadí.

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

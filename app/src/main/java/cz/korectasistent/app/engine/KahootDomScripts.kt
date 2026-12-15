package cz.korectasistent.app.engine

import org.json.JSONObject

/**
 * JavaScript skripty spouštěné uvnitř Kahoot WebView:
 * - Automatické odklikávání cookies / GDPR bannerů
 * - Kompletní inspekce DOM fáze hry (PIN, přezdívka, otázka, počet otázek N, Feedback, Scoreboard, Minihra)
 * - Bezpečné React-kompatibilní zadávání PINu, přezdívky a klikání na odpovědi
 */
object KahootDomScripts {

    /**
     * Vynutí `preserveDrawingBuffer: true` na WebGL/PixiJS canvasu Kahoot Robot Runu,
     * aby bylo možné číst živé pixely arény přes `toDataURL` i při úplném běhu na pozadí!
     */
    val PRESERVE_WEBGL_BUFFER_JS = """
        (function() {
            try {
                if (window.__KA_WEBGL_HOOKED__) return true;
                window.__KA_WEBGL_HOOKED__ = true;
                const orig = HTMLCanvasElement.prototype.getContext;
                HTMLCanvasElement.prototype.getContext = function(type, attrs) {
                    if (type === 'webgl' || type === 'webgl2' || type === 'experimental-webgl') {
                        attrs = Object.assign({}, attrs || {}, { preserveDrawingBuffer: true });
                    }
                    return orig.call(this, type, attrs);
                };
            } catch (e) {}
            return true;
        })();
    """.trimIndent()

    val DISMISS_COOKIES_JS = """
        (function() {
            try {
                const selectors = [
                    '#onetrust-accept-btn-handler',
                    'button[id*="accept" i]',
                    'button[data-testid*="accept" i]',
                    'button[aria-label*="accept" i]'
                ];
                for (const sel of selectors) {
                    const btn = document.querySelector(sel);
                    if (btn && btn.offsetParent !== null) {
                        btn.click();
                        return true;
                    }
                }
                const keywords = ['accept all', 'přijmout vše', 'souhlasím', 'allow all', 'accept cookies', 'got it', 'rozumím'];
                const buttons = Array.from(document.querySelectorAll('button, [role="button"]'));
                for (const btn of buttons) {
                    if (!btn || btn.offsetParent === null) continue;
                    const t = (btn.innerText || btn.textContent || '').trim().toLowerCase();
                    if (t.length > 0 && t.length < 32 && keywords.some(k => t.includes(k))) {
                        btn.click();
                        return true;
                    }
                }
            } catch (e) {}
            return false;
        })();
    """.trimIndent()

    val INSPECT_DOM_JS = """
        (function() {
            try {
                const isVisible = (el) => {
                    if (!el) return false;
                    const style = window.getComputedStyle(el);
                    if (style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity || '1') < 0.05) return false;
                    const r = el.getBoundingClientRect();
                    return r.width > 4 && r.height > 4;
                };

                const vw = window.innerWidth || 1;
                const vh = window.innerHeight || 1;
                const bodyText = (document.body ? (document.body.innerText || '') : '').replace(/\s+/g, ' ').trim();
                const lowerBody = bodyText.toLowerCase();
                const url = window.location.href || '';

                // 1. Cookie banner check
                const cookieBtn = document.querySelector('#onetrust-accept-btn-handler');
                const hasCookie = !!(cookieBtn && isVisible(cookieBtn));

                // 2. PIN & Nickname inputs (ALWAYS check visible elements first!)
                const pinInput = Array.from(document.querySelectorAll('#game-input, input[name="gameId"], [data-functional-selector="game-pin-input"], input[placeholder*="PIN" i]')).find(isVisible);
                const nickInput = Array.from(document.querySelectorAll('#nickname, input[name="nickname"], [data-functional-selector="username-input"], input[placeholder*="nickname" i], input[placeholder*="přezdívk" i]')).find(isVisible);
                const spinBtn = Array.from(document.querySelectorAll('[data-functional-selector="nickname-generator-spin-button"], button[aria-label*="spin" i]')).find(isVisible);

                // 3. Answer buttons (ONLY enabled <button> or Multi-Select <label> with data-functional-selector="answer-*"; NEVER inner question-choice-text-* divs!)
                const isAnswerEnabled = (el) => {
                    if (!el) return false;
                    if (el.disabled === true || el.getAttribute('aria-disabled') === 'true') return false;
                    const innerInput = el.querySelector('input');
                    if (innerInput && innerInput.disabled === true) return false;
                    return true;
                };

                const dedupeAndSortButtons = (list) => {
                    const out = [];
                    for (const el of list) {
                        if (!isVisible(el)) continue;
                        const r = el.getBoundingClientRect();
                        // Funguje i v malém PiP okně (140 dp) i v režimu na šířku (Landscape)!
                        if (r.width < 16 || r.height < 8) continue;
                        const dup = out.some(prev => {
                            const pr = prev.getBoundingClientRect();
                            return Math.abs(pr.left - r.left) < 6 && Math.abs(pr.top - r.top) < 6;
                        });
                        if (!dup) out.push(el);
                    }
                    out.sort((a, b) => {
                        const ra = a.getBoundingClientRect();
                        const rb = b.getBoundingClientRect();
                        if (Math.abs(ra.top - rb.top) > 6) return ra.top - rb.top;
                        return ra.left - rb.left;
                    });
                    return out;
                };

                const allAnswerEls = dedupeAndSortButtons(Array.from(document.querySelectorAll(
                    'button[data-functional-selector^="answer-"], label[data-functional-selector^="answer-"]'
                )));
                const hasDisabledAnswerButtons = allAnswerEls.length >= 2 && allAnswerEls.every(el => !isAnswerEnabled(el));
                let answerNodes = allAnswerEls.filter(isAnswerEnabled);

                // Fallback: Kahoot 2x2 colored tiles if data-functional-selector changed
                if (allAnswerEls.length < 2) {
                    const candidateButtons = dedupeAndSortButtons(Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => {
                        if (!isVisible(b) || !isAnswerEnabled(b)) return false;
                        const r = b.getBoundingClientRect();
                        return r.width >= vw * 0.22 && r.height >= 10 && r.top >= vh * 0.18 && r.bottom <= vh * 0.99;
                    }));
                    if (candidateButtons.length >= 2 && candidateButtons.length <= 4) {
                        const hasQuizColors = candidateButtons.some(b => {
                            const bg = window.getComputedStyle(b).backgroundColor || '';
                            return bg.includes('226, 27, 60') || bg.includes('19, 104, 206') || bg.includes('216, 158, 0') || bg.includes('38, 137, 12') || bg.includes('134, 76, 191') || bg.includes('208, 25, 55') || bg.includes('18, 96, 190');
                        });
                        if (hasQuizColors) answerNodes = candidateButtons;
                    }
                }

                const shapes = ['TRIANGLE', 'DIAMOND', 'CIRCLE', 'SQUARE'];
                const options = answerNodes.slice(0, 4).map((el, idx) => {
                    const r = el.getBoundingClientRect();
                    return {
                        index: idx,
                        shape: shapes[idx] || 'OPTION_' + idx,
                        text: (el.innerText || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim(),
                        left: r.left / vw,
                        top: r.top / vh,
                        width: r.width / vw,
                        height: r.height / vh
                    };
                });

                // Type-answer input (only visible!)
                const typeAnswerInput = Array.from(document.querySelectorAll(
                    '[data-functional-selector="text-answer-input"], input[placeholder*="Type your answer" i], input[placeholder*="Napiš odpověď" i]'
                )).find(isVisible);
                const hasTypeAnswer = !!typeAnswerInput;

                // Submit button (for multi-select / type answer — EN/CZ/DE "Senden" + exact coordinates for native tap!)
                const submitBtn = Array.from(document.querySelectorAll('button')).find(b => {
                    if (!isVisible(b)) return false;
                    const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                    const t = (b.innerText || '').trim().toLowerCase();
                    return sel.includes('submit') || t === 'submit' || t === 'senden' || t === 'abschicken' || t === 'odeslat' || t === 'potvrdit';
                });
                let submitButtonX = null;
                let submitButtonY = null;
                if (submitBtn) {
                    const sr = submitBtn.getBoundingClientRect();
                    submitButtonX = (sr.left + sr.width * 0.5) / vw;
                    submitButtonY = (sr.top + sr.height * 0.5) / vh;
                }

                // Question text (prefer explicit block-title, ignore short pills like "Quiz", fallback to widest text box above answers!)
                let questionText = '';
                const explicitQ = Array.from(document.querySelectorAll(
                    '[data-functional-selector="block-title"], [data-functional-selector="question-title"], h1, h2'
                )).find(el => {
                    if (!isVisible(el)) return false;
                    const txt = (el.innerText || '').replace(/\s+/g, ' ').trim();
                    return txt.length >= 6 && txt.toLowerCase() !== 'quiz' && txt.toLowerCase() !== 'true or false';
                });
                if (explicitQ) {
                    questionText = (explicitQ.innerText || '').replace(/\s+/g, ' ').trim();
                } else if (options.length >= 2) {
                    const firstOptTop = options[0].top * vh;
                    const candidates = Array.from(document.querySelectorAll('div, p, span, h1, h2, h3')).filter(el => {
                        if (!isVisible(el) || el.closest('button')) return false;
                        const r = el.getBoundingClientRect();
                        const txt = (el.innerText || '').replace(/\s+/g, ' ').trim();
                        return r.bottom <= firstOptTop + 8 && r.width >= vw * 0.45 && txt.length >= 8 && txt.length <= 280 && txt.toLowerCase() !== 'quiz';
                    });
                    candidates.sort((a, b) => {
                        const ta = (a.innerText || '').trim().length;
                        const tb = (b.innerText || '').trim().length;
                        return tb - ta;
                    });
                    if (candidates[0]) {
                        questionText = (candidates[0].innerText || '').replace(/\s+/g, ' ').trim();
                    }
                }

                // Question counter (e.g. "3 of 10", "3 / 10", or progress segments) - ONLY visible elements!
                let questionIndex = null;
                let totalQuestions = null;
                const counterEl = Array.from(document.querySelectorAll('[data-functional-selector="question-index-counter"], [data-functional-selector="quiz-question-counter"]')).find(isVisible);
                const counterSource = (counterEl ? (counterEl.innerText + ' ') : '') + bodyText.slice(0, 260);
                const counterMatch = counterSource.match(/\b(\d{1,3})\s*(?:of|z|\/)\s*(\d{1,3})\b/i);
                if (counterMatch) {
                    const a = parseInt(counterMatch[1], 10);
                    const b = parseInt(counterMatch[2], 10);
                    if (b >= 2 && b <= 200 && a >= 1 && a <= b) {
                        questionIndex = a;
                        totalQuestions = b;
                    }
                }
                // Progress bar segments fallback (Kahoot Assignment top bar)
                if (totalQuestions === null) {
                    const progBar = Array.from(document.querySelectorAll('[data-functional-selector*="progress-bar"], [role="progressbar"]')).find(isVisible);
                    if (progBar) {
                        const segs = progBar.querySelectorAll(':scope > div');
                        if (segs.length >= 2 && segs.length <= 100) {
                            totalQuestions = segs.length;
                        }
                    }
                }

                // Media check (image / diagram inside question area)
                const hasMedia = Array.from(document.querySelectorAll('img, video')).some(el => {
                    if (!isVisible(el)) return false;
                    const r = el.getBoundingClientRect();
                    return r.width >= 90 && r.height >= 70 && r.top < vh * 0.7;
                });

                // Large canvas check (Kahoot Experiences / Robot Run / Treasure Trove / Tallest Tower / Submarine)
                const canvases = Array.from(document.querySelectorAll('canvas')).filter(c => {
                    if (!isVisible(c)) return false;
                    const r = c.getBoundingClientRect();
                    return r.width >= vw * 0.55 && r.height >= vh * 0.38;
                });
                const hasCanvas = canvases.length > 0;

                // Action buttons visible on screen
                const visibleButtons = Array.from(document.querySelectorAll('button, [role="button"]')).filter(isVisible);
                const actionButtonTexts = visibleButtons
                    .map(b => (b.innerText || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim())
                    .filter(t => t.length > 0 && t.length <= 40)
                    .slice(0, 10);

                const hasNextButton = visibleButtons.some(b => {
                    const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                    const t = (b.innerText || '').trim().toLowerCase();
                    return sel.includes('next') || t === 'next' || t === 'next question' || t === 'další' || t === 'continue' || t === 'pokračovat';
                });

                // Robot Run / Submarine Squad Boost button (explicit data-functional-selector="action-button" even with empty text!)
                const explicitActionBtn = Array.from(document.querySelectorAll('button[data-functional-selector="action-button"]')).find(isVisible);
                const boostBtn = explicitActionBtn || visibleButtons.find(b => {
                    const t = (b.innerText || '').trim().toLowerCase();
                    return t.includes('hold') || t.includes('boost') || t.includes('boosten') || t.includes('podrž') || t.includes('drop');
                });
                const hasBoostHoldButton = !!boostBtn;
                let boostButtonX = null;
                let boostButtonY = null;
                if (boostBtn) {
                    const br = boostBtn.getBoundingClientRect();
                    boostButtonX = (br.left + br.width * 0.5) / vw;
                    boostButtonY = (br.top + br.height * 0.5) / vh;
                }

                // Robot Run check-mark inventory count (correct-answers-count-1/2/3)
                const correctInvCount = document.querySelectorAll('[data-functional-selector^="correct-answers-count-"]').length;
                const hasCheckMarkInventory = !!document.querySelector('[data-functional-selector="check-mark-inventory"]');

                // Feedback outcome detection (multilingual EN/CZ/SK/DE + Robot Run answer-result ONLY when buttons disabled or off question screen!)
                let feedbackResult = 'UNKNOWN';
                const revealedCorrectTexts = [];
                const answerResultEl = Array.from(document.querySelectorAll('[data-functional-selector="answer-result"]')).find(isVisible);
                const answerResultText = answerResultEl ? (answerResultEl.innerText || '').trim().toLowerCase() : '';
                const correctEl = Array.from(document.querySelectorAll('[data-functional-selector="correct-answer-result"]')).find(isVisible);
                const incorrectEl = Array.from(document.querySelectorAll('[data-functional-selector="incorrect-answer-result"]')).find(isVisible);

                if (hasDisabledAnswerButtons && answerResultText) {
                    if (/\b(richtig|correct|správně|správne)\b/i.test(answerResultText)) {
                        feedbackResult = 'CORRECT';
                    } else if (/\b(falsch|incorrect|nesprávně|nesprávne|špatně|wrong)\b/i.test(answerResultText)) {
                        feedbackResult = 'WRONG';
                    }
                } else if (hasDisabledAnswerButtons) {
                    const headText = lowerBody.slice(0, 260);
                    if (incorrectEl || /\b(incorrect|nesprávně|nesprávne|špatně|falsch|wrong)\b/i.test(headText)) {
                        feedbackResult = 'WRONG';
                    } else if (correctEl || /\b(correct|správně|správne|richtig)\b/i.test(headText)) {
                        feedbackResult = 'CORRECT';
                    }
                } else if (options.length === 0) {
                    const headText = lowerBody.slice(0, 260);
                    const hasWrongWord = /\b(incorrect|nesprávně|nesprávne|špatně|falsch|leider|wrong|time'?s up|zeit abgelaufen|čas vypršel|almost|better luck|daneben)\b/i.test(headText);
                    const hasCorrectWord = /\b(correct|správně|správne|richtig|genau|gut gemacht|brilliant|awesome|great job|answer streak|serie|\+\s*\d{2,4})\b/i.test(headText);
                    if (incorrectEl || hasWrongWord) {
                        feedbackResult = 'WRONG';
                    } else if (correctEl || hasCorrectWord) {
                        feedbackResult = 'CORRECT';
                    } else if (!hasCanvas && !hasBoostHoldButton) {
                        const bgCheckNodes = [document.body, document.querySelector('main'), document.querySelector('#root > div')].filter(Boolean);
                        for (const node of bgCheckNodes) {
                            const bg = window.getComputedStyle(node).backgroundColor || '';
                            const m = bg.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/);
                            if (m) {
                                const r = parseInt(m[1], 10), g = parseInt(m[2], 10), b = parseInt(m[3], 10);
                                if (g > 120 && g > r + 45 && g > b + 35) { feedbackResult = 'CORRECT'; break; }
                                if (r > 165 && r > g + 75 && r > b + 45) { feedbackResult = 'WRONG'; break; }
                            }
                        }
                    }
                }

                // Na obrazovce vyhodnocení (Incorrect) Kahoot zvýrazní skutečnou správnou dlaždici zeleně / fajfkou — přečti ji pro okamžité učení!
                if (hasDisabledAnswerButtons && (feedbackResult === 'WRONG' || feedbackResult === 'CORRECT')) {
                    const explicitCorrect = [];
                    const brightGreenTiles = [];
                    let dimmedOrNonStandardCount = 0;
                    for (const el of allAnswerEls) {
                        const txt = (el.innerText || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
                        if (!txt) continue;
                        const st = window.getComputedStyle(el);
                        const op = parseFloat(st.opacity || '1');
                        const bg = st.backgroundColor || '';
                        const m = bg.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/);
                        const r = m ? parseInt(m[1], 10) : 0;
                        const g = m ? parseInt(m[2], 10) : 0;
                        const b = m ? parseInt(m[3], 10) : 0;
                        const isGreenBg = g > 115 && g > r + 30 && g > b + 20;
                        const isGreyishOrRed = (Math.abs(r - g) < 25 && Math.abs(g - b) < 25) || (r > 155 && r > g + 55);
                        if (op < 0.85 || isGreyishOrRed) dimmedOrNonStandardCount++;

                        const hasCorrectMarker = !!el.querySelector('[data-functional-selector*="correct"], [aria-label*="correct" i], [aria-label*="richtig" i], [data-testid*="correct"]');
                        if (hasCorrectMarker) {
                            explicitCorrect.push(txt);
                        } else if (isGreenBg && op >= 0.90) {
                            brightGreenTiles.push(txt);
                        }
                    }
                    if (explicitCorrect.length > 0) {
                        for (const t of explicitCorrect) revealedCorrectTexts.push(t);
                    } else if (brightGreenTiles.length >= 1 && dimmedOrNonStandardCount >= Math.max(1, allAnswerEls.length - brightGreenTiles.length)) {
                        for (const t of brightGreenTiles) revealedCorrectTexts.push(t);
                    }
                }

                // Mode hint detection (including real Kahoot /walking & theme-wrapper-walking!)
                let detectedModeHint = 'AUTO';
                const isWalkingPage = url.includes('/walking') || !!document.querySelector('[data-functional-selector="walking-page"], [data-functional-selector="theme-wrapper-walking"]');
                if (isWalkingPage || /robot\s*run|roboter-?rennen|safe\s*zone|laser|escape\s*the\s*robot|zelené\s*pole|zum\s*boosten\s*halten/i.test(lowerBody)) {
                    detectedModeHint = 'ROBOT_RUN_SAFE_ZONE';
                } else if (/treasure\s*trove|schatztruhe|catch\s*treasure|poklad/i.test(lowerBody)) {
                    detectedModeHint = 'TREASURE_TROVE';
                } else if (/tallest\s*tower|höchster\s*turm|stack|power-?up|věž/i.test(lowerBody)) {
                    detectedModeHint = 'TALLEST_TOWER';
                } else if (/submarine|u-boot|ponork|hold\s*to\s*boost/i.test(lowerBody)) {
                    detectedModeHint = 'SUBMARINE_SQUAD';
                } else if (/color\s*kingdom|königreich\s*der\s*farben|lost\s*pyramid|verlorene\s*pyramide|chill\s*art|coole\s*kunst/i.test(lowerBody)) {
                    detectedModeHint = 'COLOR_KINGDOMS';
                }

                const isResultsPage = url.includes('/ranking') || !!document.querySelector('[data-functional-selector="results-page"], [data-functional-selector="podium-avatar"], [data-functional-selector="ranking-text"]');
                const isLookUpScreen = /\b(schau mal hoch|look up|podívej se nahoru|get ready|loading|připrav se|načítání)\b/i.test(lowerBody);

                // Phase classification (strict priority order verified on live Kahoot Robot Run!)
                let phase = 'UNKNOWN';
                if (hasCookie) {
                    phase = 'COOKIE_CONSENT';
                } else if (pinInput && isVisible(pinInput)) {
                    phase = 'ENTER_PIN';
                } else if (nickInput && isVisible(nickInput)) {
                    phase = 'ENTER_NICKNAME';
                } else if (spinBtn && isVisible(spinBtn)) {
                    phase = 'SPIN_NICKNAME';
                } else if (isResultsPage || /podium|final\s*score|assignment\s*completed|play\s*again|1st\s*place|konec\s*hry|výsledky\s*hry|ergebnisse/i.test(lowerBody)) {
                    phase = 'PODIUM';
                } else if (options.length >= 2 || hasTypeAnswer) {
                    phase = 'QUESTION_ACTIVE';
                } else if (hasDisabledAnswerButtons || feedbackResult !== 'UNKNOWN') {
                    phase = 'FEEDBACK';
                } else if (/scoreboard|leaderboard|žebříček/i.test(lowerBody)) {
                    phase = 'SCOREBOARD';
                } else if (/how\s*confident|jak\s*si\s*jsi\s*jist|confidence/i.test(lowerBody)) {
                    phase = 'CONFIDENCE_PROMPT';
                } else if (hasBoostHoldButton || hasCanvas) {
                    phase = 'MINIGAME_ARENA';
                } else if (url.includes('/instructions') || /you're in|see your nickname|waiting for|čekání na|jste ve hře|du bist drin/i.test(lowerBody)) {
                    phase = 'LOBBY';
                } else if (isLookUpScreen) {
                    phase = 'QUESTION_LOADING';
                }

                let questionType = 'QUIZ';
                const hasCheckboxLabels = allAnswerEls.some(el => el.tagName.toLowerCase() === 'label');
                if (hasTypeAnswer) {
                    questionType = 'TYPE_ANSWER';
                } else if (options.length === 2) {
                    questionType = 'TRUE_FALSE';
                } else if (submitBtn || hasCheckboxLabels) {
                    questionType = 'MULTI_SELECT';
                }

                return JSON.stringify({
                    url: url,
                    phase: phase,
                    detectedModeHint: detectedModeHint,
                    questionType: questionType,
                    questionText: questionText.slice(0, 400),
                    questionIndex: questionIndex,
                    totalQuestions: totalQuestions,
                    options: options,
                    hasMedia: hasMedia,
                    hasSubmitButton: !!submitBtn,
                    submitButtonX: submitButtonX,
                    submitButtonY: submitButtonY,
                    feedbackResult: feedbackResult,
                    revealedCorrectTexts: revealedCorrectTexts,
                    correctInventoryCount: hasCheckMarkInventory ? correctInvCount : null,
                    hasNextButton: hasNextButton,
                    hasCanvas: hasCanvas,
                    hasBoostHoldButton: hasBoostHoldButton,
                    boostButtonX: boostButtonX,
                    boostButtonY: boostButtonY,
                    actionButtonTexts: actionButtonTexts,
                    pageTextSnippet: bodyText.slice(0, 220)
                });
            } catch (e) {
                return JSON.stringify({ phase: 'UNKNOWN', error: String(e) });
            }
        })();
    """.trimIndent()

    fun fillPinJs(pin: String): String {
        val safePin = JSONObject.quote(pin)
        return """
            (function() {
                const isVis = (el) => {
                    if (!el) return false;
                    const s = window.getComputedStyle(el);
                    if (s.display === 'none' || s.visibility === 'hidden') return false;
                    const r = el.getBoundingClientRect();
                    return r.width > 4 && r.height > 4;
                };
                const input = Array.from(document.querySelectorAll('#game-input, input[name="gameId"], [data-functional-selector="game-pin-input"], input[placeholder*="PIN" i]')).find(isVis);
                if (!input) return false;
                const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(input, $safePin);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                setTimeout(() => {
                    const btn = Array.from(document.querySelectorAll('[data-functional-selector="join-game-pin-button"]')).find(isVis)
                        || Array.from(document.querySelectorAll('button[type="submit"]')).find(isVis);
                    if (btn) btn.click();
                }, 180);
                return true;
            })();
        """.trimIndent()
    }

    fun fillNicknameJs(nickname: String): String {
        val safeNick = JSONObject.quote(nickname)
        return """
            (function() {
                const isVis = (el) => {
                    if (!el) return false;
                    const s = window.getComputedStyle(el);
                    if (s.display === 'none' || s.visibility === 'hidden') return false;
                    const r = el.getBoundingClientRect();
                    return r.width > 4 && r.height > 4;
                };
                const input = Array.from(document.querySelectorAll('#nickname, input[name="nickname"], [data-functional-selector="username-input"], input[placeholder*="nickname" i], input[placeholder*="přezdívk" i]')).find(isVis);
                if (!input) return false;
                const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(input, $safeNick);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                setTimeout(() => {
                    const btn = Array.from(document.querySelectorAll('[data-functional-selector="join-button-username"]')).find(isVis)
                        || Array.from(document.querySelectorAll('button[type="submit"]')).find(isVis);
                    if (btn) btn.click();
                }, 200);
                return true;
            })();
        """.trimIndent()
    }

    val CLICK_SPIN_NICKNAME_JS = """
        (function() {
            const spin = document.querySelector('[data-functional-selector="nickname-generator-spin-button"], button[aria-label*="spin" i]');
            if (spin) { spin.click(); }
            setTimeout(() => {
                const ok = document.querySelector('[data-functional-selector="join-button-username"], button[type="submit"]');
                if (ok) ok.click();
            }, 900);
            return true;
        })();
    """.trimIndent()

    fun clickAnswersJs(indices: List<Int>, clickSubmit: Boolean): String {
        val arr = indices.joinToString(",")
        return """
            (function() {
                const isVis = (el) => {
                    if (!el) return false;
                    const s = window.getComputedStyle(el);
                    if (s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity || '1') < 0.05) return false;
                    const r = el.getBoundingClientRect();
                    return r.width >= 16 && r.height >= 8;
                };
                const fireFullClick = (el) => {
                    const r = el.getBoundingClientRect();
                    const cx = r.left + r.width * 0.5;
                    const cy = r.top + r.height * 0.5;
                    const opts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy, button: 0, buttons: 1 };
                    try { el.focus(); } catch (e) {}
                    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (e) {}
                    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('click', opts)); } catch (e) {}
                    try {
                        const reactKey = Object.keys(el).find(k => k.startsWith('__reactProps$') || k.startsWith('__reactEventHandlers$'));
                        if (reactKey && el[reactKey] && typeof el[reactKey].onClick === 'function') {
                            el[reactKey].onClick({ preventDefault: () => {}, stopPropagation: () => {}, target: el, currentTarget: el, nativeEvent: { isTrusted: true } });
                        }
                    } catch (e) {}
                    try { el.click(); } catch (e) {}
                };
                let nodes = Array.from(document.querySelectorAll(
                    'button[data-functional-selector^="answer-"], label[data-functional-selector^="answer-"]'
                )).filter(isVis);
                if (nodes.length < 2) {
                    const vw = window.innerWidth || 1;
                    const vh = window.innerHeight || 1;
                    nodes = Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => {
                        if (!isVis(b)) return false;
                        const r = b.getBoundingClientRect();
                        return r.width >= vw * 0.22 && r.height >= 10 && r.top >= vh * 0.18 && r.bottom <= vh * 0.99;
                    });
                }
                nodes.sort((a, b) => {
                    const ra = a.getBoundingClientRect();
                    const rb = b.getBoundingClientRect();
                    if (Math.abs(ra.top - rb.top) > 6) return ra.top - rb.top;
                    return ra.left - rb.left;
                });
                const picks = [$arr];
                let clicked = 0;
                for (const idx of picks) {
                    if (nodes[idx]) {
                        fireFullClick(nodes[idx]);
                        clicked++;
                    }
                }
                if ($clickSubmit) {
                    setTimeout(() => {
                        const submit = Array.from(document.querySelectorAll('button')).find(b => {
                            if (!isVis(b)) return false;
                            const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                            const t = (b.innerText || '').trim().toLowerCase();
                            return sel.includes('submit') || t === 'submit' || t === 'senden' || t === 'abschicken' || t === 'odeslat' || t === 'potvrdit';
                        });
                        if (submit) fireFullClick(submit);
                    }, 220);
                }
                return clicked > 0;
            })();
        """.trimIndent()
    }

    fun typeAnswerJs(answerText: String): String {
        val safeAns = JSONObject.quote(answerText)
        return """
            (function() {
                const input = document.querySelector('[data-functional-selector="text-answer-input"], input[placeholder*="Type your answer" i], input[placeholder*="Napiš odpověď" i]');
                if (!input) return false;
                const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(input, $safeAns);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                setTimeout(() => {
                    const submit = Array.from(document.querySelectorAll('button')).find(b => {
                        if (b.offsetParent === null) return false;
                        const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                        const t = (b.innerText || '').trim().toLowerCase();
                        return sel.includes('submit') || t === 'submit' || t === 'odeslat';
                    });
                    if (submit) submit.click();
                }, 180);
                return true;
            })();
        """.trimIndent()
    }

    /**
     * Klikne na Next / Continue výhradně ze Scoreboardu nebo potvrzené mezibrazovky
     * (nikdy nekliká naslepo během běžící otázky).
     */
    val CLICK_NEXT_SAFE_JS = """
        (function() {
            const buttons = Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => b.offsetParent !== null);
            for (const b of buttons) {
                const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                const t = (b.innerText || '').trim().toLowerCase();
                if (sel.includes('next') || t === 'next' || t === 'next question' || t === 'další' || t === 'continue' || t === 'pokračovat') {
                    b.click();
                    return true;
                }
            }
            return false;
        })();
    """.trimIndent()

    /**
     * Klikne na kartu vylepšení / pole v režimech Tallest Tower, Color Kingdoms, Confidence, Chill Art.
     */
    val CLICK_MINIGAME_DOM_ACTION_JS = """
        (function() {
            const buttons = Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => {
                if (b.offsetParent === null) return false;
                const r = b.getBoundingClientRect();
                return r.width >= 48 && r.height >= 36;
            });
            // Prefer positive / upgrade / high confidence / claim buttons
            const priorityWords = ['high', 'vysoká', 'claim', 'collect', 'upgrade', 'drop', 'build', 'ok', 'continue', 'pokračovat', 'next'];
            for (const w of priorityWords) {
                const hit = buttons.find(b => (b.innerText || '').toLowerCase().includes(w));
                if (hit) {
                    hit.click();
                    return (hit.innerText || 'action').trim();
                }
            }
            if (buttons.length > 0 && buttons.length <= 6) {
                const pick = buttons[Math.floor(Math.random() * buttons.length)];
                pick.click();
                return (pick.innerText || 'tile').trim();
            }
            return '';
        })();
    """.trimIndent()

    /**
     * Odešle směrové klávesy (Arrow + WASD) pro HTML5/Canvas arény, které poslouchají klávesnici.
     */
    fun dispatchMovementKeysJs(dx: Float, dy: Float): String {
        val left = dx < -0.18f
        val right = dx > 0.18f
        val up = dy < -0.18f
        val down = dy > 0.18f
        return """
            (function() {
                const target = document.querySelector('canvas') || document.activeElement || document.body;
                const send = (key, code, pressed) => {
                    const ev = new KeyboardEvent(pressed ? 'keydown' : 'keyup', {
                        key: key, code: code, bubbles: true, cancelable: true
                    });
                    window.dispatchEvent(ev);
                    document.dispatchEvent(ev);
                    if (target) target.dispatchEvent(ev);
                };
                send('ArrowLeft', 'ArrowLeft', $left);
                send('a', 'KeyA', $left);
                send('ArrowRight', 'ArrowRight', $right);
                send('d', 'KeyD', $right);
                send('ArrowUp', 'ArrowUp', $up);
                send('w', 'KeyW', $up);
                send('ArrowDown', 'ArrowDown', $down);
                send('s', 'KeyS', $down);
            })();
        """.trimIndent()
    }

    /**
     * Vývojářský DOM export: vrátí kompletní přehled data-functional-selector prvků,
     * vstupů, tlačítek a canvasů na aktuální obrazovce Kahootu pro snadné ladění nových módů.
     */
    val EXPORT_DOM_DIAGNOSTIC_JS = """
        (function() {
            try {
                const isVis = (el) => {
                    if (!el) return false;
                    const s = window.getComputedStyle(el);
                    if (s.display === 'none' || s.visibility === 'hidden') return false;
                    const r = el.getBoundingClientRect();
                    return r.width > 2 && r.height > 2;
                };
                const selectors = Array.from(document.querySelectorAll('[data-functional-selector]'))
                    .filter(isVis)
                    .slice(0, 40)
                    .map(el => ({
                        tag: el.tagName.toLowerCase(),
                        sel: el.getAttribute('data-functional-selector'),
                        text: (el.innerText || el.getAttribute('placeholder') || '').replace(/\s+/g, ' ').trim().slice(0, 60)
                    }));
                const inputs = Array.from(document.querySelectorAll('input, textarea'))
                    .filter(isVis)
                    .slice(0, 12)
                    .map(el => ({
                        id: el.id || '',
                        name: el.name || '',
                        type: el.type || '',
                        placeholder: el.placeholder || '',
                        sel: el.getAttribute('data-functional-selector') || ''
                    }));
                const buttons = Array.from(document.querySelectorAll('button, [role="button"]'))
                    .filter(isVis)
                    .slice(0, 20)
                    .map(el => ({
                        id: el.id || '',
                        sel: el.getAttribute('data-functional-selector') || '',
                        text: (el.innerText || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 50)
                    }));
                const canvases = Array.from(document.querySelectorAll('canvas'))
                    .filter(isVis)
                    .map(c => {
                        const r = c.getBoundingClientRect();
                        return { w: Math.round(r.width), h: Math.round(r.height), id: c.id || '' };
                    });
                return JSON.stringify({
                    url: window.location.href,
                    title: document.title,
                    viewport: { w: window.innerWidth, h: window.innerHeight },
                    selectors: selectors,
                    inputs: inputs,
                    buttons: buttons,
                    canvases: canvases,
                    bodySample: (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 320)
                }, null, 2);
            } catch (e) {
                return JSON.stringify({ error: String(e) });
            }
        })();
    """.trimIndent()

    /**
     * Záložní zachycení HTML5 <canvas> přímo z JS (funguje i při úplné minimalizaci na pozadí,
     * kdy Android PixelCopy nemá aktivní okno).
     */
    val CAPTURE_CANVAS_DATA_URL_JS = """
        (function() {
            try {
                const canvases = Array.from(document.querySelectorAll('canvas')).filter(c => c.width > 40 && c.height > 40);
                if (canvases.length === 0) return 'null';
                canvases.sort((a, b) => (b.width * b.height) - (a.width * a.height));
                const src = canvases[0];
                const tmp = document.createElement('canvas');
                const scale = Math.min(1, 180 / Math.max(1, src.width));
                tmp.width = Math.max(16, Math.round(src.width * scale));
                tmp.height = Math.max(16, Math.round(src.height * scale));
                const ctx = tmp.getContext('2d');
                ctx.drawImage(src, 0, 0, tmp.width, tmp.height);
                return tmp.toDataURL('image/jpeg', 0.65);
            } catch (e) {
                return 'null';
            }
        })();
    """.trimIndent()
}

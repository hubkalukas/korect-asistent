package cz.korectasistent.app.engine

import org.json.JSONObject

/**
 * JavaScript skripty spouštěné uvnitř Kahoot WebView:
 * - Automatické odklikávání cookies / GDPR bannerů
 * - Kompletní inspekce DOM fáze hry (PIN, přezdívka, otázka, počet otázek N, Feedback, Scoreboard, Minihra)
 * - Bezpečné React-kompatibilní zadávání PINu, přezdívky a klikání na odpovědi
 */
object KahootDomScripts {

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

                // 3. Answer buttons (deduplicated & sorted visually top-to-bottom, left-to-right)
                const dedupeAndSortButtons = (list) => {
                    const out = [];
                    for (const el of list) {
                        if (!isVisible(el)) continue;
                        const r = el.getBoundingClientRect();
                        if (r.width < 40 || r.height < 32) continue;
                        const dup = out.some(prev => {
                            const pr = prev.getBoundingClientRect();
                            return Math.abs(pr.left - r.left) < 12 && Math.abs(pr.top - r.top) < 12;
                        });
                        if (!dup) out.push(el);
                    }
                    out.sort((a, b) => {
                        const ra = a.getBoundingClientRect();
                        const rb = b.getBoundingClientRect();
                        if (Math.abs(ra.top - rb.top) > 24) return ra.top - rb.top;
                        return ra.left - rb.left;
                    });
                    return out;
                };

                let answerNodes = dedupeAndSortButtons(Array.from(document.querySelectorAll(
                    '[data-functional-selector^="answer-"], [data-functional-selector^="question-choice-"], button[data-functional-selector*="choice"]'
                )));

                // Fallback: Kahoot 2x2 colored tiles if data-functional-selector changed or only matched partially
                if (answerNodes.length < 2) {
                    const candidateButtons = dedupeAndSortButtons(Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => {
                        if (!isVisible(b)) return false;
                        const r = b.getBoundingClientRect();
                        return r.width >= vw * 0.30 && r.height >= 42 && r.top >= vh * 0.25 && r.bottom <= vh * 0.96;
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

                // Submit button (for multi-select / type answer)
                const submitBtn = Array.from(document.querySelectorAll('button')).find(b => {
                    if (!isVisible(b)) return false;
                    const sel = (b.getAttribute('data-functional-selector') || '').toLowerCase();
                    const t = (b.innerText || '').trim().toLowerCase();
                    return sel.includes('submit') || t === 'submit' || t === 'odeslat' || t === 'potvrdit';
                });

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

                const boostBtn = visibleButtons.find(b => {
                    const t = (b.innerText || '').trim().toLowerCase();
                    return t.includes('hold') || t.includes('boost') || t.includes('podrž') || t.includes('tap') || t.includes('drop');
                });
                const hasBoostHoldButton = !!boostBtn;
                let boostButtonX = null;
                let boostButtonY = null;
                if (boostBtn) {
                    const br = boostBtn.getBoundingClientRect();
                    boostButtonX = (br.left + br.width * 0.5) / vw;
                    boostButtonY = (br.top + br.height * 0.5) / vh;
                }

                // Feedback outcome detection (multilingual: EN/CZ/SK/DE + background color check!)
                let feedbackResult = 'UNKNOWN';
                const correctEl = Array.from(document.querySelectorAll('[data-functional-selector="correct-answer-result"], [data-functional-selector*="correct"]')).find(isVisible);
                const incorrectEl = Array.from(document.querySelectorAll('[data-functional-selector="incorrect-answer-result"], [data-functional-selector*="incorrect"]')).find(isVisible);
                const headText = lowerBody.slice(0, 260);
                const hasWrongWord = /\b(incorrect|nesprávně|nesprávne|špatně|falsch|leider|wrong|time'?s up|zeit abgelaufen|čas vypršel|almost|better luck|daneben)\b/i.test(headText);
                const hasCorrectWord = /\b(correct|správně|správne|richtig|genau|gut gemacht|brilliant|awesome|great job|answer streak|serie|\+\s*\d{2,4})\b/i.test(headText);

                if (incorrectEl || hasWrongWord) {
                    feedbackResult = 'WRONG';
                } else if (correctEl || hasCorrectWord) {
                    feedbackResult = 'CORRECT';
                } else if (options.length === 0 && !hasCanvas) {
                    // Záložní detekce celoobrazovkového zeleného / červeného pozadí zpětné vazby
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

                // Mode hint detection
                let detectedModeHint = 'AUTO';
                if (/robot\s*run|safe\s*zone|laser|escape\s*the\s*robot|zelené\s*pole/i.test(lowerBody)) {
                    detectedModeHint = 'ROBOT_RUN_SAFE_ZONE';
                } else if (/treasure\s*trove|catch\s*treasure|poklad/i.test(lowerBody)) {
                    detectedModeHint = 'TREASURE_TROVE';
                } else if (/tallest\s*tower|stack|power-?up|věž/i.test(lowerBody)) {
                    detectedModeHint = 'TALLEST_TOWER';
                } else if (/submarine|ponork|hold\s*to\s*boost/i.test(lowerBody)) {
                    detectedModeHint = 'SUBMARINE_SQUAD';
                } else if (/color\s*kingdom|lost\s*pyramid|chill\s*art|territory|kingdom/i.test(lowerBody)) {
                    detectedModeHint = 'COLOR_KINGDOMS';
                }

                // Phase classification (strict priority order!)
                let phase = 'UNKNOWN';
                if (hasCookie) {
                    phase = 'COOKIE_CONSENT';
                } else if (pinInput && isVisible(pinInput)) {
                    phase = 'ENTER_PIN';
                } else if (nickInput && isVisible(nickInput)) {
                    phase = 'ENTER_NICKNAME';
                } else if (spinBtn && isVisible(spinBtn)) {
                    phase = 'SPIN_NICKNAME';
                } else if (options.length >= 2 || hasTypeAnswer) {
                    phase = 'QUESTION_ACTIVE';
                } else if (/podium|final\s*score|assignment\s*completed|play\s*again|1st\s*place|konec\s*hry|výsledky\s*hry/i.test(lowerBody)) {
                    phase = 'PODIUM';
                } else if (/scoreboard|leaderboard|žebříček/i.test(lowerBody)) {
                    phase = 'SCOREBOARD';
                } else if (feedbackResult !== 'UNKNOWN') {
                    phase = 'FEEDBACK';
                } else if (/how\s*confident|jak\s*si\s*jsi\s*jist|confidence/i.test(lowerBody)) {
                    phase = 'CONFIDENCE_PROMPT';
                } else if (hasCanvas || detectedModeHint !== 'AUTO') {
                    phase = 'MINIGAME_ARENA';
                } else if (/you're in|see your nickname|waiting for|čekání na|jste ve hře/i.test(lowerBody)) {
                    phase = 'LOBBY';
                } else if (/get ready|loading|připrav se|načítání/i.test(lowerBody)) {
                    phase = 'QUESTION_LOADING';
                }

                let questionType = 'QUIZ';
                if (hasTypeAnswer) {
                    questionType = 'TYPE_ANSWER';
                } else if (options.length === 2) {
                    questionType = 'TRUE_FALSE';
                } else if (submitBtn && options.length >= 3) {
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
                    feedbackResult: feedbackResult,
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
                    return r.width > 40 && r.height > 32;
                };
                const fireFullClick = (el) => {
                    const r = el.getBoundingClientRect();
                    const cx = r.left + r.width * 0.5;
                    const cy = r.top + r.height * 0.5;
                    const opts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy, button: 0, buttons: 1 };
                    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (e) {}
                    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (e) {}
                    try { el.dispatchEvent(new MouseEvent('click', opts)); } catch (e) {}
                    try { el.click(); } catch (e) {}
                };
                let nodes = Array.from(document.querySelectorAll(
                    '[data-functional-selector^="answer-"], [data-functional-selector^="question-choice-"], button[data-functional-selector*="choice"]'
                )).filter(isVis);
                if (nodes.length < 2) {
                    const vw = window.innerWidth || 1;
                    const vh = window.innerHeight || 1;
                    nodes = Array.from(document.querySelectorAll('button, [role="button"]')).filter(b => {
                        if (!isVis(b)) return false;
                        const r = b.getBoundingClientRect();
                        return r.width >= vw * 0.30 && r.height >= 42 && r.top >= vh * 0.25 && r.bottom <= vh * 0.96;
                    });
                }
                nodes.sort((a, b) => {
                    const ra = a.getBoundingClientRect();
                    const rb = b.getBoundingClientRect();
                    if (Math.abs(ra.top - rb.top) > 24) return ra.top - rb.top;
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
                            return sel.includes('submit') || t === 'submit' || t === 'odeslat' || t === 'potvrdit';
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

    /**
     * Pouze pro vestavěný offline testovací harness (file:///android_asset/kahoot_test_suite.html).
     * Umožní plný end-to-end test WebView + AccuracyPlanneru + CV arény i bez API klíče.
     */
    val READ_LOCAL_HARNESS_KEY_JS = """
        (function() {
            try {
                if (!window.location.href.startsWith('file:///android_asset/kahoot_test_suite.html')) return 'null';
                const list = window.__TEST_HARNESS_ANSWERS__;
                const title = (document.getElementById('q-title') || {}).textContent || '';
                const hit = (list || []).find(q => q.text === title);
                if (!hit) return 'null';
                return JSON.stringify({
                    correctIndices: hit.correct || [],
                    typedAnswer: hit.answer || null,
                    optionCount: (hit.options || []).length
                });
            } catch (e) {
                return 'null';
            }
        })();
    """.trimIndent()
}

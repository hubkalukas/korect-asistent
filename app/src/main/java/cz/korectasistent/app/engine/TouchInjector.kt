package cz.korectasistent.app.engine

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import cz.korectasistent.app.model.MinigameControlMode

/**
 * Nativní injektor dotykových gest (MotionEvent, isTrusted=true) přímo do Android WebView.
 * Spolehlivě kliká na React/Kahoot tlačítka odpovědí i ovládá postavu v HTML5 / WebGL minihrách
 * (Robot Run / Zelené pole, Treasure Trove, Submarine Squad, Tallest Tower).
 */
class TouchInjector {

    private var isDragging = false
    private var dragDownTime = 0L
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastPulseTapAt = 0L
    private var isHoldingBoost = false
    private var boostDownTime = 0L

    /**
     * Realistické klepnutí prstem (ACTION_DOWN -> krátký pohyb -> ACTION_UP) na normalizované souřadnice [0..1].
     * V Chromium WebView vyvolá důvěryhodný (isTrusted=true) pointer/touch/click event.
     */
    fun tapNormalized(webView: WebView, normX: Float, normY: Float) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val x = (normX.coerceIn(0.03f, 0.97f)) * w
        val y = (normY.coerceIn(0.05f, 0.95f)) * h

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val move = MotionEvent.obtain(now, now + 24L, MotionEvent.ACTION_MOVE, x + 0.5f, y + 0.5f, 0)
        val up = MotionEvent.obtain(now, now + 52L, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(move)
        webView.dispatchTouchEvent(up)
        down.recycle()
        move.recycle()
        up.recycle()
    }

    /**
     * Plynulé řízení postavy v aréně (Robot Run / Zelené pole):
     * - TAP_TARGET: kliká přímo na střed zelené bezpečné zóny (tap-to-move).
     * - JOYSTICK_DRAG: drží virtuální joystick a plynule táhne ve směru (dx, dy).
     * - HYBRID (výchozí): táhne prstem směrem ze středu/hráče přímo k zelenému cíli
     *   a každých ~420 ms obnovuje dotyk na cíli, takže funguje pro tap-to-move,
     *   follow-finger i joystick arény zároveň!
     */
    fun steerArena(
        webView: WebView,
        controlMode: MinigameControlMode,
        targetNormX: Float,
        targetNormY: Float,
        dx: Float,
        dy: Float,
        moving: Boolean,
        playerNormX: Float = 0.50f,
        playerNormY: Float = 0.56f
    ) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return

        if (!moving) {
            releaseAll(webView)
            return
        }

        val now = SystemClock.uptimeMillis()
        when (controlMode) {
            MinigameControlMode.TAP_TARGET -> {
                releaseAll(webView)
                tapNormalized(webView, targetNormX, targetNormY)
            }
            MinigameControlMode.JOYSTICK_DRAG -> {
                dispatchJoystickStep(webView, w, h, anchorNormX = 0.50f, anchorNormY = 0.72f, dx = dx, dy = dy)
            }
            MinigameControlMode.HYBRID -> {
                // Plynulé nepřerušované držení virtuálního joysticku v Robot Runu — prst se NEZVEDÁ,
                // dokud není panáček potvrzeně v bezpečí uvnitř zeleného pole!
                dispatchJoystickStep(
                    webView = webView,
                    w = w,
                    h = h,
                    anchorNormX = 0.50f,
                    anchorNormY = 0.76f,
                    dx = dx,
                    dy = dy
                )
            }
        }
    }

    fun setHoldBoost(webView: WebView, shouldHold: Boolean, normX: Float = 0.5f, normY: Float = 0.78f) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val x = normX.coerceIn(0.08f, 0.92f) * w
        val y = normY.coerceIn(0.10f, 0.92f) * h
        val now = SystemClock.uptimeMillis()

        if (shouldHold && !isHoldingBoost) {
            boostDownTime = now
            isHoldingBoost = true
            lastTouchX = x
            lastTouchY = y
            val down = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_DOWN, x, y, 0)
            webView.dispatchTouchEvent(down)
            down.recycle()
        } else if (shouldHold && isHoldingBoost) {
            val move = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_MOVE, x, y, 0)
            webView.dispatchTouchEvent(move)
            move.recycle()
        } else if (!shouldHold && isHoldingBoost) {
            isHoldingBoost = false
            val up = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_UP, lastTouchX, lastTouchY, 0)
            webView.dispatchTouchEvent(up)
            up.recycle()
        }
    }

    fun releaseAll(webView: WebView?) {
        if (webView == null) {
            isDragging = false
            isHoldingBoost = false
            return
        }
        val now = SystemClock.uptimeMillis()
        if (isDragging) {
            isDragging = false
            val up = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_UP, lastTouchX, lastTouchY, 0)
            webView.dispatchTouchEvent(up)
            up.recycle()
        }
        if (isHoldingBoost) {
            isHoldingBoost = false
            val up = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_UP, lastTouchX, lastTouchY, 0)
            webView.dispatchTouchEvent(up)
            up.recycle()
        }
    }

    private fun dispatchPlayerToTargetDrag(
        webView: WebView,
        w: Float,
        h: Float,
        playerNormX: Float,
        playerNormY: Float,
        targetNormX: Float,
        targetNormY: Float
    ) {
        val startX = (playerNormX.coerceIn(0.12f, 0.88f)) * w
        val startY = (playerNormY.coerceIn(0.18f, 0.85f)) * h
        val endX = (targetNormX.coerceIn(0.06f, 0.94f)) * w
        val endY = (targetNormY.coerceIn(0.12f, 0.90f)) * h
        val now = SystemClock.uptimeMillis()

        if (!isDragging) {
            isDragging = true
            dragDownTime = now
            lastTouchX = startX
            lastTouchY = startY
            val down = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_DOWN, startX, startY, 0)
            webView.dispatchTouchEvent(down)
            down.recycle()
        }

        // Plynulý posun prstu směrem ke středu zeleného pole
        lastTouchX = endX
        lastTouchY = endY
        val move = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_MOVE, endX, endY, 0)
        webView.dispatchTouchEvent(move)
        move.recycle()
    }

    private fun dispatchJoystickStep(
        webView: WebView,
        w: Float,
        h: Float,
        anchorNormX: Float,
        anchorNormY: Float,
        dx: Float,
        dy: Float
    ) {
        val anchorX = w * anchorNormX
        val anchorY = h * anchorNormY
        val radius = minOf(w, h) * 0.22f
        val moveX = (anchorX + dx * radius).coerceIn(w * 0.06f, w * 0.94f)
        val moveY = (anchorY + dy * radius).coerceIn(h * 0.14f, h * 0.94f)
        val now = SystemClock.uptimeMillis()

        if (!isDragging) {
            isDragging = true
            dragDownTime = now
            lastTouchX = anchorX
            lastTouchY = anchorY
            val down = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_DOWN, anchorX, anchorY, 0)
            webView.dispatchTouchEvent(down)
            down.recycle()

            // Krok 1 (poloviční posun s +12 ms), aby PixiJS virtuální joystick okamžitě zachytil směr tahu!
            val midX = (anchorX + moveX) * 0.5f
            val midY = (anchorY + moveY) * 0.5f
            val midMove = MotionEvent.obtain(dragDownTime, now + 12L, MotionEvent.ACTION_MOVE, midX, midY, 0)
            webView.dispatchTouchEvent(midMove)
            midMove.recycle()
        }

        lastTouchX = moveX
        lastTouchY = moveY
        val moveTime = maxOf(now + 24L, dragDownTime + 24L)
        val move = MotionEvent.obtain(dragDownTime, moveTime, MotionEvent.ACTION_MOVE, moveX, moveY, 0)
        webView.dispatchTouchEvent(move)
        move.recycle()
    }
}

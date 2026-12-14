package cz.korectasistent.app.engine

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import cz.korectasistent.app.model.MinigameControlMode

/**
 * Nativní injektor dotykových gest (MotionEvent) přímo do Android WebView.
 * Díky tomu funguje i v HTML5 / WebGL / Phaser / PixiJS minihrách (Robot Run, Treasure Trove,
 * Submarine Squad, Tallest Tower), které ignorují syntetické JS click() události.
 */
class TouchInjector {

    private var isDragging = false
    private var dragDownTime = 0L
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isHoldingBoost = false
    private var boostDownTime = 0L

    fun tapNormalized(webView: WebView, normX: Float, normY: Float) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val x = (normX.coerceIn(0.03f, 0.97f)) * w
        val y = (normY.coerceIn(0.05f, 0.95f)) * h

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 45L, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    /**
     * Plynulé řízení v aréně (Robot Run / Zelené pole):
     * - JOYSTICK_DRAG: drží prst na virtuálním joysticku / středovém bodu a táhne ve směru (dx, dy).
     * - TAP_TARGET: kliká přímo na zjištěný bezpečný zelený cíl (targetX, targetY).
     * - HYBRID: drží plynulý tah směrem k zelené zóně a při skokové změně cíle tapne.
     */
    fun steerArena(
        webView: WebView,
        controlMode: MinigameControlMode,
        targetNormX: Float,
        targetNormY: Float,
        dx: Float,
        dy: Float,
        moving: Boolean
    ) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return

        if (!moving) {
            releaseAll(webView)
            return
        }

        when (controlMode) {
            MinigameControlMode.TAP_TARGET -> {
                releaseAll(webView)
                tapNormalized(webView, targetNormX, targetNormY)
            }
            MinigameControlMode.JOYSTICK_DRAG -> {
                dispatchJoystickStep(webView, w, h, dx, dy)
            }
            MinigameControlMode.HYBRID -> {
                // Plynulé tažení směrem do zóny (funguje na virtuální joysticky i drag-to-move)
                // a při začátku přesunu zároveň jemný tap na cíl
                if (!isDragging) {
                    tapNormalized(webView, targetNormX, targetNormY)
                }
                dispatchJoystickStep(webView, w, h, dx, dy)
            }
        }
    }

    fun setHoldBoost(webView: WebView, shouldHold: Boolean, normX: Float = 0.5f, normY: Float = 0.78f) {
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val x = normX.coerceIn(0.1f, 0.9f) * w
        val y = normY.coerceIn(0.1f, 0.9f) * h
        val now = SystemClock.uptimeMillis()

        if (shouldHold && !isHoldingBoost) {
            boostDownTime = now
            isHoldingBoost = true
            val down = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_DOWN, x, y, 0)
            webView.dispatchTouchEvent(down)
            down.recycle()
        } else if (!shouldHold && isHoldingBoost) {
            isHoldingBoost = false
            val up = MotionEvent.obtain(boostDownTime, now, MotionEvent.ACTION_UP, x, y, 0)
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

    private fun dispatchJoystickStep(webView: WebView, w: Float, h: Float, dx: Float, dy: Float) {
        val anchorX = w * 0.50f
        val anchorY = h * 0.72f
        val radius = minOf(w, h) * 0.18f
        val moveX = (anchorX + dx * radius).coerceIn(w * 0.08f, w * 0.92f)
        val moveY = (anchorY + dy * radius).coerceIn(h * 0.15f, h * 0.92f)
        val now = SystemClock.uptimeMillis()

        if (!isDragging) {
            isDragging = true
            dragDownTime = now
            lastTouchX = anchorX
            lastTouchY = anchorY
            val down = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_DOWN, anchorX, anchorY, 0)
            webView.dispatchTouchEvent(down)
            down.recycle()
        }

        lastTouchX = moveX
        lastTouchY = moveY
        val move = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_MOVE, moveX, moveY, 0)
        webView.dispatchTouchEvent(move)
        move.recycle()
    }
}

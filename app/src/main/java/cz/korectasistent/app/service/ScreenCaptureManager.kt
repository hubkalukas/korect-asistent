package cz.korectasistent.app.service

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Správce snímání obrazovky přes Android MediaProjection (sloučeno z cerect asstent 2).
 * Automaticky se přizpůsobuje rotaci displeje (Portrait i Landscape) bez černých či oříznutých snímků.
 */
class ScreenCaptureManager(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaProjection: MediaProjection? = null
    private var mediaProjectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var currentWidth: Int = 0
    private var currentHeight: Int = 0
    private var currentDensityDpi: Int = 0

    fun initialize(resultCode: Int, data: Intent, width: Int, height: Int, densityDpi: Int): Boolean {
        return try {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, data)
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    super.onStop()
                    release()
                }
            }
            mediaProjectionCallback = callback
            mediaProjection?.registerCallback(callback, handler)
            recreateVirtualDisplay(width, height, densityDpi)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Chyba při inicializaci MediaProjection", e)
            false
        }
    }

    /**
     * Pokud uživatel otočil telefon (Portrait <-> Landscape), přestaví VirtualDisplay a ImageReader
     * na nové rozměry displeje.
     */
    @Synchronized
    fun ensureCurrentOrientation(): Boolean {
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels.coerceAtLeast(1)
        val h = metrics.heightPixels.coerceAtLeast(1)
        val dpi = metrics.densityDpi.coerceAtLeast(160)
        if (w == currentWidth && h == currentHeight && imageReader != null && virtualDisplay != null) {
            return true
        }
        if (mediaProjection == null) return false
        return recreateVirtualDisplay(w, h, dpi)
    }

    private fun recreateVirtualDisplay(width: Int, height: Int, densityDpi: Int): Boolean {
        val mp = mediaProjection ?: return false
        return try {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null

            val safeW = if (width > 0) width else 1080
            val safeH = if (height > 0) height else 1920
            val safeDpi = if (densityDpi > 0) densityDpi else 400
            currentWidth = safeW
            currentHeight = safeH
            currentDensityDpi = safeDpi

            val reader = ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            virtualDisplay = mp.createVirtualDisplay(
                VIRTUAL_DISPLAY_NAME,
                safeW,
                safeH,
                safeDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Nepodařilo se vytvořit VirtualDisplay", e)
            false
        }
    }

    @Synchronized
    fun captureScreen(): Bitmap? {
        ensureCurrentOrientation()
        val reader = imageReader ?: return null
        var image: Image? = null
        return try {
            image = reader.acquireLatestImage() ?: return null
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - image.width * pixelStride
            val rawBmp = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBmp.copyPixelsFromBuffer(buffer)
            val cropped = if (rowPadding == 0) {
                rawBmp
            } else {
                val c = Bitmap.createBitmap(rawBmp, 0, 0, image.width, image.height)
                rawBmp.recycle()
                c
            }
            cropped
        } catch (e: Exception) {
            Log.e(TAG, "Chyba při snímání obrazovky", e)
            null
        } finally {
            image?.close()
        }
    }

    @Synchronized
    fun release() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        mediaProjectionCallback?.let { cb ->
            runCatching { mediaProjection?.unregisterCallback(cb) }
        }
        mediaProjectionCallback = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }

    companion object {
        private const val TAG = "ScreenCaptureManager"
        private const val VIRTUAL_DISPLAY_NAME = "KorectOverlayCapture"
    }
}

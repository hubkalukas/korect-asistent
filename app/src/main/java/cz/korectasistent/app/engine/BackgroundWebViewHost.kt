package cz.korectasistent.app.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import cz.korectasistent.app.BuildConfig

/**
 * Trvalý hostitel jednoho živého Kahoot WebView, který se beze ztráty relace přesouvá mezi:
 * 1) Viditelným rozhraním aplikace (MainActivity / KahootWebViewPane), a
 * 2) Neviditelným plnohodnotným oknem na pozadí (TYPE_APPLICATION_OVERLAY, alpha=0.005,
 *    FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE) — takže uživatel může hrát vlastní Kahoot
 *    na celé obrazovce (v Chromu nebo v Kahoot aplikaci) a AI bot běží 100 % na pozadí
 *    v plném rozlišení bez mini-okna a bez pozastavení WebSocketů či WebGL!
 */
object BackgroundWebViewHost {

    private var sharedWebView: WebView? = null
    private var contextWrapper: MutableContextWrapper? = null
    private var hiddenOverlayContainer: FrameLayout? = null
    private var windowManager: WindowManager? = null
    private var lastLoadedUrl: String? = null

    @Volatile
    var isAttachedToHiddenBackground: Boolean = false
        private set

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(context: Context): WebView {
        val existing = sharedWebView
        if (existing != null) return existing

        val appCtx = context.applicationContext
        val wrapper = MutableContextWrapper(appCtx)
        contextWrapper = wrapper
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val wv = WebView(wrapper).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(AndroidColor.parseColor("#0F172A"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            val instance = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(instance, true)
            }
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    view?.evaluateJavascript(KahootDomScripts.PRESERVE_WEBGL_BUFFER_JS, null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(KahootDomScripts.PRESERVE_WEBGL_BUFFER_JS, null)
                    view?.evaluateJavascript(KahootDomScripts.DISMISS_COOKIES_JS, null)
                }
            }
        }
        sharedWebView = wv
        return wv
    }

    fun currentWebView(): WebView? = sharedWebView

    fun loadUrlIfNeeded(context: Context, url: String) {
        val wv = getOrCreateWebView(context)
        if (url.isNotBlank() && url != lastLoadedUrl) {
            lastLoadedUrl = url
            wv.onResume()
            wv.resumeTimers()
            wv.loadUrl(url)
        }
    }

    fun forceLoadUrl(context: Context, url: String) {
        val wv = getOrCreateWebView(context)
        lastLoadedUrl = url
        wv.onResume()
        wv.resumeTimers()
        wv.loadUrl(url)
    }

    /**
     * Připojí živý WebView zpět do viditelné obrazovky aplikace (beze ztráty rozehrané hry!).
     */
    fun attachToForegroundContainer(container: FrameLayout, uiContext: Context): WebView {
        val wv = getOrCreateWebView(uiContext)
        removeHiddenOverlayWindowOnly()
        detachFromParent(wv)
        contextWrapper?.baseContext = uiContext
        wv.alpha = 1.0f
        container.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        wv.onResume()
        wv.resumeTimers()
        return wv
    }

    /**
     * Přesune živý WebView do neviditelného plnohodnotného okna na pozadí (propouští všechny dotyky!),
     * takže Android Chromium NIKDY nepozastaví WebSockety, časovače ani WebGL Robot Run arénu.
     */
    fun moveToHiddenBackgroundWindow(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (!Settings.canDrawOverlays(appCtx)) return false
        val wv = sharedWebView ?: return false
        if (isAttachedToHiddenBackground && hiddenOverlayContainer != null) {
            wv.onResume()
            wv.resumeTimers()
            return true
        }

        return try {
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager = wm
            detachFromParent(wv)
            contextWrapper?.baseContext = appCtx

            val metrics = appCtx.resources.displayMetrics
            // Pevná plná mobilní velikost (portrait) -> tlačítka odpovědí i Robot Run aréna mají vždy ideální rozměry!
            val targetW = minOf(metrics.widthPixels, metrics.heightPixels).coerceIn(720, 1080)
            val targetH = maxOf(metrics.widthPixels, metrics.heightPixels).coerceIn(1280, 2100)

            val host = FrameLayout(appCtx).apply {
                isClickable = false
                isFocusable = false
                addView(
                    wv,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }

            val params = WindowManager.LayoutParams(
                targetW,
                targetH,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
                // 0.004f (~1/255): okem i pro MediaProjection zcela neviditelné, ale SurfaceFlinger udrží WebView 100% živý!
                alpha = 0.004f
            }

            wm.addView(host, params)
            hiddenOverlayContainer = host
            isAttachedToHiddenBackground = true
            wv.onResume()
            wv.resumeTimers()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun detachForegroundOnly() {
        if (!isAttachedToHiddenBackground) {
            sharedWebView?.let { detachFromParent(it) }
        }
    }

    fun releaseHiddenBackgroundWindow() {
        removeHiddenOverlayWindowOnly()
    }

    fun clearSession() {
        removeHiddenOverlayWindowOnly()
        sharedWebView?.let { wv ->
            detachFromParent(wv)
            runCatching { wv.loadUrl("about:blank") }
        }
        lastLoadedUrl = null
    }

    private fun removeHiddenOverlayWindowOnly() {
        val host = hiddenOverlayContainer
        if (host != null) {
            sharedWebView?.let { detachFromParent(it) }
            runCatching { windowManager?.removeViewImmediate(host) }
            hiddenOverlayContainer = null
        }
        isAttachedToHiddenBackground = false
    }

    private fun detachFromParent(wv: WebView) {
        val parent = wv.parent as? ViewGroup
        parent?.removeView(wv)
    }
}

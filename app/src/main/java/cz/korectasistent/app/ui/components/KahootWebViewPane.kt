package cz.korectasistent.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import cz.korectasistent.app.BuildConfig
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cz.korectasistent.app.engine.KahootDomScripts
import cz.korectasistent.app.model.MinigameVisionFrame

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KahootWebViewPane(
    initialUrl: String,
    visionFrame: MinigameVisionFrame?,
    showCvOverlay: Boolean,
    onWebViewAttached: (WebView?) -> Unit,
    modifier: Modifier = Modifier
) {
    val webViewHolder = remember { mutableStateOf<WebView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Udržuje WebView JS časovače i WebSocket 100% aktivní i při přepnutí do pozadí / na jiný profil!
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_RESUME) {
                webViewHolder.value?.let { wv ->
                    wv.onResume()
                    wv.resumeTimers()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onWebViewAttached(null)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
                WebView(ctx).apply {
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
                        // Moderní Chrome Mobile UA pro plnou kompatibilitu s Kahoot WebGL minihrami
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    }
                    val wv = this
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(wv, true)
                    }
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(KahootDomScripts.DISMISS_COOKIES_JS, null)
                        }
                    }
                    webViewHolder.value = this
                    onWebViewAttached(this)
                    if (initialUrl.isNotBlank()) {
                        loadUrl(initialUrl)
                    }
                }
            },
            update = { webView ->
                webViewHolder.value = webView
                onWebViewAttached(webView)
            }
        )

        if (showCvOverlay && visionFrame != null) {
            MinigameCvOverlay(
                frame = visionFrame,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun MinigameCvOverlay(
    frame: MinigameVisionFrame,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Nebezpečné zóny (lasery / láva / pasti) – fialovo-bílé ohraničení, aby neovlivňovalo HSV detekci červené
            frame.dangerZones.forEach { box ->
                drawRect(
                    color = Color(0x55A855F7),
                    topLeft = Offset(box.left * w, box.top * h),
                    size = Size((box.right - box.left) * w, (box.bottom - box.top) * h),
                    style = Stroke(width = 2f)
                )
            }

            val playerOffset = frame.playerPosition?.let { Offset(it.normX * w, it.normY * h) }
            val targetOffset = frame.safeTarget?.let { Offset(it.normX * w, it.normY * h) }

            // Směrová šipka z hráče do zeleného bezpečného pole (čistě bílá = 0% saturace, neviditelná pro HSV)
            if (playerOffset != null && targetOffset != null) {
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = playerOffset,
                    end = targetOffset,
                    strokeWidth = 6f,
                    cap = StrokeCap.Round
                )
            }

            // Pozice hráče
            if (playerOffset != null) {
                drawCircle(
                    color = Color.White,
                    radius = 12f,
                    center = playerOffset,
                    style = Stroke(width = 4f)
                )
            }

            // Zaměřovač na střed zelené bezpečné zóny (bílá + fialová = neovlivňuje HSV zelenou zónu!)
            if (targetOffset != null) {
                drawCircle(
                    color = Color(0x44A855F7),
                    radius = 40f,
                    center = targetOffset
                )
                drawCircle(
                    color = Color.White,
                    radius = 28f,
                    center = targetOffset,
                    style = Stroke(width = 5f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(targetOffset.x - 18f, targetOffset.y),
                    end = Offset(targetOffset.x + 18f, targetOffset.y),
                    strokeWidth = 4f
                )
                drawLine(
                    color = Color.White,
                    start = Offset(targetOffset.x, targetOffset.y - 18f),
                    end = Offset(targetOffset.x, targetOffset.y + 18f),
                    strokeWidth = 4f
                )
            }
        }

        Text(
            text = "CV ${frame.frameTimeMs} ms • Zelená ${frame.greenCoveragePercent.toInt()} % • ${frame.actionDescriptionCz}",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp, start = 12.dp, end = 12.dp)
                .background(Color(0xCC0F172A), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

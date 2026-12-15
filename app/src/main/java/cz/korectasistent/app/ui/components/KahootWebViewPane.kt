package cz.korectasistent.app.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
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
import cz.korectasistent.app.engine.BackgroundWebViewHost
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
    val containerHolder = remember { mutableStateOf<FrameLayout?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Při návratu do popředí plynule přenese živý WebView zpět z neviditelného pozadí do obrazovky
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                containerHolder.value?.let { container ->
                    val wv = BackgroundWebViewHost.attachToForegroundContainer(container, container.context)
                    onWebViewAttached(wv)
                }
            } else if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                BackgroundWebViewHost.currentWebView()?.let { wv ->
                    wv.onResume()
                    wv.resumeTimers()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Pokud běží v neviditelném pozadí, neodpojujeme WebView z controlleru!
            if (!BackgroundWebViewHost.isAttachedToHiddenBackground) {
                BackgroundWebViewHost.detachForegroundOnly()
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    val wv = BackgroundWebViewHost.attachToForegroundContainer(this, ctx)
                    containerHolder.value = this
                    onWebViewAttached(wv)
                    if (initialUrl.isNotBlank()) {
                        BackgroundWebViewHost.loadUrlIfNeeded(ctx, initialUrl)
                    }
                }
            },
            update = { container ->
                containerHolder.value = container
                if (!BackgroundWebViewHost.isAttachedToHiddenBackground && container.childCount == 0) {
                    val wv = BackgroundWebViewHost.attachToForegroundContainer(container, container.context)
                    onWebViewAttached(wv)
                } else {
                    onWebViewAttached(BackgroundWebViewHost.currentWebView())
                }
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

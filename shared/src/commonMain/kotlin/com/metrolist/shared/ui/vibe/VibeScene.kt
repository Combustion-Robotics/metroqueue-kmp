package com.metrolist.shared.ui.vibe

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import com.metrolist.shared.ui.navigation.LocalContentObscured
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.vibe.SceneRenderer
import com.metrolist.shared.vibe.SceneSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private const val SHORT_SIDE = 180

// Waiting between frames caps the scene at about 30 fps without waking on every display refresh.
private val FrameGap = 28.milliseconds
private const val MAX_STEP_SECONDS = 0.1

/** Pixel-art scene for [spec], drawn at about 180 px on the short side and scaled up without smoothing. */
@Composable
fun VibeScene(
    spec: SceneSpec,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    var layoutSize by remember { mutableStateOf(IntSize.Zero) }
    val sceneSize = sceneSize(layoutSize)
    var bitmap by remember { mutableStateOf<SceneBitmap?>(null) }
    var frame by remember { mutableIntStateOf(0) }
    // Outlives the renderer, so editing or resizing a scene does not restart its animation.
    val time = remember { mutableDoubleStateOf(0.0) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visualWorkActive by LocalVisualWorkActive.current.collectAsState()
    val running by rememberUpdatedState(
        animate && !rememberReducedMotion() && visualWorkActive && !LocalContentObscured.current &&
            lifecycleState.isAtLeast(Lifecycle.State.STARTED),
    )

    LaunchedEffect(spec, sceneSize) {
        if (sceneSize == IntSize.Zero) return@LaunchedEffect
        val target = createSceneBitmap(sceneSize.width, sceneSize.height)
        val renderer = withContext(Dispatchers.Default) { SceneRenderer(spec, sceneSize.width, sceneSize.height) }

        suspend fun publish() {
            renderer.time = time.doubleValue
            withContext(Dispatchers.Default) { renderer.render() }
            target.write(renderer.pixels)
            bitmap = target
            frame++
        }
        publish()
        while (true) {
            snapshotFlow { running }.first { it }
            var last = withFrameNanos { it }
            while (running) {
                delay(FrameGap)
                val now = withFrameNanos { it }
                time.doubleValue += min((now - last) / 1e9, MAX_STEP_SECONDS)
                last = now
                publish()
            }
        }
    }

    Canvas(modifier.clipToBounds().onSizeChanged { layoutSize = it }) {
        frame // Redraws whenever a new frame was published.
        val current = bitmap
        if (current == null) {
            drawRect(Color(spec.sky.bands.first()).copy(alpha = 1f))
        } else {
            drawImage(
                current.image,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.None,
            )
        }
    }
}

private fun sceneSize(layout: IntSize): IntSize {
    val short = min(layout.width, layout.height)
    if (short <= 0) return IntSize.Zero
    val scale = SHORT_SIDE.toFloat() / short
    return IntSize((layout.width * scale).roundToInt(), (layout.height * scale).roundToInt())
}

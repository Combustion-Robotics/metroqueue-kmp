/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.components.lyrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.metrolist.shared.settings.PlayerBackgroundStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.LocalDecorativeAnimationInterval
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import com.metrolist.shared.ui.components.playbackAnimationOrigin
import com.metrolist.shared.ui.components.withPlaybackAnimationFrame
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.rememberPowerSaveMode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

/** One color's drift: cycles per second on each axis, and where it starts. */
private class Drift(
    val speedX: Float,
    val speedY: Float,
    val phase: Float,
)

// Uneven periods of 9 to 15 seconds, so the pattern never visibly repeats.
private val DRIFTS = listOf(Drift(0.095f, 0.079f, 0f), Drift(0.072f, 0.110f, 2.1f), Drift(0.083f, 0.066f, 4.2f))

private val MIN_FRAME_INTERVAL = 33.milliseconds
private const val DOWNSCALE = 4
private const val PULSE_ALPHA = 0.12f
private const val PULSE_SCALE = 0.02f
private const val TAU = 2 * PI.toFloat()

/**
 * Artwork colors that drift behind the lyrics and swell on the beat. Draw it over the player background and under
 * [LyricsContrastScrim]. Liquid backgrounds already move, so they stay as they are.
 */
@Composable
fun LyricsBeatBackground(
    visible: Boolean,
    playerBackground: PlayerBackgroundStyle,
    artworkColors: List<Color>,
    songId: String?,
    positionFlow: StateFlow<Long>,
    positionReader: () -> Long,
    playbackSpeed: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    isCasting: Boolean = false,
    lyricsRetimed: Boolean = false,
) {
    AnimatedVisibility(
        visible = visible && Settings.shared.lyricsBeatEffects && playerBackground != PlayerBackgroundStyle.LIQUID,
        modifier = modifier,
        enter = fadeIn(tween(800)),
        exit = fadeOut(tween(600)),
    ) {
        val scheme = MaterialTheme.colorScheme
        val isSolid = playerBackground == PlayerBackgroundStyle.SOLID
        val colors =
            if (isSolid) {
                listOf(scheme.primary, scheme.tertiary, scheme.secondary)
            } else {
                artworkColors.take(DRIFTS.size)
            }
        val alpha =
            when (playerBackground) {
                PlayerBackgroundStyle.SOLID -> if (scheme.surface.luminance() < 0.5f) 0.22f else 0.16f
                PlayerBackgroundStyle.BLURRED_ARTWORK -> 0.2f
                else -> 0.3f
            }
        val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val animate = visible && isPlaying && motionScale > 0f && !rememberReducedMotion() && !rememberPowerSaveMode()
        // A music video runs on its own clock, so the song's beats don't fit it.
        val beats = rememberSongBeats(songId.takeUnless { lyricsRetimed })
        val interval = maxOf(MIN_FRAME_INTERVAL, LocalDecorativeAnimationInterval.current)
        val position =
            rememberSmoothLyricsPositionState(
                positionFlow = positionFlow,
                isPlaying = isPlaying,
                songId = songId,
                frameInterval = interval,
                playbackSpeed = playbackSpeed,
                isCasting = isCasting,
                enabled = animate && beats != null,
                positionReader = positionReader,
                logsClock = false,
            )
        val latestPosition by rememberUpdatedState(position)
        val visibility = LocalVisualWorkActive.current
        var driftSeconds by remember { mutableFloatStateOf(0f) }
        var pulse by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(animate, beats, visibility, interval) {
            if (!animate) {
                pulse = 0f
                return@LaunchedEffect
            }
            visibility.collectLatest { shown ->
                if (!shown) return@collectLatest
                var previous = playbackAnimationOrigin.elapsedNow().inWholeMilliseconds
                while (true) {
                    withPlaybackAnimationFrame(interval) { now ->
                        driftSeconds += (now - previous) / 1000f
                        previous = now
                        pulse = beats?.pulse(latestPosition.longValue) ?: 0f
                    }
                }
            }
        }
        DriftingColors(colors, alpha, driftSeconds = { driftSeconds }, pulse = { pulse })
    }
}

@Composable
private fun DriftingColors(
    colors: List<Color>,
    alpha: Float,
    driftSeconds: () -> Float,
    pulse: () -> Float,
) {
    if (colors.isEmpty()) return
    // Unit-radius gradients scaled when drawn, so moving them never rebuilds a shader.
    val brushes =
        remember(colors) {
            DRIFTS.indices.map { index ->
                val color = colors[index % colors.size]
                Brush.radialGradient(
                    0f to color,
                    0.6f to color.copy(alpha = color.alpha * 0.45f),
                    1f to color.copy(alpha = 0f),
                    center = Offset.Zero,
                    radius = 1f,
                )
            }
        }
    Spacer(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                val swell = pulse()
                scaleX = 1f + PULSE_SCALE * swell
                scaleY = scaleX
                // The colors are drawn at the strength they have on the beat, and the layer dims them between beats.
                this.alpha = (1f + PULSE_ALPHA * swell) / (1f + PULSE_ALPHA)
            }.layout { measurable, constraints ->
                // Soft gradients look the same drawn small and scaled up, for a fraction of the pixels.
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val placeable =
                    measurable.measure(
                        Constraints.fixed(
                            ((width + DOWNSCALE - 1) / DOWNSCALE).coerceAtLeast(1),
                            ((height + DOWNSCALE - 1) / DOWNSCALE).coerceAtLeast(1),
                        ),
                    )
                layout(width, height) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = width.toFloat() / placeable.width
                        scaleY = height.toFloat() / placeable.height
                        transformOrigin = TransformOrigin(0f, 0f)
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                }
            }.drawBehind {
                val seconds = driftSeconds()
                val radius = maxOf(size.width, size.height) * 0.5f
                DRIFTS.forEachIndexed { index, drift ->
                    val x = size.width * (0.5f + 0.38f * sin(seconds * drift.speedX * TAU + drift.phase))
                    val y = size.height * (0.5f + 0.4f * cos(seconds * drift.speedY * TAU + drift.phase * 1.3f))
                    withTransform({
                        translate(x, y)
                        scale(radius, radius, pivot = Offset.Zero)
                    }) {
                        drawCircle(brushes[index], radius = 1f, center = Offset.Zero, alpha = alpha * (1f + PULSE_ALPHA))
                    }
                }
            },
    )
}

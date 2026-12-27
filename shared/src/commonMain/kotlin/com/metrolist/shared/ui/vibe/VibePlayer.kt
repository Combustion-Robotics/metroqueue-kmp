@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.vibe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.vibe_music_unavailable
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.SongMetadataState
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.navigation.LocalContentObscured
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.tv.RequestTvFocus
import com.metrolist.shared.ui.tv.tvFocusHighlight
import com.metrolist.shared.vibe.Vibe
import com.metrolist.shared.vibe.playVibeMusic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.seconds

private val BarShape = RoundedCornerShape(2.dp)
private val BarBackground = Color(0xCC17142A)
private val BarBorder = Color(0x59FFFFFF)
private val BarPlaceholder = Color(0x33FFFFFF)
private val CloseButtonTimeout = 3.seconds
private val MusicErrorTimeout = 6.seconds

/**
 * The scene of [vibe] over the whole window with a small song bar. The close button hides after a few seconds without
 * touch or mouse input; [onIdleChange] follows it, so desktop can hide the cursor. On TV, Back closes the vibe.
 */
@Composable
fun VibePlayer(
    vibe: Vibe,
    isGuest: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onIdleChange: (Boolean) -> Unit = {},
) {
    val isTv = LocalIsTv.current
    var interactions by remember { mutableIntStateOf(0) }
    var idle by remember { mutableStateOf(false) }
    val currentOnIdleChange by rememberUpdatedState(onIdleChange)
    LaunchedEffect(Unit) {
        snapshotFlow { interactions }.collectLatest {
            idle = false
            currentOnIdleChange(false)
            delay(CloseButtonTimeout)
            idle = true
            currentOnIdleChange(true)
        }
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            // Also keeps touches and clicks from reaching the app behind the scene.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        interactions++
                    }
                }
            },
    ) {
        val landscape = maxWidth > maxHeight
        CompositionLocalProvider(LocalContentObscured provides false, LocalContentColor provides Color.White) {
            VibeScene(vibe.scene, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(if (isTv) 48.dp else 12.dp)) {
                VibeSongBar(
                    vertical = isTv,
                    isGuest = isGuest,
                    musicFailed = rememberVibeMusicFailure(vibe),
                    modifier =
                        when {
                            isTv -> Modifier.align(Alignment.CenterStart).width(180.dp)
                            landscape -> Modifier.align(Alignment.BottomStart).widthIn(max = 300.dp)
                            else -> Modifier.align(Alignment.BottomCenter).widthIn(max = 360.dp)
                        },
                )
                if (!isTv) {
                    CloseButton(visible = !idle, onClose = onClose, modifier = Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

/** Starts the music the user asked for. Returns true for a few seconds after that failed. */
@Composable
private fun rememberVibeMusicFailure(vibe: Vibe): Boolean {
    val controller = LocalPlaybackController.current
    val database = koinInject<MusicDatabase>()
    var failed by remember(vibe) { mutableStateOf(false) }
    LaunchedEffect(vibe) {
        val generation = VibePlayerState.musicGeneration ?: return@LaunchedEffect
        val started = controller.playVibeMusic(vibe, generation, database)
        VibePlayerState.musicGeneration = null
        if (!started) {
            failed = true
            delay(MusicErrorTimeout)
            failed = false
        }
    }
    return failed
}

@Composable
private fun CloseButton(
    visible: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Stays in the layout while hidden, so screen readers can always close the scene.
    val alpha by animateFloatAsState(if (visible) 1f else 0f)
    IconButton(
        onClick = onClose,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.iconButtonColors(containerColor = BarBackground, contentColor = Color.White),
        modifier = modifier.graphicsLayer { this.alpha = alpha }.tvFocusHighlight(CircleShape, color = Color.White),
    ) {
        Icon(MetrolistIcons.Filled.Close, contentDescription = stringResource(Res.string.close))
    }
}

@Composable
private fun VibeSongBar(
    vertical: Boolean,
    isGuest: Boolean,
    musicFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    val controller = LocalPlaybackController.current
    val playback by remember(controller) {
        val canSkipNext = controller.canSkipNextFlow ?: controller.presentationState.map { controller.canSkipNext }
        combine(controller.presentationState, canSkipNext) { state, canSkip ->
            VibeBarState(state.currentSong, state.isPlaying, canSkip)
        }.distinctUntilChanged()
    }.collectAsState(controller.state.value.let { VibeBarState(it.currentSong, it.isPlaying, controller.canSkipNext) })
    val song = playback.song?.let { SongMetadataState.displayed(it) }
    if (song == null && !musicFailed) return
    val card =
        modifier
            .shadow(if (vertical) 16.dp else 6.dp, BarShape)
            .background(BarBackground, BarShape)
            .border(if (vertical) 2.dp else 1.dp, BarBorder, BarShape)
            .padding(if (vertical) 10.dp else 6.dp)

    if (vertical) {
        Column(card) {
            if (song != null) {
                SongCover(song, Modifier.fillMaxWidth().aspectRatio(1f))
                Spacer(Modifier.height(8.dp))
            }
            SongTexts(song, musicFailed, large = true, Modifier.fillMaxWidth())
            if (song != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SongControls(playback, isGuest, buttonSize = 48.dp)
                }
            }
        }
    } else {
        Row(card, verticalAlignment = Alignment.CenterVertically) {
            if (song != null) {
                SongCover(song, Modifier.size(40.dp))
                Spacer(Modifier.width(8.dp))
            }
            SongTexts(song, musicFailed, large = false, Modifier.weight(1f, fill = false))
            if (song != null) {
                Spacer(Modifier.width(4.dp))
                SongControls(playback, isGuest, buttonSize = 40.dp)
            }
        }
    }
}

private data class VibeBarState(
    val song: SongItem?,
    val isPlaying: Boolean,
    val canSkipNext: Boolean,
)

@Composable
private fun SongCover(
    song: SongItem,
    modifier: Modifier,
) {
    AsyncImage(url = song.thumbnail, modifier = modifier.background(BarPlaceholder, BarShape), shape = BarShape)
}

@Composable
private fun SongTexts(
    song: SongItem?,
    musicFailed: Boolean,
    large: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (musicFailed) {
            Text(
                text = stringResource(Res.string.vibe_music_unavailable),
                fontFamily = FontFamily.Monospace,
                fontSize = if (large) 14.sp else 12.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (song != null) {
            Text(
                text = song.title,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = if (large) 14.sp else 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artists.joinToString { it.name },
                fontFamily = FontFamily.Monospace,
                fontSize = if (large) 12.sp else 11.sp,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SongControls(
    playback: VibeBarState,
    isGuest: Boolean,
    buttonSize: Dp,
) {
    val controller = LocalPlaybackController.current
    val playButton = remember { FocusRequester() }
    RequestTvFocus(playButton)
    IconButton(
        onClick = controller::togglePlayPause,
        enabled = !isGuest,
        shapes = IconButtonDefaults.shapes(),
        modifier =
            Modifier
                .size(buttonSize)
                .focusRequester(playButton)
                .tvFocusHighlight(CircleShape, color = Color.White),
    ) {
        Icon(
            if (playback.isPlaying) MetrolistIcons.Filled.Pause else MetrolistIcons.Filled.PlayArrow,
            contentDescription = stringResource(if (playback.isPlaying) Res.string.pause else Res.string.play),
        )
    }
    IconButton(
        onClick = controller::skipToNext,
        enabled = playback.canSkipNext && !isGuest,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(buttonSize).tvFocusHighlight(CircleShape, color = Color.White),
    ) {
        Icon(MetrolistIcons.Filled.SkipNext, contentDescription = stringResource(Res.string.next))
    }
}

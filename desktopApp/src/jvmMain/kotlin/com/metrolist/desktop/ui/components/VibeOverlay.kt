package com.metrolist.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.metrolist.desktop.state.app.UiState
import com.metrolist.desktop.state.playback.ListenTogetherState
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.shared.ui.vibe.VibeDialogs
import com.metrolist.shared.ui.vibe.VibePlayer
import com.metrolist.shared.ui.vibe.VibePlayerState

/** Vibe mode over the whole window. The window goes full screen with it, and back when the vibe closes. */
@Composable
internal fun VibeOverlay(
    toggleWindowFullscreen: () -> Unit,
    requestBackgroundFocus: () -> Unit,
) {
    val isGuest = ListenTogetherState.isListenTogetherGuest()
    VibeDialogs(isGuest)
    val vibe = VibePlayerState.playing ?: return
    val currentToggle by rememberUpdatedState(toggleWindowFullscreen)
    var idle by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val wasFullscreen = isWindowFullscreen()
        if (!wasFullscreen) currentToggle()
        onDispose { if (!wasFullscreen && isWindowFullscreen()) currentToggle() }
    }
    // Takes the focus from the covered page and keeps the playback shortcuts working.
    LaunchedEffect(Unit) { requestBackgroundFocus() }
    VibePlayer(
        vibe = vibe,
        isGuest = isGuest,
        onClose = VibePlayerState::close,
        onIdleChange = { idle = it },
        modifier = Modifier.hidePointerCursor(hidden = idle),
    )
}

private fun isWindowFullscreen(): Boolean = PlayerState.isFullscreen || UiState.isNativeFullscreen

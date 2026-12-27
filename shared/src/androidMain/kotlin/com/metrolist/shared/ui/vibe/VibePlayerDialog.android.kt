package com.metrolist.shared.ui.vibe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.theme.currentAppearanceLocals
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Vibe mode in a window of its own, so it covers the expanded player and Back closes it first. */
@Composable
fun VibePlayerDialog(isGuest: Boolean) {
    val vibe = VibePlayerState.playing ?: return
    val controller = LocalPlaybackController.current
    val isPlaying by remember(controller) {
        controller.presentationState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsState(controller.state.value.isPlaying)
    val appearanceLocals = currentAppearanceLocals()
    Dialog(
        onDismissRequest = VibePlayerState::close,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnClickOutside = false,
            ),
    ) {
        val view = LocalView.current
        LaunchedEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        DisposableEffect(view, isPlaying) {
            view.keepScreenOn = isPlaying
            onDispose { view.keepScreenOn = false }
        }
        CompositionLocalProvider(*appearanceLocals) {
            VibePlayer(vibe = vibe, isGuest = isGuest, onClose = VibePlayerState::close)
        }
    }
}

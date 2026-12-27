package com.metrolist.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.metrolist.desktop.state.playback.LyricsState
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.LyricsBeatBackground
import com.metrolist.shared.ui.theme.getGradientColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun DesktopLyricsBeatBackground(
    visible: Boolean,
    seedColor: Color,
) {
    val songId = PlayerState.currentTrack?.id
    val playbackSpeed by PlayerState.player.playbackSpeed.collectAsState()
    val isCasting by remember {
        PlayerState.castManager.state
            .map { it.isConnected }
            .distinctUntilChanged()
    }.collectAsState(PlayerState.castManager.state.value.isConnected)
    LyricsBeatBackground(
        visible = visible,
        playerBackground = Settings.shared.playerBackgroundStyle,
        artworkColors = remember(seedColor) { getGradientColors(seedColor) },
        songId = songId,
        positionFlow = PlayerState.playbackPosition,
        positionReader = PlayerState::currentMediaPositionMs,
        playbackSpeed = playbackSpeed,
        isPlaying = PlayerState.isPlaying,
        isCasting = isCasting,
        lyricsRetimed = songId == LyricsState.currentLyricsSongId && LyricsState.mvLyricsRetimed,
    )
}

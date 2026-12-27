package com.metrolist.desktop.state.playback

import com.metrolist.desktop.state.app.AppState
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.playback.smartReorderPlaylist
import kotlinx.coroutines.launch

/** Plays [songs] of [playlistId] in the order that blends best, unless other playback starts first. */
internal fun playSmartReordered(
    playlistId: String,
    songs: List<SongItem>,
) {
    val generation = PlayerState.reserveExplicitPlaybackGeneration()
    AppState.scope.launch {
        val order = smartReorderPlaylist(songs)
        val first = order.songs.firstOrNull() ?: return@launch
        if (generation != PlayerState.explicitPlaybackGeneration) return@launch
        queueMixId(playlistId)?.let { MixingAnalysis.request(it, order.unknown) }
        PlayerState.playTrack(first, order.songs, shuffleModeEnabled = false, mixingOrigin = playlistId)
        AppState.snackbarHostState.showSnackbar(order.message)
    }
}

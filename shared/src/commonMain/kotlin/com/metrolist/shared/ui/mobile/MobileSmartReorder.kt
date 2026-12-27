package com.metrolist.shared.ui.mobile

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.error_occurred
import com.metrolist.shared.generated.resources.smart_reorder_save
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.canEdit
import com.metrolist.shared.playback.fromPlaylist
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.playback.queuePlaylist
import com.metrolist.shared.playback.smartReorderPlaylist
import com.metrolist.shared.playlist.saveLocalPlaylistOrder
import com.metrolist.shared.ui.playback.PlaybackController
import org.jetbrains.compose.resources.getString

/** Plays [playlist] in the order that blends best, unless other playback starts first, and offers to save that order. */
internal suspend fun playSmartReordered(
    playlist: PlaylistItem,
    loadSongs: suspend () -> List<SongItem>,
    playbackController: PlaybackController,
    database: MusicDatabase,
    snackbarHostState: SnackbarHostState,
) {
    val generation = playbackController.reserveExplicitPlaybackGeneration()
    val order = smartReorderPlaylist(loadSongs().fromPlaylist(queuePlaylist(playlist.id, playlist.title)))
    if (order.songs.isEmpty() || generation != playbackController.explicitPlaybackGeneration) return
    queueMixId(playlist.id)?.let { playbackController.mixingHost?.requestAnalysis(it, order.unknown) }
    // A shuffle kept from the last queue would undo the order.
    if (playbackController.state.value.isShuffled) playbackController.toggleShuffle()
    playbackController.playPlaylist(order.songs, mixingOrigin = playlist.id)
    // Only a playlist that exists in the app alone can take the order.
    val canSave = order.changed && playlist.isLocal && playlist.canEdit
    val result =
        snackbarHostState.showSnackbar(
            message = order.message,
            actionLabel = if (canSave) getString(Res.string.smart_reorder_save) else null,
            duration = SnackbarDuration.Long,
        )
    if (result != SnackbarResult.ActionPerformed) return
    if (saveLocalPlaylistOrder(database, playlist.id, order.songs.map { it.id }).isFailure) {
        snackbarHostState.showSnackbar(getString(Res.string.error_occurred))
    }
}

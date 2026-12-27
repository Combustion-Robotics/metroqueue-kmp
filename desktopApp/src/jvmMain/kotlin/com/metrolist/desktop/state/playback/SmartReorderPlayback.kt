package com.metrolist.desktop.state.playback

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import com.metrolist.desktop.state.app.AppState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.smart_reorder_save
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.playback.smartReorderPlaylist
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** Plays [songs] of [playlistId] in the order that blends best, unless other playback starts first. [onSave] stores that order. */
internal fun playSmartReordered(
    playlistId: String,
    songs: List<SongItem>,
    onSave: ((List<SongItem>) -> Unit)? = null,
) {
    val generation = PlayerState.reserveExplicitPlaybackGeneration()
    AppState.scope.launch {
        val order = smartReorderPlaylist(songs)
        val first = order.songs.firstOrNull() ?: return@launch
        if (generation != PlayerState.explicitPlaybackGeneration) return@launch
        queueMixId(playlistId)?.let { MixingAnalysis.request(it, order.unknown) }
        PlayerState.playTrack(first, order.songs, shuffleModeEnabled = false, mixingOrigin = playlistId)
        val save = onSave?.takeIf { order.changed }
        val result =
            AppState.snackbarHostState.showSnackbar(
                message = order.message,
                actionLabel = save?.let { getString(Res.string.smart_reorder_save) },
                duration = SnackbarDuration.Long,
            )
        if (result == SnackbarResult.ActionPerformed) save?.invoke(order.songs)
    }
}

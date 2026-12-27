package com.metrolist.shared.ui.mobile

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.components.rememberModalSheetState
import com.metrolist.shared.ui.mixing.MixingHost
import com.metrolist.shared.ui.mixing.TransitionDiscardGuard
import com.metrolist.shared.ui.mixing.TransitionEditor
import com.metrolist.shared.ui.mixing.TransitionEditorTarget
import com.metrolist.shared.ui.playback.PlaybackController

/** Analyzes [songs] while [playlistId] is mixed, and returns the callback that opens the transition editor for two of its [rows]. */
@Composable
internal fun rememberTransitionEditing(
    playlistId: String?,
    playbackController: PlaybackController,
    songs: List<SongItem>,
    rows: List<Pair<SongItem, String>>,
): ((SongItem, SongItem) -> Unit)? {
    val host = playbackController.mixingHost
    val mixedId = playlistId?.takeIf { host != null && MixedPlaylists.isMixed(it) }
    var editing by rememberSaveable(playlistId) { mutableStateOf<List<String>?>(null) }
    if (host == null) return null
    if (mixedId != null) LaunchedEffect(mixedId, songs, host) { host.analyze(mixedId, songs) }
    editing?.let { keys ->
        // Opens the same two neighbors again after the list was rebuilt.
        val target =
            remember(keys, mixedId, rows) {
                val playable = rows.filterNot { it.first.isUnavailable }
                val index = playable.indexOfFirst { it.second == keys.first() }
                val to = playable.getOrNull(index + 1)?.takeIf { index >= 0 && it.second == keys.last() }
                if (mixedId == null || to == null) null else TransitionEditorTarget(mixedId, playable[index].first, to.first)
            }
        MobileTransitionEditorSheet(keys, target, host, onClose = { editing = null })
    }
    if (mixedId == null) return null
    return { from, to ->
        val index = rows.indexOfFirst { it.first === from }
        val next = rows.drop(index + 1).firstOrNull { it.first === to }
        if (index >= 0 && next != null) editing = listOf(rows[index].second, next.second)
    }
}

/** The transition editor for the pair saved as [keys]; [resolved] is that pair in the current list, or null while it isn't there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileTransitionEditorSheet(
    keys: List<String>,
    resolved: TransitionEditorTarget?,
    host: MixingHost,
    onClose: () -> Unit,
) {
    val guard = rememberSaveable(keys, saver = TransitionDiscardGuard.Saver) { TransitionDiscardGuard() }

    // A refresh can separate the pair while the sheet has unsaved edits.
    var retained by remember(keys) { mutableStateOf<TransitionEditorTarget?>(null) }
    LaunchedEffect(keys, resolved) {
        if (retained == null) {
            retained = resolved
        } else if (resolved == null) {
            guard.request(onClose)
        }
    }
    val target = retained ?: return
    // A swipe or the scrim would hide the sheet before asking, so unsaved edits keep it open.
    val sheetState =
        rememberModalSheetState(SheetValue.Hidden) { value ->
            val keepOpen = value == SheetValue.Hidden && guard.hasUnsavedEdits
            if (keepOpen) guard.request(onClose)
            !keepOpen
        }
    LifecycleStartEffect(host) {
        onStopOrDispose { host.previewHost.suspendPreview() }
    }
    // Wider than a default sheet so an iPad gets the editor's side-by-side layout.
    ModalBottomSheet(
        onDismissRequest = { guard.request(onClose) },
        sheetState = sheetState,
        sheetMaxWidth = 840.dp,
    ) {
        TransitionEditor(
            playlistId = target.playlistId,
            from = target.from,
            to = target.to,
            guard = guard,
            onClose = onClose,
            previewHost = host.previewHost,
        )
    }
}

/** Plays [queue] from its start. [mixingOrigin] is the playlist whose own order it has, or null. */
internal fun PlaybackController.playPlaylist(
    queue: List<SongItem>,
    mixingOrigin: String?,
) {
    val index = queue.indexOfFirst { !it.isUnavailable }
    if (index < 0) return
    if (mixingOrigin == null) play(queue[index], queue) else playPlaylistFrom(queue, index, mixingOrigin)
}

internal fun PlaybackController.playPlaylistFrom(
    queue: List<SongItem>,
    index: Int,
    mixingOrigin: String?,
) = playQueueAtGeneration(explicitPlaybackGeneration, queue, index, mixingOrigin = mixingOrigin)

package com.metrolist.shared.ui.player

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.SongTempo
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.smart_reorder_analyzing
import com.metrolist.shared.generated.resources.smart_reorder_done
import com.metrolist.shared.generated.resources.smart_reorder_needs_wifi
import com.metrolist.shared.generated.resources.smart_reorder_not_analyzed
import com.metrolist.shared.generated.resources.smart_reorder_unchanged
import com.metrolist.shared.generated.resources.undo
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QUEUE_SOURCE_ADDED_MANUALLY
import com.metrolist.shared.playback.automix.automixCanDownload
import com.metrolist.shared.playback.isKnown
import com.metrolist.shared.playback.smartReorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

// SQLite caps bound parameters per query.
private const val QUERY_CHUNK = 900

// An analysis reads the whole song, about 4 MB each.
private const val MAX_REQUESTED_SONGS = 50

/**
 * Puts the songs of [queue] after [currentKey] in the order that blends best, and offers to undo it. Songs the user picked to
 * play next stay where they are. [reorder] takes every entry key in its new order; [currentKeys] is the queue as it is by then.
 * [analyze] gets the songs that have no tempo and key yet.
 */
suspend fun smartReorderQueue(
    queue: List<Pair<Long, SongItem>>,
    currentKey: Long?,
    currentKeys: () -> List<Long>,
    snackbarHostState: SnackbarHostState,
    reorder: (List<Long>) -> Boolean,
    analyze: (List<SongItem>) -> Unit,
) {
    val current = queue.indexOfFirst { it.first == currentKey }
    if (current < 0) return
    val picks = queue.drop(current + 1).takeWhile { it.second.queueSourceTitle == QUEUE_SOURCE_ADDED_MANUALLY }.size
    val fixed = queue.take(current + picks)
    // The last song that stays in place, which the first moved one has to follow.
    val tail = queue.drop(current + picks)
    val tempos = songTempos(tail.map { it.second.id })
    val order = withContext(Dispatchers.Default) { smartReorder(tail.map { tempos[it.second.id] }) }
    val keys = queue.map { it.first }
    val newKeys = fixed.map { it.first } + order.map { tail[it].first }
    val unknownSongs = tail.map { it.second }.filterNot { tempos[it.id].isKnown }
    analyze(unknownSongs.take(MAX_REQUESTED_SONGS))
    val unknown = tail.drop(1).count { !tempos[it.second.id].isKnown }
    if (newKeys == keys) {
        val nothingKnown = unknown > 0 && unknown == tail.size - 1
        val message =
            when {
                !nothingKnown -> Res.string.smart_reorder_unchanged
                automixCanDownload() -> Res.string.smart_reorder_analyzing
                else -> Res.string.smart_reorder_needs_wifi
            }
        snackbarHostState.showSnackbar(getString(message), duration = SnackbarDuration.Short)
        return
    }
    // The queue moved on while the order was worked out.
    if (currentKeys() != keys || !reorder(newKeys)) return
    val result =
        snackbarHostState.showSnackbar(
            message =
                if (unknown == 0) {
                    getString(Res.string.smart_reorder_done)
                } else {
                    getPluralString(Res.plurals.smart_reorder_not_analyzed, unknown, unknown)
                },
            actionLabel = getString(Res.string.undo),
            duration = SnackbarDuration.Short,
        )
    if (result == SnackbarResult.ActionPerformed) {
        val now = currentKeys()
        val present = now.toSet()
        reorder(keys.filter { it in present } + (now - keys.toSet()))
    }
}

private suspend fun songTempos(songIds: List<String>): Map<String, SongTempo> {
    val dao = KoinPlatform.getKoin().get<MusicDatabase>().dao()
    return songIds
        .distinct()
        .chunked(QUERY_CHUNK)
        .flatMap { dao.songTempos(it).first() }
        .associateBy(SongTempo::songId)
}

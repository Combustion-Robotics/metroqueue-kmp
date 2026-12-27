package com.metrolist.shared.playback

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.SongTempo
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.smart_reorder_analyzing
import com.metrolist.shared.generated.resources.smart_reorder_done
import com.metrolist.shared.generated.resources.smart_reorder_needs_wifi
import com.metrolist.shared.generated.resources.smart_reorder_not_analyzed
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.automix.automixCanDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

// SQLite caps bound parameters per query.
private const val QUERY_CHUNK = 900

/** A playlist in the order that blends best, the songs still without a tempo and key, and what to tell the user. */
class SmartPlaylistOrder(
    val songs: List<SongItem>,
    val unknown: List<SongItem>,
    val message: String,
    /** Whether the order differs from the playlist's own. */
    val changed: Boolean,
)

suspend fun smartReorderPlaylist(playlist: List<SongItem>): SmartPlaylistOrder {
    val playable = playlist.filterNot { it.isUnavailable }
    val tempos = songTempos(playable)
    val order = withContext(Dispatchers.Default) { smartReorder(playable.map { tempos[it.id] }) }
    val unknown = playable.filterNot { tempos[it.id].isKnown }
    return SmartPlaylistOrder(
        songs = order.map(playable::get),
        unknown = unknown,
        changed = order != playable.indices.toList(),
        // The first song stays first, analyzed or not.
        message =
            if (unknown.size == playable.size) {
                smartReorderNothingKnown()
            } else {
                smartReorderDone(playable.drop(1).count { !tempos[it.id].isKnown })
            },
    )
}

internal suspend fun smartReorderDone(unknown: Int): String =
    if (unknown == 0) {
        getString(Res.string.smart_reorder_done)
    } else {
        getPluralString(Res.plurals.smart_reorder_not_analyzed, unknown, unknown)
    }

internal suspend fun smartReorderNothingKnown(): String =
    getString(if (automixCanDownload()) Res.string.smart_reorder_analyzing else Res.string.smart_reorder_needs_wifi)

internal suspend fun songTempos(songs: List<SongItem>): Map<String, SongTempo> {
    val dao = KoinPlatform.getKoin().get<MusicDatabase>().dao()
    return songs
        .map { it.id }
        .distinct()
        .chunked(QUERY_CHUNK)
        .flatMap { dao.songTempos(it).first() }
        .associateBy(SongTempo::songId)
}

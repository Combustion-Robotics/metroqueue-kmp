package com.metrolist.shared.vibe

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.utils.runCatchingCancellable
import kotlinx.coroutines.flow.first

private const val RADIO_CANDIDATES = 5

/**
 * Starts the music of [vibe], unless other playback was started while it loaded. [generation] is the reservation made
 * when the user picked the vibe. Returns false when there is nothing to play.
 */
internal suspend fun PlaybackController.playVibeMusic(
    vibe: Vibe,
    generation: Long,
    database: MusicDatabase,
): Boolean {
    val music = vibe.music
    // A saved YouTube playlist may have no songs stored yet; it then plays from YouTube.
    val songs =
        music.localPlaylistId?.let { librarySongs(it, database) }?.ifEmpty { null }
            ?: music.playlistId?.let { youTubeSongs(it) }?.ifEmpty { null }
    if (songs != null) {
        playQueueAtGeneration(generation, songs, queueTitle = music.playlistTitle ?: vibe.name)
        return true
    }
    val song = music.seed?.let { radioSong(it) } ?: return false
    if (explicitPlaybackGeneration == generation) startRadio(song)
    return true
}

private suspend fun librarySongs(
    playlistId: String,
    database: MusicDatabase,
): List<SongItem> =
    BlockedContent.filterPlayableSongs(
        database
            .dao()
            .playlistSongs(playlistId)
            .first()
            .map { it.toSongItem() },
    )

private suspend fun youTubeSongs(playlistId: String): List<SongItem> =
    runCatchingCancellable {
        val repository = GlobalYouTubeRepository.instance
        BlockedContent.filterPlayableSongs(repository.completePlaylistPage(repository.getPlaylistPageData(playlistId)).songs)
    }.getOrDefault(emptyList())

/** A random pick among the top results, so a vibe does not always start with the same song. */
private suspend fun radioSong(query: String): SongItem? =
    runCatchingCancellable {
        val results = GlobalYouTubeRepository.instance.searchFiltered(query, SearchFilter.SONG).items
        BlockedContent.filterPlayableSongs(results.filterIsInstance<SongItem>()).take(RADIO_CANDIDATES).randomOrNull()
    }.getOrNull()

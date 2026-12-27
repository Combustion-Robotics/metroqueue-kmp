/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.settings.HiddenLibraryItem
import com.metrolist.shared.settings.HiddenLibraryItems
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.menu.loadMediaItemSongs
import com.metrolist.shared.viewmodels.currentLibraryAccountKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Reads this device's library for a paired signed-out TV. */
class PhoneLibrarySource(
    private val database: () -> MusicDatabase,
) {
    /** The library, or the songs of [playlistId]. Null when the playlist is not in the library. */
    suspend fun load(playlistId: String?): ByteArray? =
        withContext(Dispatchers.Default) { if (playlistId == null) library().encode() else songs(playlistId) }

    private suspend fun library(): PhoneLibrary {
        val dao = database().dao()
        val stored = savedPlaylists()
        val previews = dao.playlistPreviewThumbnails(stored.map { it.id }).groupBy({ it.playlistId }, { it.thumbnailUrl })
        val songCounts = dao.playlistLibraryStats(stored.map { it.id }).associate { it.playlistId to it.songCount }
        val hidden = HiddenLibraryItems.keys()
        return PhoneLibrary(
            likedSongs = SongLikeState.likedSongsForDisplay,
            playlists =
                stored
                    .map { entity ->
                        PlaylistItem(
                            id = entity.browseId ?: entity.id,
                            title = entity.name,
                            thumbnail = entity.customThumbnailUrl ?: entity.thumbnailUrl,
                            songCount = (entity.remoteSongCount.takeUnless { entity.isStoredHere } ?: songCounts[entity.id])?.toString(),
                            isLocal = entity.isStoredHere,
                            artworkThumbnails = previews[entity.id].orEmpty(),
                        )
                    }.filterNot { HiddenLibraryItem.from(it).key in hidden },
            albums =
                dao
                    .albumsLikedByCreateDateAsc()
                    .first()
                    .asReversed()
                    .filterNot { it.album.isLocal || it.album.isUploaded }
                    .map { album ->
                        AlbumItem(
                            id = album.id,
                            title = album.album.title,
                            thumbnail = album.album.thumbnailUrl,
                            artists = album.artists.map { ArtistTiny(it.id.takeUnless { _ -> it.isLocal }, it.name) },
                            year = album.album.year?.toString(),
                            playlistId = album.album.playlistId,
                            isExplicit = album.album.explicit,
                        )
                    }.filterNot { HiddenLibraryItem.from(it).key in hidden },
            artists =
                dao
                    .artistsBookmarkedByCreateDateAsc()
                    .first()
                    .asReversed()
                    .filterNot { it.artist.isLocal }
                    .map { ArtistItem(it.artist.id, it.artist.name, it.artist.thumbnailUrl) }
                    .filterNot { HiddenLibraryItem.from(it).key in hidden },
        )
    }

    private suspend fun songs(playlistId: String): ByteArray? {
        val entity = savedPlaylists().firstOrNull { (it.browseId ?: it.id) == playlistId } ?: return null
        val songs =
            if (entity.isStoredHere) {
                database()
                    .dao()
                    .playlistSongs(entity.id)
                    .first()
                    .map { it.song.toSongItem() }
            } else {
                loadMediaItemSongs(PlaylistItem(playlistId, entity.name, null))
            }
        return PhoneLibrary.encodeSongs(songs)
    }

    private suspend fun savedPlaylists(): List<PlaylistEntity> {
        // Stored YouTube playlists have no owner. Until the library was loaded for this account, they may be another's.
        val storedForAccount = Settings.shared.lastLibraryRefreshAccount == currentLibraryAccountKey()
        return database()
            .dao()
            .allPlaylists()
            .first()
            .filter { (it.bookmarkedAt != null || it.isLocal) && BuiltinPlaylist.fromId(it.browseId ?: it.id) == null }
            .filter { it.isStoredHere || storedForAccount }
    }

    private val PlaylistEntity.isStoredHere get() = isLocal || browseId == null
}

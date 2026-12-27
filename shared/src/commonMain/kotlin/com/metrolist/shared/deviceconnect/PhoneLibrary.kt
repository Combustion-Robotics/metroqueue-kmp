/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect

import com.metrolist.shared.listentogether.network.compressListenTogetherPayload
import com.metrolist.shared.listentogether.network.decompressListenTogetherPayload
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import kotlinx.serialization.Serializable

/**
 * What a signed-out TV shows of a paired device's library. It only holds what the TV needs to list and play it, so
 * account data such as library tokens never leaves the device. Playlist songs are requested one playlist at a time.
 */
@Serializable
data class PhoneLibrary(
    val likedSongs: List<SongItem> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val artists: List<ArtistItem> = emptyList(),
) {
    fun encode(): ByteArray = DcJson.encodeToString(limited()).compress()

    /** Also applied on arrival, so one device cannot fill the TV's storage. */
    private fun limited() =
        PhoneLibrary(
            likedSongs = likedSongs.forTv(),
            playlists = playlists.take(MAX_PLAYLISTS).map { it.forTv() },
            albums = albums.take(MAX_ITEMS).map { it.forTv() },
            artists = artists.take(MAX_ITEMS).map { ArtistItem(it.id, it.title, it.thumbnail.remoteUrl()) },
        )

    companion object {
        private const val MAX_SONGS = 10_000
        private const val MAX_PLAYLISTS = 500
        private const val MAX_ITEMS = 5_000
        private const val MAX_JSON_BYTES = 32 * 1024 * 1024

        /** Returns null when [bytes] are not a library. */
        fun decode(bytes: ByteArray): PhoneLibrary? =
            runCatching { DcJson.decodeFromString<PhoneLibrary>(bytes.decompress()).limited() }.getOrNull()

        fun encodeSongs(songs: List<SongItem>): ByteArray = DcJson.encodeToString(songs.forTv()).compress()

        fun decodeSongs(bytes: ByteArray): List<SongItem>? =
            runCatching { DcJson.decodeFromString<List<SongItem>>(bytes.decompress()).forTv() }.getOrNull()

        private fun String.compress() = compressListenTogetherPayload(encodeToByteArray())

        private fun ByteArray.decompress() = decompressListenTogetherPayload(this, MAX_JSON_BYTES).decodeToString()

        // A signed-out TV can play neither files on the other device nor songs uploaded to its account.
        private fun List<SongItem>.forTv() =
            asSequence()
                .filter { it.isDeviceConnectShareable && !it.isUploaded && !it.isUnavailable }
                .take(MAX_SONGS)
                .map { it.forTv() }
                .toList()

        private fun SongItem.forTv() =
            SongItem(
                id = id,
                title = title,
                thumbnail = thumbnail.remoteUrl(),
                artists = artists.withoutThumbnails(),
                album = album?.let { AlbumTiny(it.id, it.name) },
                duration = duration,
                isExplicit = isExplicit,
                musicVideoType = musicVideoType,
            )

        private fun PlaylistItem.forTv() =
            PlaylistItem(
                id = id,
                title = title,
                thumbnail = thumbnail.remoteUrl(),
                songCount = songCount,
                isLocal = isLocal,
                artworkThumbnails = artworkThumbnails.mapNotNull { it.remoteUrl() }.take(MAX_ARTWORK),
            )

        private fun AlbumItem.forTv() =
            AlbumItem(
                id = id,
                title = title,
                thumbnail = thumbnail.remoteUrl(),
                artists = artists.withoutThumbnails(),
                year = year,
                playlistId = playlistId,
                isExplicit = isExplicit,
            )

        private fun List<ArtistTiny>.withoutThumbnails() = map { ArtistTiny(it.id, it.name) }

        // Custom covers are files on the other device.
        private fun String?.remoteUrl() = this?.takeIf { it.startsWith("https://") }

        private const val MAX_ARTWORK = 4
    }
}

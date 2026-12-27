package com.metrolist.android.playback

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.playback.smartReorderPlaylist

/** Plays [songs] of [playlistId] in the order that blends best. Returns what to tell the user, or null if other playback started. */
internal suspend fun PlayerConnection.playSmartReordered(
    playlistId: String,
    songs: List<SongItem>,
    title: String?,
): String? {
    val generation = reserveExplicitPlaybackGeneration()
    val order = smartReorderPlaylist(songs)
    if (generation != explicitPlaybackGeneration || order.songs.isEmpty()) return null
    queueMixId(playlistId)?.let { requestMixingAnalysis(order.unknown, it) }
    playQueue(order.songs, queueTitle = title, finite = true, shuffleModeEnabled = false, mixingOrigin = playlistId)
    return order.message
}

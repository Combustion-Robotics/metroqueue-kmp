package com.metrolist.shared.ui.mixing

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.PlaybackCrossfadeState
import kotlinx.coroutines.flow.StateFlow

/** What the playlist screens need from a player that can mix. */
interface MixingHost {
    val previewHost: TransitionPreviewHost

    /** The blend that is audible now. */
    val blend: StateFlow<PlaybackCrossfadeState<SongItem>?>

    /** Finds the beats, tempo and key of [songs] in the background. */
    fun analyze(
        playlistId: String,
        songs: List<SongItem>,
    )

    /** Like [analyze], but for songs the user asked about, which may be downloaded for it. */
    fun requestAnalysis(
        playlistId: String,
        songs: List<SongItem>,
    )
}

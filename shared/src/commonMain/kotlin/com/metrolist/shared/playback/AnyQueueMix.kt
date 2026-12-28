package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.model.isVideoSong
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.settings.Settings

/** Takes the place of a playlist id where Mix covers every queue. No YouTube or local playlist id contains a colon. */
const val ANY_QUEUE_MIX = "mix:any-queue"

/** What a queue that started from the playlist [origin] is mixed as: that playlist, [ANY_QUEUE_MIX], or null without Mix. */
fun queueMixId(origin: String?): String? = origin?.takeIf(MixedPlaylists::isMixed) ?: ANY_QUEUE_MIX.takeIf(MixedPlaylists::isMixed)

/** What [outgoing] to [incoming] is mixed as, or null when they don't blend. The playlist's own Mix comes first. */
fun pairMixId(
    origin: String?,
    shuffled: Boolean,
    outgoing: SongItem?,
    incoming: SongItem,
): String? =
    when {
        isMixingTransition(origin, shuffled, outgoing, incoming) -> origin
        outgoing != null && MixedPlaylists.isMixed(ANY_QUEUE_MIX) && blendsInAnyQueue(outgoing, incoming) -> ANY_QUEUE_MIX
        else -> null
    }

private fun blendsInAnyQueue(
    outgoing: SongItem,
    incoming: SongItem,
): Boolean {
    // A mixed music video plays its own audio, and outside a mixed playlist the album track is the better one.
    if (outgoing.isPodcast || incoming.isPodcast || outgoing.isVideoSong || incoming.isVideoSong) return false
    // Albums keep their own transitions, as with crossfade. One song on its own asks whether it can be a side of a blend.
    return outgoing.id == incoming.id || !Settings.shared.crossfadeGapless || !songsShareAlbum(outgoing, incoming)
}

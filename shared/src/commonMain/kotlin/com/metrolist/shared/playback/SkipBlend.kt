package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings

/** How long both songs overlap after a skip. Shorter than a crossfade, so the skip still feels immediate. */
const val SKIP_BLEND_MS = 1_000L

/** Whether skipping from [outgoing] to [incoming] blends them when the next song is already loaded. */
fun blendsOnSkip(
    outgoing: SongItem?,
    incoming: SongItem?,
): Boolean =
    Settings.shared.crossfadeEnabled && Settings.shared.crossfadeOnSkip &&
        outgoing != null && !outgoing.isPodcast && incoming != null && !incoming.isPodcast

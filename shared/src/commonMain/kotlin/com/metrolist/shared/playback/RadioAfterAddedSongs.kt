package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.milliseconds

private const val TRANSITION_POLL_MS = 500L

/**
 * With [Settings.newRadioAfterAddedSongs] on, calls [startRadio] when playback reaches the last song the user queued and a radio
 * or shuffled songs would follow it. Replacing the queue cuts a running transition, so it waits until [isInTransition] is false.
 */
suspend fun startRadioAfterAddedSongs(
    queue: StateFlow<MusicQueueState>,
    isPlaying: StateFlow<Boolean>,
    isRadioQueue: () -> Boolean,
    isShuffled: () -> Boolean,
    isInTransition: () -> Boolean,
    canStartRadio: () -> Boolean,
    startRadio: (SongItem) -> Unit,
) {
    var previousKey: Long? = null
    var seedId: String? = null
    queue
        .map { it.entries.getOrNull(it.currentIndex) }
        .distinctUntilChangedBy { it?.key }
        .collectLatest { entry ->
            // A song that was already current when its queue was restored did not follow another one.
            val advanced = previousKey != null
            previousKey = entry?.key
            // The seed is still a song the user queued, under a new key, once its radio has replaced the queue.
            if (entry == null || entry.song.id == seedId) return@collectLatest
            seedId = null
            if (!advanced || !Settings.shared.newRadioAfterAddedSongs) return@collectLatest
            isPlaying.first { it }
            while (isInTransition()) delay(TRANSITION_POLL_MS.milliseconds)
            val state = queue.value
            if (state.entries.getOrNull(state.currentIndex)?.key != entry.key ||
                !state.endsAddedSongs(isRadioQueue(), isShuffled()) ||
                !PlaybackNetworkStateStore.current.connected || !canStartRadio()
            ) {
                return@collectLatest
            }
            seedId = entry.song.id
            startRadio(entry.song)
        }
}

private fun MusicQueueState.endsAddedSongs(
    isRadioQueue: Boolean,
    isShuffled: Boolean,
): Boolean {
    val current = entries.getOrNull(currentIndex)?.song ?: return false
    if (current.queueSourceTitle != QUEUE_SOURCE_ADDED_MANUALLY || current.isLocal || current.isUploaded || current.isPodcast) return false
    val next = entries.getOrNull(currentIndex + 1)?.song ?: return isRadioQueue
    return next.queueSourceTitle != QUEUE_SOURCE_ADDED_MANUALLY &&
        (isRadioQueue || isShuffled || next.queueSourceTitle.isRecommendationGeneratedQueueSource())
}

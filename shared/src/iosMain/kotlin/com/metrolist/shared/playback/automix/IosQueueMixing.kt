package com.metrolist.shared.playback.automix

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.ANY_QUEUE_MIX
import com.metrolist.shared.playback.MixingTransitionChanges
import com.metrolist.shared.playback.MusicPlayer
import com.metrolist.shared.playback.MusicQueueSnapshot
import com.metrolist.shared.playback.PlaybackCrossfadeController
import com.metrolist.shared.playback.mixingPair
import com.metrolist.shared.playback.normalizationGain
import com.metrolist.shared.playback.pairMixId
import com.metrolist.shared.playback.queueMixId
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.storage.IosMixSources
import com.metrolist.shared.ui.mixing.MixingHost
import com.metrolist.shared.ui.mixing.TransitionPreviewHost
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val PLAYER_CHECK_MS = 1_000L

/** Decides which songs of the iPhone queue blend, and keeps the blend into the next one ready in [player]. */
internal class IosQueueMixing(
    private val player: MusicPlayer,
    private val database: MusicDatabase,
    private val scope: CoroutineScope,
    private val sources: IosMixSources,
    private val pausePlayback: suspend () -> Boolean,
) : MixingHost {
    /** The playlist the queue plays in its own order, whose Mix applies to it. */
    var origin by mutableStateOf<String?>(null)

    private val analysis by lazy { Automix.analysisQueue(scope, database.dao(), player.queueState, source = sources::file) }

    private val audibleBlend = PlaybackCrossfadeController<SongItem>()
    override val blend = audibleBlend.state

    /** Whether suggested songs, which belong to no playlist, blend too. */
    val mixesEveryQueue: Boolean get() = Automix.isSupported && MixedPlaylists.isMixed(ANY_QUEUE_MIX)

    fun start() {
        if (!Automix.isSupported) return
        scope.launch { snapshotFlow { queueMixId(origin) }.collect { updatePlayer() } }
        scope.launch {
            combine(player.currentPosition, player.currentSong, player.mixRevision) { position, song, _ -> position to song }
                .collect { (position, song) ->
                    val (next, progress) =
                        player.mixProgress(position) ?: run {
                            audibleBlend.cancel()
                            return@collect
                        }
                    if (blend.value == null) audibleBlend.start(next, song, isMix = true)
                    audibleBlend.update(progress)
                }
        }
    }

    fun updatePlayer() {
        player.mixing = Automix.isSupported && queueMixId(origin) != null
    }

    fun mixIdOf(
        shuffled: Boolean,
        from: SongItem?,
        next: SongItem,
    ): String? = if (Automix.isSupported) pairMixId(origin, shuffled, from, next) else null

    /** Unshuffling keeps the played songs in front, even when they are no longer in playlist order. */
    fun beforeUnshuffle(queue: MusicQueueSnapshot) {
        if ((0..queue.currentIndex).any { queue.originalIndices.getOrNull(it) != it }) origin = null
    }

    override fun analyze(
        playlistId: String,
        songs: List<SongItem>,
    ) {
        if (Automix.isSupported && songs.isNotEmpty()) analysis.enqueue(playlistId, songs)
    }

    override fun requestAnalysis(
        playlistId: String,
        songs: List<SongItem>,
    ) {
        if (Automix.isSupported && songs.isNotEmpty()) analysis.request(playlistId, songs)
    }

    /** Prepares the blend from [from] to the already prepared [next], again after every change to it, until cancelled. */
    suspend fun follow(
        mixId: String,
        from: SongItem,
        next: SongItem,
        resource: PlaybackResource,
    ) {
        val gain =
            snapshotFlow { resource.normalizationGain() / player.currentPlaybackResource.value.normalizationGain() }.distinctUntilChanged()
        val edits = MixingTransitionChanges.forPair(mixId, from.id, next.id, includeCurrent = true)
        combine(edits, gain, player.mixRevision) { _, incomingGain, _ -> incomingGain }.collectLatest { incomingGain ->
            if (player.isMixAudible) return@collectLatest
            analysis.enqueueAndAwait(mixId, listOf(from, next))
            while (player.mixSampleRate(next.id) == null) delay(PLAYER_CHECK_MS)
            val transition =
                Automix.renderForQueue(
                    current = player.currentPlaybackResource.value,
                    next = resource,
                    pair = { database.dao().mixingPair(mixId, from.id, next.id) },
                    outgoingFile = { sources.file(from, urgent = true) },
                    incomingFile = { sources.file(next, urgent = true) },
                    playbackPosition = player.currentPosition,
                    positionMs = player::currentPositionMs,
                    isCurrent = { player.currentSong.value?.id == from.id && MixedPlaylists.isMixed(mixId) },
                    lead = AUTOMIX_REPLACE_LEAD_MS,
                    outputSampleRate = { player.mixSampleRate(next.id) },
                    incomingGain = incomingGain,
                )
            if (player.isMixAudible) return@collectLatest
            // A pair that is set to no transition, or whose edit came too late, changes without a blend.
            if (transition == null || !player.armMix(next.id, transition, incomingGain)) player.disarmMix(retry = false)
        }
    }

    override val previewHost =
        TransitionPreviewHost(
            source = { song ->
                sources.file(song, urgent = true)?.let { MixPreviewSource(it.path, sources.resource(song).normalizationGain()) }
            },
            pausePlayback = pausePlayback,
            playbackStarts = player.isPlaying.drop(1).filter { it },
            volume = player.volume,
            analyzeFirst = { playlistId, songs -> analysis.focus(playlistId, songs) },
            stopAnalyzingFirst = { songs -> analysis.unfocus(songs) },
        )
}

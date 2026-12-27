@file:OptIn(ExperimentalForeignApi::class)

package com.metrolist.shared.playback.automix

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.automaticallyWaitsToMinimizeStalling
import platform.AVFoundation.cancelPendingPrerolls
import platform.AVFoundation.currentItem
import platform.AVFoundation.pause
import platform.AVFoundation.prerollAtRate
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setRate
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.timebase
import platform.CoreMedia.CMClockGetHostTimeClock
import platform.CoreMedia.CMClockGetTime
import platform.CoreMedia.CMSyncConvertTime
import platform.CoreMedia.CMTimeAdd
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimebaseGetRate

private const val HANDOFF_FADE_MS = 40L

/** The next player is started this long before it is heard, on the exact host time of the blend's end. */
private const val SCHEDULE_LEAD_MS = 3_000L

/** The outgoing song is let go this long after the blend, when its fade has left the output. */
private const val RELEASE_MS = 150L

// A start time that has nearly passed is missed by the player.
private const val MIN_START_LEAD_SECONDS = 0.15
private const val HOST_TIME_SCALE = 1_000_000_000

/**
 * Starts [incoming] at the frame where the blend inside [outgoing] ends. AVPlayer cannot join two streams at a chosen
 * frame, so both play the same audio for [HANDOFF_FADE_MS] and [IosMixTap] fades from one to the other.
 */
internal class IosMixHandoff(
    private val transition: AutomixTransition,
    private val outgoing: AVPlayer,
    private val incoming: AVPlayer,
    private val incomingTap: IosMixTap,
    private val scope: CoroutineScope,
    outgoingDurationMs: Long,
    private val onReady: () -> Unit,
) {
    val startMs = transition.fadeStartMs
    val endMs = transition.endFrame * 1000L / transition.sampleRate
    val scheduleMs = endMs - SCHEDULE_LEAD_MS
    val releaseMs = endMs + RELEASE_MS

    // A song that ends right after its blend has nothing left to fade under.
    private val fadeMs = (outgoingDurationMs - endMs).coerceIn(1L, HANDOFF_FADE_MS)
    val tailFrames = mixFrameAt(fadeMs, transition.sampleRate).toInt()

    private var generation = 0
    private var ready = false
    private var scheduled = false

    fun progressAt(positionMs: Long): Float = transition.progressAt(positionMs)

    /** Loads the next song's audio at the frame it takes over from. */
    fun prepare() {
        val current = ++generation
        ready = false
        scheduled = false
        incoming.pause()
        incoming.cancelPendingPrerolls()
        // Needed for a start at a host time.
        incoming.automaticallyWaitsToMinimizeStalling = false
        val rate = incomingTap.sampleRate.takeIf { it > 0 } ?: transition.sampleRate
        incomingTap.clear()
        incomingTap.fadeIn(mixFrameAt(transition.nextStartMs, rate), mixFrameAt(fadeMs, rate).toInt())
        val zero = CMTimeMake(0, 1)
        incoming.seekToTime(resumeTime(), toleranceBefore = zero, toleranceAfter = zero) { sought ->
            scope.launch {
                if (current != generation || !sought) return@launch
                // AVPlayer throws when it is asked to preroll before the item is ready or while it plays.
                if (incoming.currentItem?.status != AVPlayerItemStatusReadyToPlay || incoming.rate != 0f) return@launch
                incoming.prerollAtRate(1f) { loaded ->
                    scope.launch {
                        if (current != generation || !loaded) return@launch
                        ready = true
                        onReady()
                    }
                }
            }
        }
    }

    /** Follows the outgoing song. [isPlaying] is false while it waits for data. */
    fun update(
        positionMs: Long,
        isPlaying: Boolean,
    ) {
        if (scheduled && !isPlaying && positionMs < endMs) {
            prepare()
        } else if (!scheduled && ready && isPlaying && positionMs >= scheduleMs) {
            schedule()
        }
    }

    private fun schedule() {
        val timebase = outgoing.currentItem?.timebase ?: return
        if (CMTimebaseGetRate(timebase) != 1.0) return
        val clock = CMClockGetHostTimeClock()
        val end = CMTimeMake(transition.endFrame, transition.sampleRate)
        val host = CMSyncConvertTime(end, fromClockOrTimebase = timebase, toClockOrTimebase = clock)
        val lead = CMTimeGetSeconds(host) - CMTimeGetSeconds(CMClockGetTime(clock))
        if (!lead.isFinite()) return
        // Coming too late, for example after a pause during the blend, starts the song a little further in.
        val delay = CMTimeMakeWithSeconds((MIN_START_LEAD_SECONDS - lead).coerceAtLeast(0.0), HOST_TIME_SCALE)
        incoming.setRate(1f, time = CMTimeAdd(resumeTime(), delay), atHostTime = CMTimeAdd(host, delay))
        scheduled = true
    }

    /** Undoes a planned start, for a pause or a seek of the outgoing song. */
    fun reset() {
        if (scheduled) prepare()
    }

    /** Leaves [incoming] to its new owner. Returns whether it already plays. */
    fun finish(): Boolean {
        generation++
        incoming.automaticallyWaitsToMinimizeStalling = true
        return scheduled && incoming.timeControlStatus != AVPlayerTimeControlStatusPaused
    }

    /** Puts [incoming] back at the start of its song, for the ordinary change. */
    fun cancel() {
        generation++
        incoming.pause()
        incoming.cancelPendingPrerolls()
        incoming.automaticallyWaitsToMinimizeStalling = true
        incomingTap.clear()
        val zero = CMTimeMake(0, 1)
        incoming.seekToTime(zero, toleranceBefore = zero, toleranceAfter = zero)
    }

    private fun resumeTime() = CMTimeMake(mixFrameAt(transition.nextStartMs, transition.sampleRate), transition.sampleRate)
}

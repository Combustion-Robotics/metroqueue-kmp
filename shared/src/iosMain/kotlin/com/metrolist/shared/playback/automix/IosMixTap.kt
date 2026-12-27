@file:OptIn(ExperimentalForeignApi::class)

package com.metrolist.shared.playback.automix

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.get
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import platform.CoreAudioTypes.AudioBufferList
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.roundToLong

// Rounding between a track's time scale and its frames. A real jump is far larger.
private const val CLOCK_SLACK_FRAMES = 64L

/** Media time as frames at [rate]. */
internal fun mixFrameAt(
    milliseconds: Long,
    rate: Int,
): Long = (milliseconds * rate / 1000.0).roundToLong()

/**
 * Mix's part of an item's audio tap. In the outgoing song it plays the rendered blend in place of the song's own samples,
 * then hands over: the start of the next song fades out here while the next player's tap fades the same audio in.
 * [process] runs on the audio thread, so it neither allocates nor locks; everything it needs is swapped in as one object.
 */
internal class IosMixTap {
    private class Splice(
        val transition: AutomixTransition,
        val tailGain: Float,
        val tailFrames: Int,
    )

    private class FadeIn(
        val startFrame: Long,
        val frames: Int,
    )

    @Volatile private var splice: Splice? = null

    @Volatile private var fadeIn: FadeIn? = null

    @Volatile private var nextFrame = -1L

    /** The rate of the frames the tap gets, or 0 while it is not prepared. */
    @Volatile var sampleRate = 0

    /** False when the audio of the blend's start was already handed to the output, or has another sample rate. */
    fun arm(
        transition: AutomixTransition,
        tailGain: Float,
        tailFrames: Int,
    ): Boolean {
        if (transition.sampleRate != sampleRate || nextFrame > transition.startFrame) return false
        splice = Splice(transition, tailGain, tailFrames)
        return true
    }

    fun fadeIn(
        startFrame: Long,
        frames: Int,
    ) {
        fadeIn = FadeIn(startFrame, frames)
    }

    fun clear() {
        splice = null
        fadeIn = null
    }

    /** Forgets the position, for a seek whose audio did not arrive yet. */
    fun resetClock() {
        nextFrame = -1L
    }

    fun process(
        buffers: CPointer<AudioBufferList>,
        frames: Int,
        channels: Int,
        startSeconds: Double,
    ) {
        val rate = sampleRate
        if (rate <= 0 || frames <= 0 || channels <= 0) return
        val expected = nextFrame
        val reported = if (startSeconds.isFinite()) (startSeconds * rate).roundToLong() else expected
        val first = if (expected >= 0L && abs(reported - expected) <= CLOCK_SLACK_FRAMES) expected else reported
        if (first < 0L) return
        nextFrame = first + frames
        val splice = splice
        val fadeIn = fadeIn
        val spliced = splice != null && splice.transition.sampleRate == rate && first + frames > splice.transition.startFrame
        val fades = fadeIn != null && first + frames > fadeIn.startFrame
        if (!spliced && !fades) return

        val planar = buffers.pointed.mNumberBuffers.toInt() == channels
        if (!planar && buffers.pointed.mNumberBuffers != 1u) return
        val stride = if (planar) 1 else channels
        for (channel in 0 until channels) {
            val buffer = buffers.pointed.mBuffers[if (planar) channel else 0]
            if (buffer.mDataByteSize.toLong() < frames.toLong() * stride * Float.SIZE_BYTES) return
            val samples = buffer.mData?.reinterpret<FloatVar>() ?: return
            val offset = if (planar) 0 else channel
            for (index in 0 until frames) {
                val at = offset + index * stride
                val frame = first + index
                var sample = samples[at]
                if (spliced) sample = splice!!.sampleAt(frame, channel, channels, sample)
                if (fades) sample *= fadeIn!!.gainAt(frame)
                samples[at] = sample
            }
        }
        // A later seek back to this place plays the song as it is.
        if (fades && first + frames >= fadeIn!!.startFrame + fadeIn.frames && this.fadeIn === fadeIn) this.fadeIn = null
    }

    private fun FadeIn.gainAt(frame: Long): Float =
        when {
            frame < startFrame || frame >= startFrame + frames -> 1f
            else -> (frame - startFrame + 1).toFloat() / (frames + 1)
        }

    private fun Splice.sampleAt(
        frame: Long,
        channel: Int,
        channels: Int,
        original: Float,
    ): Float {
        if (frame < transition.startFrame) return original
        if (frame < transition.endFrame) {
            val index = (frame - transition.startFrame).toInt()
            val mixed = stereo(channel, channels) { side -> pcm16(index * 2 + side) } * transition.headroom
            val entry = entryBlendFrames(transition.sampleRate)
            return if (index >= entry) mixed else original + (mixed - original) * (index.toFloat() / entry)
        }
        val tail = (frame - transition.endFrame).toInt()
        val at = transition.resumePcm.size / 4 + tail
        if (tail >= tailFrames || at * 2 + 1 >= transition.resumePcm.size) return 0f
        val gain = 1f - (tail + 1).toFloat() / (tailFrames + 1)
        return stereo(channel, channels) { side -> transition.resumePcm[at * 2 + side] } * tailGain * gain
    }

    private fun Splice.pcm16(index: Int): Float {
        val pcm = transition.pcm
        return ((pcm[index * 2 + 1].toInt() shl 8) or (pcm[index * 2].toInt() and 0xff)) / 32768f
    }

    private inline fun stereo(
        channel: Int,
        channels: Int,
        read: (Int) -> Float,
    ): Float =
        when {
            channels == 1 -> (read(0) + read(1)) / 2f
            channel < 2 -> read(channel)
            else -> 0f
        }
}

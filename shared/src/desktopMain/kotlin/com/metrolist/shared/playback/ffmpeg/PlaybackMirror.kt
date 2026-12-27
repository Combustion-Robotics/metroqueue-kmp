package com.metrolist.shared.playback.ffmpeg

import java.util.concurrent.CopyOnWriteArrayList

const val MIRROR_SAMPLE_RATE = 48_000
const val MIRROR_CHANNELS = 2

// Outputs accept PCM in device-sized steps. Starting later than the first samples keeps those steps inaudible.
private const val PREBUFFER_SAMPLES = MIRROR_SAMPLE_RATE * MIRROR_CHANNELS / 10
private const val CAPACITY_SAMPLES = MIRROR_SAMPLE_RATE * MIRROR_CHANNELS

/**
 * Hands the audio that the music player sends to the sound device to other listeners, with its effects, transitions and
 * normalization but without the volume that the user set for this device.
 */
object PlaybackMirror {
    private val streams = CopyOnWriteArrayList<PlaybackMirrorStream>()

    internal val isActive: Boolean get() = streams.isNotEmpty()

    fun open(): PlaybackMirrorStream {
        lateinit var stream: PlaybackMirrorStream
        stream = PlaybackMirrorStream { val _ = streams.remove(stream) }
        streams += stream
        return stream
    }

    internal fun write(
        output: AudioRenderer,
        format: AudioOutputFormat,
        pcm: ByteArray,
    ) = streams.forEach { it.write(output, format, pcm) }

    internal fun clear(output: AudioRenderer) = streams.forEach { it.clear(output) }
}

/** One listener's queue of 48 kHz stereo PCM. Outputs that play at the same time, such as during a crossfade, are summed. */
class PlaybackMirrorStream internal constructor(
    private val onClose: () -> Unit,
) : AutoCloseable {
    private val queues = mutableMapOf<AudioRenderer, MirrorQueue>()
    private var mix = IntArray(0)
    private var closed = false

    /** Fills [samples] with the next interleaved PCM16 samples. Returns false while nothing is playing. */
    @Synchronized
    fun read(samples: ShortArray): Boolean {
        if (mix.size != samples.size) mix = IntArray(samples.size)
        mix.fill(0)
        // Every queue has to advance, so this cannot stop at the first one with audio.
        val playing = queues.values.count { it.addTo(mix) } > 0
        if (!playing) return false
        for (i in samples.indices) {
            samples[i] = mix[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return true
    }

    @Synchronized
    internal fun write(
        output: AudioRenderer,
        format: AudioOutputFormat,
        pcm: ByteArray,
    ) {
        if (!closed) queues.getOrPut(output) { MirrorQueue(format) }.write(pcm)
    }

    @Synchronized
    internal fun clear(output: AudioRenderer) {
        queues.remove(output)?.close()
    }

    override fun close() {
        onClose()
        synchronized(this) {
            closed = true
            queues.values.forEach(MirrorQueue::close)
            queues.clear()
        }
    }
}

private class MirrorQueue(
    private val format: AudioOutputFormat,
) : AutoCloseable {
    private val resampler =
        if (format.sampleRate != MIRROR_SAMPLE_RATE && AudioTempoProcessor.available) {
            AudioTempoProcessor(format.sampleRate, format.channels, speed = 1f, outputSampleRate = MIRROR_SAMPLE_RATE)
        } else {
            null
        }
    private val samples = ShortArray(CAPACITY_SAMPLES)
    private var start = 0
    private var size = 0
    private var ready = false

    fun write(pcm: ByteArray) {
        if (resampler != null) {
            resampler.process(pcm, ::append)
        } else if (format.sampleRate == MIRROR_SAMPLE_RATE) {
            append(pcm)
        }
    }

    private fun append(pcm: ByteArray) {
        val frameSize = format.channels * Short.SIZE_BYTES
        val right = if (format.channels > 1) Short.SIZE_BYTES else 0
        for (frame in 0..pcm.size - frameSize step frameSize) {
            if (size == CAPACITY_SAMPLES) {
                start = (start + MIRROR_CHANNELS) % CAPACITY_SAMPLES
                size -= MIRROR_CHANNELS
            }
            val end = (start + size) % CAPACITY_SAMPLES
            samples[end] = sampleAt(pcm, frame)
            samples[end + 1] = sampleAt(pcm, frame + right)
            size += MIRROR_CHANNELS
        }
        if (size >= PREBUFFER_SAMPLES) ready = true
    }

    fun addTo(mix: IntArray): Boolean {
        if (!ready) return false
        val count = minOf(size, mix.size)
        for (i in 0 until count) mix[i] += samples[(start + i) % CAPACITY_SAMPLES].toInt()
        start = (start + count) % CAPACITY_SAMPLES
        size -= count
        if (count < mix.size) ready = false
        return count > 0
    }

    override fun close() {
        resampler?.close()
    }
}

private fun sampleAt(
    pcm: ByteArray,
    index: Int,
): Short = ((pcm[index].toInt() and 0xff) or (pcm[index + 1].toInt() shl 8)).toShort()

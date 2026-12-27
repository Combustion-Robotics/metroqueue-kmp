@file:OptIn(ExperimentalForeignApi::class)

package com.metrolist.shared.playback.automix

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.outputLatency
import platform.AVFAudio.setActive
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val BUFFERED_SECONDS = 0.2
private const val BUFFER_POLL_MS = 5L
private val STALL_TIMEOUT = 3.seconds

internal actual fun openPreviewOutput(sampleRate: Int): PreviewOutput = IosPreviewOutput(sampleRate)

private class IosPreviewOutput(
    private val sampleRate: Int,
) : PreviewOutput {
    private val engine = AVAudioEngine()
    private val node = AVAudioPlayerNode()
    private val format = AVAudioFormat(standardFormatWithSampleRate = sampleRate.toDouble(), channels = 2u)
    private var written = 0L
    private var played = 0L

    init {
        engine.attachNode(node)
        engine.connect(node, to = engine.mainMixerNode, format = format)
        check(engine.startAndReturnError(null)) { "Could not start the preview output" }
        node.play()
    }

    // The clock starts with the first rendered buffer and stops with the engine, so it never runs backwards.
    override val playedFrames: Long
        get() {
            val time = node.lastRenderTime?.let(node::playerTimeForNodeTime)
            if (time != null && time.sampleTimeValid && time.sampleRate > 0.0) {
                val heard = time.sampleTime / time.sampleRate - AVAudioSession.sharedInstance().outputLatency
                played = (heard * sampleRate).toLong().coerceIn(played, maxOf(played, written))
            }
            return played
        }

    override fun write(
        samples: ShortArray,
        frames: Int,
        isStopped: () -> Boolean,
    ) {
        val latency = (AVAudioSession.sharedInstance().outputLatency * sampleRate).toLong()
        val room = (BUFFERED_SECONDS * sampleRate).toLong() + latency
        var last = playedFrames
        var moved = TimeSource.Monotonic.markNow()
        while (written - last > room) {
            if (isStopped()) return
            // A route change stops the engine for good.
            check(engine.running && moved.elapsedNow() < STALL_TIMEOUT) { "Preview output stopped" }
            sleepThread(BUFFER_POLL_MS)
            val now = playedFrames
            if (now != last) moved = TimeSource.Monotonic.markNow()
            last = now
        }
        val buffer = checkNotNull(AVAudioPCMBuffer(pCMFormat = format, frameCapacity = frames.toUInt()))
        buffer.frameLength = frames.toUInt()
        val data = checkNotNull(buffer.floatChannelData)
        for (channel in 0..1) {
            val target = checkNotNull(data[channel])
            for (frame in 0 until frames) target[frame] = samples[frame * 2 + channel] / 32768f
        }
        node.scheduleBuffer(buffer, completionHandler = null)
        written += frames
    }

    override fun close() {
        node.stop()
        engine.stop()
    }
}

internal actual fun requestPreviewFocus(onLost: () -> Unit): (() -> Unit)? {
    val session = AVAudioSession.sharedInstance()
    if (!session.setCategory(AVAudioSessionCategoryPlayback, error = null) || !session.setActive(true, error = null)) return null
    val center = NSNotificationCenter.defaultCenter
    val observers =
        listOf(
            Triple(AVAudioSessionInterruptionNotification, AVAudioSessionInterruptionTypeKey, AVAudioSessionInterruptionTypeBegan),
            Triple(
                AVAudioSessionRouteChangeNotification,
                AVAudioSessionRouteChangeReasonKey,
                AVAudioSessionRouteChangeReasonOldDeviceUnavailable,
            ),
        ).map { (name, key, value) ->
            center.addObserverForName(name, `object` = session, queue = NSOperationQueue.mainQueue) { notification ->
                if ((notification?.userInfo?.get(key) as? NSNumber)?.unsignedLongValue == value) onLost()
            }
        }
    // The player shares this session, so it stays active.
    return { observers.forEach(center::removeObserver) }
}

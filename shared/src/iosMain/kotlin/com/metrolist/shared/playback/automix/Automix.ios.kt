@file:OptIn(ExperimentalForeignApi::class)

package com.metrolist.shared.playback.automix

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.metrolist.beatweave.MixCancelledException
import platform.AVFoundation.AVAssetReader
import platform.AVFoundation.AVAssetReaderStatusCompleted
import platform.AVFoundation.AVAssetReaderStatusReading
import platform.AVFoundation.AVAssetReaderTrackOutput
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.tracksWithMediaType
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.CoreFoundation.CFRelease
import platform.CoreMedia.CMBlockBufferCopyDataBytes
import platform.CoreMedia.CMBlockBufferGetDataLength
import platform.CoreMedia.CMSampleBufferGetDataBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.NSProcessInfoThermalStateDidChangeNotification
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.thermalState
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryState
import platform.UIKit.UIDeviceBatteryStateDidChangeNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.QOS_CLASS_DEFAULT
import platform.posix.QOS_CLASS_UTILITY
import platform.posix.pthread_set_qos_class_self_np
import kotlin.math.roundToInt
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

/** What the editor's preview is decoded at. A song in another rate is converted by AVFoundation. */
private const val DEFAULT_SAMPLE_RATE = 48_000
private const val TIME_SCALE = 48_000
private const val MAX_PACE_MS = 1_000L

actual data class AutomixFile actual constructor(
    val path: String,
)

// A captured song reaches the song cache, whose rows the analysis queue already follows.
internal actual val completedPlaybackCaptures: Flow<String> = emptyFlow()

internal actual fun sleepThread(milliseconds: Long) = NSThread.sleepForTimeInterval(milliseconds / 1000.0)

internal actual fun automixPlatform(): AutomixPlatform? {
    val inBackground = MutableStateFlow(false)
    val charging = MutableStateFlow(false)
    val heat = MutableStateFlow(NSProcessInfo.processInfo.thermalState)
    observe(UIApplicationDidEnterBackgroundNotification) { inBackground.value = true }
    observe(UIApplicationWillEnterForegroundNotification) { inBackground.value = false }
    observe(NSProcessInfoThermalStateDidChangeNotification) { heat.value = NSProcessInfo.processInfo.thermalState }

    fun readCharging() {
        val state = UIDevice.currentDevice.batteryState
        charging.value =
            state == UIDeviceBatteryState.UIDeviceBatteryStateCharging || state == UIDeviceBatteryState.UIDeviceBatteryStateFull
    }
    dispatch_async(dispatch_get_main_queue()) {
        UIDevice.currentDevice.batteryMonitoringEnabled = true
        observe(UIDeviceBatteryStateDidChangeNotification, ::readCharging)
        readCharging()
    }
    var worked = TimeSource.Monotonic.markNow()
    return AutomixPlatform(
        pauseReason = { urgent ->
            heat.map { state ->
                val hot =
                    state == NSProcessInfoThermalState.NSProcessInfoThermalStateCritical ||
                        (!urgent && state == NSProcessInfoThermalState.NSProcessInfoThermalStateSerious)
                if (hot) AnalysisWait.HEAT else null
            }
        },
        analyzeAhead = combine(charging, inBackground) { onCharger, background -> onCharger && !background },
        enterBackground = {
            val _ = pthread_set_qos_class_self_np(QOS_CLASS_UTILITY, 0)
            val restore = {
                val _ = pthread_set_qos_class_self_np(QOS_CLASS_DEFAULT, 0)
            }
            restore
        },
        pace = {
            // iOS ends a background app that uses most of a core for a minute, so work at most half the time there.
            if (inBackground.value) {
                val busy = worked.elapsedNow().toDouble(DurationUnit.MILLISECONDS).toLong()
                sleepThread(busy.coerceIn(0L, MAX_PACE_MS))
            }
            worked = TimeSource.Monotonic.markNow()
        },
    )
}

private fun observe(
    name: String?,
    block: () -> Unit,
) {
    // Kept for the whole process, like the engine they inform.
    val _ = NSNotificationCenter.defaultCenter.addObserverForName(name, `object` = null, queue = NSOperationQueue.mainQueue) { block() }
}

internal actual fun decodeAutomixTrack(
    source: AutomixFile,
    sampleRate: Int?,
    window: AutomixWindow,
    isCancelled: () -> Boolean,
): SongPcm {
    val rate = sampleRate ?: DEFAULT_SAMPLE_RATE
    val asset = localAsset(source)
    val start = window.startSeconds ?: (CMTimeGetSeconds(asset.duration) - window.seconds).coerceAtLeast(0.0)
    val song = SongPcm(rate, start, window.seconds)
    readPcm(asset, rate, channels = 2, start, window.seconds, isCancelled) { first, samples ->
        // Decoding may begin before or after the asked time. Keep every frame on the song's own clock.
        val offset = if (song.endFrame == song.startFrame) (first * rate - song.startFrame).roundToInt() * 2 else 0
        if (offset > 0) song.add(ShortArray(offset))
        val skipped = (-offset).coerceIn(0, samples.size)
        song.add(if (skipped == 0) samples else samples.copyOfRange(skipped, samples.size))
    }
    check(song.endFrame > song.startFrame) { "No audio decoded" }
    return song
}

internal actual fun decodeAutomixMono(
    source: AutomixFile,
    urgent: Boolean,
    isCancelled: () -> Boolean,
): MonoPcm {
    val song = MonoPcm()
    readPcm(localAsset(source), AUTOMIX_ANALYSIS_SAMPLE_RATE, channels = 1, 0.0, null, isCancelled) { first, samples ->
        if (song.size == 0) repeat((first * AUTOMIX_ANALYSIS_SAMPLE_RATE).roundToInt()) { song.add(0) }
        samples.forEach(song::add)
    }
    return song
}

private fun localAsset(source: AutomixFile) =
    AVURLAsset(
        uRL = NSURL.fileURLWithPath(source.path),
        options = mapOf(AVURLAssetPreferPreciseDurationAndTimingKey to true),
    )

/** Decodes 16-bit PCM of [asset] block by block on the calling thread, each with the media time of the very first frame. */
private fun readPcm(
    asset: AVURLAsset,
    sampleRate: Int,
    channels: Int,
    startSeconds: Double,
    seconds: Double?,
    isCancelled: () -> Boolean,
    onSamples: (firstSeconds: Double, samples: ShortArray) -> Unit,
) {
    val track = checkNotNull(asset.tracksWithMediaType(AVMediaTypeAudio).firstOrNull() as? AVAssetTrack) { "No audio track" }
    val reader = AVAssetReader(asset = asset, error = null)
    if (seconds != null) {
        reader.timeRange =
            CMTimeRangeMake(
                CMTimeMakeWithSeconds(startSeconds, TIME_SCALE),
                CMTimeMakeWithSeconds(seconds, TIME_SCALE),
            )
    }
    val output =
        AVAssetReaderTrackOutput(
            track = track,
            outputSettings =
                mapOf(
                    "AVFormatIDKey" to kAudioFormatLinearPCM,
                    "AVSampleRateKey" to sampleRate,
                    "AVNumberOfChannelsKey" to channels,
                    "AVLinearPCMBitDepthKey" to Short.SIZE_BITS,
                    "AVLinearPCMIsBigEndianKey" to false,
                    "AVLinearPCMIsFloatKey" to false,
                    "AVLinearPCMIsNonInterleaved" to false,
                ),
        )
    check(reader.canAddOutput(output)) { "Unsupported audio format" }
    reader.addOutput(output)
    check(reader.startReading()) { "Could not decode: ${reader.error?.localizedDescription}" }
    var first = Double.NaN
    try {
        while (reader.status == AVAssetReaderStatusReading) {
            if (isCancelled()) throw MixCancelledException()
            val ended =
                autoreleasepool {
                    val buffer = output.copyNextSampleBuffer() ?: return@autoreleasepool true
                    try {
                        if (first.isNaN()) first = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(buffer))
                        check(first.isFinite()) { "Decoded audio has no time" }
                        val data = checkNotNull(CMSampleBufferGetDataBuffer(buffer)) { "Decoded audio is empty" }
                        val count = CMBlockBufferGetDataLength(data).toInt() / (Short.SIZE_BYTES * channels) * channels
                        if (count > 0) {
                            val samples = ShortArray(count)
                            val status =
                                samples.usePinned {
                                    CMBlockBufferCopyDataBytes(data, 0uL, (count * Short.SIZE_BYTES).toULong(), it.addressOf(0))
                                }
                            // A missing block would shift every later sample against the media time.
                            check(status == 0) { "Could not read decoded audio: $status" }
                            onSamples(first, samples)
                        }
                    } finally {
                        CFRelease(buffer)
                    }
                    false
                }
            if (ended) break
        }
        check(reader.status == AVAssetReaderStatusCompleted) { "Decoding stopped: ${reader.error?.localizedDescription}" }
    } finally {
        reader.cancelReading()
    }
}

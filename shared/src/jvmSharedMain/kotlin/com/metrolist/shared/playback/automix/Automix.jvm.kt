package com.metrolist.shared.playback.automix

import com.metrolist.shared.playback.ffmpeg.DirectPlaybackCache
import kotlinx.coroutines.flow.Flow
import java.io.File

actual typealias AutomixFile = File

internal actual val completedPlaybackCaptures: Flow<String> get() = DirectPlaybackCache.completions

internal actual fun sleepThread(milliseconds: Long) = Thread.sleep(milliseconds)

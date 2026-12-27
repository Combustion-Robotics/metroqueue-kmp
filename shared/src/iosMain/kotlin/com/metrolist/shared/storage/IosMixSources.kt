package com.metrolist.shared.storage

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.playback.automix.AutomixFile
import com.metrolist.shared.playback.automix.automixCanDownload
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970

private const val KEPT_FILES = 4

/** Whole songs kept for a blend, its analysis or its preview while the song cache doesn't have them. */
internal val iosMixDirectory: String by lazy {
    val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
    "$caches/metrolist/automix"
}

/** Finds or fetches complete audio files, since analysis and blends decode parts of a song that are not played yet. */
@OptIn(ExperimentalForeignApi::class)
internal class IosMixSources(
    private val storage: IosAudioDownloadManager?,
    private val allowOpusRemux: Boolean,
    /** The stream the player has open for a song, which spares a second download. */
    private val loadedResource: (songId: String) -> PlaybackResource?,
    private val resolve: suspend (SongItem) -> PlaybackResource,
) {
    private val files = NSFileManager.defaultManager
    private val locks = List(8) { Mutex() }

    suspend fun resource(song: SongItem): PlaybackResource = loadedResource(song.id) ?: resolve(song)

    /** A complete copy of [song], even when the song cache is off. Only an [urgent] song is worth a download. */
    suspend fun file(
        song: SongItem,
        urgent: Boolean,
    ): AutomixFile? {
        if (storage == null) return null
        return try {
            storage.getCachedPlaybackResource(song, allowOpusRemux)?.localPath()?.let { return AutomixFile(it) }
            locks[(song.id.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
                withContext(Dispatchers.IO) { storedFile(song) } ?: copy(storage, song, urgent)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.w("IosMixSources", "No audio to mix ${song.id} with", error)
            null
        }
    }

    private fun prefix(song: SongItem) = "${safeAudioFileId(song.id)}."

    private fun storedFile(song: SongItem): AutomixFile? {
        val name = names().firstOrNull { it.startsWith(prefix(song)) } ?: return null
        val path = "$iosMixDirectory/$name"
        files.setAttributes(mapOf<Any?, Any?>(NSFileModificationDate to NSDate()), ofItemAtPath = path, error = null)
        return AutomixFile(path)
    }

    private suspend fun copy(
        storage: IosAudioDownloadManager,
        song: SongItem,
        urgent: Boolean,
    ): AutomixFile? {
        val loaded = withContext(Dispatchers.Main) { loadedResource(song.id) }
        loaded?.localPath()?.let { return AutomixFile(it) }
        if (loaded == null && (!urgent || !automixCanDownload() || song.isLocal || song.isPodcast)) return null
        val resource = loaded ?: resolve(song)
        resource.localPath()?.let { return AutomixFile(it) }
        val capture = withContext(Dispatchers.Main) { storage.playbackCache.acquire(resource) } ?: return null
        try {
            return withContext(Dispatchers.IO) {
                check(files.createDirectoryAtPath(iosMixDirectory, withIntermediateDirectories = true, attributes = null, error = null)) {
                    "Could not create the mix directory"
                }
                // AVFoundation picks the container parser from the file extension.
                val extension = iosAudioFileExtension(if (capture.isRemuxed) "audio/mp4" else resource.mimeType)
                val target = "$iosMixDirectory/${prefix(song)}${extension.removePrefix(".")}"
                val temporary = "$iosMixDirectory/.${NSUUID.UUID().UUIDString}"
                try {
                    // A loaded song is about to be played in full, so its bytes are needed anyway.
                    val _ = capture.copyCompleted(temporary) { loaded != null || automixCanDownload() }
                    check(files.moveItemAtPath(temporary, toPath = target, error = null)) { "Could not keep the mix audio" }
                } finally {
                    if (files.fileExistsAtPath(temporary)) files.removeItemAtPath(temporary, error = null)
                }
                trim(keep = target)
                AutomixFile(target)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { storage.playbackCache.release(capture) }
        }
    }

    private fun names(): List<String> =
        files
            .contentsOfDirectoryAtPath(iosMixDirectory, error = null)
            ?.filterIsInstance<String>()
            ?.filterNot { it.startsWith(".") }
            .orEmpty()

    private fun trim(keep: String) {
        names()
            .map { "$iosMixDirectory/$it" }
            .filter { it != keep }
            .sortedByDescending { path ->
                (files.attributesOfItemAtPath(path, error = null)?.get(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970 ?: 0.0
            }.drop(KEPT_FILES - 1)
            .forEach { files.removeItemAtPath(it, error = null) }
    }
}

private fun PlaybackResource.localPath(): String? = NSURL.URLWithString(url)?.takeIf { it.isFileURL() }?.path

package com.metrolist.shared.playlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.api.YouTubeRepository.PlaybackTrackingSession
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.deviceconnect.data.DeviceDataDeletions
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.playlist_upload_leftovers_name
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.playback.mixingPlaylistKey
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.storage.DownloadedPlaylists
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.IOException
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private const val UPLOAD_BATCH_SIZE = 100
private val uploadRequestTimeout = 60.seconds

sealed interface PlaylistUploadState {
    data class Offered(
        val playlist: PlaylistItem,
    ) : PlaylistUploadState

    data class Running(
        val name: String,
        val completed: Int = 0,
        val total: Int = 0,
    ) : PlaylistUploadState

    data class Finished(
        val name: String,
        val leftovers: Int,
        val leftoversName: String,
    ) : PlaylistUploadState

    /** [remoteCopyLeft] is set when the unfinished YouTube Music playlist could not be deleted again. */
    data class Failed(
        val name: String,
        val remoteCopyLeft: Boolean,
    ) : PlaylistUploadState
}

data class PlaylistUploadPreview(
    val songs: Int,
    val deviceFiles: Int,
)

private class PlaylistUploadException(
    val remoteCopyLeft: Boolean,
    cause: Throwable,
) : Exception(cause)

private class PlaylistUploadResult(
    val leftovers: Int,
    val leftoversName: String,
)

/** Turns a local playlist into a synced one. Lives above the menu that starts it, so the upload outlasts the menu and its screen. */
object PlaylistUploads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    var state by mutableStateOf<PlaylistUploadState?>(null)
        private set

    fun offer(playlist: PlaylistItem) {
        if (state !is PlaylistUploadState.Running) state = PlaylistUploadState.Offered(playlist)
    }

    fun start(
        playlist: PlaylistItem,
        database: MusicDatabase,
        repository: YouTubeRepository = GlobalYouTubeRepository.instance,
    ) {
        if (state is PlaylistUploadState.Running) return
        state = PlaylistUploadState.Running(playlist.title)
        job =
            scope.launch {
                state =
                    try {
                        val result =
                            uploadLocalPlaylist(database, repository, playlist.id) { completed, total ->
                                state = PlaylistUploadState.Running(playlist.title, completed, total)
                            }
                        PlaylistUploadState.Finished(playlist.title, result.leftovers, result.leftoversName)
                    } catch (error: Exception) {
                        val remoteCopyLeft = (error as? PlaylistUploadException)?.remoteCopyLeft == true
                        // A changed account also cancels requests, but only the user cancels this job.
                        if (currentCoroutineContext().isActive || remoteCopyLeft) {
                            Logger.w("PlaylistUpload", "Upload failed type=${(error.cause ?: error)::class.simpleName}")
                            PlaylistUploadState.Failed(playlist.title, remoteCopyLeft)
                        } else {
                            null
                        }
                    }
            }
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (state !is PlaylistUploadState.Running) state = null
    }
}

suspend fun MusicDatabase.playlistUploadPreview(playlistId: String): PlaylistUploadPreview {
    val id = dao().findPlaylistEntity(playlistId)?.id ?: playlistId
    val rows = dao().playlistSongs(id).first()
    return PlaylistUploadPreview(songs = rows.size, deviceFiles = rows.count { it.song.song.isLocal })
}

/**
 * Copies the playlist to the account and then links the stored playlist to that copy in one transaction, so a failure
 * leaves it as it was. Songs YouTube Music cannot hold move to a separate local playlist, because the next sync would
 * otherwise drop them.
 */
private suspend fun uploadLocalPlaylist(
    database: MusicDatabase,
    repository: YouTubeRepository,
    playlistId: String,
    onProgress: (completed: Int, total: Int) -> Unit,
): PlaylistUploadResult {
    val dao = database.dao()
    val session = repository.playbackTrackingSession()
    val entity = checkNotNull(dao.findPlaylistEntity(playlistId))
    check(entity.isEditable && remotePlaylistId(entity, playlistId) == null)
    val rows = dao.playlistSongs(entity.id).first()
    val maps = rows.map { it.map }
    val uploadable = rows.filterNot { it.song.song.isLocal }.map { it.map }
    check(rows.isEmpty() || uploadable.isNotEmpty()) { "Playlist has only device files" }
    val leftoversName = getString(Res.string.playlist_upload_leftovers_name, entity.name)
    onProgress(0, uploadable.size)

    // Cancelling must not lose the ID of a playlist that YouTube already created.
    val remoteId = withContext(NonCancellable) { repository.createPlaylist(entity.name).getOrThrow().removePrefix("VL") }
    var linked: PlaylistUploadResult? = null
    var leftoversId: String? = null
    try {
        currentCoroutineContext().ensureActive()
        entity.description?.takeIf(String::isNotBlank)?.let {
            repository.setPlaylistDescription(remoteId, it, session).getOrThrow()
        }
        val uploader = PlaylistSongUploader(repository, session, remoteId)
        uploadBatches(uploadable).forEach { batch ->
            uploader.send(batch)
            onProgress(uploader.processed, uploadable.size)
        }
        check(uploadable.isEmpty() || uploader.itemIds.isNotEmpty()) { "YouTube refused every song" }

        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            leftoversId = database.linkUploadedPlaylist(entity.id, remoteId, maps, uploader.itemIds, leftoversName)
            // The other devices then turn their local copy into the YouTube playlist.
            DeviceDataDeletions.playlistDeleted(entity.id, entity.id)
            linked = PlaylistUploadResult(maps.size - uploader.itemIds.size, leftoversName)
        }
    } catch (error: Exception) {
        // Once linked, deleting the YouTube playlist would delete the stored one with it.
        if (linked == null) {
            val cleanup =
                withContext(NonCancellable) { deleteStoredPlaylist(database, repository, remoteId, ownedOnly = true, session = session) }
            // After a sign-out the cleanup only covers this device.
            throw PlaylistUploadException(remoteCopyLeft = cleanup.isFailure || !repository.canManagePlaylists(), cause = error)
        }
    }
    withContext(NonCancellable) {
        moveLocalPlaylistSettings(entity, remoteId)
        PlaylistChanges.notifyChanged(remoteId)
        leftoversId?.let { PlaylistChanges.notifyChanged(it) }
    }
    return checkNotNull(linked)
}

/** YouTube keeps one copy of a song that repeats within a request, so a repeated song starts the next one. */
private fun uploadBatches(rows: List<PlaylistSongMap>): List<List<PlaylistSongMap>> {
    val batches = mutableListOf<MutableList<PlaylistSongMap>>()
    val batchSongs = mutableSetOf<String>()
    rows.forEach { row ->
        val current = batches.lastOrNull()
        if (current == null || current.size == UPLOAD_BATCH_SIZE || row.songId in batchSongs) {
            batches += mutableListOf(row)
            batchSongs.clear()
        } else {
            current += row
        }
        batchSongs += row.songId
    }
    return batches
}

private class PlaylistSongUploader(
    private val repository: YouTubeRepository,
    private val session: PlaybackTrackingSession,
    private val remoteId: String,
) {
    /** YouTube's item ID of each uploaded row, by the row's local ID. Null when the response left it out. */
    val itemIds = mutableMapOf<Int, String?>()
    private var refused = 0
    val processed: Int get() = itemIds.size + refused

    suspend fun send(rows: List<PlaylistSongMap>) {
        val result =
            playlistAddMutex.withLock {
                withTimeoutOrNull(uploadRequestTimeout) {
                    repository.addPlaylistBatchLocked(remoteId, rows.map { it.songId }, session = session)
                }
            } ?: throw IOException("Playlist upload timed out")
        val error = result.exceptionOrNull()
        if (error == null) {
            val ids = result.getOrThrow().takeIf { it.size == rows.size }
            rows.forEachIndexed { index, row -> itemIds[row.id] = ids?.get(index) }
            return
        }
        if (!error.isSongRefusal()) throw error
        // One unavailable song fails its whole request. Halve the request to find it, once nothing from it arrived.
        check(repository.playlistSongCounts(remoteId).values.sum() == itemIds.size) { "Playlist upload is incomplete" }
        if (rows.size == 1) {
            refused++
        } else {
            val middle = rows.size / 2
            send(rows.subList(0, middle))
            send(rows.subList(middle, rows.size))
        }
    }
}

/** Network, account and rate-limit errors would fail every other song too, so they stop the upload instead. */
private fun Throwable.isSongRefusal(): Boolean =
    PlaybackNetworkStateStore.current.connected &&
        when (this) {
            is InnerTubeHttpException -> status.value in 400..499 && status.value !in setOf(401, 404, 408, 429)
            else -> this is IllegalStateException
        }

/** Returns the ID of the local playlist that took over the songs without an entry in [itemIds], or null when there are none. */
private suspend fun MusicDatabase.linkUploadedPlaylist(
    playlistId: String,
    remoteId: String,
    uploadedFrom: List<PlaylistSongMap>,
    itemIds: Map<Int, String?>,
    leftoversName: String,
): String? =
    withDatabaseTransaction {
        val dao = dao()
        val current = checkNotNull(dao.findPlaylistEntity(playlistId))
        check(remotePlaylistId(current, playlistId) == null && dao.playlistSongMaps(playlistId, Int.MIN_VALUE) == uploadedFrom) {
            "Playlist changed during the upload"
        }
        // A library sync during the upload already stored the new YouTube playlist as one of its own.
        dao.findRemotePlaylistEntities(remoteId).filter { it.id != playlistId }.forEach {
            dao.clearPlaylist(it.id)
            dao.delete(it)
        }
        val (uploaded, leftovers) = uploadedFrom.partition { it.id in itemIds }
        val leftoversPlaylist =
            leftovers.takeIf { it.isNotEmpty() }?.let { PlaylistEntity(name = leftoversName, isLocal = true, remoteSongCount = it.size) }
        dao.clearPlaylist(playlistId)
        uploaded.forEachIndexed { index, row -> dao.insert(row.copy(position = index, setVideoId = itemIds[row.id])) }
        leftoversPlaylist?.let { playlist ->
            dao.insert(playlist)
            leftovers.forEachIndexed { index, row -> dao.insert(row.copy(playlistId = playlist.id, position = index)) }
        }
        dao.update(
            current.copy(
                browseId = remoteId,
                isLocal = false,
                isAutoSync = true,
                remoteSongCount = uploaded.size,
                // With a stored header the playlist opens from these rows, not from a YouTube page that lags the upload.
                remoteHeader =
                    PlaylistItem(
                        id = remoteId,
                        title = current.name,
                        thumbnail = current.thumbnailUrl,
                        isEditable = true,
                        description = current.description,
                    ),
                lastUpdateTime = Clock.System.now().toLocalDateTime(TimeZone.UTC),
            ),
        )
        val oldMixKey = mixingPlaylistKey(current.browseId ?: current.id)
        dao.mixingTransitions(oldMixKey).first().forEach { dao.upsert(it.copy(playlistId = mixingPlaylistKey(remoteId))) }
        // An imported copy can share its source playlist's key, and those transitions still belong to the source.
        if (current.browseId == null) dao.deleteMixingTransitions(oldMixKey)
        speedDialDao().getAllOnce().firstOrNull { it.id == playlistId }?.let { pin ->
            speedDialDao().delete(pin.id)
            speedDialDao().insert(pin.copy(id = remoteId, type = "PLAYLIST"))
        }
        leftoversPlaylist?.id
    }

/** Mix and automatic downloads are stored by playlist ID, which is the YouTube ID from now on. */
private suspend fun moveLocalPlaylistSettings(
    entity: PlaylistEntity,
    remoteId: String,
) {
    val oldMixId = entity.browseId ?: entity.id
    // Playlist menus change both settings on the main thread.
    withContext(Dispatchers.Main) {
        if (MixedPlaylists.isMixed(oldMixId)) {
            MixedPlaylists.setMixed(remoteId, true)
            if (entity.browseId == null) MixedPlaylists.setMixed(oldMixId, false)
        }
        if (DownloadedPlaylists.contains(entity.id)) {
            DownloadedPlaylists.track(remoteId)
            DownloadedPlaylists.stop(entity.id)
        }
    }
}

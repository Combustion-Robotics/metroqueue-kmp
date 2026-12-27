/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.MixingTransitionEntity
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.upsertHistorySongs
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.deviceconnect.isDeviceConnectShareable
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.ANY_QUEUE_MIX
import com.metrolist.shared.playback.MixingTransitionChanges
import com.metrolist.shared.playback.mixingPlaylistKey
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.playlist.playlistAddMutex
import com.metrolist.shared.settings.MixedPlaylists
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.storage.DownloadedPlaylists
import com.metrolist.shared.vibe.CustomVibes
import com.metrolist.shared.vibe.Vibe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private val AUTOMATIC_PLAYLISTS =
    setOf(
        PlaylistEntity.LIKED_PLAYLIST_ID,
        PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
        PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
        PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
    )

// Longer than any blend the editor offers; only rejects values that no version could have saved.
private val SYNCED_BARS = 1..64

/** YouTube playlists sync through the account, so only the ones stored on the device are left. */
private val PlaylistEntity.isSynced: Boolean get() = isEditable && (isLocal || browseId == null) && id !in AUTOMATIC_PLAYLISTS

private val PlaylistEntity.updatedAtMs: Long get() = lastUpdateTime?.toInstant(TimeZone.UTC)?.toEpochMilliseconds() ?: 0L

private fun Long.toUtcDateTime(): LocalDateTime = Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.UTC)

private fun String.isWebUrl(): Boolean = startsWith("https://") || startsWith("http://")

private val SyncedTransition.isValid: Boolean
    get() =
        playlistId.isNotBlank() && fromSongId.isNotBlank() && toSongId.isNotBlank() && bars in SYNCED_BARS &&
            outgoingStartMs >= 0 && incomingStartMs >= 0

/** This device's synced data as it was read at one moment. */
internal class DeviceDataSnapshot(
    val playlists: Map<String, PlaylistEntity>,
    val transitions: Map<String, MixingTransitionEntity>,
    val vibes: Map<String, Vibe>,
    val settings: Map<String, SyncedSettingValue>,
    val deleted: DeviceDataVersions,
    /** YouTube playlist ids by the id of the stored playlist, which it keeps when a local one is uploaded. */
    private val youTubeIds: Map<String, String>,
) {
    val versions =
        DeviceDataVersions(
            playlists = playlists.mapValues { it.value.updatedAtMs },
            transitions = transitions.mapValues { it.value.updatedAt },
            vibes = vibes.mapValues { it.value.updatedAt },
            settings = settings.mapValues { it.value.updatedAt },
        )

    fun deletionMessage(
        deleted: DeviceDataVersions,
        versions: DeviceDataVersions? = null,
    ) = DeviceDataMessage(versions = versions, deleted = deleted, uploaded = youTubeIds.filterKeys { it in deleted.playlists })
}

/** A local playlist that became the YouTube playlist [remoteId]. */
private class UploadedPlaylist(
    val id: String,
    val oldMixId: String,
    val remoteId: String,
)

/** Reads and changes the data that Device Connect syncs. */
internal class DeviceDataStore(
    private val database: MusicDatabase,
) {
    private val dao get() = database.dao()
    val history = DevicePlayHistory(database)

    fun changes(): Flow<Unit> =
        combine(
            dao.allPlaylists(),
            dao.allMixingTransitions(),
            dao.eventCount(),
            snapshotFlow { Settings.shared.customVibesJson to DeviceSettingsSync.values() },
        ) { _, _, _, _ -> }

    suspend fun snapshot(): DeviceDataSnapshot {
        // Read before the rows: a deletion is recorded only after its row is gone.
        val deleted = DeviceDataDeletions.read()
        val (synced, others) = dao.allPlaylistEntities().partition { it.isSynced }
        val snapshot =
            DeviceDataSnapshot(
                playlists = synced.associateBy { it.id },
                transitions = dao.storedMixingTransitions().associateBy { transitionKey(it.playlistId, it.fromSongId, it.toSongId) },
                vibes = Settings.shared.customVibes.associateBy { it.id },
                settings = DeviceSettingsSync.read().filterValues { it.updatedAt > 0 },
                deleted = deleted,
                youTubeIds = others.mapNotNull { playlist -> playlist.browseId?.let { playlist.id to it } }.toMap(),
            )
        return if (reviveRestored(snapshot)) snapshot() else snapshot
    }

    /**
     * An item that is stored although it was deleted later than it changed can only come from a restored backup. It
     * counts as changed now, so the user gets it back on every device instead of losing it again.
     */
    private suspend fun reviveRestored(snapshot: DeviceDataSnapshot): Boolean {
        val now = Clock.System.now().toEpochMilliseconds()
        var revived = false
        snapshot.playlists.values.forEach { playlist ->
            val deletedAt = snapshot.deleted.playlists[playlist.id] ?: return@forEach
            if (playlist.updatedAtMs > deletedAt) return@forEach
            dao.updatePlaylistLastUpdated(playlist.id, maxOf(now, deletedAt + 1).toUtcDateTime())
            revived = true
        }
        snapshot.transitions.forEach { (key, transition) ->
            val deletedAt = snapshot.deleted.transitionDeletedAt(key) ?: return@forEach
            if (transition.updatedAt > deletedAt) return@forEach
            dao.upsert(transition.copy(updatedAt = maxOf(now, deletedAt + 1)))
            revived = true
        }
        val restoredVibes =
            snapshot.vibes.values.mapNotNull { vibe ->
                val deletedAt = snapshot.deleted.vibes[vibe.id]?.takeIf { it >= vibe.updatedAt } ?: return@mapNotNull null
                vibe.copy(updatedAt = maxOf(now, deletedAt + 1))
            }
        if (restoredVibes.isNotEmpty()) {
            withContext(Dispatchers.Main) { CustomVibes.replace(restoredVibes, emptySet()) }
            revived = true
        }
        return revived
    }

    suspend fun load(playlist: PlaylistEntity): SyncedPlaylist {
        val songIds = dao.playlistSongMaps(playlist.id, Int.MIN_VALUE).map { it.songId }
        val songs = dao.getSongsByIds(songIds).associate { it.id to it.toSongItem() }
        return SyncedPlaylist(
            id = playlist.id,
            name = playlist.name,
            updatedAt = playlist.updatedAtMs,
            description = playlist.description,
            browseId = playlist.browseId,
            thumbnailUrl = playlist.thumbnailUrl?.takeIf { it.isWebUrl() },
            customThumbnailUrl = playlist.customThumbnailUrl?.takeIf { it.isWebUrl() },
            songs = songIds.mapNotNull { songs[it] }.filter { it.isDeviceConnectShareable }.map { it.forOtherDevice() },
        )
    }

    /** Merges what [deviceId] sent. */
    suspend fun apply(
        deviceId: String,
        message: DeviceDataMessage,
    ) {
        val changedPlaylists = mutableSetOf<String>()
        val deletedMixes = mutableSetOf<String>()
        val uploads = mutableListOf<UploadedPlaylist>()
        val changedTransitions = mutableListOf<MixingTransitionEntity>()
        // Finishing also reports the changes, so closing Device Connect must not split the two.
        withContext(NonCancellable) {
            playlistAddMutex.withLock {
                database.withDatabaseTransaction {
                    val deleted = DeviceDataDeletions.read().latest(message.deleted)
                    val entities = dao.allPlaylistEntities().associateBy { it.id }
                    val stored = entities.filterValues { it.isSynced }
                    // Another device must not replace an automatic or YouTube playlist that has the same id.
                    val received =
                        message.playlists
                            .filter { it.id.isNotBlank() && it.id !in AUTOMATIC_PLAYLISTS && (it.id in stored || it.id !in entities) }
                            .associateBy { it.id }
                    val playlists =
                        mergeDeviceData(
                            stored.mapValues { it.value.updatedAtMs },
                            received.mapValues { it.value.updatedAt },
                            deleted.playlists::get,
                        )
                    playlists.delete.forEach { id ->
                        val entity = stored.getValue(id)
                        val remoteId = message.uploaded[id]?.let(::mixingPlaylistKey)?.takeIf { it.isNotBlank() }
                        if (remoteId == null) {
                            dao.clearPlaylist(id)
                            dao.delete(entity)
                            deletedMixes += entity.browseId ?: id
                        } else {
                            changedPlaylists += linkUploaded(entity, remoteId, deleted.playlists.getValue(id))
                            changedTransitions += moveTransitions(id, remoteId)
                            uploads += UploadedPlaylist(id, entity.browseId ?: id, remoteId)
                        }
                    }
                    playlists.store.forEach { store(stored[it], received.getValue(it)) }
                    changedPlaylists += playlists.delete + playlists.store

                    val storedTransitions =
                        dao.storedMixingTransitions().associateBy { transitionKey(it.playlistId, it.fromSongId, it.toSongId) }
                    val receivedTransitions = message.transitions.filter { it.isValid }.associateBy { it.key }
                    val transitions =
                        mergeDeviceData(
                            storedTransitions.mapValues { it.value.updatedAt },
                            receivedTransitions.mapValues { it.value.updatedAt },
                            deleted::transitionDeletedAt,
                        )
                    transitions.delete.forEach { key ->
                        val transition = storedTransitions.getValue(key)
                        dao.delete(transition)
                        changedTransitions += transition
                    }
                    transitions.store.forEach { key ->
                        val transition = receivedTransitions.getValue(key).toEntity()
                        dao.upsert(transition)
                        changedTransitions += transition
                    }
                }
            }
            applyVibes(message)
            if (message.settings.isNotEmpty()) withContext(Dispatchers.Main) { DeviceSettingsSync.apply(message.settings) }
            message.history?.let { history.store(deviceId, it) }
            // After the rows, like every deletion.
            DeviceDataDeletions.add(message.deleted)

            deletedMixes.filter(MixedPlaylists::isMixed).takeIf { it.isNotEmpty() }?.let { mixes ->
                withContext(Dispatchers.Main) { mixes.forEach { MixedPlaylists.setMixed(it, false) } }
            }
            if (uploads.isNotEmpty()) withContext(Dispatchers.Main) { uploads.forEach(::moveSettings) }
            changedPlaylists.forEach { PlaylistChanges.notifyChanged(it) }
            changedTransitions.forEach { transition ->
                setOf(mixingPlaylistKey(transition.playlistId), ANY_QUEUE_MIX).forEach { playlistKey ->
                    MixingTransitionChanges.notifyChanged(playlistKey, transition.fromSongId, transition.toSongId)
                }
            }
        }
    }

    private suspend fun applyVibes(message: DeviceDataMessage) {
        val received = message.readableVibes().associateBy { it.id }
        if (received.isEmpty() && message.deleted.vibes.isEmpty()) return
        val deleted = DeviceDataDeletions.read().latest(message.deleted)
        // The editor saves on the main thread too.
        withContext(Dispatchers.Main) {
            val merge =
                mergeDeviceData(
                    Settings.shared.customVibes.associate { it.id to it.updatedAt },
                    received.mapValues { it.value.updatedAt },
                    deleted.vibes::get,
                )
            if (merge.store.isNotEmpty() || merge.delete.isNotEmpty()) {
                CustomVibes.replace(merge.store.map(received::getValue), merge.delete)
            }
        }
    }

    /**
     * Turns the local copy into the YouTube playlist that another device uploaded it to, and returns the ids of the
     * changed playlists. Device files are not on YouTube, so they move to a local playlist of their own.
     */
    private suspend fun linkUploaded(
        entity: PlaylistEntity,
        remoteId: String,
        uploadedAt: Long,
    ): Set<String> {
        val rows = dao.playlistSongMaps(entity.id, Int.MIN_VALUE)
        val songs = dao.getSongsByIds(rows.map { it.songId }).associate { it.id to it.toSongItem() }
        val (shared, files) = rows.partition { songs[it.songId]?.isDeviceConnectShareable != false }
        // A library sync may already have stored the YouTube playlist as one of its own. Its songs are newer.
        val others = dao.findRemotePlaylistEntities(remoteId).filter { it.id != entity.id }
        val known = others.firstOrNull()
        val linkedRows = known?.let { dao.playlistSongMaps(it.id, Int.MIN_VALUE) }.orEmpty().ifEmpty { shared }
        (others + entity).forEach { dao.clearPlaylist(it.id) }
        others.forEach { dao.delete(it) }
        dao.upsert(
            (known?.copy(id = entity.id, createdAt = entity.createdAt, importSourceId = entity.importSourceId) ?: entity).copy(
                browseId = remoteId,
                isLocal = false,
                isAutoSync = true,
                remoteSongCount = linkedRows.size,
                lastUpdateTime = uploadedAt.toUtcDateTime(),
            ),
        )
        linkedRows.forEachIndexed { index, row -> dao.insert(row.copy(playlistId = entity.id, position = index)) }
        val filesPlaylist =
            files.takeIf { it.isNotEmpty() }?.let { PlaylistEntity(name = entity.name, isLocal = true, remoteSongCount = it.size) }
        if (filesPlaylist != null) {
            dao.upsert(filesPlaylist)
            files.forEachIndexed { index, row -> dao.insert(row.copy(playlistId = filesPlaylist.id, position = index)) }
        }
        database.speedDialDao().let { pins ->
            pins.getAllOnce().firstOrNull { it.id == entity.id }?.let { pin ->
                pins.delete(pin.id)
                pins.insert(pin.copy(id = remoteId, type = "PLAYLIST"))
            }
        }
        return setOfNotNull(entity.id, remoteId, filesPlaylist?.id)
    }

    /** The recorded deletion removes the ones under the old id. */
    private suspend fun moveTransitions(
        id: String,
        remoteId: String,
    ): List<MixingTransitionEntity> {
        val stored = dao.storedMixingTransitions()
        val known = stored.filter { it.playlistId == remoteId }.associateBy { it.fromSongId to it.toSongId }
        return stored
            .filter { it.playlistId == id && it.updatedAt > (known[it.fromSongId to it.toSongId]?.updatedAt ?: Long.MIN_VALUE) }
            .map { it.copy(playlistId = remoteId) }
            .onEach { dao.upsert(it) }
    }

    /** Mix and automatic downloads are stored by the YouTube id from now on. */
    private fun moveSettings(upload: UploadedPlaylist) {
        if (MixedPlaylists.isMixed(upload.oldMixId)) {
            MixedPlaylists.setMixed(upload.remoteId, true)
            if (upload.oldMixId == upload.id) MixedPlaylists.setMixed(upload.id, false)
        }
        if (DownloadedPlaylists.contains(upload.id)) {
            DownloadedPlaylists.track(upload.remoteId)
            DownloadedPlaylists.stop(upload.id)
        }
    }

    private suspend fun store(
        existing: PlaylistEntity?,
        received: SyncedPlaylist,
    ) {
        val songs = received.songs.filter { it.id.isNotBlank() && it.isDeviceConnectShareable }
        val currentIds = existing?.let { dao.playlistSongMaps(it.id, Int.MIN_VALUE).map(PlaylistSongMap::songId) }.orEmpty()
        val known = dao.getSongsByIds(currentIds + songs.map { it.id }).associateBy { it.id }
        // Songs this device already has keep its own details.
        dao.upsertHistorySongs(songs.filter { it.id !in known }.distinctBy { it.id })
        val songIds =
            keepDeviceFiles(currentIds, songs.map { it.id }) { id -> known[id]?.toSongItem()?.isDeviceConnectShareable == false }
        dao.upsert(
            (existing ?: PlaylistEntity(id = received.id, name = received.name, isLocal = true)).copy(
                name = received.name,
                browseId = received.browseId,
                description = received.description,
                lastUpdateTime = received.updatedAt.toUtcDateTime(),
                remoteSongCount = songIds.size,
                thumbnailUrl = received.thumbnailUrl.orDeviceImage(existing?.thumbnailUrl),
                customThumbnailUrl = received.customThumbnailUrl.orDeviceImage(existing?.customThumbnailUrl),
                isLocal = existing?.isLocal == true || existing == null || received.browseId != null,
            ),
        )
        dao.clearPlaylist(received.id)
        songIds.forEachIndexed { index, songId ->
            dao.insert(PlaylistSongMap(playlistId = received.id, songId = songId, position = index))
        }
        if (existing != null) database.speedDialDao().updatePlaylistTitle(received.id, received.name)
    }
}

/** A cover picked from this device's files can't be sent, so the other device not having it doesn't remove it. */
private fun String?.orDeviceImage(current: String?): String? = this?.takeIf { it.isWebUrl() } ?: current?.takeUnless { it.isWebUrl() }

/** Without what only means something to this device or account. */
internal fun SongItem.forOtherDevice(): SongItem =
    copy(
        thumbnail = thumbnail?.takeIf { it.isWebUrl() },
        endpointParams = null,
        libraryAddToken = null,
        libraryRemoveToken = null,
        downloadedAt = null,
    )

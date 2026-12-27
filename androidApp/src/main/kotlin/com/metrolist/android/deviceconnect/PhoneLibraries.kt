/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.deviceconnect

import android.content.Context
import android.util.AtomicFile
import com.metrolist.shared.deviceconnect.AccountIdentity
import com.metrolist.shared.deviceconnect.DeviceConnectManager
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.PhoneLibrary
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

/**
 * The libraries a signed-out TV got from its paired devices. They are kept on the TV, so it can play them while the phone
 * is away, and deleted once the phone is forgotten.
 */
class PhoneLibraries(
    context: Context,
    private val manager: DeviceConnectManager,
    private val scope: CoroutineScope,
) {
    // Outside of backups, because the library belongs to the owner of the phone.
    private val root = File(context.noBackupFilesDir, "phone_libraries")
    private val libraryChanges = MutableStateFlow(0)
    private val songChanges = MutableStateFlow(0)

    // A TV that signs in shows its own library again.
    private val pairedDevices =
        manager.state
            .map { state -> if (AccountIdentity.snapshot().anonymous) state.pairedDevices else emptyList() }
            .distinctUntilChanged()

    /** The paired devices whose library is on this TV. */
    val phones: StateFlow<List<DeviceConnectManager.PairedDevice>> =
        combine(pairedDevices, libraryChanges) { devices, _ -> devices.filter { libraryFile(it.deviceId).exists() } }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptyList())

    /** Whether the device is connected and can send its library. */
    fun isConnected(deviceId: String): Flow<Boolean> = manager.libraryDevices.map { deviceId in it }.distinctUntilChanged()

    fun library(deviceId: String): Flow<PhoneLibrary?> =
        combine(pairedDevices, libraryChanges) { devices, _ ->
            if (devices.any { it.deviceId == deviceId }) readLibrary(deviceId) else null
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** The songs of one playlist, or null while they are not on this TV. */
    fun songs(
        deviceId: String,
        playlistId: String,
    ): Flow<List<SongItem>?> =
        songChanges
            .map { read(songsFile(deviceId, playlistId))?.let(PhoneLibrary::decodeSongs) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    /** Keeps the libraries of connected devices up to date. Runs only on a TV. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            manager.state
                .filter { it.anonymous }
                .map { state -> state.pairedDevices.mapTo(mutableSetOf()) { it.deviceId } }
                .distinctUntilChanged()
                .collect { paired ->
                    root
                        .listFiles()
                        .orEmpty()
                        .filter { it.name !in paired }
                        .forEach { it.deleteRecursively() }
                }
        }
        scope.launch(Dispatchers.IO) {
            manager.libraryDevices.collectLatest { devices ->
                coroutineScope {
                    devices.forEach { deviceId ->
                        launch {
                            while (true) {
                                refresh(deviceId)
                                delay(REFRESH_INTERVAL)
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun refreshSongs(
        deviceId: String,
        playlistId: String,
    ) = withContext(Dispatchers.IO) {
        val songs = manager.requestLibrary(deviceId, playlistId)?.let(PhoneLibrary::decodeSongs)
        if (songs != null && write(deviceId, songsFile(deviceId, playlistId), PhoneLibrary.encodeSongs(songs))) {
            songChanges.update { it + 1 }
        }
    }

    private suspend fun refresh(deviceId: String) {
        val library = manager.requestLibrary(deviceId)?.let(PhoneLibrary::decode) ?: return
        val previous = readLibrary(deviceId)
        if (library != previous) {
            if (!write(deviceId, libraryFile(deviceId), library.encode())) return
            libraryChanges.update { it + 1 }
            val current = library.playlists.mapTo(mutableSetOf(LIBRARY_FILE)) { songsFile(deviceId, it.id).name }
            directory(deviceId)
                .listFiles()
                .orEmpty()
                .filter { it.name !in current }
                .forEach { it.delete() }
        }
        // Playlists are loaded in advance, because the phone may be away when one is opened.
        library.playlists.forEach { playlist ->
            val unchanged = previous?.playlists?.any { it == playlist } == true && songsFile(deviceId, playlist.id).exists()
            if (deviceId in manager.libraryDevices.value && !unchanged) refreshSongs(deviceId, playlist.id)
        }
    }

    private fun readLibrary(deviceId: String): PhoneLibrary? = read(libraryFile(deviceId))?.let(PhoneLibrary::decode)

    private fun directory(deviceId: String) = File(root, deviceId)

    private fun libraryFile(deviceId: String) = File(directory(deviceId), LIBRARY_FILE)

    // The other device chooses the id, so it cannot be a file name.
    private fun songsFile(
        deviceId: String,
        playlistId: String,
    ) = File(directory(deviceId), DeviceCrypto.sha256(playlistId.encodeToByteArray()).toHexString())

    private fun read(file: File): ByteArray? =
        try {
            if (file.exists()) AtomicFile(file).readFully() else null
        } catch (error: IOException) {
            Timber.w(error, "Could not read a phone library")
            null
        }

    private fun write(
        deviceId: String,
        file: File,
        bytes: ByteArray,
    ): Boolean {
        // The device can be forgotten while its answer arrives.
        if (manager.state.value.pairedDevices
                .none { it.deviceId == deviceId }
        ) {
            return false
        }
        val target = AtomicFile(file)
        return try {
            file.parentFile?.mkdirs()
            val output = target.startWrite()
            try {
                output.write(bytes)
                target.finishWrite(output)
                true
            } catch (error: IOException) {
                target.failWrite(output)
                throw error
            }
        } catch (error: IOException) {
            Timber.w(error, "Could not save a phone library")
            false
        }
    }

    private companion object {
        const val LIBRARY_FILE = "library"
        val REFRESH_INTERVAL = 15.minutes
    }
}

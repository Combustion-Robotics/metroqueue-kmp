/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import androidx.compose.runtime.snapshotFlow
import com.metrolist.shared.deviceconnect.DEVICE_CONNECT_MAX_PLAYBACK_BYTES
import com.metrolist.shared.deviceconnect.DcJson
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.time.Duration.Companion.seconds

private const val TAG = "DeviceDataSync"
private const val TRANSITIONS_PER_MESSAGE = 500
private val changeDelay = 2.seconds

/**
 * Keeps playlists, transitions, vibes, play history and some settings equal on connected devices. Both sides start by sending the times of everything they
 * hold and answer with what the other lacks, then send each change as it happens.
 */
internal class DeviceDataSync(
    private val scope: CoroutineScope,
    private val store: () -> DeviceDataStore,
    private val sendBytes: suspend (deviceId: String, bytes: ByteArray) -> Boolean,
) {
    private sealed interface Event {
        class Connected(
            val deviceId: String,
        ) : Event

        class Disconnected(
            val deviceId: String,
        ) : Event

        class Received(
            val deviceId: String,
            val message: DeviceDataMessage,
        ) : Event

        data object Changed : Event
    }

    /** What a device is known to hold; null until it has said so. */
    private class Peer {
        var versions: DeviceDataVersions? = null
        var deleted = DeviceDataVersions()

        /** The last event of the history here that the device has been offered. */
        var lastEventId = 0L
    }

    private val events = Channel<Event>(Channel.UNLIMITED)

    // Only the worker touches these.
    private val peers = mutableMapOf<String, Peer>()
    private var observer: Job? = null

    init {
        // Also without a connection, so a change has the time at which it was made.
        scope.launch(Dispatchers.Default) { snapshotFlow { DeviceSettingsSync.values() }.collect { DeviceSettingsSync.read() } }
        scope.launch(Dispatchers.Default) {
            for (event in events) {
                try {
                    handle(event)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.w(TAG, "Sync step failed", error)
                }
            }
        }
    }

    fun connected(deviceId: String) {
        events.trySend(Event.Connected(deviceId))
    }

    fun disconnected(deviceId: String) {
        events.trySend(Event.Disconnected(deviceId))
    }

    fun received(
        deviceId: String,
        message: DeviceDataMessage,
    ) {
        events.trySend(Event.Received(deviceId, message))
    }

    private suspend fun handle(event: Event) {
        when (event) {
            is Event.Connected -> {
                peers[event.deviceId] = Peer()
                observeChanges()
                val snapshot = store().snapshot()
                send(
                    event.deviceId,
                    snapshot.deletionMessage(snapshot.deleted, snapshot.versions).copy(lastPlay = store().history.mark(event.deviceId)),
                )
            }

            is Event.Disconnected -> {
                peers.remove(event.deviceId)
                if (peers.isEmpty()) {
                    observer?.cancel()
                    observer = null
                }
            }

            is Event.Received -> {
                val peer = peers[event.deviceId] ?: return
                val message = event.message
                message.versions?.let {
                    peer.versions = it
                    peer.lastEventId = store().history.startAfter(message.lastPlay)
                }
                peer.deleted = peer.deleted.latest(message.deleted)
                peer.versions =
                    peer.versions?.latest(
                        DeviceDataVersions(
                            playlists = message.playlists.associate { it.id to it.updatedAt },
                            transitions = message.transitions.associate { it.key to it.updatedAt },
                            vibes = message.readableVibes().associate { it.id to it.updatedAt },
                            settings = message.settings.mapValues { it.value.updatedAt },
                        ),
                    )
                store().apply(event.deviceId, message)
                sendChanges()
            }

            Event.Changed -> {
                sendChanges()
            }
        }
    }

    @OptIn(FlowPreview::class)
    private fun observeChanges() {
        if (observer?.isActive == true) return
        observer =
            scope.launch(Dispatchers.Default) {
                try {
                    store().changes().debounce(changeDelay).collect { events.trySend(Event.Changed) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.w(TAG, "Watching for changes failed", error)
                }
            }
    }

    private suspend fun sendChanges() {
        if (peers.values.none { it.versions != null }) return
        val store = store()
        val snapshot = store.snapshot()
        peers.forEach { (deviceId, peer) -> sendMissing(deviceId, peer, store, snapshot) }
    }

    private suspend fun sendMissing(
        deviceId: String,
        peer: Peer,
        store: DeviceDataStore,
        snapshot: DeviceDataSnapshot,
    ) {
        val versions = peer.versions ?: return
        val missing = snapshot.versions.newerThan(versions)
        val deleted = snapshot.deleted.newerThan(peer.deleted)
        if (!deleted.isEmpty()) {
            if (!send(deviceId, snapshot.deletionMessage(deleted))) return
            peer.deleted = peer.deleted.latest(deleted)
        }
        missing.transitions.keys.chunked(TRANSITIONS_PER_MESSAGE).forEach { keys ->
            val message = DeviceDataMessage(transitions = keys.map { snapshot.transitions.getValue(it).toSynced() })
            if (!send(deviceId, message)) return
        }
        if (missing.vibes.isNotEmpty()) {
            val vibes = missing.vibes.keys.map { DcJson.encodeToJsonElement(snapshot.vibes.getValue(it)) }
            if (!send(deviceId, DeviceDataMessage(vibes = JsonArray(vibes)))) return
        }
        if (missing.settings.isNotEmpty()) {
            if (!send(deviceId, DeviceDataMessage(settings = snapshot.settings.filterKeys { it in missing.settings }))) return
        }
        missing.playlists.keys.forEach { id ->
            if (!send(deviceId, DeviceDataMessage(playlists = listOf(store.load(snapshot.playlists.getValue(id)))))) return
        }
        peer.versions = versions.latest(missing)
        store.history.since(peer.lastEventId).forEach { events ->
            val history = store.history.load(deviceId, events)
            if (history.plays.isNotEmpty() && !send(deviceId, DeviceDataMessage(history = history))) return
            peer.lastEventId = events.last().id
        }
    }

    /** False when the connection is gone; the next one starts over. */
    private suspend fun send(
        deviceId: String,
        message: DeviceDataMessage,
    ): Boolean {
        val bytes = DcJson.encodeToString(message).encodeToByteArray()
        if (bytes.size > DEVICE_CONNECT_MAX_PLAYBACK_BYTES) {
            Logger.w(TAG, "Skipped data that is too large to sync (${bytes.size} bytes)")
            return true
        }
        return sendBytes(deviceId, bytes)
    }
}

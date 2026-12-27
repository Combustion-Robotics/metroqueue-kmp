/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** Remembers deleted playlists, transitions and vibes, so that syncing deletes them on the other devices instead of bringing them back. */
object DeviceDataDeletions {
    private const val MAX_ENTRIES = 500
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }

    internal fun read(): DeviceDataVersions =
        synchronized(lock) {
            val stored = Settings.shared.deviceConnectDeletionsJson
            if (stored.isBlank()) return@synchronized DeviceDataVersions()
            runCatching { json.decodeFromString<DeviceDataVersions>(stored) }.getOrDefault(DeviceDataVersions())
        }

    internal fun add(deletions: DeviceDataVersions) {
        if (deletions.isEmpty()) return
        synchronized(lock) {
            Settings.shared.deviceConnectDeletionsJson = json.encodeToString(read().latest(deletions).capped(MAX_ENTRIES))
        }
    }

    /**
     * [mixingKey] is the playlist id its transitions were stored under; they are deleted with it. Also call this for a
     * local playlist that became a YouTube playlist under the same [id]: the other devices then turn their copy into it.
     */
    fun playlistDeleted(
        id: String,
        mixingKey: String,
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        add(DeviceDataVersions(playlists = mapOf(id to now), transitions = mapOf(mixingKey to now)))
    }

    fun transitionDeleted(
        playlistKey: String,
        fromSongId: String,
        toSongId: String,
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        add(DeviceDataVersions(transitions = mapOf(transitionKey(playlistKey, fromSongId, toSongId) to now)))
    }

    fun vibeDeleted(id: String) = add(DeviceDataVersions(vibes = mapOf(id to Clock.System.now().toEpochMilliseconds())))
}

/** When this transition was deleted, on its own or together with its playlist. */
internal fun DeviceDataVersions.transitionDeletedAt(key: String): Long? =
    listOfNotNull(transitions[key], transitions[key.substringBefore('\n')]).maxOrNull()

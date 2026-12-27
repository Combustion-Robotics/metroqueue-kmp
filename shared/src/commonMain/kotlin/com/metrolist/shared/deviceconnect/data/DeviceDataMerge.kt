/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

internal class DeviceDataMerge(
    /** Keys of the received items to store. */
    val store: Set<String>,
    /** Keys of the stored items to delete. */
    val delete: Set<String>,
)

/**
 * The newer copy of an item wins, and a deletion wins over changes made before it or in the same millisecond. Items
 * that [remote] doesn't name are only touched by [deletedAt], so a message may hold any part of the other device's data.
 */
internal fun mergeDeviceData(
    local: Map<String, Long>,
    remote: Map<String, Long>,
    deletedAt: (String) -> Long?,
): DeviceDataMerge {
    fun survives(
        key: String,
        updatedAt: Long,
    ) = deletedAt(key)?.let { updatedAt > it } != false

    val store =
        remote
            .filter { (key, updatedAt) ->
                val stored = local[key]
                survives(key, updatedAt) && (stored == null || updatedAt > stored)
            }.keys
    return DeviceDataMerge(store, local.filter { (key, updatedAt) -> key !in store && !survives(key, updatedAt) }.keys)
}

/**
 * The song ids of a playlist after taking [incoming] from another device. Device files never leave their device, so
 * the ones in [current] stay, each behind the song it followed.
 */
internal fun keepDeviceFiles(
    current: List<String>,
    incoming: List<String>,
    isDeviceFile: (String) -> Boolean,
): List<String> {
    // The files that follow each occurrence of a song; null is the start of the playlist.
    val following = mutableMapOf<Pair<String, Int>?, MutableList<String>>()
    val seen = mutableMapOf<String, Int>()

    fun occurrence(id: String): Pair<String, Int> {
        val count = seen.getOrElse(id) { 0 }
        seen[id] = count + 1
        return id to count
    }

    var anchor: Pair<String, Int>? = null
    current.forEach { id -> if (isDeviceFile(id)) following.getOrPut(anchor) { mutableListOf() } += id else anchor = occurrence(id) }
    if (following.isEmpty()) return incoming
    seen.clear()
    return buildList {
        following.remove(null)?.let(::addAll)
        incoming.forEach { id ->
            add(id)
            following.remove(occurrence(id))?.let(::addAll)
        }
        // The song in front of these is gone.
        following.values.forEach(::addAll)
    }
}

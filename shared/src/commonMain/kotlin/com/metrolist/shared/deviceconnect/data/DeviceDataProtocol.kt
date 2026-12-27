/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import com.metrolist.shared.db.entities.MixingTransitionEntity
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.vibe.CustomVibes
import com.metrolist.shared.vibe.Vibe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

/** Advertised in the device info by devices that sync their data. Newer versions may only add optional fields. */
internal const val DEVICE_DATA_VERSION = 1

/**
 * What one device tells another about its playlists, transitions, vibes, settings and plays. A message may hold any part of them: only the
 * items it names are merged. All times are epoch milliseconds.
 */
@Serializable
internal data class DeviceDataMessage(
    /** Everything the sender holds, so the receiver can answer with what it lacks. */
    val versions: DeviceDataVersions? = null,
    val playlists: List<SyncedPlaylist> = emptyList(),
    val transitions: List<SyncedTransition> = emptyList(),
    /** Raw, so one vibe that this version cannot read doesn't lose the message. */
    val vibes: JsonArray = JsonArray(emptyList()),
    val settings: Map<String, SyncedSettingValue> = emptyMap(),
    /** With [versions], the last play the sender got from the receiver. */
    val lastPlay: PlayMark? = null,
    val history: SyncedPlays? = null,
    val deleted: DeviceDataVersions = DeviceDataVersions(),
    /** The YouTube playlist ids of the playlists in [deleted] that were uploaded to the account instead. */
    val uploaded: Map<String, String> = emptyMap(),
) {
    fun readableVibes(): List<Vibe> = if (vibes.isEmpty()) emptyList() else CustomVibes.decode(vibes.toString())
}

/** Times of the last change, or of the deletion, by playlist id, [transitionKey], vibe id and setting name. */
@Serializable
internal data class DeviceDataVersions(
    val playlists: Map<String, Long> = emptyMap(),
    val transitions: Map<String, Long> = emptyMap(),
    val vibes: Map<String, Long> = emptyMap(),
    /** Settings are never deleted. */
    val settings: Map<String, Long> = emptyMap(),
) {
    fun latest(other: DeviceDataVersions) =
        DeviceDataVersions(
            latest(playlists, other.playlists),
            latest(transitions, other.transitions),
            latest(vibes, other.vibes),
            latest(settings, other.settings),
        )

    /** The entries that [other] lacks or knows an older time for. */
    fun newerThan(other: DeviceDataVersions) =
        DeviceDataVersions(
            newerThan(playlists, other.playlists),
            newerThan(transitions, other.transitions),
            newerThan(vibes, other.vibes),
            newerThan(settings, other.settings),
        )

    fun capped(limit: Int) = DeviceDataVersions(newest(playlists, limit), newest(transitions, limit), newest(vibes, limit))

    fun isEmpty(): Boolean = playlists.isEmpty() && transitions.isEmpty() && vibes.isEmpty()

    private fun latest(
        first: Map<String, Long>,
        second: Map<String, Long>,
    ): Map<String, Long> = first + newerThan(second, first)

    private fun newerThan(
        entries: Map<String, Long>,
        other: Map<String, Long>,
    ): Map<String, Long> =
        entries.filter { (key, time) ->
            val known = other[key]
            known == null || time > known
        }

    private fun newest(
        entries: Map<String, Long>,
        limit: Int,
    ): Map<String, Long> =
        if (entries.size <= limit) {
            entries
        } else {
            entries.entries
                .sortedByDescending { it.value }
                .take(limit)
                .associate { it.key to it.value }
        }
}

@Serializable
internal data class SyncedPlaylist(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val description: String? = null,
    /** Set on a device copy of a YouTube playlist, whose transitions are stored under this id. */
    val browseId: String? = null,
    val thumbnailUrl: String? = null,
    val customThumbnailUrl: String? = null,
    /** Without device files, which stay on the device that has them. */
    val songs: List<SongItem> = emptyList(),
)

@Serializable
internal data class SyncedTransition(
    val playlistId: String,
    val fromSongId: String,
    val toSongId: String,
    val outgoingStartMs: Long,
    val incomingStartMs: Long,
    val bars: Int,
    val presetId: String,
    val updatedAt: Long,
    val beatMatch: Boolean = true,
    val volumeStyle: Int? = null,
    val eqStyle: Int? = null,
    val filterStyle: Int? = null,
    val fxStyle: Int? = null,
    val customCurves: String? = null,
) {
    val key: String get() = transitionKey(playlistId, fromSongId, toSongId)

    fun toEntity() =
        MixingTransitionEntity(
            playlistId = playlistId,
            fromSongId = fromSongId,
            toSongId = toSongId,
            outgoingStartMs = outgoingStartMs,
            incomingStartMs = incomingStartMs,
            bars = bars,
            presetId = presetId,
            updatedAt = updatedAt,
            beatMatch = beatMatch,
            volumeStyle = volumeStyle,
            eqStyle = eqStyle,
            filterStyle = filterStyle,
            fxStyle = fxStyle,
            customCurves = customCurves,
        )
}

internal fun MixingTransitionEntity.toSynced() =
    SyncedTransition(
        playlistId = playlistId,
        fromSongId = fromSongId,
        toSongId = toSongId,
        outgoingStartMs = outgoingStartMs,
        incomingStartMs = incomingStartMs,
        bars = bars,
        presetId = presetId,
        updatedAt = updatedAt,
        beatMatch = beatMatch,
        volumeStyle = volumeStyle,
        eqStyle = eqStyle,
        filterStyle = filterStyle,
        fxStyle = fxStyle,
        customCurves = customCurves,
    )

internal fun transitionKey(
    playlistId: String,
    fromSongId: String,
    toSongId: String,
): String = "$playlistId\n$fromSongId\n$toSongId"

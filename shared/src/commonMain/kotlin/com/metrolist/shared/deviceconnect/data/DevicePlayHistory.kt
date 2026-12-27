/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.deviceconnect.data

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.HistoryProvenance
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.recordHistoryPlay
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.deviceconnect.isDeviceConnectShareable
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/** The newest plays a device gets on its first sync. */
private const val MAX_PLAYS = 5000
private const val PLAYS_PER_MESSAGE = 500
private const val ORIGIN_PREFIX = "device:"
private const val MARK_PREFIX = "device-mark:"

/** A play in the sender's history. The id tells what is newer, and the rest that it is still the same play. */
@Serializable
internal data class PlayMark(
    val id: Long,
    val songId: String,
    val playedAt: Long,
)

@Serializable
internal data class SyncedPlay(
    val songId: String,
    val playedAt: Long,
    val playTimeMs: Long? = null,
    val utcOffsetMinutes: Int? = null,
    /** The device that played it, when that is not the sender. */
    val origin: String? = null,
)

/** Plays in the order they were stored. [upTo] is what the receiver asks to continue from next time. */
@Serializable
internal data class SyncedPlays(
    val plays: List<SyncedPlay>,
    val songs: List<SongItem>,
    val upTo: PlayMark,
)

private val Event.playedAtMs: Long get() = timestamp.toInstant(TimeZone.UTC).toEpochMilliseconds()

private fun playKey(
    songId: String,
    playedAt: Long,
): Long = "$songId:$playedAt".fold(FNV_OFFSET) { hash, char -> (hash xor char.code.toLong()) * FNV_PRIME }

private const val FNV_OFFSET = -0x340d631b7bdddcdbL
private const val FNV_PRIME = 0x100000001b3L

/**
 * Sends the plays made on this device or received from others, and stores the ones other devices send. YouTube's own
 * history is left out, since the account syncs it. The history_provenance table records where a received play came
 * from, so it doesn't return after the user deletes it.
 */
internal class DevicePlayHistory(
    private val database: MusicDatabase,
) {
    private val dao get() = database.dao()

    /** The last play received from [deviceId], or null before the first one. */
    suspend fun mark(deviceId: String): PlayMark? =
        dao.historyProvenanceOf(MARK_PREFIX + deviceId)?.let { PlayMark(it.legacyId, it.songId, it.playedAt) }

    /** The event id to continue from. A restored backup reuses ids, so an unknown mark starts over. */
    suspend fun startAfter(mark: PlayMark?): Long {
        val event = mark?.let { dao.historyEvent(it.id) } ?: return 0L
        return if (event.songId == mark.songId && event.playedAtMs == mark.playedAt) event.id else 0L
    }

    /** The plays after the event [afterId] in order, split into messages. */
    suspend fun since(afterId: Long): List<List<Event>> = dao.localEventsAfter(afterId, MAX_PLAYS).asReversed().chunked(PLAYS_PER_MESSAGE)

    suspend fun load(
        deviceId: String,
        events: List<Event>,
    ): SyncedPlays {
        val songs =
            dao
                .getSongsByIds(events.map { it.songId }.distinct())
                .map { it.toSongItem() }
                .filter { it.isDeviceConnectShareable }
                .associateBy { it.id }
        val origins =
            dao
                .historyProvenances(events.map { it.id }, "$ORIGIN_PREFIX*")
                .associate { it.eventId to it.source.removePrefix(ORIGIN_PREFIX) }
        val plays =
            events.filter { it.songId in songs && origins[it.id] != deviceId }.map { event ->
                SyncedPlay(
                    songId = event.songId,
                    playedAt = event.playedAtMs,
                    playTimeMs = event.playTime.takeIf { event.playTimeKnown },
                    utcOffsetMinutes = event.utcOffsetMinutes,
                    origin = origins[event.id],
                )
            }
        val last = events.last()
        return SyncedPlays(
            plays = plays,
            songs = plays.map { it.songId }.distinct().map { songs.getValue(it).forOtherDevice() },
            upTo = PlayMark(last.id, last.songId, last.playedAtMs),
        )
    }

    suspend fun store(
        deviceId: String,
        received: SyncedPlays,
    ) = database.withDatabaseTransaction {
        val songs = received.songs.filter { it.id.isNotBlank() && it.isDeviceConnectShareable }.associateBy { it.id }
        val latest = (Clock.System.now() + 1.days).toEpochMilliseconds()
        val known = dao.localPlays(songs.keys.toList()).mapTo(mutableSetOf()) { it.songId to it.playedAt }
        received.plays.forEach { play ->
            val song = songs[play.songId] ?: return@forEach
            val origin = play.origin ?: deviceId
            if (origin == Settings.shared.deviceConnectDeviceId || play.playedAt !in 1..latest) return@forEach
            val key = playKey(play.songId, play.playedAt)
            if (dao.historyProvenance(ORIGIN_PREFIX + origin, key) != null) return@forEach
            val eventId =
                if (known.add(play.songId to play.playedAt)) {
                    database.recordHistoryPlay(
                        song = song,
                        playedAt = play.playedAt,
                        playTimeMs = play.playTimeMs?.coerceAtLeast(0),
                        utcOffsetMinutes = play.utcOffsetMinutes,
                    )
                } else {
                    null
                }
            dao.insert(HistoryProvenance(ORIGIN_PREFIX + origin, key, play.songId, play.playedAt, null, eventId))
        }
        val mark = received.upTo
        dao.deleteHistoryProvenanceOf(MARK_PREFIX + deviceId)
        dao.insert(HistoryProvenance(MARK_PREFIX + deviceId, mark.id, mark.songId, mark.playedAt, null, null))
    }
}

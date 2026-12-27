package com.metrolist.shared.backup

import androidx.sqlite.SQLiteConnection
import com.metrolist.shared.db.daos.DatabaseDao
import com.metrolist.shared.db.entities.MixingTransitionEntity
import com.metrolist.shared.playback.ANY_QUEUE_MIX
import com.metrolist.shared.playback.MIXING_BAR_COUNTS
import com.metrolist.shared.playback.MixingPreset
import com.metrolist.shared.playback.MixingPresets
import com.metrolist.shared.playback.crossfadeSeconds
import com.metrolist.shared.playback.encodeCustomCurves
import com.metrolist.shared.playback.mix.CurvePoint
import com.metrolist.shared.playback.mix.CustomCurve
import com.metrolist.shared.playback.mix.CustomCurves
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToLong

/** The Custom transitions in a backup of MetroQueue 1.6 for Android. */
const val METROQUEUE_TRANSITIONS_ENTRY = "mix_transitions.json"

private val transitionsJson =
    Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

private enum class LegacyStyle { FADE, FILTER, ECHO, RISE, CUT }

/** [v] is 1 where the song is untouched, [t] runs from 0 to 1 across the overlap. */
@Serializable
private data class LegacyPoint(
    val t: Float,
    val v: Float,
)

/** The mid and high bands have no counterpart here: a Custom EQ curve moves the low band only. */
@Serializable
private data class LegacySongCurves(
    val volume: List<LegacyPoint> = emptyList(),
    val low: List<LegacyPoint> = emptyList(),
    val filter: List<LegacyPoint> = emptyList(),
)

@Serializable
private data class LegacyCurves(
    val outgoing: LegacySongCurves = LegacySongCurves(),
    val incoming: LegacySongCurves = LegacySongCurves(),
)

/** The overlap ends at [outgoingEndMs], or with the song when that is null. */
@Serializable
private data class LegacyTransition(
    val fromId: String,
    val toId: String,
    val style: LegacyStyle = LegacyStyle.FADE,
    val durationMs: Long = 5_000,
    val outgoingEndMs: Long? = null,
    val incomingStartMs: Long? = null,
    val tempoMatch: Boolean = true,
    val updatedAt: Long = 0,
    val curves: LegacyCurves? = null,
)

@Serializable
private data class LegacyTransitions(
    val transitions: List<LegacyTransition> = emptyList(),
)

/**
 * The transitions in [json] as [ANY_QUEUE_MIX] rows, because MetroQueue 1.6 applied them wherever the two songs met.
 * One that ends with its song needs that song's length and is left out when [durationSeconds] doesn't know it.
 */
internal fun readMetroQueueTransitions(
    json: String,
    durationSeconds: (String) -> Int?,
): List<MixingTransitionEntity> {
    val stored =
        try {
            transitionsJson.decodeFromString<LegacyTransitions>(json).transitions
        } catch (error: SerializationException) {
            throw BackupValidationException(BackupValidationFailure.INVALID_DATA, error)
        }
    return stored
        .filter { it.fromId.isNotBlank() && it.toId.isNotBlank() }
        .associateBy { it.fromId to it.toId }
        .values
        .mapNotNull { transition ->
            val endMs = transition.outgoingEndMs ?: durationSeconds(transition.fromId)?.takeIf { it > 0 }?.let { it * 1000L }
            endMs?.let(transition::toEntity)
        }
}

private fun LegacyTransition.toEntity(endMs: Long): MixingTransitionEntity {
    val isCut = style == LegacyStyle.CUT
    val lengthMs = if (isCut) 0 else durationMs.coerceIn(1_000, 16_000)
    val recipe = recipe(endsWithSong = outgoingEndMs == null && incomingStartMs == null)
    return MixingTransitionEntity(
        playlistId = ANY_QUEUE_MIX,
        fromSongId = fromId,
        toSongId = toId,
        outgoingStartMs = (endMs - lengthMs).coerceAtLeast(0),
        incomingStartMs = (incomingStartMs ?: 0).coerceAtLeast(0),
        bars = nearestBars(lengthMs / 1000.0),
        presetId = recipe.preset.id,
        updatedAt = updatedAt,
        // Matching beats would move the point of a cut.
        beatMatch = tempoMatch && !isCut,
        volumeStyle = recipe.volume,
        eqStyle = recipe.eq,
        filterStyle = recipe.filter,
        fxStyle = recipe.fx,
        customCurves = encodeCustomCurves(recipe.curves),
    )
}

/** Styles as in [MixingTransitionEntity]: null keeps the preset's own. */
private class Recipe(
    val preset: MixingPreset,
    val volume: Int? = null,
    val eq: Int? = null,
    val filter: Int? = null,
    val fx: Int? = null,
    val curves: CustomCurves? = null,
)

private const val OFF = 0
private const val FADE_VOLUME = 6
private const val FILTER_OUT = 6
private const val FILTER_OUT_AND_IN = 13
private const val HALF_BEAT_ECHO_TAIL = 5

private fun LegacyTransition.recipe(endsWithSong: Boolean): Recipe {
    if (style == LegacyStyle.CUT) return if (endsWithSong) Recipe(MixingPresets.NONE) else Recipe(MixingPresets.SLAM, curves = HARD_CUT)
    if (curves != null) {
        return Recipe(
            MixingPresets.FADE,
            eq = OFF,
            filter = OFF,
            fx = if (style == LegacyStyle.ECHO) HALF_BEAT_ECHO_TAIL else OFF,
            curves = curves.toCustomCurves(),
        )
    }
    return when (style) {
        LegacyStyle.FILTER -> Recipe(MixingPresets.FADE, filter = FILTER_OUT_AND_IN)
        LegacyStyle.ECHO -> Recipe(MixingPresets.FADE, eq = OFF, fx = HALF_BEAT_ECHO_TAIL)
        LegacyStyle.RISE -> Recipe(MixingPresets.RISE, volume = FADE_VOLUME, filter = FILTER_OUT)
        else -> Recipe(MixingPresets.FADE, eq = OFF)
    }
}

/** The incoming song at full level from the first moment of the blend, which is where 1.6 switched songs. */
private val HARD_CUT =
    CustomCurves(
        volume =
            CustomCurve(
                outgoing = listOf(CurvePoint(0.0, 1.0), CurvePoint(0.001, 0.0), CurvePoint(1.0, 0.0)),
                incoming = listOf(CurvePoint(0.0, 1.0), CurvePoint(1.0, 1.0)),
            ),
    )

/** 1.6 stored a length in seconds and its backup has no tempos, so this counts bars at a common tempo. */
private const val ASSUMED_BPM = 120.0

private fun nearestBars(seconds: Double): Int = MIXING_BAR_COUNTS.minBy { abs(crossfadeSeconds(it, ASSUMED_BPM) - seconds) }

private fun LegacyCurves.toCustomCurves() =
    CustomCurves(
        volume = customCurve(outgoing.volume, incoming.volume, { it }, { it }),
        eq = if (outgoing.low.isFlat && incoming.low.isFlat) null else customCurve(outgoing.low, incoming.low, { it / 2 }, { it / 2 }),
        filter =
            if (outgoing.filter.isFlat && incoming.filter.isFlat) {
                null
            } else {
                customCurve(outgoing.filter, incoming.filter, ::highPassControl, ::lowPassControl)
            },
    )

private val List<LegacyPoint>.isFlat: Boolean get() = all { it.v == 1f }

private fun customCurve(
    outgoing: List<LegacyPoint>,
    incoming: List<LegacyPoint>,
    outgoingControl: (Double) -> Double,
    incomingControl: (Double) -> Double,
) = CustomCurve(outgoing.toPoints(outgoingControl), incoming.toPoints(incomingControl))

/** 1.6 held the first and last value outside its points; a Custom curve has to span the whole blend. */
private fun List<LegacyPoint>.toPoints(control: (Double) -> Double): List<CurvePoint> {
    val points = sortedBy { it.t }.map { CurvePoint.of(it.t.toDouble(), control(it.v.toDouble().coerceIn(0.0, 1.0))) }
    if (points.isEmpty()) return listOf(CurvePoint.of(0.0, control(1.0)), CurvePoint.of(1.0, control(1.0)))
    return buildList {
        if (points.first().u > 0.0) add(points.first().copy(u = 0.0))
        addAll(points)
        if (points.last().u < 1.0) add(points.last().copy(u = 1.0))
    }
}

/** 1.6 swept its high-pass from 20 Hz at 1 to 1500 Hz at 0; the control runs from 20 Hz at 0.5 to 9000 Hz at 1. */
private fun highPassControl(value: Double) = 0.5 + 0.5 * (1 - value) * ln(1500.0 / 20) / ln(9000.0 / 20)

/** 1.6 swept its low-pass from 20 kHz at 1 to 400 Hz at 0; the control runs from 16 kHz at 0.5 to 120 Hz at 0. */
private fun lowPassControl(value: Double) = (0.5 * (ln(400.0 / 120) + value * ln(20_000.0 / 400)) / ln(16_000.0 / 120)).coerceAtMost(0.5)

/** Adds the transitions of a MetroQueue 1.6 backup to its restored database. */
internal fun SQLiteConnection.insertMetroQueueTransitions(json: String) {
    val durations =
        prepare("SELECT id, duration FROM song").use { statement ->
            buildMap { while (statement.step()) put(statement.getText(0), statement.getLong(1).toInt()) }
        }
    prepare(
        "INSERT OR REPLACE INTO mixing_transition (playlistId, fromSongId, toSongId, outgoingStartMs, incomingStartMs, bars, presetId, " +
            "updatedAt, beatMatch, volumeStyle, eqStyle, filterStyle, fxStyle, customCurves) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
    ).use { statement ->
        readMetroQueueTransitions(json, durations::get).forEach { row ->
            listOf(
                row.playlistId,
                row.fromSongId,
                row.toSongId,
                row.outgoingStartMs,
                row.incomingStartMs,
                row.bars.toLong(),
                row.presetId,
                row.updatedAt,
                if (row.beatMatch) 1L else 0L,
                row.volumeStyle?.toLong(),
                row.eqStyle?.toLong(),
                row.filterStyle?.toLong(),
                row.fxStyle?.toLong(),
                row.customCurves,
            ).forEachIndexed { index, value ->
                when (value) {
                    null -> statement.bindNull(index + 1)
                    is Long -> statement.bindLong(index + 1, value)
                    else -> statement.bindText(index + 1, value.toString())
                }
            }
            statement.step()
            statement.reset()
        }
    }
}

/** Merges [transitions] into the library. A transition edited here since the backup stays as it is. */
internal suspend fun DatabaseDao.mergeMetroQueueTransitions(transitions: List<MixingTransitionEntity>) {
    transitions.forEach { imported ->
        val stored = mixingTransition(imported.playlistId, imported.fromSongId, imported.toSongId)
        if (stored == null || stored.updatedAt < imported.updatedAt) upsert(imported)
    }
}

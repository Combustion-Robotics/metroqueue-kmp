package com.metrolist.shared.playback

import com.metrolist.shared.db.entities.SongTempo
import com.metrolist.shared.ui.components.camelotKey
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

// About the widest tempo gap a blend still matches.
private const val TEMPO_STEP = 0.06

// Beyond this keys clash, however far apart they are.
private const val MAX_KEY_COST = 3.0

// Between a match and a clash.
private const val UNKNOWN_COST = 2.0

internal val SongTempo?.isKnown get() = this != null && (bpm != null || camelotKey(keyName) != null)

/**
 * The indices of [songs] in an order where each song blends well into the next, by tempo and key. The first song stays first,
 * and after it always comes the closest one left. Songs without a tempo or key keep their order, at the end.
 */
fun smartReorder(songs: List<SongTempo?>): List<Int> {
    if (songs.isEmpty()) return emptyList()
    val (known, unknown) = songs.indices.drop(1).partition { songs[it].isKnown }
    val left = known.toMutableList()
    val order = mutableListOf(0)
    while (left.isNotEmpty()) {
        val last = songs[order.last()]
        // minBy takes the first of equals, so ties keep their order.
        val next = left.minBy { tempoCost(last?.bpm, songs[it]?.bpm) + keyCost(camelotKey(last?.keyName), camelotKey(songs[it]?.keyName)) }
        left.remove(next)
        order += next
    }
    return order + unknown
}

/** 1 for each [TEMPO_STEP] of difference. Half and double time count as the same tempo. */
private fun tempoCost(
    from: Double?,
    to: Double?,
): Double {
    if (from == null || to == null || from <= 0.0 || to <= 0.0) return UNKNOWN_COST
    val octaves = log2(to / from)
    return (2.0.pow(abs(octaves - octaves.roundToInt())) - 1) / TEMPO_STEP
}

/** 0 for the same Camelot key, 1 for a neighbor on the wheel, up to [MAX_KEY_COST]. */
private fun keyCost(
    from: String?,
    to: String?,
): Double {
    if (from == null || to == null) return UNKNOWN_COST
    val steps = abs(from.dropLast(1).toInt() - to.dropLast(1).toInt()).let { minOf(it, 12 - it) }
    val mode = if (from.last() == to.last()) 0 else 1
    return (steps + mode).toDouble().coerceAtMost(MAX_KEY_COST)
}

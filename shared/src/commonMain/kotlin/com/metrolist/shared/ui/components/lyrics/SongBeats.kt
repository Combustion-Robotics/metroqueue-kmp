/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.components.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.SongAnalysisEntity
import com.metrolist.shared.playback.EDGE_GAP_SECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.koin.mp.KoinPlatform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor

private const val FALLBACK_BREATH_MS = 2_400L

// Faster songs breathe once every two beats, so the motion stays calm.
private const val MAX_BREATH_BPM = 100.0

/** A song's beats as Mix measured them, in seconds on the song's own clock. */
internal class SongBeats(
    bpm: Double,
    private val beats: DoubleArray,
) {
    private val beatsPerBreath = if (bpm > MAX_BREATH_BPM) 2 else 1

    /** 1 on each beat, falling to 0 between beats and where no beats are known. */
    fun pulse(positionMs: Long): Float {
        val wave = wave(beatNumber(positionMs) ?: return 0f)
        return wave * wave * wave
    }

    fun breath(positionMs: Long): Float? = beatNumber(positionMs)?.let { wave(it / beatsPerBreath) }

    private fun beatNumber(positionMs: Long): Double? {
        val seconds = positionMs / 1000.0
        var low = 0
        var high = beats.size
        while (low < high) {
            val middle = (low + high) / 2
            if (beats[middle] <= seconds) low = middle + 1 else high = middle
        }
        val index = low - 1
        if (index !in 0 until beats.lastIndex) return null
        val gap = beats[index + 1] - beats[index]
        // Songs analyzed only around their transitions have no beats in the middle.
        return if (gap <= EDGE_GAP_SECONDS) index + (seconds - beats[index]) / gap else null
    }
}

/** 0 to 1, peaking on the beat, or a slow breath of its own where no beats are known. */
internal fun SongBeats?.breathAt(positionMs: Long): Float = this?.breath(positionMs) ?: wave(positionMs.toDouble() / FALLBACK_BREATH_MS)

private fun wave(cycles: Double): Float = (0.5 + 0.5 * cos(2 * PI * (cycles - floor(cycles)))).toFloat()

/** The beats of [songId] once Mix has analyzed it. Showing lyrics never starts an analysis. */
@Composable
internal fun rememberSongBeats(songId: String?): SongBeats? {
    val beats by produceState<SongBeats?>(null, songId) {
        value = null
        if (songId == null) return@produceState
        KoinPlatform
            .getKoin()
            .get<MusicDatabase>()
            .dao()
            .songAnalysisFlow(songId)
            .distinctUntilChangedBy { it?.analyzedAt }
            .map { it?.toSongBeats() }
            .flowOn(Dispatchers.Default)
            .collect { value = it }
    }
    return beats
}

private fun SongAnalysisEntity.toSongBeats(): SongBeats? {
    val songBpm = bpm ?: return null
    return tempo.beats.takeIf { it.size >= 2 }?.let { SongBeats(songBpm, it) }
}

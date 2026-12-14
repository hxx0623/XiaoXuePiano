package com.xiaoxue.piano.music

import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.KeyPoint
import com.xiaoxue.piano.model.MappedNote
import com.xiaoxue.piano.model.MappingResult
import com.xiaoxue.piano.model.NoteEvent
import com.xiaoxue.piano.model.PlaybackConfig
import kotlin.math.abs

/**
 * 智能移调 + 八度折叠映射器
 * 自动寻找最贴合游戏可用琴键（例如饥困荒野 22 键）的移调半音数，最大化还原旋律不跑调
 */
object NoteMapper {

    fun mapNotes(
        notes: List<NoteEvent>,
        profile: KeyLayoutProfile,
        config: PlaybackConfig
    ): MappingResult {
        if (notes.isEmpty() || profile.keys.isEmpty()) {
            return MappingResult(emptyList(), 0, 0f, 0)
        }

        val filtered = if (config.selectedTrack >= 0) {
            notes.filter { it.trackIndex == config.selectedTrack }
        } else {
            notes
        }
        if (filtered.isEmpty()) return MappingResult(emptyList(), 0, 0f, 0)

        val availableMidis = profile.keys.map { it.midiNote }.toSet()
        val availablePitchClasses = availableMidis.map { it % 12 }.toSet()
        val minKey = profile.keys.minOf { it.midiNote }
        val maxKey = profile.keys.maxOf { it.midiNote }

        val bestShift = if (config.autoTranspose) {
            (-12..12).maxByOrNull { shift ->
                var score = 0.0
                for (n in filtered) {
                    val shifted = n.midiNote + shift
                    when {
                        shifted in availableMidis -> score += 3.0
                        (shifted % 12 + 12) % 12 in availablePitchClasses -> score += 1.5
                    }
                }
                // 轻微偏好小幅度移调，保持原曲听感
                score - abs(shift) * 0.02
            } ?: 0
        } else {
            config.manualTranspose
        }

        var exactHits = 0
        val mapped = filtered.map { note ->
            val shifted = note.midiNote + bestShift
            val folded = foldIntoRange(shifted, minKey, maxKey)
            val key = findClosestKey(folded, profile.keys)
            if ((shifted % 12 + 12) % 12 == (key.midiNote % 12 + 12) % 12) {
                exactHits++
            }
            MappedNote(
                originalMidi = note.midiNote,
                targetKey = key,
                startTimeMs = note.startTimeMs,
                durationMs = note.durationMs
            )
        }

        return MappingResult(
            mappedNotes = mapped,
            appliedTranspose = bestShift,
            exactHitRate = exactHits.toFloat() / filtered.size.toFloat(),
            totalNotes = filtered.size
        )
    }

    private fun foldIntoRange(midi: Int, minKey: Int, maxKey: Int): Int {
        var v = midi
        while (v < minKey) v += 12
        while (v > maxKey) v -= 12
        return v
    }

    private fun findClosestKey(midi: Int, keys: List<KeyPoint>): KeyPoint {
        return keys.minBy { abs(it.midiNote - midi) }
    }
}

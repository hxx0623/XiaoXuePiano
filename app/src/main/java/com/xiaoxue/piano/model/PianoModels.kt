package com.xiaoxue.piano.model

import java.util.UUID

data class NoteEvent(
    val midiNote: Int,
    val startTimeMs: Long,
    val durationMs: Long = 160L,
    val trackIndex: Int = 0,
    val velocity: Int = 100
)

data class TrackInfo(
    val index: Int,
    val name: String,
    val noteCount: Int
)

enum class SheetFormat {
    MIDI,
    JIANPU_TEXT,
    COMMUNITY_JSON,
    BUILT_IN
}

data class SongSheet(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val format: SheetFormat,
    val bpm: Int = 100,
    val tracks: List<TrackInfo> = emptyList(),
    val notes: List<NoteEvent> = emptyList()
) {
    val totalDurationMs: Long
        get() = notes.maxOfOrNull { it.startTimeMs + it.durationMs } ?: 0L
}

data class KeyPoint(
    val midiNote: Int,
    val label: String,
    val normX: Float,
    val normY: Float
)

data class KeyLayoutProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val gamePackageName: String = "",
    val description: String = "",
    val keys: List<KeyPoint>,
    val sharpToggleNormX: Float? = null,
    val sharpToggleNormY: Float? = null
)

data class PlaybackConfig(
    val speed: Float = 1.0f,
    val autoTranspose: Boolean = true,
    val manualTranspose: Int = 0,
    val selectedTrack: Int = -1,
    val sustainEnabled: Boolean = true,
    val humanizeEnabled: Boolean = true,
    val humanizeTimeJitterMs: Int = 14,
    val humanizePosJitterPx: Float = 6f,
    val autoPauseOnLeaveGame: Boolean = true,
    val volumeKeyEmergencyStop: Boolean = true,
    val antiSystemGesture: Boolean = true
)

enum class PlaybackStatus {
    IDLE,
    PLAYING,
    PAUSED
}

data class MappingResult(
    val mappedNotes: List<MappedNote>,
    val appliedTranspose: Int,
    val exactHitRate: Float,
    val totalNotes: Int
)

data class MappedNote(
    val originalMidi: Int,
    val targetKey: KeyPoint,
    val startTimeMs: Long,
    val durationMs: Long
)

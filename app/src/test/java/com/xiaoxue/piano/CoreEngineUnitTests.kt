package com.xiaoxue.piano

import com.xiaoxue.piano.data.BuiltInSongs
import com.xiaoxue.piano.data.PresetProfiles
import com.xiaoxue.piano.engine.PlaybackCoordinator
import com.xiaoxue.piano.model.NoteEvent
import com.xiaoxue.piano.model.PlaybackConfig
import com.xiaoxue.piano.music.MidiParser
import com.xiaoxue.piano.music.NoteMapper
import com.xiaoxue.piano.music.TextSheetParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class CoreEngineUnitTests {

    @Test
    fun testDontStarve22PresetLayoutIntegrity() {
        val preset = PresetProfiles.dontStarveNewhome22()
        assertEquals(22, preset.keys.size)
        assertEquals(48, preset.keys.minOf { it.midiNote })
        assertEquals(84, preset.keys.maxOf { it.midiNote })
        assertTrue(preset.keys.all { it.normX in 0.1f..0.9f && it.normY in 0.5f..0.95f })
        assertTrue(preset.sharpToggleNormX != null && preset.sharpToggleNormY != null)
    }

    @Test
    fun testJianpuSubdivisionChordsAndCommunityJsonParsing() {
        val jianpu = TextSheetParser.parseAuto(
            "测试曲",
            "#BPM:120\n1 (2 3) [1 3 5]-- 0 +1 -6"
        )
        assertEquals(120, jianpu.bpm)
        assertEquals(8, jianpu.notes.size)
        // (2 3) splits 500ms beat into 250ms each starting at 500ms and 750ms
        assertEquals(500L, jianpu.notes[1].startTimeMs)
        assertEquals(750L, jianpu.notes[2].startTimeMs)
        // [1 3 5]-- starts at 1000ms
        val chordNotes = jianpu.notes.filter { it.startTimeMs == 1000L }
        assertEquals(3, chordNotes.size)
        assertEquals(listOf(60, 64, 67), chordNotes.map { it.midiNote })

        val skyJson = """
            [{"name":"SkyDemo","bpm":100,"songNotes":[
              {"time":0,"key":"1Key7"},
              {"time":250,"key":"1Key9"},
              {"time":500,"key":"1Key11"}
            ]}]
        """.trimIndent()
        val parsedJson = TextSheetParser.parseAuto("fallback", skyJson)
        assertEquals("SkyDemo", parsedJson.title)
        assertEquals(3, parsedJson.notes.size)
        assertEquals(listOf(60, 64, 67), parsedJson.notes.map { it.midiNote })
    }

    @Test
    fun testBuiltInComplexSongsLoadCleanly() {
        val songs = BuiltInSongs.defaultSongs()
        assertEquals(7, songs.size)
        val profile = PresetProfiles.dontStarveNewhome22()
        songs.forEach { song ->
            assertTrue("Song ${song.title} should have notes", song.notes.size >= 25)
            val mapped = NoteMapper.mapNotes(song.notes, profile, PlaybackConfig())
            assertEquals("All notes in ${song.title} should map cleanly", 1.0f, mapped.exactHitRate, 0.001f)
        }
    }

    @Test
    fun testSafeGestureBudgetNeverOverlapsNextChord() {
        // Two chords 200ms apart at 1.0x with 14ms humanize jitter -> must leave >= 66ms safety buffer
        val budget = PlaybackCoordinator.computeSafeGestureBudgetMs(
            currentStartMs = 1000L,
            nextStartMs = 1200L,
            speed = 1.0f,
            humanizeJitterMs = 14
        )
        assertTrue("Budget ($budget ms) must finish strictly before 200ms gap", budget <= 135L && budget >= 28L)

        // Rapid 16th-note run (120ms apart at 1.5x = 80ms gap) -> safely clamped without crashing
        val fastBudget = PlaybackCoordinator.computeSafeGestureBudgetMs(
            currentStartMs = 0L,
            nextStartMs = 120L,
            speed = 1.5f,
            humanizeJitterMs = 14
        )
        assertTrue("Fast budget ($fastBudget ms) should be valid and non-overlapping", fastBudget in 28L..60L)
    }

    @Test
    fun testMidiParserBinaryFormat1WithChordsAndSustain() {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeBytes("MThd")
        dos.writeInt(6)
        dos.writeShort(1)
        dos.writeShort(1)
        dos.writeShort(480)

        val trk = ByteArrayOutputStream()
        trk.write(byteArrayOf(0x00, 0xFF.toByte(), 0x51, 0x03, 0x07, 0xA1.toByte(), 0x20))
        trk.write(byteArrayOf(0x00, 0x90.toByte(), 60, 100))
        trk.write(byteArrayOf(0x00, 0x90.toByte(), 64, 100))
        trk.write(byteArrayOf(0x00, 0x90.toByte(), 67, 100))
        trk.write(byteArrayOf(0x83.toByte(), 0x60, 0x80.toByte(), 60, 0))
        trk.write(byteArrayOf(0x00, 0x80.toByte(), 64, 0))
        trk.write(byteArrayOf(0x00, 0x80.toByte(), 67, 0))
        trk.write(byteArrayOf(0x00, 0xFF.toByte(), 0x2F, 0x00))

        val trkBytes = trk.toByteArray()
        dos.writeBytes("MTrk")
        dos.writeInt(trkBytes.size)
        dos.write(trkBytes)

        val song = MidiParser.parse("test_chord.mid", baos.toByteArray())
        assertEquals("test_chord", song.title)
        assertEquals(120, song.bpm)
        assertEquals(3, song.notes.size)
        assertEquals(listOf(60, 64, 67), song.notes.map { it.midiNote })
        assertTrue(song.notes.all { it.startTimeMs == 0L && it.durationMs == 500L })
    }

    @Test
    fun testAutoTransposeMaximizesHitRateOnDontStarve22() {
        val profile = PresetProfiles.dontStarveNewhome22()
        val cSharpMajor = listOf(61, 63, 65, 66, 68, 70, 72).mapIndexed { idx, midi ->
            NoteEvent(midiNote = midi, startTimeMs = idx * 300L, durationMs = 250L)
        }
        val mapped = NoteMapper.mapNotes(cSharpMajor, profile, PlaybackConfig(autoTranspose = true))
        assertEquals(1.0f, mapped.exactHitRate, 0.001f)
        assertEquals(7, mapped.mappedNotes.size)
        assertEquals(-1, mapped.appliedTranspose)
    }

    @Test
    fun testAntiSystemGestureNeverExceedsTwoConcurrentFingers() {
        val svc = com.xiaoxue.piano.service.PianoAccessibilityService()
        val keys = PresetProfiles.dontStarveNewhome22().keys
        // 5-note chord: C3, C4, E4, G4, C5
        val fiveNoteChord = listOf(0, 7, 9, 11, 15).map { idx ->
            com.xiaoxue.piano.model.MappedNote(
                originalMidi = keys[idx].midiNote,
                targetKey = keys[idx],
                startTimeMs = 0L,
                durationMs = 600L
            )
        }
        val planned = svc.planChordStrokes(
            notes = fiveNoteChord,
            speed = 1.0f,
            sustainEnabled = true,
            humanizeEnabled = true,
            maxSafeGestureMs = 500L,
            antiSystemGesture = true
        )
        assertEquals(5, planned.size)
        // Check every millisecond in [0..500] that active finger count is STRICTLY <= 2!
        for (t in 0L..500L) {
            val active = planned.count { t >= it.startMs && t < (it.startMs + it.durationMs) }
            assertTrue("At t=${t}ms, concurrent touches=$active exceeded 2!", active <= 2)
        }
    }
}

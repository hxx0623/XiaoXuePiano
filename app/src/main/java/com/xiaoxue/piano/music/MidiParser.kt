package com.xiaoxue.piano.music

import com.xiaoxue.piano.model.NoteEvent
import com.xiaoxue.piano.model.SheetFormat
import com.xiaoxue.piano.model.SongSheet
import com.xiaoxue.piano.model.TrackInfo
import java.io.ByteArrayInputStream
import java.io.DataInputStream

/**
 * 纯 Kotlin 标准 MIDI (.mid) 解析器
 * 支持 Format 0 / Format 1、多音轨、变速事件 (Tempo Map)、和弦以及精确延音时长
 */
object MidiParser {

    private data class TempoEvent(val tick: Long, val microsPerQuarter: Long)
    private data class RawNote(
        val midiNote: Int,
        val startTick: Long,
        val endTick: Long,
        val trackIndex: Int,
        val velocity: Int
    )

    fun parse(title: String, bytes: ByteArray): SongSheet {
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        val headerTag = ByteArray(4)
        dis.readFully(headerTag)
        require(String(headerTag) == "MThd") { "不是有效的 MIDI 文件（缺少 MThd 头）" }

        val headerLen = dis.readInt()
        val format = dis.readUnsignedShort()
        val trackCount = dis.readUnsignedShort()
        val division = dis.readUnsignedShort()
        if (headerLen > 6) {
            dis.skipBytes(headerLen - 6)
        }
        val ticksPerQuarter = if ((division and 0x8000) == 0) division.coerceAtLeast(1) else 480

        val tempoEvents = mutableListOf(TempoEvent(0L, 500_000L)) // 默认 120 BPM
        val rawNotes = mutableListOf<RawNote>()
        val trackNames = mutableMapOf<Int, String>()

        for (t in 0 until trackCount) {
            if (dis.available() < 8) break
            val chunkTag = ByteArray(4)
            dis.readFully(chunkTag)
            val chunkLen = dis.readInt()
            if (String(chunkTag) != "MTrk") {
                dis.skipBytes(chunkLen.coerceAtLeast(0))
                continue
            }
            val trackBytes = ByteArray(chunkLen)
            dis.readFully(trackBytes)
            parseTrack(t, trackBytes, tempoEvents, rawNotes, trackNames)
        }

        val sortedTempos = tempoEvents
            .groupBy { it.tick }
            .map { (tick, list) -> list.last().copy(tick = tick) }
            .sortedBy { it.tick }

        fun tickToMs(targetTick: Long): Long {
            var ms = 0.0
            var prevTick = 0L
            var currentMicrosPerQuarter = 500_000L
            for (te in sortedTempos) {
                if (te.tick >= targetTick) break
                val delta = te.tick - prevTick
                ms += (delta.toDouble() / ticksPerQuarter) * (currentMicrosPerQuarter / 1000.0)
                prevTick = te.tick
                currentMicrosPerQuarter = te.microsPerQuarter
            }
            val remaining = targetTick - prevTick
            ms += (remaining.toDouble() / ticksPerQuarter) * (currentMicrosPerQuarter / 1000.0)
            return ms.toLong()
        }

        val notes = rawNotes.map { rn ->
            val startMs = tickToMs(rn.startTick)
            val endMs = tickToMs(rn.endTick)
            NoteEvent(
                midiNote = rn.midiNote,
                startTimeMs = startMs,
                durationMs = (endMs - startMs).coerceIn(50L, 4500L),
                trackIndex = rn.trackIndex,
                velocity = rn.velocity
            )
        }.sortedWith(compareBy<NoteEvent> { it.startTimeMs }.thenBy { it.midiNote })

        val trackCounts = notes.groupingBy { it.trackIndex }.eachCount()
        val tracks = trackCounts.entries.sortedBy { it.key }.map { (idx, count) ->
            TrackInfo(
                index = idx,
                name = trackNames[idx]?.takeIf { it.isNotBlank() } ?: "音轨 ${idx + 1}",
                noteCount = count
            )
        }

        val firstTempo = sortedTempos.firstOrNull()?.microsPerQuarter ?: 500_000L
        val bpm = (60_000_000L / firstTempo).toInt().coerceIn(30, 300)

        return SongSheet(
            title = title.removeSuffix(".mid").removeSuffix(".midi"),
            format = SheetFormat.MIDI,
            bpm = bpm,
            tracks = tracks,
            notes = notes
        )
    }

    private fun parseTrack(
        trackIndex: Int,
        data: ByteArray,
        tempoEvents: MutableList<TempoEvent>,
        rawNotes: MutableList<RawNote>,
        trackNames: MutableMap<Int, String>
    ) {
        var pos = 0
        var tick = 0L
        var runningStatus = 0
        // key = (channel << 8) | note
        val activeNotes = mutableMapOf<Int, Pair<Long, Int>>()

        fun readVarLen(): Long {
            var value = 0L
            while (pos < data.size) {
                val b = data[pos++].toInt() and 0xFF
                value = (value shl 7) or (b and 0x7F).toLong()
                if ((b and 0x80) == 0) break
            }
            return value
        }

        while (pos < data.size) {
            tick += readVarLen()
            if (pos >= data.size) break

            var status = data[pos].toInt() and 0xFF
            if (status >= 0x80) {
                pos++
                if (status < 0xF0) runningStatus = status
            } else {
                status = runningStatus
            }

            when {
                status == 0xFF -> {
                    if (pos >= data.size) break
                    val metaType = data[pos++].toInt() and 0xFF
                    val len = readVarLen().toInt()
                    if (pos + len > data.size) break
                    when (metaType) {
                        0x51 -> if (len == 3) {
                            val micros = ((data[pos].toInt() and 0xFF) shl 16) or
                                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                                (data[pos + 2].toInt() and 0xFF)
                            if (micros > 0) tempoEvents.add(TempoEvent(tick, micros.toLong()))
                        }
                        0x03 -> {
                            val name = String(data, pos, len, Charsets.UTF_8).trim()
                            if (name.isNotEmpty()) trackNames[trackIndex] = name
                        }
                    }
                    pos += len
                }
                status == 0xF0 || status == 0xF7 -> {
                    val len = readVarLen().toInt()
                    pos += len
                }
                else -> {
                    val eventType = status and 0xF0
                    val channel = status and 0x0F
                    when (eventType) {
                        0x80 -> { // Note Off
                            if (pos + 2 > data.size) break
                            val note = data[pos++].toInt() and 0x7F
                            pos++ // velocity
                            val key = (channel shl 8) or note
                            activeNotes.remove(key)?.let { (startTick, vel) ->
                                if (channel != 9) { // 忽略打击乐通道
                                    rawNotes.add(RawNote(note, startTick, tick.coerceAtLeast(startTick + 1), trackIndex, vel))
                                }
                            }
                        }
                        0x90 -> { // Note On
                            if (pos + 2 > data.size) break
                            val note = data[pos++].toInt() and 0x7F
                            val vel = data[pos++].toInt() and 0x7F
                            val key = (channel shl 8) or note
                            if (vel > 0) {
                                activeNotes.remove(key)?.let { (prevStart, prevVel) ->
                                    if (channel != 9) {
                                        rawNotes.add(RawNote(note, prevStart, tick.coerceAtLeast(prevStart + 1), trackIndex, prevVel))
                                    }
                                }
                                activeNotes[key] = tick to vel
                            } else {
                                activeNotes.remove(key)?.let { (startTick, oldVel) ->
                                    if (channel != 9) {
                                        rawNotes.add(RawNote(note, startTick, tick.coerceAtLeast(startTick + 1), trackIndex, oldVel))
                                    }
                                }
                            }
                        }
                        0xA0, 0xB0, 0xE0 -> pos += 2
                        0xC0, 0xD0 -> pos += 1
                        else -> break
                    }
                }
            }
        }

        // 收尾未关闭的音符
        activeNotes.forEach { (key, pair) ->
            val channel = key shr 8
            val note = key and 0xFF
            if (channel != 9) {
                rawNotes.add(RawNote(note, pair.first, tick.coerceAtLeast(pair.first + 120), trackIndex, pair.second))
            }
        }
    }
}

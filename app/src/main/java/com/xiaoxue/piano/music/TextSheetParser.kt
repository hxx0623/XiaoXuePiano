package com.xiaoxue.piano.music

import com.google.gson.JsonParser
import com.xiaoxue.piano.model.NoteEvent
import com.xiaoxue.piano.model.SheetFormat
import com.xiaoxue.piano.model.SongSheet
import com.xiaoxue.piano.model.TrackInfo

/**
 * 方案 C 文本/社区乐谱解析器：
 * 1. 支持简谱文本：
 *    - 1~7 为中音 C4~B4
 *    - +1 / 1' 为高音 (+12半音)，++1 为倍高音 (+24半音)
 *    - -1 / 1, 为低音 (-12半音)
 *    - #1 / b7 升降半音
 *    - [1 3 5] 同时按多指和弦
 *    - (1 2) 括号内均分一拍（八分/十六分快速跑动，如 (1 2) 每音半拍，(1 2 3 4) 每音四分之一拍）
 *    - 末尾连字符 '-' 表示延音（每个 '-' 延长一拍），'0' 表示休止符
 *    - 可选首行 #BPM:100 指定速度
 * 2. 支持光遇 / 原神社区 JSON 乐谱 (songNotes: [{time, key}])
 */
object TextSheetParser {

    private val majorOffsets = mapOf(
        '1' to 0, '2' to 2, '3' to 4, '4' to 5, '5' to 7, '6' to 9, '7' to 11
    )

    fun parseAuto(title: String, rawText: String): SongSheet {
        val trimmed = rawText.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching { return parseCommunityJson(title, trimmed) }
        }
        return parseJianpu(title, rawText, SheetFormat.JIANPU_TEXT)
    }

    fun parseJianpu(
        title: String,
        rawText: String,
        format: SheetFormat = SheetFormat.JIANPU_TEXT
    ): SongSheet {
        var bpm = 100
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bodyBuilder = StringBuilder()

        for (line in lines) {
            if (line.startsWith("#BPM:", ignoreCase = true)) {
                line.substringAfter(":").trim().toIntOrNull()?.let { bpm = it.coerceIn(30, 300) }
            } else if (!line.startsWith("//")) {
                bodyBuilder.append(line).append(' ')
            }
        }

        val beatMs = (60_000.0 / bpm).toLong()
        val tokens = tokenize(bodyBuilder.toString())
        val notes = mutableListOf<NoteEvent>()
        var cursorMs = 0L

        for (token in tokens) {
            if (token == "0" || token == ".") {
                cursorMs += beatMs
                continue
            }

            if (token.startsWith("(") && token.endsWith(")")) {
                val inner = token.substring(1, token.length - 1).trim()
                val subTokens = tokenize(inner)
                if (subTokens.isNotEmpty()) {
                    val subBeatMs = (beatMs / subTokens.size).coerceAtLeast(65L)
                    for (sub in subTokens) {
                        if (sub != "0" && sub != ".") {
                            emitTokenNotes(sub, cursorMs, (subBeatMs * 0.85).toLong().coerceAtLeast(50L), notes)
                        }
                        cursorMs += subBeatMs
                    }
                }
                continue
            }

            val trailingDashes = token.takeLastWhile { it == '-' && token.length > 1 }.length
            val core = if (trailingDashes > 0) token.dropLast(trailingDashes) else token
            val durationBeats = 1 + trailingDashes
            val durationMs = (beatMs * durationBeats * 0.88).toLong().coerceAtLeast(70L)

            if (emitTokenNotes(core, cursorMs, durationMs, notes)) {
                cursorMs += beatMs * durationBeats
            }
        }

        return SongSheet(
            title = title.ifBlank { "未命名简谱" },
            format = format,
            bpm = bpm,
            tracks = listOf(TrackInfo(0, "主旋律", notes.size)),
            notes = notes
        )
    }

    private fun emitTokenNotes(
        core: String,
        startMs: Long,
        durationMs: Long,
        out: MutableList<NoteEvent>
    ): Boolean {
        if (core.startsWith("[") && core.endsWith("]")) {
            val inner = core.substring(1, core.length - 1).trim()
            val chordParts = inner.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var added = false
            chordParts.forEach { part ->
                parseSingleNoteMidi(part)?.let { midi ->
                    out.add(NoteEvent(midiNote = midi, startTimeMs = startMs, durationMs = durationMs))
                    added = true
                }
            }
            return added
        } else {
            val midi = parseSingleNoteMidi(core) ?: return false
            out.add(NoteEvent(midiNote = midi, startTimeMs = startMs, durationMs = durationMs))
            return true
        }
    }

    private fun tokenize(input: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < input.length) {
            when {
                input[i].isWhitespace() || input[i] == '|' -> i++
                input[i] == '[' -> {
                    val close = input.indexOf(']', i)
                    if (close != -1) {
                        var end = close + 1
                        while (end < input.length && input[end] == '-') end++
                        result.add(input.substring(i, end))
                        i = end
                    } else {
                        i++
                    }
                }
                input[i] == '(' -> {
                    val close = input.indexOf(')', i)
                    if (close != -1) {
                        result.add(input.substring(i, close + 1))
                        i = close + 1
                    } else {
                        i++
                    }
                }
                else -> {
                    var end = i
                    while (end < input.length && !input[end].isWhitespace() && input[end] != '|' && input[end] != '[' && input[end] != '(') {
                        end++
                    }
                    result.add(input.substring(i, end))
                    i = end
                }
            }
        }
        return result
    }

    private fun parseSingleNoteMidi(raw: String): Int? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        var octaveShift = 0
        var accidental = 0

        while (s.startsWith("+")) {
            octaveShift += 12
            s = s.drop(1)
        }
        while (s.startsWith("-")) {
            octaveShift -= 12
            s = s.drop(1)
        }
        while (s.endsWith("'")) {
            octaveShift += 12
            s = s.dropLast(1)
        }
        while (s.endsWith(",")) {
            octaveShift -= 12
            s = s.dropLast(1)
        }
        if (s.startsWith("#")) {
            accidental = 1
            s = s.drop(1)
        } else if (s.startsWith("b")) {
            accidental = -1
            s = s.drop(1)
        }

        val digit = s.firstOrNull() ?: return null
        val baseOffset = majorOffsets[digit] ?: return null
        return (60 + baseOffset + octaveShift + accidental).coerceIn(24, 108)
    }

    private fun parseCommunityJson(title: String, jsonText: String): SongSheet {
        val root = JsonParser.parseString(jsonText)
        val obj = if (root.isJsonArray) root.asJsonArray[0].asJsonObject else root.asJsonObject
        val songName = obj.get("name")?.asString?.takeIf { it.isNotBlank() } ?: title
        val bpm = obj.get("bpm")?.asInt ?: 120
        val notesArr = obj.getAsJsonArray("songNotes") ?: error("缺少 songNotes 字段")

        val skyScale = listOf(48, 50, 52, 53, 55, 57, 59, 60, 62, 64, 65, 67, 69, 71, 72)
        val notes = mutableListOf<NoteEvent>()

        for (el in notesArr) {
            val item = el.asJsonObject
            val timeMs = item.get("time")?.asLong ?: continue
            val keyStr = item.get("key")?.asString ?: continue
            val keyIdx = Regex("Key(\\d+)").find(keyStr)?.groupValues?.get(1)?.toIntOrNull()
                ?: keyStr.toIntOrNull()
                ?: continue
            val midi = skyScale.getOrElse(keyIdx) { 60 + (keyIdx % 12) }
            notes.add(NoteEvent(midiNote = midi, startTimeMs = timeMs, durationMs = 180L))
        }

        notes.sortWith(compareBy<NoteEvent> { it.startTimeMs }.thenBy { it.midiNote })
        return SongSheet(
            title = songName,
            format = SheetFormat.COMMUNITY_JSON,
            bpm = bpm,
            tracks = listOf(TrackInfo(0, "社区乐谱", notes.size)),
            notes = notes
        )
    }
}

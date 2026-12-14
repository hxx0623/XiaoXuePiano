package com.xiaoxue.piano.data

import com.xiaoxue.piano.model.SheetFormat
import com.xiaoxue.piano.model.SongSheet
import com.xiaoxue.piano.music.TextSheetParser

object BuiltInSongs {

    fun defaultSongs(): List<SongSheet> = listOf(
        TextSheetParser.parseJianpu(
            title = "卡农·华丽多声部变奏（和弦+快速跑动）",
            rawText = """
                #BPM:92
                // 第一段：经典四音柱式和弦
                [-1 1 3 +3]- [-5 2 5 +2]- [-6 1 3 +1]- [-3 5 7 7]-
                [-4 1 4 6]- [-1 3 5 5]- [-4 1 4 6]- [-5 2 5 7]-
                // 第二段：左手低音 + 右手八分音符流动
                ([-1 5 +3] +2) ([-5 5 +1] 7) ([-6 3 6] 5) ([-3 5 6] 7)
                ([-4 4 +1] 7) ([-1 3 6] 5) ([-4 4 6] 5) ([-5 2 4] 5)
                // 第三段：十六分音符华彩变奏 + 和声托底
                ([-1 +3] +1 +2 +3) ([-5 +2] 7 +1 +2) ([-6 +1] 6 7 +1) ([-3 5] 6 7 +1)
                ([-4 6] 5 4 5) ([-1 3] 4 5 6) ([-4 6] 7 +1 +2) ([-5 +3] +2 +1 7)
                // 尾声和弦延音
                [-1 1 3 5 +1]---
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_canon_rich"),

        TextSheetParser.parseJianpu(
            title = "天空之城（双声部抒情和声）",
            rawText = """
                #BPM:86
                (6 7)
                [-6 3 +1]- (7 +1) [-3 5 +3]- 7-
                [-6 3 6] (3 3) [-4 1 6]- (5 6)
                [-1 3 +1]- 5- [-2 4 6] (4 3)
                [-4 1 4]- (3 4) [-1 3 +1]- (7 6)
                [-5 2 7]- (6 7) [-3 5 +3]- (+1 +2)
                [-6 3 +3]- (+2 +3) [-4 1 +4]- (+3 +2)
                [-1 3 +1]- (7 +1) [-5 2 7]- (6 5)
                [-6 1 3 6]---
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_laputa"),

        TextSheetParser.parseJianpu(
            title = "梦中的婚礼（分解和弦+复音测试）",
            rawText = """
                #BPM:98
                (-6 3 6 +1) (7 +1 7 6) (-4 1 4 6) (5 6 5 4)
                (-5 2 5 7) (6 7 +1 +2) (-1 3 5 +1) (+2 +3 +2 +1)
                [-6 3 +3] (+2 +1 7) [-4 1 +2] (+1 7 6)
                [-5 2 +1] (7 6 5) [-1 3 5 +1]- 0
                [-6 3 6 +1] (+2 +3 +4 +3) [-4 1 4 +2] (+1 7 +1 +2)
                [-5 2 5 7] (+1 +2 +3 +2) [-6 1 3 6 +1]---
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_mariage"),

        TextSheetParser.parseJianpu(
            title = "菊次郎的夏天 Summer（欢快切分和弦）",
            rawText = """
                #BPM:116
                ([-1 3] 5) ([1 3] 6) ([-4 4] 6) ([1 4] +1)
                ([-5 2] 5) ([2 5] 7) ([-1 3] 5) ([1 3] +1)
                ([-1 5] +1) (+2 +3) ([-4 6] +2) (+1 6)
                ([-5 5] 7) (+1 +2) ([-1 3 5 +1] 0) (5 6)
                ([-4 4 +1] +2) (+3 +2) ([-1 3 +1] 6) (5 3)
                ([-5 2 5] 6) (5 2) ([-1 1 3 5 +1]--)
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_summer"),

        TextSheetParser.parseJianpu(
            title = "起风了·副歌（流行和声测试）",
            rawText = """
                #BPM:102
                (1 2) [-4 1 3] (2 1) [-5 2 5] (3 2)
                [-3 5 3] (2 1) [-6 1 6] (5 6)
                [-4 1 +1] (7 6) [-5 2 5] (3 2)
                [-1 3 5 +1]- (5 +1) [-1 3 +2] (+1 +2)
                [-4 1 +3] (+2 +1) [-5 2 +2] (+1 6)
                [-3 5 +1] (6 5) [-6 1 6] (5 3)
                [-4 1 4] (3 2) [-5 2 5] (3 2)
                [-1 1 3 5 +1]---
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_wind_rises"),

        TextSheetParser.parseJianpu(
            title = "极限多指和弦与琶音压测（3~5指并发）",
            rawText = """
                #BPM:108
                // 3指和弦
                [1 3 5] [2 4 6] [3 5 7] [4 6 +1]
                // 4指跨八度和弦
                [-1 1 3 5] [-4 1 4 6] [-5 2 5 7] [-6 1 3 6]
                // 5指满编制和弦（含倍高音 1̈）
                [-1 1 3 5 ++1]- [-4 1 4 6 +4]- [-5 2 5 7 +5]- [-1 1 3 5 +1]-
                // 极速三八度连贯琶音（检验不吞音不断声）
                (-1 -2 -3 -4) (-5 -6 -7 1) (2 3 4 5) (6 7 +1 +2)
                (+3 +4 +5 +6) (+7 ++1 +7 +6) (+5 +4 +3 +2) (+1 7 6 5)
                [-1 1 3 5 +1 ++1]---
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_chord_stress"),

        TextSheetParser.parseJianpu(
            title = "小星星（单音基准测试）",
            rawText = """
                #BPM:112
                1 1 5 5 6 6 5-
                4 4 3 3 2 2 1-
                5 5 4 4 3 3 2-
                5 5 4 4 3 3 2-
                1 1 5 5 6 6 5-
                4 4 3 3 2 2 1--
            """.trimIndent(),
            format = SheetFormat.BUILT_IN
        ).copy(id = "builtin_twinkle")
    )
}

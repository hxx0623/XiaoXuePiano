package com.xiaoxue.piano.data

import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.KeyPoint

object PresetProfiles {

    /**
     * 《饥困荒野》22键钢琴默认布局（基于实机横屏截图精准测量归一化坐标）
     * 上排 8 键: 高音 1̇~7̇ + 倍高音 1̈ (C5~C6)
     * 中排 7 键: 中音 1~7 (C4~B4)
     * 下排 7 键: 低音 1̣~7̣ (C3~B3)
     * 右侧绿色 #/音符 切换键位于 (0.912, 0.453)
     */
    fun dontStarveNewhome22(): KeyLayoutProfile {
        val keys = mutableListOf<KeyPoint>()

        // Row 1: C5..C6 (8 keys)
        val topMidi = listOf(72, 74, 76, 77, 79, 81, 83, 84)
        val topLabels = listOf("1̇", "2̇", "3̇", "4̇", "5̇", "6̇", "7̇", "1̈")
        val topX = listOf(0.195f, 0.283f, 0.371f, 0.459f, 0.547f, 0.635f, 0.723f, 0.811f)
        topMidi.forEachIndexed { idx, midi ->
            keys.add(KeyPoint(midi, topLabels[idx], topX[idx], 0.640f))
        }

        // Row 2: C4..B4 (7 keys, staggered +0.044)
        val midMidi = listOf(60, 62, 64, 65, 67, 69, 71)
        val midLabels = listOf("1", "2", "3", "4", "5", "6", "7")
        val midX = listOf(0.239f, 0.327f, 0.415f, 0.503f, 0.591f, 0.679f, 0.767f)
        midMidi.forEachIndexed { idx, midi ->
            keys.add(KeyPoint(midi, midLabels[idx], midX[idx], 0.768f))
        }

        // Row 3: C3..B3 (7 keys, staggered +0.088)
        val lowMidi = listOf(48, 50, 52, 53, 55, 57, 59)
        val lowLabels = listOf("1̣", "2̣", "3̣", "4̣", "5̣", "6̣", "7̣")
        val lowX = listOf(0.283f, 0.371f, 0.459f, 0.547f, 0.635f, 0.723f, 0.811f)
        lowMidi.forEachIndexed { idx, midi ->
            keys.add(KeyPoint(midi, lowLabels[idx], lowX[idx], 0.892f))
        }

        return KeyLayoutProfile(
            id = "preset_dst_newhome_22",
            name = "饥困荒野 · 22键钢琴",
            gamePackageName = "",
            description = "三排错位 8+7+7（低音1̣到倍高音1̈），已按实机横屏比例预设，可直接微调",
            keys = keys,
            sharpToggleNormX = 0.912f,
            sharpToggleNormY = 0.453f
        )
    }

    /**
     * 《饥困荒野》36键半音模式参考模板（开启右侧 # 黑键后可在校准层微调）
     */
    fun dontStarveNewhome36(): KeyLayoutProfile {
        val keys = mutableListOf<KeyPoint>()
        val semitoneNames = listOf("1", "#1", "2", "#2", "3", "4", "#4", "5", "#5", "6", "#6", "7")
        val rows = listOf(
            Triple(72, "̇", 0.61f),
            Triple(60, "", 0.75f),
            Triple(48, "̣", 0.89f)
        )
        rows.forEach { (baseMidi, suffix, y) ->
            for (i in 0 until 12) {
                val x = 0.12f + i * (0.76f / 11f)
                keys.add(KeyPoint(baseMidi + i, "${semitoneNames[i]}$suffix", x, y))
            }
        }
        return KeyLayoutProfile(
            id = "preset_dst_newhome_36",
            name = "饥困荒野 · 36键全半音",
            gamePackageName = "",
            description = "C3~B5 完整半音模板，点开游戏右侧 # 键后可用自动识别或拖拽微调",
            keys = keys,
            sharpToggleNormX = 0.912f,
            sharpToggleNormY = 0.453f
        )
    }

    /**
     * 《光·遇》15键通用配置 (5×3)
     */
    fun sky15(): KeyLayoutProfile {
        val notes = listOf(
            48 to "1̣", 50 to "2̣", 52 to "3̣", 53 to "4̣", 55 to "5̣",
            57 to "6̣", 59 to "7̣", 60 to "1", 62 to "2", 64 to "3",
            65 to "4", 67 to "5", 69 to "6", 71 to "7", 72 to "1̇"
        )
        val keys = notes.mapIndexed { idx, (midi, label) ->
            val row = idx / 5
            val col = idx % 5
            KeyPoint(midi, label, 0.28f + col * 0.11f, 0.30f + row * 0.20f)
        }
        return KeyLayoutProfile(
            id = "preset_sky_15",
            name = "通用 · 15键 (5×3 如光遇)",
            gamePackageName = "",
            description = "标准 5列×3行 15键布局，支持自动识别或拖拽校准",
            keys = keys
        )
    }

    /**
     * 《原神 / 蛋仔派对》21键通用配置 (7×3)
     */
    fun genshin21(): KeyLayoutProfile {
        val keys = mutableListOf<KeyPoint>()
        val rows = listOf(
            Triple(listOf(72, 74, 76, 77, 79, 81, 83), listOf("1̇", "2̇", "3̇", "4̇", "5̇", "6̇", "7̇"), 0.62f),
            Triple(listOf(60, 62, 64, 65, 67, 69, 71), listOf("1", "2", "3", "4", "5", "6", "7"), 0.76f),
            Triple(listOf(48, 50, 52, 53, 55, 57, 59), listOf("1̣", "2̣", "3̣", "4̣", "5̣", "6̣", "7̣"), 0.90f)
        )
        rows.forEach { (midis, labels, y) ->
            midis.forEachIndexed { col, midi ->
                keys.add(KeyPoint(midi, labels[col], 0.18f + col * 0.106f, y))
            }
        }
        return KeyLayoutProfile(
            id = "preset_generic_21",
            name = "通用 · 21键 (7×3 如原神/蛋仔)",
            gamePackageName = "",
            description = "标准 7列×3行 21键三八度布局",
            keys = keys
        )
    }

    fun allDefaults(): List<KeyLayoutProfile> = listOf(
        dontStarveNewhome22(),
        dontStarveNewhome36(),
        genshin21(),
        sky15()
    )
}

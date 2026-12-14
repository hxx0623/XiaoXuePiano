package com.xiaoxue.piano.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.KeyPoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 轻量级屏幕琴键自动识别器（无 OpenCV 体积负担）
 * 原理：对无障碍截取的横屏游戏画面下 55% 区域进行梯度边缘检测 + 径向对称圆/八边形投票 + 行聚类，
 * 自动适配《饥困荒野》22键(8+7+7)、《原神/蛋仔》21键(7×3)、《光·遇》15键(5×3) 或自定义多行乐器布局。
 */
object KeyAutoDetector {

    data class DetectionResult(
        val success: Boolean,
        val message: String,
        val profile: KeyLayoutProfile? = null
    )

    private data class Candidate(val x: Float, val y: Float, val score: Float)

    fun detectFromScreenshot(bitmap: Bitmap, baseName: String = "自动识别布局"): DetectionResult {
        val origW = bitmap.width
        val origH = bitmap.height
        if (origW < 200 || origH < 200) {
            return DetectionResult(false, "截图尺寸过小，请先切回游戏乐器界面")
        }

        // 缩放到宽度约 480px 以保证毫秒级运算速度
        val scale = 480f / origW.toFloat()
        val w = 480
        val h = (origH * scale).roundToInt().coerceAtLeast(180)
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)

        val roiTop = (h * 0.42f).roundToInt()
        val roiBottom = (h * 0.97f).roundToInt()
        val roiH = roiBottom - roiTop
        if (roiH < 40) return DetectionResult(false, "有效识别区域不足")

        val pixels = IntArray(w * roiH)
        scaled.getPixels(pixels, 0, w, 0, roiTop, w, roiH)
        if (scaled !== bitmap) scaled.recycle()

        // 灰度化
        val gray = FloatArray(w * roiH)
        for (i in pixels.indices) {
            val c = pixels[i]
            gray[i] = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }

        // Sobel 梯度幅值与方向
        val mag = FloatArray(w * roiH)
        val gxArr = FloatArray(w * roiH)
        val gyArr = FloatArray(w * roiH)
        for (y in 1 until roiH - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val gx = -gray[(y - 1) * w + (x - 1)] + gray[(y - 1) * w + (x + 1)] -
                    2f * gray[y * w + (x - 1)] + 2f * gray[y * w + (x + 1)] -
                    gray[(y + 1) * w + (x - 1)] + gray[(y + 1) * w + (x + 1)]
                val gy = -gray[(y - 1) * w + (x - 1)] - 2f * gray[(y - 1) * w + x] - gray[(y - 1) * w + (x + 1)] +
                    gray[(y + 1) * w + (x - 1)] + 2f * gray[(y + 1) * w + x] + gray[(y + 1) * w + (x + 1)]
                val m = sqrt(gx * gx + gy * gy)
                mag[idx] = m
                gxArr[idx] = gx
                gyArr[idx] = gy
            }
        }

        // 径向对称投票：在常见琴键半径区间内沿梯度方向向圆心投票（兼容圆形和八边形琴键）
        val acc = FloatArray(w * roiH)
        val minR = (h * 0.032f).roundToInt().coerceAtLeast(6)
        val maxR = (h * 0.068f).roundToInt().coerceAtLeast(minR + 4)
        val edgeThresh = 95f

        for (y in 2 until roiH - 2 step 2) {
            for (x in 2 until w - 2 step 2) {
                val idx = y * w + x
                val m = mag[idx]
                if (m < edgeThresh) continue
                val nx = gxArr[idx] / m
                val ny = gyArr[idx] / m
                for (r in minR..maxR step 2) {
                    val cx1 = (x + nx * r).roundToInt()
                    val cy1 = (y + ny * r).roundToInt()
                    if (cx1 in 0 until w && cy1 in 0 until roiH) {
                        acc[cy1 * w + cx1] += 1f
                    }
                    val cx2 = (x - nx * r).roundToInt()
                    val cy2 = (y - ny * r).roundToInt()
                    if (cx2 in 0 until w && cy2 in 0 until roiH) {
                        acc[cy2 * w + cx2] += 1f
                    }
                }
            }
        }

        // 3x3 平滑累加图
        val smooth = FloatArray(w * roiH)
        for (y in 1 until roiH - 1) {
            for (x in 1 until w - 1) {
                var sum = 0f
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        sum += acc[(y + dy) * w + (x + dx)]
                    }
                }
                smooth[y * w + x] = sum / 9f
            }
        }

        // 局部极大值筛选 + NMS 非极大值抑制
        val rawPeaks = mutableListOf<Candidate>()
        val peakMax = smooth.maxOrNull() ?: 0f
        if (peakMax <= 1.5f) {
            return DetectionResult(false, "未在屏幕下半区检测到清晰的琴键图形，请确认已打开乐器界面")
        }
        val scoreThresh = peakMax * 0.38f

        for (y in 4 until roiH - 4) {
            for (x in 4 until w - 4) {
                val v = smooth[y * w + x]
                if (v < scoreThresh) continue
                var isLocalMax = true
                outer@ for (dy in -2..2) {
                    for (dx in -2..2) {
                        if (smooth[(y + dy) * w + (x + dx)] > v) {
                            isLocalMax = false
                            break@outer
                        }
                    }
                }
                if (isLocalMax) {
                    // 5x5 加权质心亚像素细化，消除离散像素取整误差
                    var wx = 0f
                    var wy = 0f
                    var wSum = 0f
                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            val weight = smooth[(y + dy) * w + (x + dx)]
                            if (weight > 0f) {
                                wx += (x + dx) * weight
                                wy += (y + dy) * weight
                                wSum += weight
                            }
                        }
                    }
                    val cx = if (wSum > 0f) wx / wSum else x.toFloat()
                    val cy = if (wSum > 0f) (wy / wSum) + roiTop else (y + roiTop).toFloat()
                    rawPeaks.add(Candidate(cx, cy, v))
                }
            }
        }

        rawPeaks.sortByDescending { it.score }
        val minDist = w * 0.055f
        val selected = mutableListOf<Candidate>()
        for (p in rawPeaks) {
            if (selected.none { hypot((it.x - p.x).toDouble(), (it.y - p.y).toDouble()) < minDist }) {
                selected.add(p)
                if (selected.size >= 36) break
            }
        }

        if (selected.size < 7) {
            return DetectionResult(
                false,
                "仅检测到 ${selected.size} 个疑似按键（需至少 7 个），建议切回乐器界面重试或手动拖拽校准"
            )
        }

        // 按 Y 坐标行聚类
        val rowTolerance = h * 0.065f
        val rows = mutableListOf<MutableList<Candidate>>()
        for (c in selected.sortedBy { it.y }) {
            val matchedRow = rows.firstOrNull { row ->
                val avgY = row.map { it.y }.average().toFloat()
                abs(c.y - avgY) <= rowTolerance
            }
            if (matchedRow != null) matchedRow.add(c) else rows.add(mutableListOf(c))
        }

        // 过滤噪点行：只保留按键数 >= 4 且相邻键距均匀（变异系数 <= 0.25）的真实琴键排
        val validRows = rows
            .filter { it.size >= 4 }
            .map { row -> row.sortedBy { it.x } }
            .filter { row -> isRegularSpacingRow(row) }
            .sortedBy { row -> row.map { it.y }.average() }
            .let { list -> if (list.size > 3) list.takeLast(3) else list }

        val totalKeys = validRows.sumOf { it.size }
        if (validRows.isEmpty() || totalKeys < 7) {
            return DetectionResult(false, "未能聚类出规整的琴键排布，请手动打开校准层拖拽微调")
        }

        val mappedKeys = assignMidiNotesToRows(validRows, w.toFloat(), h.toFloat())
        val layoutDesc = validRows.joinToString("+") { it.size.toString() }
        val profile = KeyLayoutProfile(
            name = "$baseName (${totalKeys}键 $layoutDesc)",
            description = "由小雪自动识别生成，共 ${validRows.size} 排 ($layoutDesc)，可随时在悬浮窗微调",
            keys = mappedKeys
        )
        return DetectionResult(
            success = true,
            message = "识别成功！共找到 ${totalKeys} 个琴键（排列 $layoutDesc），已自动打开微调视图",
            profile = profile
        )
    }

    private fun isRegularSpacingRow(sortedRow: List<Candidate>): Boolean {
        if (sortedRow.size < 4) return false
        val gaps = (0 until sortedRow.size - 1).map { sortedRow[it + 1].x - sortedRow[it].x }
        val mean = gaps.average()
        if (mean <= 1.0) return false
        val variance = gaps.map { (it - mean) * (it - mean) }.average()
        val cv = sqrt(variance) / mean
        return cv <= 0.25
    }

    private fun assignMidiNotesToRows(
        rows: List<List<Candidate>>,
        w: Float,
        h: Float
    ): List<KeyPoint> {
        val result = mutableListOf<KeyPoint>()
        val diatonicOffsets = listOf(0, 2, 4, 5, 7, 9, 11, 12)
        val diatonicNames = listOf("1", "2", "3", "4", "5", "6", "7", "1")
        val chromaticNames = listOf("1", "#1", "2", "#2", "3", "4", "#4", "5", "#5", "6", "#6", "7")

        val rowCount = rows.size
        // 3排默认从上到下为高音(C5)、中音(C4)、低音(C3)，与《饥困荒野》/《原神》一致
        val baseMidis = when (rowCount) {
            1 -> listOf(60)
            2 -> listOf(72, 60)
            else -> listOf(72, 60, 48)
        }
        val suffixes = when (rowCount) {
            1 -> listOf("")
            2 -> listOf("̇", "")
            else -> listOf("̇", "", "̣")
        }

        rows.take(3).forEachIndexed { rIdx, row ->
            val base = baseMidis[rIdx]
            val suffix = suffixes[rIdx]
            if (row.size >= 11) {
                // 半音排布
                row.forEachIndexed { cIdx, c ->
                    val midi = base + cIdx
                    val label = chromaticNames.getOrElse(cIdx % 12) { "$cIdx" } + suffix
                    result.add(KeyPoint(midi, label, (c.x / w).coerceIn(0.02f, 0.98f), (c.y / h).coerceIn(0.05f, 0.98f)))
                }
            } else {
                // 自然音阶排布 (含 8 键如 1̇..7̇, 1̈ 或 7 键或 5 键)
                row.forEachIndexed { cIdx, c ->
                    val offset = diatonicOffsets.getOrElse(cIdx) { cIdx * 2 }
                    val midi = base + offset
                    val label = if (cIdx == 7 && rIdx == 0) "1̈" else diatonicNames.getOrElse(cIdx % 7) { "${cIdx + 1}" } + suffix
                    result.add(KeyPoint(midi, label, (c.x / w).coerceIn(0.02f, 0.98f), (c.y / h).coerceIn(0.05f, 0.98f)))
                }
            }
        }
        return result
    }
}

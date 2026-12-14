package com.xiaoxue.piano.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.xiaoxue.piano.engine.PlaybackCoordinator
import com.xiaoxue.piano.model.MappedNote
import kotlin.random.Random

/**
 * 小雪弹琴核心无障碍服务：
 * 1. 多指并发和弦手势 + 精确长按延音 (dispatchGesture)
 * 2. 切出游戏自动暂停 (TYPE_WINDOW_STATE_CHANGED)
 * 3. 音量键一键急停 (onKeyEvent)
 * 4. Android 11+ 一键截屏供键位自动识别 (takeScreenshot)
 */
class PianoAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PianoAccessibilityService? = null
            private set
    }

    @Volatile
    var currentForegroundPackage: String = ""
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        PlaybackCoordinator.init(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            if (pkg.isBlank() || pkg == "com.android.systemui") return
            currentForegroundPackage = pkg
            PlaybackCoordinator.onForegroundAppChanged(pkg)
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                if (PlaybackCoordinator.onVolumeKeyPressed()) {
                    return true
                }
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onInterrupt() {
        PlaybackCoordinator.stop("无障碍服务被系统中断")
    }

    override fun onDestroy() {
        super.onDestroy()
        PlaybackCoordinator.stop()
        if (instance === this) instance = null
    }

    data class ScheduledStroke(val note: MappedNote, val startMs: Long, val durationMs: Long)

    fun planChordStrokes(
        notes: List<MappedNote>,
        speed: Float,
        sustainEnabled: Boolean,
        humanizeEnabled: Boolean,
        maxSafeGestureMs: Long,
        antiSystemGesture: Boolean
    ): List<ScheduledStroke> {
        if (notes.isEmpty()) return emptyList()
        val budget = maxSafeGestureMs.coerceAtLeast(28L)
        val sorted = notes.sortedBy { it.targetKey.midiNote }.take(10)

        // 防三指截屏/四指系统手势模式：将 3 音及以上和弦拆分为每批最多 2 指的极速滚奏（间隔 ~22ms），
        // 保证任意时刻屏幕同时触控点数严格 <= 2，听感为自然钢琴滚奏和弦，彻底杜绝触发系统截屏或分屏手势！
        if (antiSystemGesture && sorted.size >= 3) {
            val batches = sorted.chunked(2)
            val batchCount = batches.size
            val gapBetweenBatches = 4L
            val perBatchSlot = ((budget - gapBetweenBatches * (batchCount - 1)) / batchCount).coerceAtLeast(18L)
            val quickTapDur = perBatchSlot.coerceIn(18L, 26L)

            val result = mutableListOf<ScheduledStroke>()
            var cursor = 0L
            batches.forEachIndexed { bIdx, batch ->
                val isLastBatch = (bIdx == batchCount - 1)
                val remaining = (budget - cursor).coerceAtLeast(18L)
                batch.forEach { n ->
                    val desired = if (sustainEnabled) {
                        ((n.durationMs / speed).toLong()).coerceIn(30L, 2200L)
                    } else {
                        38L
                    }
                    // 前几批快速松手（<=26ms）确保下一批落下时屏幕总触点数 <= 2；最后一批可保留完整延音！
                    val dur = if (isLastBatch) desired.coerceAtMost(remaining) else quickTapDur.coerceAtMost(remaining)
                    result.add(ScheduledStroke(n, cursor, dur.coerceAtLeast(16L)))
                }
                cursor += quickTapDur + gapBetweenBatches
            }
            return result
        }

        // 双音、单音或关闭防系统手势时的并发调度
        return sorted.mapIndexed { idx, note ->
            val maxStagger = ((budget - 28L) / 3L).coerceIn(0L, 8L)
            val chordStaggerMs = if (humanizeEnabled && idx > 0 && maxStagger >= 2L) {
                Random.nextLong(1L, maxStagger + 1L)
            } else 0L
            val maxHoldForStroke = (budget - chordStaggerMs).coerceAtLeast(25L)
            val desiredHoldMs = if (sustainEnabled) {
                ((note.durationMs / speed).toLong()).coerceIn(35L, 2200L)
            } else {
                45L
            }
            ScheduledStroke(note, chordStaggerMs, desiredHoldMs.coerceAtMost(maxHoldForStroke))
        }
    }

    fun dispatchChord(
        notes: List<MappedNote>,
        speed: Float,
        sustainEnabled: Boolean,
        humanizeEnabled: Boolean,
        posJitterPx: Float,
        maxSafeGestureMs: Long = 2200L,
        antiSystemGesture: Boolean = true
    ) {
        if (notes.isEmpty()) return
        val (screenW, screenH) = getRealScreenSize()
        val maxStrokes = GestureDescription.getMaxStrokeCount().coerceAtMost(10)
        val planned = planChordStrokes(
            notes = notes.take(maxStrokes),
            speed = speed,
            sustainEnabled = sustainEnabled,
            humanizeEnabled = humanizeEnabled,
            maxSafeGestureMs = maxSafeGestureMs,
            antiSystemGesture = antiSystemGesture
        )
        val builder = GestureDescription.Builder()

        planned.forEach { stroke ->
            val baseX = stroke.note.targetKey.normX * screenW
            val baseY = stroke.note.targetKey.normY * screenH
            val dx = if (humanizeEnabled && posJitterPx > 0f) {
                (Random.nextFloat() * 2f - 1f) * posJitterPx
            } else 0f
            val dy = if (humanizeEnabled && posJitterPx > 0f) {
                (Random.nextFloat() * 2f - 1f) * posJitterPx
            } else 0f

            val x = (baseX + dx).coerceIn(4f, (screenW - 4).toFloat())
            val y = (baseY + dy).coerceIn(4f, (screenH - 4).toFloat())

            val path = Path().apply { moveTo(x, y) }
            builder.addStroke(GestureDescription.StrokeDescription(path, stroke.startMs, stroke.durationMs))
        }

        runCatching {
            dispatchGesture(builder.build(), null, null)
        }
    }

    fun captureScreenForDetection(onResult: (Bitmap?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null, "自动截屏识别需要 Android 11 及以上系统，请使用手动拖拽校准")
            return
        }
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val hwBitmap = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                    screenshot.hardwareBuffer.close()
                    if (hwBitmap == null) {
                        onResult(null, "截屏转换失败，请重试")
                        return
                    }
                    val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    hwBitmap.recycle()
                    onResult(swBitmap, null)
                }

                override fun onFailure(errorCode: Int) {
                    onResult(null, "截屏失败 (错误码 $errorCode)，请稍后再试")
                }
            }
        )
    }

    fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            @Suppress("DEPRECATION")
            val dm = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
            dm.widthPixels to dm.heightPixels
        }
    }
}

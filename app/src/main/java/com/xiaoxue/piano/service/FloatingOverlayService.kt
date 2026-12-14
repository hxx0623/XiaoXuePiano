package com.xiaoxue.piano.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.xiaoxue.piano.R
import com.xiaoxue.piano.engine.PlaybackCoordinator
import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.KeyPoint
import com.xiaoxue.piano.model.PlaybackStatus
import com.xiaoxue.piano.vision.KeyAutoDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 小雪悬浮窗服务：
 * - 平时收起为可爱的「小雪头像」可拖拽悬浮球
 * - 点击展开为半透明演奏控制台（播放/暂停/急停、切歌、倍速、拟人化、自动识别键位、手动微调点位）
 * - 支持全屏可视化点位校准覆盖层
 */
class FloatingOverlayService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        private const val CHANNEL_ID = "xiaoxue_overlay_channel"
        private const val NOTIF_ID = 10086
    }

    private lateinit var wm: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var rootView: View? = null
    private var rootParams: WindowManager.LayoutParams? = null
    private var calibrationView: CalibrationOverlayView? = null

    private var expanded = false
    private var bubbleView: ImageView? = null
    private var panelView: LinearLayout? = null
    private var songTitleTv: TextView? = null
    private var playBtnTv: TextView? = null
    private var speedTv: TextView? = null
    private var humanizeBtnTv: TextView? = null
    private var progressBar: ProgressBar? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        PlaybackCoordinator.init(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundWithNotification()
        showFloatingController()
        observeState()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        removeCalibrationOverlay()
        rootView?.let { runCatching { wm.removeView(it) } }
        serviceScope.cancel()
    }

    private fun startForegroundWithNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "小雪弹琴悬浮窗",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("小雪弹琴运行中")
                .setContentText("点击游戏内悬浮球即可控制自动弹琴")
                .setSmallIcon(R.mipmap.ic_launcher)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("小雪弹琴运行中")
                .setSmallIcon(R.mipmap.ic_launcher)
                .build()
        }
        startForeground(NOTIF_ID, notif)
    }

    private fun showFloatingController() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val bubbleSize = dp(52)
        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaoxue_avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#FFFF9EB5"))
                setColor(Color.WHITE)
            }
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(bubbleSize, bubbleSize)
        }
        bubbleView = avatar

        val panel = buildExpandedPanel()
        panel.visibility = View.GONE
        panelView = panel

        container.addView(avatar)
        container.addView(panel)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(48)
        }

        attachDragAndClick(avatar, params) {
            expanded = !expanded
            panel.visibility = if (expanded) View.VISIBLE else View.GONE
            avatar.visibility = if (expanded) View.GONE else View.VISIBLE
            wm.updateViewLayout(container, params)
        }

        rootView = container
        rootParams = params
        wm.addView(container, params)
    }

    private fun buildExpandedPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#E6221C29"))
                setStroke(dp(1), Color.parseColor("#88FFB3C6"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // 顶部标题栏（可拖拽）
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "小雪弹琴"
            setTextColor(Color.parseColor("#FFFFD1DC"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        }
        songTitleTv = title

        val collapseBtn = makePillButton("收起", "#44FFFFFF") {
            expanded = false
            panelView?.visibility = View.GONE
            bubbleView?.visibility = View.VISIBLE
        }
        val closeBtn = makePillButton("✕", "#55FF5C77") {
            PlaybackCoordinator.stop()
            stopSelf()
        }
        header.addView(title)
        header.addView(collapseBtn)
        header.addView(closeBtn)
        panel.addView(header)

        // 进度条
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(6)
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(8)
            }
        }
        progressBar = bar
        panel.addView(bar)

        // 主控按钮行
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prevBtn = makePillButton("⏮", "#33FFFFFF") { PlaybackCoordinator.prevSong() }
        val playBtn = makePillButton("▶ 弹奏", "#FFFF7AA2") { PlaybackCoordinator.playOrResume() }
        playBtnTv = playBtn
        val stopBtn = makePillButton("⏹ 急停", "#44FF5252") { PlaybackCoordinator.stop("已手动停止") }
        val nextBtn = makePillButton("⏭", "#33FFFFFF") { PlaybackCoordinator.nextSong() }
        controls.addView(prevBtn)
        controls.addView(playBtn)
        controls.addView(stopBtn)
        controls.addView(nextBtn)
        panel.addView(controls)

        // 倍速调节
        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val speedLabel = TextView(this).apply {
            text = "倍速 1.0x"
            setTextColor(Color.WHITE)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        speedTv = speedLabel

        val seek = SeekBar(this).apply {
            max = 15 // 0.5x .. 2.0x (step 0.1)
            progress = ((PlaybackCoordinator.config.value.speed - 0.5f) * 10).toInt().coerceIn(0, 15)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val spd = (5 + p) / 10f
                    speedLabel.text = String.format("倍速 %.1fx", spd)
                    if (fromUser) PlaybackCoordinator.updateConfig { it.copy(speed = spd) }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        speedRow.addView(speedLabel)
        speedRow.addView(seek)
        panel.addView(speedRow)

        // 工具按钮行：拟人化 / 自动识别 / 点位微调
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val humBtn = makePillButton("拟人:开", "#448BC34A") {
            PlaybackCoordinator.updateConfig { it.copy(humanizeEnabled = !it.humanizeEnabled) }
        }
        humanizeBtnTv = humBtn

        val autoDetectBtn = makePillButton("自动识键", "#5540C4FF") {
            triggerAutoDetectKeys()
        }
        val calibrateBtn = makePillButton("校准点位", "#55FFB74D") {
            showCalibrationOverlay(PlaybackCoordinator.activeProfile())
        }
        tools.addView(humBtn)
        tools.addView(autoDetectBtn)
        tools.addView(calibrateBtn)
        panel.addView(tools)

        // 让标题栏也可拖拽整个悬浮面板
        rootParams?.let { params ->
            attachDragAndClick(header, params) {}
        }

        return panel
    }

    private fun triggerAutoDetectKeys() {
        val service = PianoAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, "请先开启「小雪弹琴」无障碍服务", Toast.LENGTH_SHORT).show()
            return
        }
        // 截屏前先暂时隐藏悬浮窗，防止挡住游戏琴键
        rootView?.visibility = View.INVISIBLE
        mainHandler.postDelayed({
            service.captureScreenForDetection { bitmap, err ->
                mainHandler.post { rootView?.visibility = View.VISIBLE }
                if (bitmap == null) {
                    mainHandler.post {
                        Toast.makeText(this, err ?: "截屏失败", Toast.LENGTH_SHORT).show()
                    }
                    return@captureScreenForDetection
                }
                serviceScope.launch(Dispatchers.Default) {
                    val result = KeyAutoDetector.detectFromScreenshot(bitmap)
                    bitmap.recycle()
                    mainHandler.post {
                        Toast.makeText(this@FloatingOverlayService, result.message, Toast.LENGTH_LONG).show()
                        if (result.success && result.profile != null) {
                            showCalibrationOverlay(result.profile)
                        }
                    }
                }
            }
        }, 180L)
    }

    private fun showCalibrationOverlay(profile: KeyLayoutProfile) {
        removeCalibrationOverlay()
        PlaybackCoordinator.stop()
        rootView?.visibility = View.GONE

        val overlay = CalibrationOverlayView(
            context = this,
            initialProfile = profile,
            onSave = { updated ->
                PlaybackCoordinator.saveOrUpdateProfile(updated)
                Toast.makeText(this, "已保存点位配置：${updated.name}", Toast.LENGTH_SHORT).show()
                removeCalibrationOverlay()
                rootView?.visibility = View.VISIBLE
            },
            onCancel = {
                removeCalibrationOverlay()
                rootView?.visibility = View.VISIBLE
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            // 关键修复：强制延伸进刘海/挖孔屏安全区，与 takeScreenshot 和 dispatchGesture 100% 同坐标系！
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        calibrationView = overlay
        wm.addView(overlay, params)
    }

    private fun removeCalibrationOverlay() {
        calibrationView?.let { runCatching { wm.removeView(it) } }
        calibrationView = null
    }

    private fun observeState() {
        serviceScope.launch {
            PlaybackCoordinator.status.collect { st ->
                playBtnTv?.text = when (st) {
                    PlaybackStatus.PLAYING -> "⏸ 暂停"
                    PlaybackStatus.PAUSED -> "▶ 继续"
                    PlaybackStatus.IDLE -> "▶ 弹奏"
                }
                // 关键防误触：开始演奏时自动收起控制面板为迷你头像球，并自动避让到顶部安全区（琴键上方），
                // 彻底避免自动弹琴点到悬浮窗自身按钮或遮挡琴键！
                if (st == PlaybackStatus.PLAYING) {
                    dockOverlayToSafeTopZone()
                }
            }
        }
        serviceScope.launch {
            PlaybackCoordinator.progress.collect { p ->
                progressBar?.progress = (p * 1000).toInt().coerceIn(0, 1000)
            }
        }
        serviceScope.launch {
            PlaybackCoordinator.activeSongIndex.collect {
                songTitleTv?.text = PlaybackCoordinator.activeSong()?.title ?: "小雪弹琴"
            }
        }
        serviceScope.launch {
            PlaybackCoordinator.config.collect { cfg ->
                speedTv?.text = String.format("倍速 %.1fx", cfg.speed)
                humanizeBtnTv?.text = if (cfg.humanizeEnabled) "拟人:开" else "拟人:关"
            }
        }
        serviceScope.launch {
            PlaybackCoordinator.toastMessage.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    Toast.makeText(this@FloatingOverlayService, msg, Toast.LENGTH_SHORT).show()
                    PlaybackCoordinator.clearMessage()
                }
            }
        }
    }

    private fun makePillButton(label: String, colorHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor(colorHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragAndClick(
        target: View,
        params: WindowManager.LayoutParams,
        onClick: () -> Unit
    ) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        target.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    rootView?.let { runCatching { wm.updateViewLayout(it, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onClick()
                    } else if (PlaybackCoordinator.status.value == PlaybackStatus.PLAYING) {
                        // 演奏过程中若把悬浮球拖到下半屏琴键区，自动弹回顶部安全区防止挡键
                        val safeMaxY = (resources.displayMetrics.heightPixels * 0.28f).toInt()
                        if (params.y > safeMaxY) {
                            params.y = dp(10)
                            rootView?.let { runCatching { wm.updateViewLayout(it, params) } }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun dockOverlayToSafeTopZone() {
        val params = rootParams ?: return
        val container = rootView ?: return
        expanded = false
        panelView?.visibility = View.GONE
        bubbleView?.visibility = View.VISIBLE
        val safeMaxY = (resources.displayMetrics.heightPixels * 0.25f).toInt()
        if (params.y > safeMaxY) {
            params.y = dp(10)
        }
        runCatching { wm.updateViewLayout(container, params) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /**
     * 全屏可视化点位校准视图：拖动任意彩色音符圆点对准游戏琴键，顶部保存/取消
     */
    private class CalibrationOverlayView(
        context: Context,
        private val initialProfile: KeyLayoutProfile,
        private val onSave: (KeyLayoutProfile) -> Unit,
        private val onCancel: () -> Unit
    ) : View(context) {

        private val mutableKeys: MutableList<KeyPoint> = initialProfile.keys.toMutableList()
        private var draggingIndex: Int = -1

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#CCFF7AA2")
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.WHITE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            textAlign = Paint.Align.CENTER
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DD1E1824")
        }
        private val btnSavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF4CAF50")
        }
        private val btnCancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFEF5350")
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(Color.parseColor("#44000000"))

            // 顶部工具栏
            val barH = 110f
            canvas.drawRect(0f, 0f, width.toFloat(), barH, barPaint)
            textPaint.textSize = 34f
            canvas.drawText("拖动圆点对齐琴键 · ${initialProfile.name}", width * 0.42f, 66f, textPaint)

            // 保存按钮与取消按钮
            canvas.drawRoundRect(width - 330f, 20f, width - 180f, 90f, 18f, 18f, btnSavePaint)
            canvas.drawText("保存", width - 255f, 67f, textPaint)

            canvas.drawRoundRect(width - 160f, 20f, width - 20f, 90f, 18f, 18f, btnCancelPaint)
            canvas.drawText("取消", width - 90f, 67f, textPaint)

            val (screenW, screenH) = getPhysicalScreenSize()
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val offX = loc[0].toFloat()
            val offY = loc[1].toFloat()

            // 绘制每个琴键校准圆点（使用物理屏幕坐标减去视图偏移，彻底消除挖孔/刘海横屏偏移）
            val radius = (screenH * 0.044f).coerceIn(28f, 54f)
            textPaint.textSize = radius * 0.72f
            mutableKeys.forEachIndexed { idx, kp ->
                val cx = kp.normX * screenW - offX
                val cy = kp.normY * screenH - offY
                circlePaint.color = if (idx == draggingIndex) {
                    Color.parseColor("#DDFFD54F")
                } else {
                    Color.parseColor("#AAFF7AA2")
                }
                canvas.drawCircle(cx, cy, radius, circlePaint)
                canvas.drawCircle(cx, cy, radius, strokePaint)
                // 中心准星十字，方便肉眼像素级对齐
                canvas.drawLine(cx - 10f, cy, cx + 10f, cy, strokePaint)
                canvas.drawLine(cx, cy - 10f, cx, cy + 10f, strokePaint)
                canvas.drawText(kp.label, cx, cy - radius * 0.18f, textPaint)
            }
        }

        private fun getPhysicalScreenSize(): Pair<Float, Float> {
            val svc = PianoAccessibilityService.instance
            if (svc != null) {
                val (sw, sh) = svc.getRealScreenSize()
                return sw.toFloat() to sh.toFloat()
            }
            return width.coerceAtLeast(1).toFloat() to height.coerceAtLeast(1).toFloat()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val x = event.x
            val y = event.y
            val (screenW, screenH) = getPhysicalScreenSize()
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val absX = x + loc[0]
            val absY = y + loc[1]

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (y <= 110f) {
                        if (x in (width - 330f)..(width - 180f)) {
                            onSave(initialProfile.copy(keys = mutableKeys.toList()))
                            return true
                        }
                        if (x in (width - 160f)..(width - 20f)) {
                            onCancel()
                            return true
                        }
                    }
                    val hitRadius = (screenH * 0.06f).coerceIn(40f, 75f)
                    draggingIndex = mutableKeys.indexOfFirst { kp ->
                        hypot((kp.normX * screenW - absX).toDouble(), (kp.normY * screenH - absY).toDouble()) <= hitRadius
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (draggingIndex in mutableKeys.indices && screenW > 1f && screenH > 1f) {
                        val old = mutableKeys[draggingIndex]
                        mutableKeys[draggingIndex] = old.copy(
                            normX = (absX / screenW).coerceIn(0.02f, 0.98f),
                            normY = (absY / screenH).coerceIn(0.12f, 0.98f)
                        )
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    draggingIndex = -1
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}

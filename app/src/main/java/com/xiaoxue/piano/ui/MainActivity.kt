package com.xiaoxue.piano.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaoxue.piano.engine.PlaybackCoordinator
import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.SheetFormat
import com.xiaoxue.piano.music.MidiParser
import com.xiaoxue.piano.music.TextSheetParser
import com.xiaoxue.piano.service.FloatingOverlayService
import com.xiaoxue.piano.service.PianoAccessibilityService
import com.xiaoxue.piano.ui.theme.XiaoXuePianoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackCoordinator.init(this)
        setContent {
            XiaoXuePianoTheme {
                XiaoXueMainScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XiaoXueMainScreen() {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "曲库试听" to Icons.Default.LibraryMusic,
        "键位方案" to Icons.Default.Piano,
        "演奏调校" to Icons.Default.Tune,
        "权限启动" to Icons.Default.Settings
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("小雪弹琴", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(
                            "饥困荒野 & 通用手游自动演奏助手",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { idx, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (selectedTab) {
                0 -> SongsTab()
                1 -> ProfilesTab()
                2 -> TuningTab()
                3 -> LaunchTab()
            }
        }
    }
}

@Composable
private fun SongsTab() {
    val context = LocalContext.current
    val songs by PlaybackCoordinator.songs.collectAsState()
    val activeIdx by PlaybackCoordinator.activeSongIndex.collectAsState()
    val previewPlaying by PlaybackCoordinator.previewPlaying.collectAsState()
    val previewProgress by PlaybackCoordinator.previewProgress.collectAsState()
    val config by PlaybackCoordinator.config.collectAsState()
    val activeProfileId by PlaybackCoordinator.activeProfileId.collectAsState()

    var showTextImportDialog by remember { mutableStateOf(false) }

    val midiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val fileName = queryFileName(context, uri) ?: "导入乐曲"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取文件")
            val song = if (fileName.endsWith(".mid", true) || fileName.endsWith(".midi", true)) {
                MidiParser.parse(fileName, bytes)
            } else {
                TextSheetParser.parseAuto(fileName.substringBeforeLast('.'), String(bytes, Charsets.UTF_8))
            }
            PlaybackCoordinator.addSong(song)
            Toast.makeText(context, "成功导入：${song.title}（${song.notes.size} 个音符）", Toast.LENGTH_SHORT).show()
        }.onFailure { e ->
            Toast.makeText(context, "导入失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    val mapping = remember(songs, activeIdx, config, activeProfileId) {
        PlaybackCoordinator.computeCurrentMapping()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // 导入按钮组（方案 C：支持 MIDI + 简谱/JSON）
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { midiPicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导入 MIDI / 文件")
            }
            FilledTonalButton(
                onClick = { showTextImportDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("粘贴简谱 / JSON")
            }
        }

        Spacer(Modifier.height(12.dp))

        // 本地试听与音域匹配诊断卡
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            PlaybackCoordinator.activeSong()?.title ?: "未选择乐曲",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        val hitPct = (mapping.exactHitRate * 100).toInt()
                        val shiftText = if (mapping.appliedTranspose >= 0) "+${mapping.appliedTranspose}" else "${mapping.appliedTranspose}"
                        Text(
                            "音域匹配度 $hitPct% · 自动移调 $shiftText 半音 · 倍速 ${String.format("%.1fx", config.speed)}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = { PlaybackCoordinator.togglePreview() }) {
                        Icon(
                            if (previewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (previewPlaying) "停止" else "本地试听")
                    }
                }
                if (previewPlaying || previewProgress > 0f) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { previewProgress },
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            itemsIndexed(songs) { idx, song ->
                val isSelected = idx == activeIdx
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = if (isSelected) 1.5.dp else 0.5.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFFE5D8DE),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { PlaybackCoordinator.selectSong(idx) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium)
                            val tag = when (song.format) {
                                SheetFormat.MIDI -> "MIDI"
                                SheetFormat.JIANPU_TEXT -> "简谱"
                                SheetFormat.COMMUNITY_JSON -> "社区JSON"
                                SheetFormat.BUILT_IN -> "内置演示"
                            }
                            Text(
                                "$tag · ${song.notes.size} 音符 · ${song.bpm} BPM · 时长 ${(song.totalDurationMs / 1000)}s",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (song.format != SheetFormat.BUILT_IN) {
                            IconButton(onClick = { PlaybackCoordinator.deleteSong(song.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除", tint = Color(0xFF9E7B86))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTextImportDialog) {
        TextImportDialog(
            onDismiss = { showTextImportDialog = false },
            onImport = { title, content ->
                runCatching {
                    val parsed = TextSheetParser.parseAuto(title, content)
                    if (parsed.notes.isEmpty()) error("未解析到有效音符，请检查简谱格式")
                    PlaybackCoordinator.addSong(parsed)
                    Toast.makeText(context, "已导入：${parsed.title}（${parsed.notes.size} 音符）", Toast.LENGTH_SHORT).show()
                    showTextImportDialog = false
                }.onFailure {
                    Toast.makeText(context, "解析失败：${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}

@Composable
private fun TextImportDialog(onDismiss: () -> Unit, onImport: (String, String) -> Unit) {
    var title by remember { mutableStateOf("我的简谱") }
    var content by remember {
        mutableStateOf("#BPM:100\n1 2 3 5 [1 3 5]- +1 7 6 5--")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴简谱或社区 JSON 乐谱") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("曲目名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("支持 1~7, +高音, -低音, [和弦], 延音-, 或 JSON") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onImport(title, content) }) { Text("解析并导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ProfilesTab() {
    val profiles by PlaybackCoordinator.profiles.collectAsState()
    val activeId by PlaybackCoordinator.activeProfileId.collectAsState()
    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 点位布局实时预览画布
        if (activeProfile != null) {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("当前键位点位预览：${activeProfile.name}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    KeyLayoutPreviewCanvas(activeProfile)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "提示：开启悬浮窗进入游戏后，点「自动识键」可自动扫描屏幕琴键，点「校准点位」可直接拖拽微调。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        profiles.forEach { profile ->
            val selected = profile.id == activeId
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surface
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { PlaybackCoordinator.selectProfile(profile.id) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(14.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.name, fontWeight = FontWeight.Bold)
                        Text(
                            "${profile.keys.size} 个映射琴键 · ${profile.description}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "已启用", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyLayoutPreviewCanvas(profile: KeyLayoutProfile) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(2.15f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2B2430))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            profile.keys.forEach { kp ->
                val cx = kp.normX * size.width
                val cy = kp.normY * size.height
                drawCircle(
                    color = Color(0xFFFF80AB),
                    radius = size.height * 0.045f,
                    center = Offset(cx, cy)
                )
            }
            if (profile.sharpToggleNormX != null && profile.sharpToggleNormY != null) {
                drawCircle(
                    color = Color(0xFF66BB6A),
                    radius = size.height * 0.042f,
                    center = Offset(profile.sharpToggleNormX * size.width, profile.sharpToggleNormY * size.height)
                )
            }
        }
    }
}

@Composable
private fun TuningTab() {
    val config by PlaybackCoordinator.config.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingCard("播放倍速：${String.format("%.1fx", config.speed)}") {
            Slider(
                value = config.speed,
                onValueChange = { v -> PlaybackCoordinator.updateConfig { it.copy(speed = (v * 10).toInt() / 10f) } },
                valueRange = 0.5f..2.0f,
                steps = 14
            )
        }

        SettingSwitchCard(
            title = "智能自动移调",
            subtitle = "自动寻找最贴合当前游戏音域的半音移调，尽量避免跑调或漏音",
            checked = config.autoTranspose
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(autoTranspose = checked) } }

        SettingSwitchCard(
            title = "防三指截屏 / 系统手势（强烈建议开启）",
            subtitle = "3音及以上和弦自动采用2指极速滚奏错峰（~22ms），保留和声听感且绝不触发手机三指截屏或分屏",
            checked = config.antiSystemGesture
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(antiSystemGesture = checked) } }

        SettingSwitchCard(
            title = "长按延音支持",
            subtitle = "根据 MIDI / 简谱真实时值控制手指按住时长，还原延音效果",
            checked = config.sustainEnabled
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(sustainEnabled = checked) } }

        SettingSwitchCard(
            title = "拟人化微调（防机械感）",
            subtitle = "加入微小随机时间抖动（±${config.humanizeTimeJitterMs}ms）与落点微偏移（±${config.humanizePosJitterPx.toInt()}px）",
            checked = config.humanizeEnabled
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(humanizeEnabled = checked) } }

        if (config.humanizeEnabled) {
            SettingCard("拟人时间抖动强度：±${config.humanizeTimeJitterMs} ms") {
                Slider(
                    value = config.humanizeTimeJitterMs.toFloat(),
                    onValueChange = { v -> PlaybackCoordinator.updateConfig { it.copy(humanizeTimeJitterMs = v.toInt()) } },
                    valueRange = 0f..35f
                )
            }
        }

        SettingSwitchCard(
            title = "切出游戏自动暂停",
            subtitle = "检测到前台应用离开当前游戏时立即暂停演奏，防止误点其他界面",
            checked = config.autoPauseOnLeaveGame
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(autoPauseOnLeaveGame = checked) } }

        SettingSwitchCard(
            title = "音量键一键急停",
            subtitle = "演奏过程中按手机任意音量键，瞬间停止弹奏",
            checked = config.volumeKeyEmergencyStop
        ) { checked -> PlaybackCoordinator.updateConfig { it.copy(volumeKeyEmergencyStop = checked) } }
    }
}

@Composable
private fun LaunchTab() {
    val context = LocalContext.current
    val hasOverlay = Settings.canDrawOverlays(context)
    val hasAccessibility = PianoAccessibilityService.instance != null
    var overlayRunning by remember { mutableStateOf(FloatingOverlayService.isRunning) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. 悬浮窗权限", fontWeight = FontWeight.Bold)
                Text(
                    if (hasOverlay) "已授权 ✓" else "未授权（用于在游戏上方显示小雪悬浮球与点位校准层）",
                    fontSize = 13.sp,
                    color = if (hasOverlay) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                )
                OutlinedButton(onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }) {
                    Text("去开启悬浮窗权限")
                }
            }
        }

        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. 无障碍服务权限（免 Root）", fontWeight = FontWeight.Bold)
                Text(
                    if (hasAccessibility) "服务运行中 ✓" else "未开启（用于模拟多指琴键点击、截屏自动识键与音量键急停）",
                    fontSize = 13.sp,
                    color = if (hasAccessibility) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                )
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) {
                    Text("去开启无障碍服务")
                }
            }
        }

        Button(
            onClick = {
                if (!Settings.canDrawOverlays(context)) {
                    Toast.makeText(context, "请先开启悬浮窗权限", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val svcIntent = Intent(context, FloatingOverlayService::class.java)
                if (FloatingOverlayService.isRunning) {
                    context.stopService(svcIntent)
                    overlayRunning = false
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(svcIntent)
                    } else {
                        context.startService(svcIntent)
                    }
                    overlayRunning = true
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                if (overlayRunning) "关闭小雪悬浮窗" else "启动小雪悬浮窗（切去游戏弹琴）",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SettingCard(title: String, content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            content()
        }
    }
}

@Composable
private fun SettingSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

private fun queryFileName(context: android.content.Context, uri: Uri): String? {
    return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    }
}

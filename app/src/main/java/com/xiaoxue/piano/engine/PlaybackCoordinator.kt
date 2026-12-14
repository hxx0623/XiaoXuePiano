package com.xiaoxue.piano.engine

import android.content.Context
import android.os.SystemClock
import com.xiaoxue.piano.audio.LocalAudioPreviewer
import com.xiaoxue.piano.data.AppRepository
import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.MappedNote
import com.xiaoxue.piano.model.MappingResult
import com.xiaoxue.piano.model.PlaybackConfig
import com.xiaoxue.piano.model.PlaybackStatus
import com.xiaoxue.piano.model.SongSheet
import com.xiaoxue.piano.music.NoteMapper
import com.xiaoxue.piano.service.PianoAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * 全局演奏调度中心：
 * - 统一管理曲库、键位方案、演奏参数与状态流
 * - 负责精准时钟补偿、多指和弦打包、长按延音与拟人化微调
 */
object PlaybackCoordinator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var repo: AppRepository? = null
    private var playJob: Job? = null
    private val previewer = LocalAudioPreviewer()

    private val _songs = MutableStateFlow<List<SongSheet>>(emptyList())
    val songs: StateFlow<List<SongSheet>> = _songs.asStateFlow()

    private val _profiles = MutableStateFlow<List<KeyLayoutProfile>>(emptyList())
    val profiles: StateFlow<List<KeyLayoutProfile>> = _profiles.asStateFlow()

    private val _activeSongIndex = MutableStateFlow(0)
    val activeSongIndex: StateFlow<Int> = _activeSongIndex.asStateFlow()

    private val _activeProfileId = MutableStateFlow("preset_dst_newhome_22")
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    private val _config = MutableStateFlow(PlaybackConfig())
    val config: StateFlow<PlaybackConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(PlaybackStatus.IDLE)
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _previewPlaying = MutableStateFlow(false)
    val previewPlaying: StateFlow<Boolean> = _previewPlaying.asStateFlow()

    private val _previewProgress = MutableStateFlow(0f)
    val previewProgress: StateFlow<Float> = _previewProgress.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var pausedAtMs: Long = 0L
    private var lastGamePackage: String = ""

    fun init(context: Context) {
        if (repo != null) return
        val appRepo = AppRepository(context.applicationContext)
        repo = appRepo
        _profiles.value = appRepo.loadProfiles()
        _songs.value = appRepo.loadSongs()
        _config.value = appRepo.loadConfig()
        _activeProfileId.value = appRepo.loadActiveProfileId()
    }

    fun activeSong(): SongSheet? = _songs.value.getOrNull(_activeSongIndex.value)

    fun activeProfile(): KeyLayoutProfile {
        return _profiles.value.firstOrNull { it.id == _activeProfileId.value }
            ?: _profiles.value.first()
    }

    fun selectSong(index: Int) {
        if (index in _songs.value.indices) {
            stop()
            stopPreview()
            _activeSongIndex.value = index
        }
    }

    fun nextSong() {
        if (_songs.value.isEmpty()) return
        selectSong((_activeSongIndex.value + 1) % _songs.value.size)
    }

    fun prevSong() {
        if (_songs.value.isEmpty()) return
        val size = _songs.value.size
        selectSong((_activeSongIndex.value - 1 + size) % size)
    }

    fun addSong(song: SongSheet) {
        val updated = listOf(song) + _songs.value
        _songs.value = updated
        _activeSongIndex.value = 0
        repo?.saveSongs(updated)
    }

    fun deleteSong(songId: String) {
        val updated = _songs.value.filterNot { it.id == songId }
        _songs.value = updated
        if (_activeSongIndex.value >= updated.size) {
            _activeSongIndex.value = (updated.size - 1).coerceAtLeast(0)
        }
        repo?.saveSongs(updated)
    }

    fun selectProfile(profileId: String) {
        _activeProfileId.value = profileId
        repo?.saveActiveProfileId(profileId)
    }

    fun saveOrUpdateProfile(profile: KeyLayoutProfile) {
        val list = _profiles.value.toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(0, profile)
        _profiles.value = list
        _activeProfileId.value = profile.id
        repo?.saveProfiles(list)
        repo?.saveActiveProfileId(profile.id)
    }

    fun updateConfig(transform: (PlaybackConfig) -> PlaybackConfig) {
        val next = transform(_config.value)
        _config.value = next
        repo?.saveConfig(next)
    }

    fun computeCurrentMapping(): MappingResult {
        val song = activeSong() ?: return MappingResult(emptyList(), 0, 0f, 0)
        return NoteMapper.mapNotes(song.notes, activeProfile(), _config.value)
    }

    fun togglePreview() {
        if (_previewPlaying.value) {
            stopPreview()
            return
        }
        stop()
        val mapping = computeCurrentMapping()
        if (mapping.mappedNotes.isEmpty()) {
            postMessage("当前乐谱没有可演奏的音符")
            return
        }
        _previewPlaying.value = true
        previewer.playPreview(
            scope = scope,
            notes = mapping.mappedNotes,
            speed = _config.value.speed,
            onProgress = { _previewProgress.value = it },
            onComplete = { _previewPlaying.value = false }
        )
    }

    fun stopPreview() {
        previewer.stop()
        _previewPlaying.value = false
        _previewProgress.value = 0f
    }

    fun playOrResume() {
        stopPreview()
        val service = PianoAccessibilityService.instance
        if (service == null) {
            postMessage("请先在系统设置中开启「小雪弹琴」无障碍服务")
            return
        }

        if (_status.value == PlaybackStatus.PLAYING) {
            pause()
            return
        }

        val mapping = computeCurrentMapping()
        if (mapping.mappedNotes.isEmpty()) {
            postMessage("当前乐谱为空，请先选择或导入曲谱")
            return
        }

        val resumeOffsetMs = if (_status.value == PlaybackStatus.PAUSED) pausedAtMs else 0L
        lastGamePackage = service.currentForegroundPackage
        startPlaybackLoop(service, mapping.mappedNotes, resumeOffsetMs)
    }

    fun pause(reason: String? = null) {
        if (_status.value == PlaybackStatus.PLAYING) {
            playJob?.cancel()
            playJob = null
            _status.value = PlaybackStatus.PAUSED
            if (reason != null) postMessage(reason)
        }
    }

    fun stop(reason: String? = null) {
        playJob?.cancel()
        playJob = null
        pausedAtMs = 0L
        _progress.value = 0f
        _status.value = PlaybackStatus.IDLE
        if (reason != null) postMessage(reason)
    }

    fun onForegroundAppChanged(newPkg: String) {
        if (_status.value != PlaybackStatus.PLAYING) return
        if (!_config.value.autoPauseOnLeaveGame) return
        val boundPkg = activeProfile().gamePackageName.ifBlank { lastGamePackage }
        if (boundPkg.isNotBlank() && newPkg != boundPkg && !newPkg.startsWith("com.xiaoxue.piano")) {
            pause("检测到切出游戏，已自动暂停演奏")
        }
    }

    fun onVolumeKeyPressed(): Boolean {
        if (_config.value.volumeKeyEmergencyStop && _status.value == PlaybackStatus.PLAYING) {
            stop("音量键触发一键急停")
            return true
        }
        return false
    }

    fun postMessage(msg: String) {
        _toastMessage.value = msg
    }

    fun clearMessage() {
        _toastMessage.value = null
    }

    private fun startPlaybackLoop(
        service: PianoAccessibilityService,
        mappedNotes: List<MappedNote>,
        startOffsetMs: Long
    ) {
        playJob?.cancel()
        _status.value = PlaybackStatus.PLAYING

        // 将 15ms 窗口内同时发生的音符聚合成一个多指和弦批次
        val groups = groupChords(mappedNotes, chordWindowMs = 15L)
        val totalSongMs = (mappedNotes.maxOfOrNull { it.startTimeMs + it.durationMs } ?: 1L).coerceAtLeast(1L)

        playJob = scope.launch {
            val baseWallClock = SystemClock.uptimeMillis()
            var lastSongCursor = startOffsetMs

            for (i in groups.indices) {
                if (!isActive) break
                val group = groups[i]
                val groupStartSongMs = group.first().startTimeMs
                if (groupStartSongMs < startOffsetMs) continue

                val cfg = _config.value
                val speed = cfg.speed.coerceIn(0.5f, 2.0f)
                val jitterMs = if (cfg.humanizeEnabled && cfg.humanizeTimeJitterMs > 0) {
                    Random.nextInt(-cfg.humanizeTimeJitterMs, cfg.humanizeTimeJitterMs + 1)
                } else 0

                val targetWallMs = baseWallClock + ((groupStartSongMs - startOffsetMs) / speed).toLong() + jitterMs
                val waitMs = targetWallMs - SystemClock.uptimeMillis()
                if (waitMs > 0) {
                    delay(waitMs)
                }
                if (!isActive) break

                // 关键防吞音机制：计算到下一组音符的真实时间间隔，限制本组手势最长按住时间，
                // 确保安卓无障碍单手势队列绝不发生前后冲突导致后半段没声音！
                val nextGroupStartSongMs = groups.getOrNull(i + 1)?.first()?.startTimeMs
                val maxSafeHoldMs = computeSafeGestureBudgetMs(
                    currentStartMs = groupStartSongMs,
                    nextStartMs = nextGroupStartSongMs,
                    speed = speed,
                    humanizeJitterMs = if (cfg.humanizeEnabled) cfg.humanizeTimeJitterMs else 0
                )

                lastSongCursor = groupStartSongMs
                pausedAtMs = lastSongCursor
                _progress.value = (groupStartSongMs.toFloat() / totalSongMs.toFloat()).coerceIn(0f, 1f)

                service.dispatchChord(
                    notes = group,
                    speed = speed,
                    sustainEnabled = cfg.sustainEnabled,
                    humanizeEnabled = cfg.humanizeEnabled,
                    posJitterPx = cfg.humanizePosJitterPx,
                    maxSafeGestureMs = maxSafeHoldMs,
                    antiSystemGesture = cfg.antiSystemGesture
                )
            }

            if (isActive) {
                delay(300L)
                pausedAtMs = 0L
                _progress.value = 1f
                _status.value = PlaybackStatus.IDLE
            }
        }
    }

    fun computeSafeGestureBudgetMs(
        currentStartMs: Long,
        nextStartMs: Long?,
        speed: Float,
        humanizeJitterMs: Int
    ): Long {
        if (nextStartMs == null) return 2200L
        val gapWallMs = ((nextStartMs - currentStartMs) / speed.coerceIn(0.5f, 2.0f)).toLong()
        // 预留系统手势收尾缓冲 + 拟人化波动余量，彻底避免安卓静默丢弃下一组手势
        val safetyMargin = 38L + (humanizeJitterMs * 2L).coerceAtMost(40L)
        return (gapWallMs - safetyMargin).coerceIn(28L, 2200L)
    }

    private fun groupChords(notes: List<MappedNote>, chordWindowMs: Long): List<List<MappedNote>> {
        val sorted = notes.sortedBy { it.startTimeMs }
        val result = mutableListOf<MutableList<MappedNote>>()
        for (n in sorted) {
            val last = result.lastOrNull()
            if (last != null && (n.startTimeMs - last.first().startTimeMs) <= chordWindowMs) {
                // 同一琴键在同一批次去重，保留更长延音
                val dupIdx = last.indexOfFirst { it.targetKey.midiNote == n.targetKey.midiNote }
                if (dupIdx >= 0) {
                    if (n.durationMs > last[dupIdx].durationMs) last[dupIdx] = n
                } else {
                    last.add(n)
                }
            } else {
                result.add(mutableListOf(n))
            }
        }
        return result
    }
}

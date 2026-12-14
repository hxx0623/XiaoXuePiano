package com.xiaoxue.piano.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.xiaoxue.piano.model.MappedNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * 本地电钢琴实时多复音试听器（基于 Android AudioTrack，零外部采样依赖）
 * 用于进游戏前试听映射后的真实效果，确认是否跑调
 */
class LocalAudioPreviewer {

    private val sampleRate = 22050
    private var job: Job? = null

    private data class Voice(
        val freq: Double,
        val startSample: Long,
        val durationSamples: Long
    )

    fun playPreview(
        scope: CoroutineScope,
        notes: List<MappedNote>,
        speed: Float,
        onProgress: (Float) -> Unit,
        onComplete: () -> Unit
    ) {
        stop()
        if (notes.isEmpty()) {
            onComplete()
            return
        }

        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val voices = notes.map { n ->
            val startSec = (n.startTimeMs / 1000.0) / safeSpeed
            val durSec = ((n.durationMs / 1000.0) / safeSpeed).coerceIn(0.12, 2.5)
            Voice(
                freq = midiToFreq(n.targetKey.midiNote),
                startSample = (startSec * sampleRate).toLong(),
                durationSamples = (durSec * sampleRate).toLong()
            )
        }
        val totalSamples = (voices.maxOf { it.startSample + it.durationSamples } + sampleRate / 2)
            .coerceAtLeast(sampleRate.toLong())

        job = scope.launch(Dispatchers.Default) {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            try {
                track.play()
                val chunkSize = 1024
                val pcm = ShortArray(chunkSize)
                var currentSample = 0L

                while (isActive && currentSample < totalSamples) {
                    val blockEnd = currentSample + chunkSize
                    val activeVoices = voices.filter { v ->
                        v.startSample < blockEnd && (v.startSample + v.durationSamples) > currentSample
                    }

                    for (i in 0 until chunkSize) {
                        val sIdx = currentSample + i
                        var mix = 0.0
                        for (v in activeVoices) {
                            val local = sIdx - v.startSample
                            if (local in 0 until v.durationSamples) {
                                val t = local.toDouble() / sampleRate
                                val attack = (t / 0.008).coerceAtMost(1.0)
                                val decay = exp(-3.4 * t)
                                val releaseTail = ((v.durationSamples - local).toDouble() / (sampleRate * 0.04))
                                    .coerceIn(0.0, 1.0)
                                val env = attack * decay * releaseTail
                                val phase = 2.0 * PI * v.freq * t
                                // 柔和电钢琴泛音组合
                                val wave = sin(phase) + 0.35 * sin(2.0 * phase) + 0.12 * sin(3.0 * phase)
                                mix += wave * env * 0.22
                            }
                        }
                        val clamped = (mix * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        pcm[i] = clamped.toShort()
                    }

                    track.write(pcm, 0, chunkSize)
                    currentSample += chunkSize
                    onProgress((currentSample.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f))
                }
            } finally {
                runCatching {
                    track.stop()
                    track.release()
                }
                onProgress(0f)
                onComplete()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun midiToFreq(midi: Int): Double {
        return 440.0 * 2.0.pow((midi - 69) / 12.0)
    }
}

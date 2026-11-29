package com.tjqf.guide.core.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * 长驻录音 + 本地 VAD 分段。
 *
 * 与旧的「每句话重新 open 一次 AudioRecord」不同，连续对话要求麦克风一直开着：
 * - onFrame 输出原始 100ms 帧，云端 Omni 直接推流（端点由服务端 VAD 判定）；
 * - onSegment 输出本地判好端点的整段音频，喂给本地 Gemma。
 *
 * 播报期间通过 setCaptureEnabled(false) 进入半双工：继续读帧但全部丢弃，
 * 既不阻塞 AudioRecord，也不会把自己的播报当成用户说话。
 */
class MicStream {

    interface Listener {
        /** 原始 PCM 帧，16kHz 单声道 16bit，每帧 100ms */
        fun onFrame(pcm: ByteArray) {}

        /** 一句话的完整 PCM，本地 VAD 判端点后触发 */
        fun onSegment(pcm: ByteArray) {}

        /** 本地 VAD 判定开始说话 */
        fun onSpeechStart() {}

        /** 本地 VAD 判定说完 */
        fun onSpeechEnd() {}
    }

    var listener: Listener? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val capturing = AtomicBoolean(true)

    @Volatile
    private var recorder: AudioRecord? = null

    val isRunning: Boolean get() = running.get()

    /** false 时继续读帧但丢弃，用于播报互斥（半双工） */
    fun setCaptureEnabled(enabled: Boolean) {
        capturing.set(enabled)
    }

    fun start() {
        if (running.get()) return
        running.set(true)
        executor.execute { recordLoop() }
    }

    fun stop() {
        running.set(false)
        runCatching { recorder?.stop() }
    }

    fun release() {
        stop()
        executor.shutdownNow()
    }

    private fun recordLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, CHUNK_SAMPLES * 2 * 4)
            )
        }.getOrNull()

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "AudioRecord 初始化失败")
            runCatching { record?.release() }
            running.set(false)
            return
        }

        recorder = record
        val buffer = ShortArray(CHUNK_SAMPLES)
        val segment = ByteArrayOutputStream(SEGMENT_BYTES_HINT)
        var speaking = false
        var silenceMs = 0
        var segmentMs = 0
        var noiseSum = 0.0
        var noiseFrames = 0

        try {
            record.startRecording()
            Log.d(TAG, "长驻录音已开始")
            while (running.get()) {
                val n = record.read(buffer, 0, buffer.size)
                if (n <= 0) {
                    if (n < 0) break else continue
                }
                // 半双工：播报期间丢帧，不累积也不上报
                if (!capturing.get()) {
                    speaking = false
                    silenceMs = 0
                    segmentMs = 0
                    segment.reset()
                    noiseSum = 0.0
                    noiseFrames = 0
                    continue
                }

                val frameMs = n * 1000 / SAMPLE_RATE
                val rms = rmsOf(buffer, n)
                if (noiseFrames < 8 && !speaking && rms < 900.0) {
                    noiseSum += rms
                    noiseFrames++
                }
                val noise = if (noiseFrames == 0) 120.0 else noiseSum / noiseFrames
                val threshold = maxOf(380.0, noise * 2.4)

                val pcm = ByteArray(n * 2)
                for (i in 0 until n) {
                    val v = buffer[i].toInt()
                    pcm[i * 2] = (v and 0xFF).toByte()
                    pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                }
                listener?.onFrame(pcm)

                if (!speaking) {
                    if (rms > threshold) {
                        speaking = true
                        silenceMs = 0
                        segmentMs = 0
                        segment.reset()
                        segment.write(pcm)
                        listener?.onSpeechStart()
                    }
                } else {
                    segment.write(pcm)
                    segmentMs += frameMs
                    if (rms < threshold * 0.6) {
                        silenceMs += frameMs
                    } else {
                        silenceMs = 0
                    }
                    val finished = silenceMs >= SILENCE_MS || segmentMs >= MAX_SEGMENT_MS
                    if (finished) {
                        speaking = false
                        val data = segment.toByteArray()
                        segment.reset()
                        val enough = segmentMs >= MIN_SEGMENT_MS
                        silenceMs = 0
                        segmentMs = 0
                        listener?.onSpeechEnd()
                        if (enough && data.isNotEmpty()) {
                            listener?.onSegment(data)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "录音异常: ${e.message}")
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
            recorder = null
            running.set(false)
        }
    }

    private fun rmsOf(buffer: ShortArray, n: Int): Double {
        var sum = 0.0
        for (i in 0 until n) {
            val v = buffer[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / n)
    }

    private companion object {
        const val TAG = "MicStream"
        const val SAMPLE_RATE = 16000
        const val CHUNK_SAMPLES = 1600 // 100ms

        const val SILENCE_MS = 1000
        const val MIN_SEGMENT_MS = 300
        const val MAX_SEGMENT_MS = 12000
        const val SEGMENT_BYTES_HINT = SAMPLE_RATE * 2 * 4
    }
}

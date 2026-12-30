package com.modelforphone.qwen35

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class VoiceInputEngine(private val modelDir: File) : AutoCloseable {
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null
    private val sampleLock = Any()

    @Volatile
    private var recordingActive = false

    @Volatile
    private var recorderFailure: Throwable? = null

    private var rawSamples = FloatArray(SAMPLE_RATE * 5)
    private var rawSampleCount = 0
    private val speechSegments = ArrayList<FloatArray>()
    private var released = false

    @Synchronized
    fun load() {
        if (recognizer != null && vad != null) return
        if (!hasRequiredFiles(modelDir)) {
            throw IOException("语音模型文件不完整，请重新推送 SenseVoice 模型")
        }

        val modelFile = File(modelDir, MODEL_FILE_NAME)
        val tokensFile = File(modelDir, TOKENS_FILE_NAME)
        val vadFile = File(modelDir, VAD_FILE_NAME)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val recognizerConfig = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = modelFile.absolutePath,
                    language = LANGUAGE,
                    useInverseTextNormalization = true,
                ),
                tokens = tokensFile.absolutePath,
                numThreads = threads,
                debug = false,
            ),
        )
        val vadConfig = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadFile.absolutePath,
                threshold = 0.45f,
                minSilenceDuration = 0.25f,
                minSpeechDuration = 0.15f,
                windowSize = VAD_WINDOW_SIZE,
                maxSpeechDuration = 30.0f,
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
            debug = false,
        )

        try {
            vad = Vad(config = vadConfig)
            recognizer = OfflineRecognizer(config = recognizerConfig)
            released = false
        } catch (t: Throwable) {
            close()
            throw IOException(
                "无法初始化本地语音识别引擎：${t.message ?: t.javaClass.simpleName}",
                t,
            )
        }
    }

    @Synchronized
    fun startRecording(): Boolean {
        if (released) throw IOException("语音识别引擎已释放")
        if (recognizer == null || vad == null) throw IOException("语音模型尚未加载")
        if (recordingActive) return false

        val record = createAudioRecord()
        vad?.reset()
        synchronized(sampleLock) {
            rawSampleCount = 0
            speechSegments.clear()
            recorderFailure = null
        }

        try {
            record.startRecording()
        } catch (t: Throwable) {
            runCatching { record.release() }
            throw IOException("无法开始录音：${t.message ?: t.javaClass.simpleName}", t)
        }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            runCatching { record.release() }
            throw IOException("麦克风未能进入录音状态")
        }

        audioRecord = record
        recordingActive = true
        recordingThread = Thread({ readLoop(record) }, "VoiceInputRecorder").apply {
            isDaemon = true
            start()
        }
        return true
    }

    fun stopRecordingAndRecognize(): String {
        val record = audioRecord
        val thread = recordingThread
        audioRecord = null
        recordingThread = null
        recordingActive = false

        if (record != null) {
            runCatching { record.stop() }
            runCatching { thread?.join(2000L) }
            runCatching { record.release() }
        } else {
            runCatching { thread?.join(500L) }
        }

        recorderFailure?.let { failure ->
            clearBuffers()
            throw IOException("录音失败：${failure.message ?: failure.javaClass.simpleName}", failure)
        }

        val segments: List<FloatArray>
        val raw: FloatArray
        synchronized(sampleLock) {
            runCatching { vad?.flush() }
            drainVadLocked()
            segments = speechSegments.map { it.copyOf() }
            raw = rawSamples.copyOf(rawSampleCount)
            speechSegments.clear()
            rawSampleCount = 0
            runCatching { vad?.reset() }
        }

        val audioSegments = if (segments.isNotEmpty()) {
            segments
        } else {
            val fallback = extractSpeechFallback(raw)
            if (fallback.isEmpty()) emptyList() else listOf(fallback)
        }
        if (audioSegments.isEmpty()) return ""
        return decodeSegments(audioSegments)
    }

    @Synchronized
    fun cancelRecording() {
        recordingActive = false
        val record = audioRecord
        val thread = recordingThread
        audioRecord = null
        recordingThread = null
        if (record != null) {
            runCatching { record.stop() }
            runCatching { thread?.join(500L) }
            runCatching { record.release() }
        }
        clearBuffers()
    }

    @Synchronized
    override fun close() {
        if (released) return
        cancelRecording()
        released = true
        runCatching { recognizer?.release() }
        runCatching { vad?.release() }
        recognizer = null
        vad = null
    }

    private fun createAudioRecord(): AudioRecord {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_ENCODING)
        if (minBuffer <= 0) {
            throw IOException("当前设备不支持 16 kHz 单声道录音")
        }
        val bufferBytes = max(minBuffer * 2, 8192)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        var lastError: Throwable? = null
        for (source in sources) {
            try {
                val record = AudioRecord(
                    source,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_ENCODING,
                    bufferBytes,
                )
                if (record.state == AudioRecord.STATE_INITIALIZED) return record
                runCatching { record.release() }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IOException(
            "无法初始化麦克风：${lastError?.message ?: "设备不支持或麦克风被占用"}",
            lastError,
        )
    }

    private fun readLoop(record: AudioRecord) {
        val buffer = ShortArray(VAD_WINDOW_SIZE)
        try {
            while (recordingActive) {
                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) {
                    if (recordingActive) {
                        recorderFailure = IOException("麦克风读取错误（$read）")
                    }
                    break
                }
                if (read == 0) continue

                val samples = FloatArray(read) { buffer[it] / 32768.0f }
                synchronized(sampleLock) {
                    if (!recordingActive) continue
                    appendRawSamplesLocked(samples)
                    vad?.acceptWaveform(samples)
                    drainVadLocked()
                }
            }
        } catch (t: Throwable) {
            if (recordingActive) recorderFailure = t
        }
    }

    private fun appendRawSamplesLocked(samples: FloatArray) {
        if (rawSampleCount >= MAX_RECORD_SAMPLES) return
        val take = min(samples.size, MAX_RECORD_SAMPLES - rawSampleCount)
        val needed = rawSampleCount + take
        if (needed > rawSamples.size) {
            var newSize = rawSamples.size.coerceAtLeast(1)
            while (newSize < needed) newSize *= 2
            rawSamples = rawSamples.copyOf(min(newSize, MAX_RECORD_SAMPLES))
        }
        System.arraycopy(samples, 0, rawSamples, rawSampleCount, take)
        rawSampleCount += take
    }

    private fun drainVadLocked() {
        val currentVad = vad ?: return
        while (!currentVad.empty()) {
            val segment = currentVad.front()
            currentVad.pop()
            if (segment.samples.isNotEmpty()) {
                speechSegments.add(segment.samples.copyOf())
            }
        }
    }

    private fun clearBuffers() {
        synchronized(sampleLock) {
            rawSampleCount = 0
            speechSegments.clear()
            recorderFailure = null
            runCatching { vad?.reset() }
        }
    }

    private fun extractSpeechFallback(raw: FloatArray): FloatArray {
        if (raw.size < MIN_SPEECH_SAMPLES) return FloatArray(0)
        var firstFrame = -1
        var lastFrameEnd = -1
        var offset = 0
        while (offset + ENERGY_FRAME_SIZE <= raw.size) {
            var sum = 0.0
            for (i in 0 until ENERGY_FRAME_SIZE) {
                val value = raw[offset + i].toDouble()
                sum += value * value
            }
            val rms = sqrt(sum / ENERGY_FRAME_SIZE).toFloat()
            if (rms >= FALLBACK_RMS_THRESHOLD) {
                if (firstFrame < 0) firstFrame = offset
                lastFrameEnd = offset + ENERGY_FRAME_SIZE
            }
            offset += ENERGY_FRAME_SIZE
        }
        if (firstFrame < 0 || lastFrameEnd - firstFrame < MIN_SPEECH_SAMPLES) {
            return FloatArray(0)
        }
        val start = max(0, firstFrame - SAMPLE_RATE / 5)
        val end = min(raw.size, lastFrameEnd + SAMPLE_RATE / 4)
        return raw.copyOfRange(start, end)
    }

    private fun decodeSegments(segments: List<FloatArray>): String {
        val engine = recognizer ?: throw IOException("语音模型尚未加载")
        val texts = ArrayList<String>()
        for (segment in segments) {
            var offset = 0
            while (offset < segment.size) {
                val end = min(segment.size, offset + MAX_DECODE_SAMPLES)
                if (end - offset >= MIN_SPEECH_SAMPLES) {
                    val chunk = if (offset == 0 && end == segment.size) {
                        segment
                    } else {
                        segment.copyOfRange(offset, end)
                    }
                    val text = decodeChunk(engine, chunk)
                    if (text.isNotEmpty()) texts.add(text)
                }
                offset = end
            }
        }
        return joinTranscripts(texts)
    }

    private fun decodeChunk(engine: OfflineRecognizer, samples: FloatArray): String {
        val stream = engine.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            engine.decode(stream)
            engine.getResult(stream).text.trim()
        } finally {
            runCatching { stream.release() }
        }
    }

    private fun joinTranscripts(parts: List<String>): String {
        val out = StringBuilder()
        for (raw in parts) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            if (out.isNotEmpty() && isAsciiWordChar(out.last()) && isAsciiWordChar(part.first())) {
                out.append(' ')
            }
            out.append(part)
        }
        return out.toString().trim()
    }

    private fun isAsciiWordChar(ch: Char): Boolean = ch.isLetterOrDigit() && ch.code < 128

    companion object {
        const val SAMPLE_RATE = 16000
        const val MODEL_FILE_NAME = "model.int8.onnx"
        const val TOKENS_FILE_NAME = "tokens.txt"
        const val VAD_FILE_NAME = "silero_vad.onnx"

        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val VAD_WINDOW_SIZE = 512
        private const val ENERGY_FRAME_SIZE = 480
        private const val MAX_RECORD_SECONDS = 60
        private const val MAX_DECODE_SECONDS = 28
        private const val MAX_RECORD_SAMPLES = SAMPLE_RATE * MAX_RECORD_SECONDS
        private const val MAX_DECODE_SAMPLES = SAMPLE_RATE * MAX_DECODE_SECONDS
        private const val MIN_SPEECH_SAMPLES = SAMPLE_RATE / 5
        private const val MIN_MODEL_BYTES = 200L * 1024L * 1024L
        private const val FALLBACK_RMS_THRESHOLD = 0.008f
        private const val LANGUAGE = "zh"

        fun hasRequiredFiles(dir: File): Boolean {
            val model = File(dir, MODEL_FILE_NAME)
            val tokens = File(dir, TOKENS_FILE_NAME)
            val vad = File(dir, VAD_FILE_NAME)
            return model.isFile && model.length() >= MIN_MODEL_BYTES &&
                tokens.isFile && tokens.length() > 0L &&
                vad.isFile && vad.length() > 0L
        }
    }
}

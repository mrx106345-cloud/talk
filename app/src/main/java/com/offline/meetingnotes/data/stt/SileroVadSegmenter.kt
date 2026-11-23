package com.offline.meetingnotes.data.stt

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeechSegment
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.offline.meetingnotes.data.audio.Pcm
import java.io.Closeable

/**
 * Silero VAD wrapper. Feeding 512-sample frames makes the VAD emit whole utterances: it opens on
 * speech, closes after [MIN_SILENCE_SECONDS] of silence, and force-splits at [MAX_SPEECH_SECONDS]
 * so a monologue cannot block the pipeline.
 */
class SileroVadSegmenter(vadModelPath: String) : Closeable {

    private val vad: Vad = Vad(null, buildConfig(vadModelPath))

    fun accept(frames: FloatArray) = vad.acceptWaveform(frames)

    fun isSpeechDetected(): Boolean = vad.isSpeechDetected()

    /** Returns the next completed utterance, or null while speech is still accumulating. */
    fun poll(): SpeechSegment? {
        if (vad.empty()) return null
        val segment = vad.front()
        vad.pop()
        return segment
    }

    /** Flushes whatever is buffered; call once when the audio source stops. */
    fun drain(): List<SpeechSegment> {
        vad.flush()
        val out = ArrayList<SpeechSegment>()
        while (!vad.empty()) {
            out.add(vad.front())
            vad.pop()
        }
        return out
    }

    override fun close() {
        vad.release()
    }

    private companion object {
        const val THRESHOLD = 0.5f
        const val MIN_SILENCE_SECONDS = 0.5f
        const val MIN_SPEECH_SECONDS = 0.25f
        const val MAX_SPEECH_SECONDS = 20f

        fun buildConfig(vadModelPath: String): VadModelConfig {
            val silero = SileroVadModelConfig()
            silero.model = vadModelPath
            silero.threshold = THRESHOLD
            silero.minSilenceDuration = MIN_SILENCE_SECONDS
            silero.minSpeechDuration = MIN_SPEECH_SECONDS
            silero.windowSize = Pcm.FRAME_SAMPLES
            silero.maxSpeechDuration = MAX_SPEECH_SECONDS

            val config = VadModelConfig()
            config.sileroVadModelConfig = silero
            config.sampleRate = Pcm.SAMPLE_RATE
            config.numThreads = 1
            config.provider = "cpu"
            config.debug = false
            return config
        }
    }
}

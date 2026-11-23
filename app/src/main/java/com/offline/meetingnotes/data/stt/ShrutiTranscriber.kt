package com.offline.meetingnotes.data.stt

import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.offline.meetingnotes.data.audio.Pcm
import java.io.Closeable

/**
 * On-device Odia speech-to-text, using the Shruti Odia pack through sherpa-onnx's Moonshine API.
 *
 * The pack covers Odia, English and the two mixed: Odia words come out in Odia script, English
 * words in Latin script. There is no language option — the pack always detects between Odia and
 * English. Instances are expensive (models stay resident), so exactly one is created per session
 * and reused for every utterance.
 *
 * The pack starts repeating itself on long unsplit audio, which is why the VAD caps an utterance
 * at 20 s before it reaches this class.
 */
class ShrutiTranscriber private constructor(
    private val recognizer: OfflineRecognizer,
) : Closeable {

    fun transcribe(samples: FloatArray): String {
        if (samples.size < Pcm.SAMPLE_RATE / 10) return ""
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, Pcm.SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() {
        recognizer.release()
    }

    companion object {
        fun create(models: ModelStore.Paths, numThreads: Int = 2): ShrutiTranscriber {
            val moonshine = OfflineMoonshineModelConfig(
                preprocessor = models.preprocessor,
                encoder = models.encoder,
                uncachedDecoder = models.uncachedDecoder,
                cachedDecoder = models.cachedDecoder,
            )

            val modelConfig = OfflineModelConfig()
            modelConfig.moonshine = moonshine
            modelConfig.tokens = models.tokens
            modelConfig.numThreads = numThreads
            modelConfig.provider = "cpu"
            modelConfig.debug = false

            val config = OfflineRecognizerConfig()
            config.modelConfig = modelConfig

            return ShrutiTranscriber(OfflineRecognizer(null, config))
        }
    }
}

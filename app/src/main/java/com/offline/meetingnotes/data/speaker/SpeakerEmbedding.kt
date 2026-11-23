package com.offline.meetingnotes.data.speaker

import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.offline.meetingnotes.data.audio.Pcm
import java.io.Closeable
import kotlin.math.sqrt

/**
 * L2-normalised speaker embeddings (model not bundled in this build – diarization disabled).
 * The `create` method kept for potential future enable; it expects a TitaNet‑small ONNX model
 * at the given path, which is not included in the current APK.
 *
 * Note: the extractor config is constructed positionally because sherpa-onnx exposes no setters
 * for its `model` property.
 */
class SpeakerEmbedding(private val extractor: SpeakerEmbeddingExtractor) : Closeable {

    /** Returns an L2-normalised embedding, or null when the clip is too short to enrol. */
    fun embed(samples: FloatArray): FloatArray? {
        if (samples.size < Pcm.SAMPLE_RATE * MIN_SECONDS) return null
        val stream = extractor.createStream()
        return try {
            stream.acceptWaveform(samples, Pcm.SAMPLE_RATE)
            if (!extractor.isReady(stream)) return null
            normalize(extractor.compute(stream))
        } finally {
            stream.release()
        }
    }

    override fun close() {
        extractor.release()
    }

    companion object {
        private const val MIN_SECONDS = 0.5f

        fun create(modelPath: String): SpeakerEmbedding {
            val config = SpeakerEmbeddingExtractorConfig(modelPath, 1, false, "cpu")
            return SpeakerEmbedding(SpeakerEmbeddingExtractor(null, config))
        }

        fun normalize(vector: FloatArray): FloatArray {
            var sum = 0.0
            for (v in vector) sum += v.toDouble() * v
            val norm = sqrt(sum).toFloat()
            if (norm <= 1e-8f) return vector
            val out = FloatArray(vector.size)
            for (i in vector.indices) out[i] = vector[i] / norm
            return out
        }

        fun cosine(a: FloatArray, b: FloatArray): Float {
            val n = minOf(a.size, b.size)
            var dot = 0f
            for (i in 0 until n) dot += a[i] * b[i]
            return dot
        }
    }
}

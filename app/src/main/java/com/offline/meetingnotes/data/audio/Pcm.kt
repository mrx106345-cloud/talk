package com.offline.meetingnotes.data.audio

import kotlin.math.sqrt

/** PCM constants shared by capture, VAD and transcription. */
object Pcm {
    const val SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val BYTES_PER_SAMPLE = 2

    /** 32 ms at 16 kHz — the window Silero VAD expects. */
    const val FRAME_SAMPLES = 512

    fun toFloat(samples: ShortArray, length: Int): FloatArray {
        val out = FloatArray(length)
        for (i in 0 until length) out[i] = samples[i] / 32768f
        return out
    }

    fun rms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sqrt(sum / samples.size).toFloat()
    }

    fun samplesToMs(sampleCount: Long): Long = sampleCount * 1000L / SAMPLE_RATE
}

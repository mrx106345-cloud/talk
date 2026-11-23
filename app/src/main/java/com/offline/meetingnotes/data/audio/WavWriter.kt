package com.offline.meetingnotes.data.audio

import java.io.File
import java.io.RandomAccessFile

/**
 * Streaming 16-bit mono WAV writer. The header is written up front and rewritten on close so
 * the file is playable even if the process is killed mid-session (header sizes then show 0,
 * which most players tolerate).
 */
class WavWriter(
    private val file: File,
    private val sampleRate: Int = Pcm.SAMPLE_RATE,
) {
    private val out = RandomAccessFile(file, "rw")
    private var dataBytes = 0L
    private var scratch = ByteArray(0)

    init {
        out.setLength(0)
        writeHeader(0)
    }

    fun write(samples: ShortArray, length: Int) {
        val needed = length * Pcm.BYTES_PER_SAMPLE
        if (scratch.size < needed) scratch = ByteArray(needed)
        val bytes = scratch
        for (i in 0 until length) {
            val v = samples[i].toInt()
            bytes[i * 2] = (v and 0xff).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
        }
        out.seek(HEADER_BYTES + dataBytes)
        out.write(bytes, 0, needed)
        dataBytes += needed
    }

    fun close() {
        try {
            writeHeader(dataBytes)
        } finally {
            out.close()
        }
    }

    private fun writeHeader(dataSize: Long) {
        val h = ByteArray(HEADER_BYTES.toInt())
        fun ascii(offset: Int, s: String) = s.forEachIndexed { i, c -> h[offset + i] = c.code.toByte() }
        fun intLe(offset: Int, v: Int) {
            h[offset] = (v and 0xff).toByte()
            h[offset + 1] = ((v shr 8) and 0xff).toByte()
            h[offset + 2] = ((v shr 16) and 0xff).toByte()
            h[offset + 3] = ((v shr 24) and 0xff).toByte()
        }
        fun shortLe(offset: Int, v: Int) {
            h[offset] = (v and 0xff).toByte()
            h[offset + 1] = ((v shr 8) and 0xff).toByte()
        }

        ascii(0, "RIFF")
        intLe(4, (36 + dataSize).toInt())
        ascii(8, "WAVE")
        ascii(12, "fmt ")
        intLe(16, 16)
        shortLe(20, 1) // PCM
        shortLe(22, Pcm.CHANNELS)
        intLe(24, sampleRate)
        intLe(28, sampleRate * Pcm.CHANNELS * Pcm.BYTES_PER_SAMPLE)
        shortLe(32, Pcm.CHANNELS * Pcm.BYTES_PER_SAMPLE)
        shortLe(34, 16)
        ascii(36, "data")
        intLe(40, dataSize.toInt())

        out.seek(0)
        out.write(h)
    }

    private companion object {
        const val HEADER_BYTES = 44L
    }
}

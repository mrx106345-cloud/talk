package com.offline.meetingnotes

import com.offline.meetingnotes.data.audio.Pcm
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmTest {

    @Test
    fun `toFloat scales int16 into unit range`() {
        val shorts = shortArrayOf(0, 32767, -32768, 16384)
        val out = Pcm.toFloat(shorts, shorts.size)
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(32767f / 32768f, out[1], 1e-6f)
        assertEquals(-1f, out[2], 1e-6f)
        assertEquals(0.5f, out[3], 1e-6f)
    }

    @Test
    fun `toFloat respects length`() {
        val shorts = shortArrayOf(1000, 2000, 3000)
        val out = Pcm.toFloat(shorts, 2)
        assertEquals(2, out.size)
    }

    @Test
    fun `rms of silence is zero`() {
        assertEquals(0f, Pcm.rms(FloatArray(512)), 1e-6f)
    }

    @Test
    fun `rms of full-scale square wave`() {
        val samples = FloatArray(512) { 0.5f }
        assertEquals(0.5f, Pcm.rms(samples), 1e-4f)
    }

    @Test
    fun `samplesToMs converts at 16kHz`() {
        assertEquals(1000L, Pcm.samplesToMs(16_000))
        assertEquals(32L, Pcm.samplesToMs(512))
        assertEquals(0L, Pcm.samplesToMs(0))
    }
}

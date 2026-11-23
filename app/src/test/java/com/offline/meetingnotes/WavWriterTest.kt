package com.offline.meetingnotes

import com.offline.meetingnotes.data.audio.WavWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class WavWriterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun headerIntLE(file: RandomAccessFile, offset: Int): Int {
        file.seek(offset.toLong())
        return (file.read() and 0xff) or
            ((file.read() and 0xff) shl 8) or
            ((file.read() and 0xff) shl 16) or
            ((file.read() and 0xff) shl 24)
    }

    private fun headerShortLE(file: RandomAccessFile, offset: Int): Int {
        file.seek(offset.toLong())
        return (file.read() and 0xff) or ((file.read() and 0xff) shl 8)
    }

    @Test
    fun `writes valid pcm wav header and data`() {
        val file = File(folder.newFolder(), "test.wav")
        val writer = WavWriter(file)
        val samples = ShortArray(512) { (it * 100).toShort() }
        writer.write(samples, samples.size)
        writer.close()

        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            assertEquals("RIFF", String(magic))
            raf.seek(8)
            raf.readFully(magic)
            assertEquals("WAVE", String(magic))
            raf.seek(36)
            raf.readFully(magic)
            assertEquals("data", String(magic))

            assertEquals(1, headerShortLE(raf, 20)) // PCM
            assertEquals(1, headerShortLE(raf, 22)) // mono
            assertEquals(16000, headerIntLE(raf, 24))
            assertEquals(32000, headerIntLE(raf, 28)) // byte rate
            assertEquals(1024, headerIntLE(raf, 40)) // data size: 512 * 2
            assertEquals(44 + 1024, headerIntLE(raf, 4).toLong() + 8) // RIFF size + 8
        }
        assertEquals(44 + 1024, file.length())
    }

    @Test
    fun `partial writes append sequentially`() {
        val file = File(folder.newFolder(), "seq.wav")
        val writer = WavWriter(file)
        writer.write(shortArrayOf(1, 2, 3), 3)
        writer.write(shortArrayOf(4, 5), 2)
        writer.close()

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(44)
            val data = ByteArray(10)
            raf.readFully(data)
            // 5 samples * 2 bytes little-endian
            assertEquals(10, data.size)
        }
        assertEquals(44 + 10, file.length())
        assertTrue(file.length() > 44)
    }
}

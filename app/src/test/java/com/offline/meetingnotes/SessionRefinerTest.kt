package com.offline.meetingnotes

import com.offline.meetingnotes.data.speaker.SessionRefiner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRefinerTest {

    private fun vec(vararg dims: Float): FloatArray = floatArrayOf(*dims)

    @Test
    fun `empty input returns empty`() {
        assertEquals(0, SessionRefiner.relabel(emptyList()).size)
    }

    @Test
    fun `all null embeddings return all -1`() {
        val labels = SessionRefiner.relabel(listOf(null, null, null))
        assertTrue(labels.all { it == -1 })
    }

    @Test
    fun `single embedded utterance gets label 0`() {
        val labels = SessionRefiner.relabel(listOf(vec(1f, 0f), null))
        assertEquals(0, labels[0])
        assertEquals(-1, labels[1])
    }

    @Test
    fun `two distinct speakers get separate labels numbered by first appearance`() {
        // Speaker A speaks first (indices 0 and 2), speaker B second (index 1).
        val a = vec(1f, 0f, 0f)
        val b = vec(0f, 1f, 0f)
        val labels = SessionRefiner.relabel(listOf(a, b, a.copyOf()))
        assertEquals(0, labels[0])
        assertEquals(1, labels[1])
        assertEquals(0, labels[2])
    }

    @Test
    fun `similar vectors merge into one cluster`() {
        val labels = SessionRefiner.relabel(
            listOf(vec(1f, 0f), vec(0.99f, 0.01f), vec(0.98f, 0.02f)),
        )
        assertTrue(labels.all { it == 0 })
    }

    @Test
    fun `speaker count is capped`() {
        // 10 orthogonal speakers, cap at 3 — some must merge.
        val embeddings = (0 until 10).map { i ->
            FloatArray(10) { j -> if (j == i) 1f else 0f }
        }
        val labels = SessionRefiner.relabel(embeddings, threshold = 0.5f, maxSpeakers = 3)
        assertTrue(labels.max() < 3)
        assertTrue(labels.all { it >= 0 })
    }

    @Test
    fun `nulls interleaved do not shift labels`() {
        val a = vec(1f, 0f)
        val b = vec(0f, 1f)
        val labels = SessionRefiner.relabel(listOf(a, null, b, null, a.copyOf()))
        assertEquals(0, labels[0])
        assertEquals(-1, labels[1])
        assertEquals(1, labels[2])
        assertEquals(-1, labels[3])
        assertEquals(0, labels[4])
    }
}

package com.offline.meetingnotes.data.speaker

import java.util.PriorityQueue

/**
 * Whole-session refinement pass.
 *
 * The live tagger makes irreversible decisions per-utterance; this pass revisits every
 * utterance embedding at once and re-clusters them, so early mistakes get fixed.
 * Agglomerative merging on centroid similarity, with a forced cap on the speaker count.
 *
 * In the current build speaker embeddings are not computed (diarization disabled for size),
 * so callers pass a list of nulls and every label comes back -1. The code is kept here so
 * the feature can be re-enabled later by adding the TitaNet model back into the APK.
 *
 * Returns one label per input element, numbered by first appearance so "Person 1" is whoever
 * spoke first in the meeting. Elements with a null/empty embedding get -1 and keep whatever
 * speaker id the live pass assigned.
 */
object SessionRefiner {

    fun relabel(
        embeddings: List<FloatArray?>,
        threshold: Float = 0.62f,
        maxSpeakers: Int = 8,
    ): IntArray {
        val n = embeddings.size
        val labels = IntArray(n) { -1 }

        // Only embedded utterances take part in clustering; their positions map back to
        // the original list so nulls don't shift the alignment.
        val positions = embeddings.indices.filter {
            embeddings[it]?.isNotEmpty() == true
        }
        if (positions.isEmpty()) return labels
        if (positions.size == 1) {
            labels[positions[0]] = 0
            return labels
        }

        val vectors = positions.map { SpeakerEmbedding.normalize(embeddings[it]!!) }
        val k = vectors.size

        // Heap-based agglomerative clustering: O(k^2 log k) instead of the O(k^3)
        // repeated full-matrix scan. The initial all-pairs heap is O(k^2) entries, which
        // is fine for meeting-length sessions (hundreds of utterances).
        class Cluster(
            var centroid: FloatArray,
            val members: MutableList<Int>,
            var version: Int = 0,
            var alive: Boolean = true,
        )

        data class PairScore(val score: Float, val a: Int, val b: Int, val av: Int, val bv: Int)

        val clusters = vectors.mapIndexed { i, v -> Cluster(v.copyOf(), mutableListOf(i)) }
        val heap = PriorityQueue<PairScore>(compareByDescending { it.score })

        fun pushPairs(c: Int) {
            val cc = clusters[c]
            for (o in clusters.indices) {
                if (o == c || !clusters[o].alive) continue
                val co = clusters[o]
                val score = SpeakerEmbedding.cosine(cc.centroid, co.centroid)
                // Entries are stored with a < b; versions travel with their cluster so
                // stale heap entries can be discarded after a merge.
                if (c < o) {
                    heap.add(PairScore(score, c, o, cc.version, co.version))
                } else {
                    heap.add(PairScore(score, o, c, co.version, cc.version))
                }
            }
        }

        for (i in 0 until k) {
            for (j in i + 1 until k) {
                heap.add(
                    PairScore(
                        SpeakerEmbedding.cosine(vectors[i], vectors[j]),
                        i, j, 0, 0,
                    ),
                )
            }
        }

        var alive = k
        while (alive > 1) {
            val top = heap.poll() ?: break
            val ca = clusters[top.a]
            val cb = clusters[top.b]
            if (!ca.alive || !cb.alive || ca.version != top.av || cb.version != top.bv) continue
            // Merge while similar enough, or while over the speaker cap.
            if (top.score < threshold && alive <= maxSpeakers) break

            ca.centroid = mergeCentroid(ca.centroid, cb.centroid, ca.members.size, cb.members.size)
            ca.members.addAll(cb.members)
            ca.version++
            cb.alive = false
            alive--
            pushPairs(top.a)
        }

        // Renumber by first appearance in the meeting.
        clusters.filter { it.alive }
            .sortedBy { c -> c.members.min() }
            .forEachIndexed { label, cluster ->
                cluster.members.forEach { vectorIndex ->
                    labels[positions[vectorIndex]] = label
                }
            }
        return labels
    }

    private fun mergeCentroid(a: FloatArray, b: FloatArray, wa: Int, wb: Int): FloatArray {
        val out = FloatArray(minOf(a.size, b.size))
        for (i in out.indices) {
            out[i] = (a[i] * wa + b[i] * wb) / (wa + wb)
        }
        return SpeakerEmbedding.normalize(out)
    }
}

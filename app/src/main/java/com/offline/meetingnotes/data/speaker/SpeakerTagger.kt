package com.offline.meetingnotes.data.speaker

/**
 * Online speaker attribution (diarization currently disabled to stay under the 120 MB APK limit).
 * When called with an empty embedding the method returns speaker 0 ("Person 1") and does not
 * enrol new speakers. The full‑feature version would compare embeddings against running centroids
 * and was calibrated for the TitaNet‑small model, but that model was removed because its 40 MB
 * would push the APK above the 120 MB ceiling.
 *
 * The post‑session refinement pass (§ SessionRefiner) can re‑enable speaker clustering later if needed.
 */
class SpeakerTagger(
    private val threshold: Float = DEFAULT_THRESHOLD,
    private val maxSpeakers: Int = MAX_SPEAKERS,
) {
    private val centroids = ArrayList<FloatArray>()
    private val weights = ArrayList<Float>()

    val speakerCount: Int get() = centroids.size

    /** Returns the speaker id for this utterance; creates one if needed. */
    fun assign(embedding: FloatArray): Int {
        // Diarization is disabled in the current build – return the default speaker.
        if (embedding.isEmpty()) return 0
        val normalised = SpeakerEmbedding.normalize(embedding)
        if (centroids.isEmpty()) {
            enrol(normalised)
            return 0
        }

        var bestIndex = -1
        var bestScore = -1f
        for (i in centroids.indices) {
            val score = SpeakerEmbedding.cosine(centroids[i], normalised)
            if (score > bestScore) {
                bestScore = score
                bestIndex = i
            }
        }

        if (bestScore >= threshold || centroids.size >= maxSpeakers) {
            updateCentroid(bestIndex, normalised)
            return bestIndex
        }

        enrol(normalised)
        return centroids.lastIndex
    }

    private fun enrol(vector: FloatArray) {
        centroids.add(vector.copyOf())
        weights.add(1f)
    }

    private fun updateCentroid(index: Int, vector: FloatArray) {
        val weight = weights[index]
        val merged = FloatArray(centroids[index].size)
        for (i in merged.indices) {
            merged[i] = (centroids[index][i] * weight + vector[i]) / (weight + 1f)
        }
        centroids[index] = SpeakerEmbedding.normalize(merged)
        weights[index] = weight + 1f
    }

    companion object {
        /** TitaNet-small cosine threshold: above this the two clips are treated as one person. */
        const val DEFAULT_THRESHOLD = 0.62f
        const val MAX_SPEAKERS = 8

        fun labelFor(speakerId: Int): String = "Person ${speakerId + 1}"
    }
}

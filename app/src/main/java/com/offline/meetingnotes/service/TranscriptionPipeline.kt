package com.offline.meetingnotes.service

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.offline.meetingnotes.data.audio.Pcm
import com.offline.meetingnotes.data.audio.WavWriter
import com.offline.meetingnotes.data.speaker.SpeakerEmbedding
import com.offline.meetingnotes.data.speaker.SpeakerTagger
import com.offline.meetingnotes.data.stt.ModelStore
import com.offline.meetingnotes.data.stt.ShrutiTranscriber
import com.offline.meetingnotes.data.stt.SileroVadSegmenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class Utterance(
    val speakerId: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val embedding: FloatArray?,
)

private data class PendingUtterance(val startSample: Long, val samples: FloatArray)

/**
 * Capture → VAD → Shruti (Odia) pipeline.
 *
 * Three stages, each isolated so slow inference can never stall audio capture:
 *   1. reader thread (blocking AudioRecord reads, writes the session WAV)
 *   2. VAD worker (cheap, keeps up in real time, emits whole utterances)
 *   3. single inference worker (ASR, serialised to avoid thermal thrash)
 *
 * Backpressure is explicit: frames overflow-drop and are counted, utterances queue and apply
 * backpressure to the VAD stage.
 */
class TranscriptionPipeline(
    private val models: ModelStore.Paths,
    private val wavFile: File,
    private val isInterrupted: () -> Boolean = { false },
    private val isPaused: () -> Boolean = { false },
    private val onUtterance: (Utterance) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private val droppedFrames = AtomicLong(0)

    suspend fun run() {
        val wav = WavWriter(wavFile)
        try {
            val vad = SileroVadSegmenter(models.vad)
            try {
                val asr = ShrutiTranscriber.create(models)
                try {
                    val embedder = SpeakerEmbedding.create(models.speakerEmbedding)
                    val tagger = SpeakerTagger()
                    try {
                        val frames = Channel<FloatArray>(capacity = 128)
                        val pending = Channel<PendingUtterance>(capacity = 16)

                        coroutineScope {
                            val reader = launch(Dispatchers.IO) { readLoop(frames, wav) }
                            val vadWorker = launch(Dispatchers.Default) { vadLoop(frames, vad, pending) }
                            val inference = launch(Dispatchers.Default) {
                                var lastSpeakerId = 0
                                for (item in pending) {
                                    if (!isActive) break
                                    val text = asr.transcribe(item.samples)
                                    // Embedding runs on the same worker as ASR: parallel
                                    // calls would just contend for the same cores.
                                    val embedding = embedder.embed(item.samples)
                                    val speakerId = if (embedding != null) {
                                        // assign() enrols/updates centroids even when the
                                        // text is blank, so short clips still teach the
                                        // live clustering.
                                        tagger.assign(embedding).also { lastSpeakerId = it }
                                    } else {
                                        // Too short to embed (<0.5 s): inherit the
                                        // previous speaker rather than resetting.
                                        lastSpeakerId
                                    }
                                    if (text.isNotBlank()) {
                                        val startMs = Pcm.samplesToMs(item.startSample)
                                        onUtterance(
                                            Utterance(
                                                speakerId = speakerId,
                                                startMs = startMs,
                                                endMs = startMs + Pcm.samplesToMs(item.samples.size.toLong()),
                                                text = text,
                                                embedding = embedding,
                                            ),
                                        )
                                    }
                                }
                            }
                            reader.join()
                            vadWorker.join()
                            inference.join()
                        }
                    } finally {
                        embedder.close()
                    }
                } finally {
                    asr.close()
                }
            } finally {
                vad.close()
            }
        } finally {
            wav.close()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun readLoop(frames: Channel<FloatArray>, wav: WavWriter) = coroutineScope {
        val minBuffer = AudioRecord.getMinBufferSize(
            Pcm.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(Pcm.SAMPLE_RATE)

        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            Pcm.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer * 4,
        )
        check(record.state == AudioRecord.STATE_INITIALIZED) {
            "Microphone unavailable (state=${record.state})"
        }

        val buffer = ShortArray(Pcm.FRAME_SAMPLES)
        val silence = ShortArray(Pcm.FRAME_SAMPLES)
        var frameIndex = 0
        var dropsThisWindow = 0
        var wasBehind = false
        try {
            record.startRecording()
            while (isActive && !isInterrupted()) {
                val read = record.read(buffer, 0, buffer.size)
                if (read <= 0) {
                    if (read < 0) break else continue
                }
                if (isPaused()) {
                    // Paused: keep draining the mic (so its buffer never stalls) but feed
                    // silence to the WAV and VAD. Timestamps and the session timeline stay
                    // aligned — the pause shows up as a silent gap in the audio.
                    wav.write(silence, read)
                    val quiet = Pcm.toFloat(silence, read)
                    if (!frames.trySend(quiet).isSuccess) {
                        droppedFrames.incrementAndGet()
                        dropsThisWindow++
                    }
                    onLevel(0f)
                    continue
                }
                wav.write(buffer, read)
                val floats = Pcm.toFloat(buffer, read)
                // SUSPEND overflow: trySend fails when the buffer is full, so drops are
                // now actually observable instead of silently evicting the oldest frame.
                if (!frames.trySend(floats).isSuccess) {
                    droppedFrames.incrementAndGet()
                    dropsThisWindow++
                }
                if (frameIndex++ % 8 == 0) onLevel(Pcm.rms(floats))
                if (frameIndex % 64 == 0) {
                    if (dropsThisWindow > 0) {
                        onStatus("Falling behind ($dropsThisWindow frames dropped)")
                        wasBehind = true
                    } else if (wasBehind) {
                        onStatus("Listening — on-device")
                        wasBehind = false
                    }
                    dropsThisWindow = 0
                }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
            frames.close()
        }
    }

    private suspend fun vadLoop(
        frames: Channel<FloatArray>,
        vad: SileroVadSegmenter,
        pending: Channel<PendingUtterance>,
    ) {
        for (frame in frames) {
            vad.accept(frame)
            while (true) {
                val segment = vad.poll() ?: break
                pending.send(PendingUtterance(segment.start, segment.samples))
            }
        }
        for (segment in vad.drain()) {
            pending.send(PendingUtterance(segment.start, segment.samples))
        }
        pending.close()
    }
}

package com.offline.meetingnotes.service

import android.content.Context
import com.offline.meetingnotes.data.audio.AudioFocusGuard
import com.offline.meetingnotes.data.db.AppDatabase
import com.offline.meetingnotes.data.db.SegmentEntity
import com.offline.meetingnotes.data.db.SessionEntity
import com.offline.meetingnotes.data.db.SpeakerEntity
import com.offline.meetingnotes.data.speaker.SessionRefiner
import com.offline.meetingnotes.data.speaker.SpeakerTagger
import com.offline.meetingnotes.data.stt.ModelStore
import com.offline.meetingnotes.domain.model.RecordingPhase
import com.offline.meetingnotes.domain.model.RecordingUiState
import com.offline.meetingnotes.domain.model.SpeakerOption
import com.offline.meetingnotes.domain.model.TranscriptSegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns a recording session end to end: model preparation, the audio pipeline, ordered database
 * writes, and the post-session refinement pass.
 */
class RecordingController(
    private val context: Context,
    private val database: AppDatabase,
    private val modelStore: ModelStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(RecordingUiState())
    val state: StateFlow<RecordingUiState> = _state.asStateFlow()

    private var sessionJob: Job? = null
    private var timerJob: Job? = null

    private var sessionId: String? = null
    private var startedAt: Long = 0L
    private var wavFile: File? = null
    private val paused = AtomicBoolean(false)
    private var pausedAtMs = 0L
    private var pausedTotalMs = 0L

    /** Wall-clock minus accumulated pause time — what the user perceives as duration. */
    private fun activeElapsedMs(): Long {
        val now = System.currentTimeMillis()
        val inPause = if (paused.get()) now - pausedAtMs else 0L
        return (now - startedAt - pausedTotalMs - inPause).coerceAtLeast(0L)
    }

    fun pause() {
        if (_state.value.phase !is RecordingPhase.Recording) return
        pausedAtMs = System.currentTimeMillis()
        paused.set(true)
        _state.update { it.copy(paused = true, status = "Paused") }
    }

    fun resume() {
        if (!_state.value.paused) return
        pausedTotalMs += System.currentTimeMillis() - pausedAtMs
        paused.set(false)
        _state.update { it.copy(paused = false, status = "Listening — on-device") }
    }

    private val embeddings = ArrayList<FloatArray?>()
    private val segmentIds = ArrayList<Long>()
    private val speakerLabels = LinkedHashMap<Int, String>()

    fun start() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch { runSession() }
    }

    fun stop() {
        timerJob?.cancel()
        sessionJob?.cancel()
    }

    fun dismissError() {
        if (_state.value.phase is RecordingPhase.Error) {
            _state.update { it.copy(phase = RecordingPhase.Idle, status = "Ready") }
        }
    }

    private suspend fun runSession() {
        var writeChannel: Channel<Utterance>? = null
        var writerJob: Job? = null
        try {
            _state.update {
                RecordingUiState(
                    phase = RecordingPhase.Preparing(0f, "Loading models"),
                    status = "Preparing on-device models",
                )
            }

            // Clear per-session state up front: if the job is cancelled during model
            // loading, finalizeSession must see sessionId == null and do nothing rather
            // than touching the previous session's rows with stale embeddings.
            sessionId = null
            paused.set(false)
            embeddings.clear()
            segmentIds.clear()
            speakerLabels.clear()

            val models = modelStore.prepare { progress ->
                _state.update { current ->
                    if (current.phase is RecordingPhase.Preparing) {
                        current.copy(phase = RecordingPhase.Preparing(progress, "Loading models"))
                    } else {
                        current
                    }
                }
            }

            val id = UUID.randomUUID().toString()
            val started = System.currentTimeMillis()
            val file = File(context.filesDir, "sessions").apply { mkdirs() }
                .let { File(it, "$id.wav") }

            sessionId = id
            startedAt = started
            wavFile = file

            database.sessions().insert(
                SessionEntity(
                    id = id,
                    startedAt = started,
                    title = titleFor(started),
                    audioPath = file.absolutePath,
                ),
            )

            _state.update {
                RecordingUiState(
                    phase = RecordingPhase.Recording(id, started, 0L),
                    status = "Listening — on-device",
                )
            }
            startTimer()

            val channel = Channel<Utterance>(capacity = Channel.UNLIMITED)
            writeChannel = channel

            // Single writer keeps database rows in the order the pipeline produced them.
            // It lives on the controller scope so it can drain queued utterances even when
            // this job is cancelled; runSession joins it before finalizing.
            writerJob = scope.launch { consume(channel) }

            val interrupted = AtomicBoolean(false)
            val focusGuard = AudioFocusGuard(context) {
                interrupted.set(true)
                _state.update { it.copy(status = "Interrupted by another app") }
            }
            focusGuard.request()

            val pipeline = TranscriptionPipeline(
                models = models,
                wavFile = file,
                isInterrupted = { interrupted.get() },
                isPaused = { paused.get() },
                onUtterance = { channel.trySend(it) },
                onLevel = { level -> _state.update { it.copy(level = level) } },
                onStatus = { message -> _state.update { it.copy(status = message) } },
            )
            try {
                pipeline.run()
            } finally {
                focusGuard.abandon()
            }
            channel.close()
            writerJob?.join()
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            // Cancelled before the session existed (e.g. model load interrupted): there is
            // nothing to finalize, so just leave the Preparing state or the UI would sit
            // on a spinner forever and the foreground service would never stop.
            _state.update {
                if (it.phase is RecordingPhase.Preparing) {
                    it.copy(phase = RecordingPhase.Idle, level = 0f, status = "Stopped")
                } else {
                    it
                }
            }
            throw cancellation
        } catch (error: Throwable) {
            _state.update {
                it.copy(
                    phase = RecordingPhase.Error(error.message ?: "Recording failed"),
                    level = 0f,
                    status = "Stopped",
                )
            }
        } finally {
            timerJob?.cancel()
            withContext(NonCancellable) {
                writeChannel?.close()
                writerJob?.join()
                finalizeSession()
            }
        }
    }

    private suspend fun consume(channel: Channel<Utterance>) {
        val id = sessionId ?: return
        for (utterance in channel) {
            // A failed write must not kill the writer coroutine: an uncaught exception
            // here would crash the app, and the remaining queued utterances would be lost.
            runCatching {
                val label = speakerLabels.getOrPut(utterance.speakerId) {
                    SpeakerTagger.labelFor(utterance.speakerId)
                }
                database.speakers().upsert(SpeakerEntity(id, utterance.speakerId, label))
                val rowId = database.segments().insert(
                    SegmentEntity(
                        sessionId = id,
                        startMs = utterance.startMs,
                        endMs = utterance.endMs,
                        speakerId = utterance.speakerId,
                        text = utterance.text,
                    ),
                )
                segmentIds.add(rowId)
                embeddings.add(utterance.embedding)

                _state.update { current ->
                    current.copy(
                        segments = current.segments + TranscriptSegment(
                            id = rowId,
                            speakerId = utterance.speakerId,
                            speakerLabel = label,
                            startMs = utterance.startMs,
                            endMs = utterance.endMs,
                            text = utterance.text,
                        ),
                        speakers = speakerLabels.map { (speakerId, speakerLabel) ->
                            SpeakerOption(speakerId, speakerLabel)
                        },
                    )
                }
            }.onFailure {
                _state.update { it.copy(status = "Could not save a segment") }
            }
        }
    }

    private suspend fun finalizeSession() {
        val id = sessionId ?: return
        val endedAt = System.currentTimeMillis()

        // Stamp the end time even on the error path — otherwise crashed sessions keep
        // endedAt = null forever and show a zero duration.
        runCatching { database.sessions().get(id) }.getOrNull()?.let { session ->
            database.sessions().update(session.copy(endedAt = endedAt))
        }

        if (_state.value.phase is RecordingPhase.Error) {
            _state.update { it.copy(level = 0f) }
            return
        }

        _state.update { it.copy(phase = RecordingPhase.Refining("Refining speakers"), status = "Refining speakers") }

        // Whole-session re-clustering fixes early speaker mistakes the live pass had to make
        // instantly. Utterances without an embedding (too short to enrol) keep their live
        // speaker id; the refiner returns -1 for them.
        if (embeddings.any { it != null } && embeddings.size == segmentIds.size) {
            runCatching {
                val labels = SessionRefiner.relabel(
                    embeddings,
                    SpeakerTagger.DEFAULT_THRESHOLD,
                    SpeakerTagger.MAX_SPEAKERS,
                )
                val currentSpeaker = runCatching { database.segments().list(id) }
                    .getOrDefault(emptyList())
                    .associate { it.id to it.speakerId }
                val previousLabels = runCatching { database.speakers().list(id) }
                    .getOrDefault(emptyList())
                    .associate { it.speakerId to it.label }

                val remap = HashMap<Int, String>()
                database.speakers().clear(id)
                segmentIds.forEachIndexed { index, rowId ->
                    val refined = labels.getOrElse(index) { -1 }
                    val speakerId = if (refined >= 0) refined else currentSpeaker[rowId] ?: 0
                    database.segments().setSpeaker(rowId, speakerId)
                    val label = remap.getOrPut(speakerId) {
                        previousLabels[speakerId] ?: SpeakerTagger.labelFor(speakerId)
                    }
                    database.speakers().upsert(SpeakerEntity(id, speakerId, label))
                }
                database.sessions().get(id)?.let { session ->
                    database.sessions().update(session.copy(refined = true))
                }
            }
        }

        val segments = runCatching { database.segments().list(id) }.getOrDefault(emptyList())
        val speakers = runCatching { database.speakers().list(id) }.getOrDefault(emptyList())
        val labels = speakers.associate { it.speakerId to it.label }

        _state.update { current ->
            current.copy(
                phase = RecordingPhase.Idle,
                level = 0f,
                paused = false,
                status = if (segments.isEmpty()) "No speech detected" else "Saved",
                segments = segments.map {
                    TranscriptSegment(
                        id = it.id,
                        speakerId = it.speakerId,
                        speakerLabel = labels[it.speakerId] ?: SpeakerTagger.labelFor(it.speakerId),
                        startMs = it.startMs,
                        endMs = it.endMs,
                        text = it.text,
                    )
                },
                speakers = speakers.map { SpeakerOption(it.speakerId, it.label) },
            )
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1_000)
                val elapsed = activeElapsedMs()
                _state.update { current ->
                    val phase = current.phase
                    if (phase is RecordingPhase.Recording) {
                        current.copy(phase = phase.copy(elapsedMs = elapsed))
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun titleFor(epochMillis: Long): String {
        val formatter = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
    }
}

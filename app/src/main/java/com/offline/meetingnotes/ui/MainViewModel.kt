package com.offline.meetingnotes.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offline.meetingnotes.core.AppContainer
import com.offline.meetingnotes.data.db.SegmentEntity
import com.offline.meetingnotes.data.db.SessionEntity
import com.offline.meetingnotes.data.db.SessionSummaryRow
import com.offline.meetingnotes.data.db.SpeakerEntity
import com.offline.meetingnotes.domain.model.RecordingUiState
import com.offline.meetingnotes.service.RecordingService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SessionDetail(
    val session: SessionEntity,
    val segments: List<SegmentEntity>,
    val speakers: List<SpeakerEntity>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(private val container: AppContainer) : ViewModel() {

    val recording: StateFlow<RecordingUiState> = container.recording.state

    val sessions: StateFlow<List<SessionSummaryRow>> = container.database.sessions()
        .observeSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val openSessionId = MutableStateFlow<String?>(null)

    val openSession: StateFlow<SessionDetail?> = openSessionId
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                combine(
                    container.database.sessions().observe(id),
                    container.database.segments().observe(id),
                    container.database.speakers().observe(id),
                ) { session, segments, speakers ->
                    session?.let { SessionDetail(it, segments, speakers) }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val searchQuery = MutableStateFlow("")

    /** Matching session ids for the current query; null means "no filter". */
    val searchMatches = MutableStateFlow<Set<String>?>(null)

    init {
        viewModelScope.launch {
            searchQuery.debounce(200).collect { query ->
                searchMatches.value = if (query.isBlank()) {
                    null
                } else {
                    container.searchSessionIds(query)
                }
            }
        }
    }

    fun onSearchChange(query: String) {
        searchQuery.value = query
    }

    fun start(context: Context) {
        RecordingService.start(context)
    }

    fun stop(context: Context) {
        RecordingService.stop(context)
    }

    fun togglePause() {
        val recording = container.recording
        if (recording.state.value.paused) recording.resume() else recording.pause()
    }

    fun dismissError() = container.recording.dismissError()

    fun open(id: String) {
        openSessionId.value = id
    }

    fun close() {
        openSessionId.value = null
    }

    fun renameSpeaker(speakerId: Int, label: String) {
        val id = openSessionId.value ?: return
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            container.database.speakers().setLabel(id, speakerId, trimmed)
        }
    }

    fun renameSession(title: String) {
        val id = openSessionId.value ?: return
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            container.database.sessions().rename(id, trimmed)
        }
    }

    fun deleteSession() {
        val id = openSessionId.value ?: return
        viewModelScope.launch {
            runCatching {
                val audioPath = container.database.sessions().get(id)?.audioPath
                container.database.segments().deleteForSession(id)
                container.database.speakers().clear(id)
                container.database.sessions().delete(id)
                container.deleteSessionAudio(audioPath)
            }.onSuccess {
                openSessionId.value = null
                _messages.emit("Meeting deleted")
            }.onFailure { error ->
                _messages.emit("Delete failed: ${error.message}")
            }
        }
    }

    fun deleteAllSessionAudio() {
        viewModelScope.launch {
            val removed = container.deleteAllSessionAudio()
            _messages.emit("Deleted $removed audio file(s); transcripts kept")
        }
    }

    /** Markdown text of the open session for clipboard copy; null when nothing is open. */
    fun transcriptText(): String? {
        val detail = openSession.value ?: return null
        val labels = detail.speakers.associate { it.speakerId to it.label }
        return container.exporter.render(detail.session, detail.segments, labels)
    }

    fun updateSegmentText(segmentId: Long, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            container.database.segments().updateText(segmentId, trimmed)
        }
    }

    fun export() {
        val detail = openSession.value ?: return
        viewModelScope.launch {
            runCatching {
                val labels = detail.speakers.associate { it.speakerId to it.label }
                container.exporter.export(detail.session, detail.segments, labels)
            }.onSuccess { path ->
                _messages.emit("Saved to $path")
            }.onFailure { error ->
                _messages.emit("Export failed: ${error.message}")
            }
        }
    }
}

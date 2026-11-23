package com.offline.meetingnotes.domain.model

data class TranscriptSegment(
    val id: Long,
    val speakerId: Int,
    val speakerLabel: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class SpeakerOption(val id: Int, val label: String)

sealed interface RecordingPhase {
    data object Idle : RecordingPhase
    data class Preparing(val progress: Float, val message: String) : RecordingPhase
    data class Recording(val sessionId: String, val startedAt: Long, val elapsedMs: Long) : RecordingPhase
    data class Refining(val message: String) : RecordingPhase
    data class Error(val message: String) : RecordingPhase
}

data class RecordingUiState(
    val phase: RecordingPhase = RecordingPhase.Idle,
    val level: Float = 0f,
    val segments: List<TranscriptSegment> = emptyList(),
    val speakers: List<SpeakerOption> = emptyList(),
    val status: String = "Ready",
    val paused: Boolean = false,
) {
    val isBusy: Boolean
        get() = phase is RecordingPhase.Preparing || phase is RecordingPhase.Refining
    val isRecording: Boolean
        get() = phase is RecordingPhase.Recording
}

fun formatOffset(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

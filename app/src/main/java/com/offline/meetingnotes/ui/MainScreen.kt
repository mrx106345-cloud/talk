package com.offline.meetingnotes.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.offline.meetingnotes.data.db.SessionSummaryRow
import com.offline.meetingnotes.domain.model.RecordingPhase
import com.offline.meetingnotes.domain.model.RecordingUiState
import com.offline.meetingnotes.domain.model.TranscriptSegment
import com.offline.meetingnotes.domain.model.formatOffset
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: RecordingUiState,
    sessions: List<SessionSummaryRow>,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenSession: (String) -> Unit,
    onDeleteAllAudio: () -> Unit,
    onDismissError: () -> Unit,
    onTogglePause: () -> Unit = {},
    searchMatches: Set<String>? = null,
    onSearchChange: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var showHistory by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            permissionDenied = false
            onStart()
        } else {
            permissionDenied = true
        }
    }

    fun requestStart() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            permissionDenied = false
            onStart()
        } else {
            val permissions = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (android.os.Build.VERSION.SDK_INT < 29) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Meeting Notes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "On-device · offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { showHistory = true }) {
                Text("History (${sessions.size})")
            }
        }

        Spacer(Modifier.height(8.dp))
        StatusRow(state)

        Spacer(Modifier.height(16.dp))
        TimerBlock(state)

        Spacer(Modifier.height(16.dp))
        LevelMeter(state = state)

        Spacer(Modifier.height(16.dp))
        RecordControls(
            state = state,
            onStart = ::requestStart,
            onStop = onStop,
            onTogglePause = onTogglePause,
        )

        if (permissionDenied) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Microphone permission is required to record.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                context.startActivity(intent)
            }) {
                Text("Open app settings")
            }
        }

        val phase = state.phase
        if (phase is RecordingPhase.Error) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onDismissError() },
            ) {
                Text(
                    phase.message,
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        LiveTranscript(state.segments)

        if (showHistory) {
            ModalBottomSheet(
                onDismissRequest = {
                    showHistory = false
                    onSearchChange("")
                },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                SessionSheet(
                    sessions = sessions,
                    matches = searchMatches,
                    onSearch = onSearchChange,
                    onOpen = { id ->
                        showHistory = false
                        onOpenSession(id)
                    },
                    onDeleteAllAudio = {
                        showHistory = false
                        onDeleteAllAudio()
                    },
                )
            }
        }
    }
}

@Composable
private fun StatusRow(state: RecordingUiState) {
    val phase = state.phase
    val label = when (phase) {
        is RecordingPhase.Idle -> state.status
        is RecordingPhase.Preparing -> "${phase.message} ${(phase.progress * 100).toInt()}%"
        is RecordingPhase.Recording -> state.status
        is RecordingPhase.Refining -> phase.message
        is RecordingPhase.Error -> "Stopped"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.isBusy) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (phase is RecordingPhase.Preparing && phase.progress > 0f) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(progress = { phase.progress }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TimerBlock(state: RecordingUiState) {
    val phase = state.phase
    val elapsed = if (phase is RecordingPhase.Recording) phase.elapsedMs else 0L
    Text(
        text = formatOffset(elapsed),
        fontSize = 44.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Light,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun LevelMeter(state: RecordingUiState) {
    val target = if (state.isRecording) min(1f, state.level * 6f) else 0f
    val level by animateFloatAsState(targetValue = target, label = "level")
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.surfaceVariant

    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val barWidth = size.width / 32f
        for (i in 0 until 32) {
            val threshold = i / 32f
            val colour = if (level > threshold) active else idle
            drawRoundRect(
                color = colour,
                topLeft = androidx.compose.ui.geometry.Offset(i * barWidth + 1f, 0f),
                size = androidx.compose.ui.geometry.Size(barWidth - 2f, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
            )
        }
    }
}

@Composable
private fun RecordControls(
    state: RecordingUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val isRecording = state.isRecording
    val colour = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val label = when {
        isRecording -> if (state.paused) "Resume" else "Stop & save"
        state.isBusy -> "Please wait"
        else -> "Start recording"
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(
            onClick = {
                when {
                    isRecording && state.paused -> onTogglePause()
                    isRecording -> onStop()
                    else -> onStart()
                }
            },
            enabled = !state.isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = colour),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(84.dp),
        ) {
            Box(
                Modifier.size(if (isRecording) 22.dp else 30.dp)
                    .background(Color.White, if (isRecording) RoundedCornerShape(4.dp) else CircleShape),
            )
        }

        if (isRecording && !state.paused) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onTogglePause) { Text("Pause") }
        }
        if (isRecording && state.paused) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onTogglePause) { Text("Resume") }
                TextButton(onClick = onStop) { Text("Stop & save") }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            label,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun LiveTranscript(segments: List<TranscriptSegment>) {
    if (segments.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "Transcript will appear here.\nAudio never leaves the device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        return
    }

    val listState = rememberLazyListState()
    LaunchedEffect(segments.size) {
        listState.animateScrollToItem((segments.size - 1).coerceAtLeast(0))
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(segments, key = { it.id }) { segment ->
            TranscriptRow(segment)
        }
    }
}

@Composable
fun TranscriptRow(
    segment: TranscriptSegment,
    onSpeakerClick: (() -> Unit)? = null,
    onTextClick: (() -> Unit)? = null,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = if (onSpeakerClick != null) Modifier.clickable { onSpeakerClick() } else Modifier,
            ) {
                Text(
                    segment.speakerLabel,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatOffset(segment.startMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            segment.text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = if (onTextClick != null) Modifier.clickable { onTextClick() } else Modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionSheet(
    sessions: List<SessionSummaryRow>,
    matches: Set<String>?,
    onSearch: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDeleteAllAudio: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val visible = if (matches == null) sessions else sessions.filter { it.id in matches }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("Past meetings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                onSearch(it)
            },
            singleLine = true,
            placeholder = { Text("Search titles and transcripts") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        if (visible.isEmpty()) {
            Text(
                if (query.isBlank()) "No saved meetings yet." else "No meetings match.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.id }) { session ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpen(session.id) }.padding(vertical = 10.dp),
                    ) {
                        Text(session.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${session.segmentCount} lines · ${session.speakerCount} speakers",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
        if (sessions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDeleteAllAudio) {
                Text(
                    "Free up storage — delete all audio files",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

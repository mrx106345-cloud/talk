package com.offline.meetingnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offline.meetingnotes.domain.model.TranscriptSegment
import com.offline.meetingnotes.domain.model.formatOffset

@Composable
fun SessionDetailScreen(
    detail: SessionDetail,
    onBack: () -> Unit,
    onRename: (Int, String) -> Unit,
    onRenameSession: (String) -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> String?,
    onExport: () -> Unit,
) {
    val labels = detail.speakers.associate { it.speakerId to it.label }
    val segments = detail.segments.map { segment ->
        TranscriptSegment(
            id = segment.id,
            speakerId = segment.speakerId,
            speakerLabel = labels[segment.speakerId] ?: "Person ${segment.speakerId + 1}",
            startMs = segment.startMs,
            endMs = segment.endMs,
            text = segment.text,
        )
    }

    var renaming by remember { mutableStateOf<Int?>(null) }
    var draft by remember { mutableStateOf("") }
    var renamingTitle by remember { mutableStateOf(false) }
    var titleDraft by remember { mutableStateOf("") }
    var confirmingDelete by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    val duration = (detail.session.endedAt ?: detail.session.startedAt) - detail.session.startedAt

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("Back") }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    detail.session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${formatOffset(if (duration > 0) duration else 0)} · ${segments.size} lines · ${detail.speakers.size} speakers",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onExport) { Text("Save note") }
        }

        Row {
            TextButton(onClick = {
                onCopy()?.let { clipboard.setText(AnnotatedString(it)) }
            }) { Text("Copy") }
            TextButton(onClick = {
                titleDraft = detail.session.title
                renamingTitle = true
            }) { Text("Rename") }
            TextButton(onClick = { confirmingDelete = true }) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        if (segments.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                "This session has no transcribed speech.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(segments, key = { it.id }) { segment ->
                    TranscriptRow(
                        segment = segment,
                        onSpeakerClick = {
                            renaming = segment.speakerId
                            draft = segment.speakerLabel
                        },
                    )
                }
            }
        }
    }

    val speakerId = renaming
    if (speakerId != null) {
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename speaker") },
            text = {
                Column {
                    Text(
                        "Applies to every line from this voice in this meeting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(speakerId, draft)
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("Cancel") }
            },
        )
    }

    if (renamingTitle) {
        AlertDialog(
            onDismissRequest = { renamingTitle = false },
            title = { Text("Rename meeting") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameSession(titleDraft)
                    renamingTitle = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingTitle = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete this meeting?") },
            text = {
                Text(
                    "The transcript, speaker labels and audio file will be permanently deleted.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    onDelete()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") }
            },
        )
    }
}

package com.offline.meetingnotes.data.export

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.offline.meetingnotes.data.db.SegmentEntity
import com.offline.meetingnotes.data.db.SessionEntity
import com.offline.meetingnotes.domain.model.formatOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Writes a transcript into Documents/MeetingNotes.
 *
 * Goes through MediaStore on API 29+ because scoped storage forbids writing to Documents with
 * plain java.io, and falls back to a direct file on API 26–28 (where WRITE_EXTERNAL_STORAGE is
 * granted at runtime).
 */
class TranscriptExporter(private val context: Context) {

    suspend fun export(
        session: SessionEntity,
        segments: List<SegmentEntity>,
        speakerLabels: Map<Int, String>,
    ): String = withContext(Dispatchers.IO) {
        val markdown = render(session, segments, speakerLabels)
        val fileName = fileNameFor(session)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeViaMediaStore(fileName, markdown)
        } else {
            writeLegacy(fileName, markdown)
        }
    }

    /** Renders the session as Markdown; also used for clipboard copy. */
    fun render(
        session: SessionEntity,
        segments: List<SegmentEntity>,
        speakerLabels: Map<Int, String>,
    ): String {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val started = Instant.ofEpochMilli(session.startedAt).atZone(ZoneId.systemDefault()).format(format)
        val durationMs = (session.endedAt ?: session.startedAt) - session.startedAt
        val speakers = segments.map { it.speakerId }.distinct().size

        return buildString {
            appendLine("--- Meeting Note Transcript ($started) ---")
            appendLine("Duration: ${formatOffset(durationMs)} · Speakers: $speakers · On-device (Shruti Odia, int8)")
            if (!session.refined) appendLine("Speaker detection: auto-detected (not refined)")
            appendLine()
            segments.forEach { segment ->
                val label = speakerLabels[segment.speakerId] ?: "Person ${segment.speakerId + 1}"
                appendLine("[${formatOffset(segment.startMs)}] $label: ${segment.text}")
            }
        }
    }

    private fun fileNameFor(session: SessionEntity): String {
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm")
            .format(Instant.ofEpochMilli(session.startedAt).atZone(ZoneId.systemDefault()))
        return "MeetingNote_$stamp.md"
    }

    private fun writeViaMediaStore(fileName: String, contents: String): String {
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/MeetingNotes"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/markdown")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("Could not create document")

        try {
            resolver.openOutputStream(uri)?.use { stream ->
                stream.write(contents.toByteArray())
            } ?: error("Could not open document for writing")
        } catch (t: Throwable) {
            // Don't leave a pending, zero-byte entry behind in Documents.
            resolver.delete(uri, null, null)
            throw t
        }

        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)

        return "$relativePath/$fileName"
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(fileName: String, contents: String): String {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "MeetingNotes")
        dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(contents)
        return file.absolutePath
    }
}

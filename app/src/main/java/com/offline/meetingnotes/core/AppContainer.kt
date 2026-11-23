package com.offline.meetingnotes.core

import android.content.Context
import com.offline.meetingnotes.data.db.AppDatabase
import com.offline.meetingnotes.data.export.TranscriptExporter
import com.offline.meetingnotes.data.stt.ModelStore
import com.offline.meetingnotes.service.RecordingController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Manual dependency container — no DI framework needed for an app this size. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Session WAVs are ~115 MB/hour and kept for re-processing; cap the total so a
        // few long meetings can't fill app storage. Oldest files are dropped first.
        scope.launch {
            pruneSessionAudio(appContext)
            // Retention: drop sessions (and their audio) older than 90 days.
            runCatching { pruneOldSessions(RETENTION_MS) }
        }
    }

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val modelStore: ModelStore by lazy { ModelStore(appContext) }
    val exporter: TranscriptExporter by lazy { TranscriptExporter(appContext) }
    val recording: RecordingController by lazy {
        RecordingController(appContext, database, modelStore)
    }

    /** Deletes one session's WAV. Returns true when a file was removed. */
    suspend fun deleteSessionAudio(audioPath: String?): Boolean = withContext(Dispatchers.IO) {
        audioPath?.let { File(it).takeIf { f -> f.isFile }?.delete() } == true
    }

    /** Session ids whose title or transcript text contains [query] (case-insensitive). */
    suspend fun searchSessionIds(query: String): Set<String> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptySet()
        // Escape LIKE wildcards so user input is matched literally (queries use ESCAPE '\').
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        database.sessions().idsMatchingTitle(escaped) + database.segments().matchingSessionIds(escaped)
    }.toSet()

    /** Deletes sessions (rows + audio) older than [maxAgeMs]. Returns count removed. */
    suspend fun pruneOldSessions(maxAgeMs: Long): Int = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        val old = database.sessions().olderThan(cutoff)
        old.forEach { session ->
            database.segments().deleteForSession(session.id)
            database.speakers().clear(session.id)
            database.sessions().delete(session.id)
            session.audioPath?.let { File(it).takeIf { f -> f.isFile }?.delete() }
        }
        old.size
    }

    /** Deletes every session WAV, keeping transcripts. Returns the number of files removed. */
    suspend fun deleteAllSessionAudio(): Int = withContext(Dispatchers.IO) {
        val dir = File(appContext.filesDir, "sessions")
        dir.listFiles { f -> f.isFile && f.extension == "wav" }?.count { it.delete() } ?: 0
    }

    private fun pruneSessionAudio(context: Context) {
        val dir = File(context.filesDir, "sessions")
        // Only files idle for over an hour are eligible — a WAV being written right now
        // always has a fresh mtime and must never be pruned mid-recording.
        val cutoff = System.currentTimeMillis() - ONE_HOUR_MS
        val files = dir.listFiles { file ->
            file.isFile && file.extension == "wav" && file.lastModified() < cutoff
        } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_SESSION_AUDIO_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_SESSION_AUDIO_BYTES) break
            total -= file.length()
            file.delete()
        }
    }

    private companion object {
        const val MAX_SESSION_AUDIO_BYTES = 1L * 1024 * 1024 * 1024 // 1 GiB
        const val ONE_HOUR_MS = 60L * 60 * 1000
        const val RETENTION_MS = 90L * 24 * 60 * 60 * 1000 // 90 days
    }
}

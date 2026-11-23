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
import java.io.File

/** Manual dependency container — no DI framework needed for an app this size. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Session WAVs are ~115 MB/hour and kept for re-processing; cap the total so a
        // few long meetings can't fill app storage. Oldest files are dropped first.
        scope.launch { pruneSessionAudio(appContext) }
    }

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val modelStore: ModelStore by lazy { ModelStore(appContext) }
    val exporter: TranscriptExporter by lazy { TranscriptExporter(appContext) }
    val recording: RecordingController by lazy {
        RecordingController(appContext, database, modelStore)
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
    }
}

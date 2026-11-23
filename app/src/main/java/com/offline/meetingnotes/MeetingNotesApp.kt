package com.offline.meetingnotes

import android.app.Application
import android.util.Log
import com.offline.meetingnotes.core.AppContainer
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MeetingNotesApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        container = AppContainer(this)
    }

    /**
     * Offline crash logging: the app has no network, so uncaught exceptions are appended
     * to filesDir/crash.log (capped at 256 KB) for later inspection via adb or export.
     */
    private fun installCrashLogger() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val file = File(filesDir, "crash.log")
                if (file.length() > MAX_CRASH_LOG_BYTES) file.writeText("")
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                file.appendText(
                    "=== $stamp ${thread.name} ===\n" +
                        Log.getStackTraceString(throwable) + "\n\n",
                )
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    private companion object {
        const val MAX_CRASH_LOG_BYTES = 256L * 1024
    }
}

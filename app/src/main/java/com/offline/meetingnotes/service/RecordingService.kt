package com.offline.meetingnotes.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.offline.meetingnotes.MeetingNotesApp
import com.offline.meetingnotes.R
import com.offline.meetingnotes.domain.model.RecordingPhase
import com.offline.meetingnotes.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps capture alive with the screen off.
 *
 * On API 34+ a microphone foreground service must be started while the app is visible, which is
 * why [ACTION_START] is only ever sent from the UI's record button.
 */
class RecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false

    private val controller by lazy {
        (application as MeetingNotesApp).container.recording
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                controller.stop()
                // While a session is live the state collector stops the service once it
                // finalizes; otherwise stop here so a stray STOP can't leave a started
                // non-foreground service running forever.
                val phase = controller.state.value.phase
                if (phase !is RecordingPhase.Recording &&
                    phase !is RecordingPhase.Preparing &&
                    phase !is RecordingPhase.Refining
                ) {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startSession()
                return START_STICKY
            }
            else -> {
                // START_STICKY restarts deliver a null intent after process death. There is
                // no session to resume, so retire instead of silently starting a recording.
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startSession() {
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        controller.start()

        if (!observing) {
            observing = true
            scope.launch {
                // StateFlow emits its current value immediately; the session may still be
                // Idle for a few ms after controller.start(). Only retire the service
                // after an active phase has actually been observed, otherwise the service
                // would stop itself before recording begins.
                var sawActive = false
                controller.state.collectLatest { state ->
                    when (state.phase) {
                        is RecordingPhase.Preparing,
                        is RecordingPhase.Recording,
                        is RecordingPhase.Refining -> sawActive = true
                        // Error always means a session attempt ran, so it can stop the
                        // service even if Preparing was never observed.
                        is RecordingPhase.Error -> {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                        is RecordingPhase.Idle -> if (sawActive) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.notification_channel_description)
                    setShowBadge(false)
                },
            )
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_channel_description))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.notification_stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        controller.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.offline.meetingnotes.action.START"
        const val ACTION_STOP = "com.offline.meetingnotes.action.STOP"

        private const val CHANNEL_ID = "recording"
        private const val NOTIFICATION_ID = 42

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}

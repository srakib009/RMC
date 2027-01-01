package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.VoxSipApplication
import com.example.sip.CallPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SipCallService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var lastPostedKey: Triple<String, CallPhase, Boolean>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_CALL -> {
                (application as? VoxSipApplication)?.repository?.endAllCalls()
                stopSelfSafely()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopSelfSafely()
                return START_NOT_STICKY
            }
        }

        val repo = (application as? VoxSipApplication)?.repository
        val calls = repo?.calls?.value.orEmpty()
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val primary = calls.firstOrNull { it.phase == CallPhase.ACTIVE } ?: calls.firstOrNull()
        val title = if (calls.size > 1) "RM Caller Conference (${calls.size})"
        else primary?.peerDisplayName ?: getString(R.string.app_name)

        val isPrimaryActive = primary?.phase == CallPhase.ACTIVE
        val notification = buildNotification(
            peerName = title,
            subtitle = when (primary?.phase) {
                CallPhase.INCOMING_RINGING, CallPhase.OUTGOING_DIALING, CallPhase.OUTGOING_RINGING ->
                    getString(R.string.call_notification_ringing)
                else -> getString(R.string.call_notification_ongoing)
            },
            useChronometer = isPrimaryActive,
            chronometerWhenMs = if (isPrimaryActive) {
                System.currentTimeMillis() - (primary?.durationSeconds ?: 0L) * 1000L
            } else null
        )

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        if (observerJob == null && repo != null) {
            observerJob = serviceScope.launch {
                repo.calls.collect { currentCalls ->
                    if (currentCalls.isEmpty()) {
                        stopSelfSafely()
                    } else {
                        val active = currentCalls.firstOrNull { it.phase == CallPhase.ACTIVE } ?: currentCalls.first()
                        val header = if (currentCalls.size > 1 && repo.isConferenceMode.value) {
                            "Conference (${currentCalls.size} participants)"
                        } else if (currentCalls.size > 1) {
                            "${active.peerDisplayName} (+${currentCalls.size - 1} on hold)"
                        } else {
                            active.peerDisplayName
                        }
                        val postKey = Triple(header, active.phase, active.isRecording)
                        if (postKey == lastPostedKey) return@collect
                        lastPostedKey = postKey

                        val isActive = active.phase == CallPhase.ACTIVE
                        val statusText = when (active.phase) {
                            CallPhase.INCOMING_RINGING -> "Incoming SIP call..."
                            CallPhase.OUTGOING_DIALING, CallPhase.OUTGOING_RINGING -> "Calling..."
                            CallPhase.ON_HOLD -> "On Hold • ${formatDuration(active.durationSeconds)}"
                            CallPhase.ACTIVE -> if (active.isRecording) "In Call • REC" else "In Call"
                            else -> active.statusNote
                        }
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                peerName = header,
                                subtitle = statusText,
                                useChronometer = isActive,
                                chronometerWhenMs = if (isActive) {
                                    System.currentTimeMillis() - active.durationSeconds * 1000L
                                } else null
                            )
                        )
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun stopSelfSafely() {
        observerJob?.cancel()
        observerJob = null
        lastPostedKey = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Channel settings cannot change after creation, so a new channel id is used
            // to make the call notification fully visible on the lock screen.
            nm.deleteNotificationChannel(OLD_CHANNEL_ID)
            nm.deleteNotificationChannel(PREVIOUS_CHANNEL_ID)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.call_service_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.call_service_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        peerName: String,
        subtitle: String,
        useChronometer: Boolean = false,
        chronometerWhenMs: Long? = null
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SipCallService::class.java).apply { action = ACTION_END_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val caller = androidx.core.app.Person.Builder().setName(peerName).setImportant(true).build()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(peerName)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setUsesChronometer(useChronometer)
            .setShowWhen(useChronometer)
            .apply {
                if (useChronometer && chronometerWhenMs != null) {
                    setWhen(chronometerWhenMs)
                }
            }
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            // Call style = the same look as a normal phone call: status-bar call chip, timer and a Hang up button.
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(caller, endIntent))
            .build()
    }

    private fun formatDuration(seconds: Long): String {
        val m = seconds / 60
        val s = seconds % 60
        return "%02d:%02d".format(m, s)
    }

    companion object {
        private const val OLD_CHANNEL_ID = "rm_caller_active_calls"
        private const val PREVIOUS_CHANNEL_ID = "rm_caller_active_calls_v2"
        private const val CHANNEL_ID = "rm_caller_active_calls_v3"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.example.action.START_CALL_SERVICE"
        const val ACTION_STOP = "com.example.action.STOP_CALL_SERVICE"
        const val ACTION_END_CALL = "com.example.action.END_CALL"

        fun start(context: Context) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return
            val intent = Intent(context, SipCallService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SipCallService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}

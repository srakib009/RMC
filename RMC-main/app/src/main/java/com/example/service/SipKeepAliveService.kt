package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.VoxSipApplication
import com.example.data.SipRepository
import com.example.sip.ActiveCallState
import com.example.sip.CallPhase
import com.example.sip.RegistrationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps the SIP registration alive while the app is in the background and turns an incoming INVITE into a
 * real incoming-call experience: ringtone, vibration and a full-screen / heads-up notification with
 * Answer and Decline buttons.
 *
 * This is the "no push server" approach (like a softphone's background mode): the process is kept alive by a
 * foreground service, the UDP/TCP registration is refreshed after network changes, and a partial wake lock
 * keeps the keepalive timers running while the screen is off.
 */
class SipKeepAliveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observersStarted = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var reconnectJob: Job? = null
    private var lastReadyText: String = ""
    private var currentReadyText: String = "Connecting..."
    private var ringPlayer: MediaPlayer? = null
    private var ringing = false
    private var incomingNotifiedFor: String? = null
    private var registrationActive = false

    @Volatile
    private var lastNetwork: Network? = null

    @Volatile
    private var needReconnect = false

    private val notificationManager: NotificationManager
        get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                setWanted(this, false)
                stopAll()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_KEEP_AWAKE -> {
                setKeepAwake(this, !isKeepAwake(this))
                applyWakeLock()
                lastReadyText = "" // force the notification (and its button label) to refresh
                updateReadyNotification(currentReadyText)
            }
            ACTION_DECLINE -> {
                val id = intent.getStringExtra(EXTRA_CALL_ID)
                if (id != null) (application as? VoxSipApplication)?.repository?.declineCall(id)
            }
        }
        if (!enterForeground()) return START_NOT_STICKY
        if (!observersStarted) {
            observersStarted = true
            startObservers()
        }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        val notification = buildReadyNotification(lastReadyText.ifEmpty { "Connecting..." })
        return runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(ID_READY, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(ID_READY, notification)
            }
        }.onFailure { stopAll() }.isSuccess
    }

    private fun startObservers() {
        val app = application as? VoxSipApplication
        if (app == null) {
            stopAll()
            return
        }
        val repo = app.repository
        registerNetworkCallback(repo)

        scope.launch {
            repo.registrationStatus.collect { st ->
                val text = when (st.state) {
                    RegistrationState.REGISTERED -> "Ready to receive calls"
                    RegistrationState.REGISTERING -> "Connecting..."
                    RegistrationState.UNREGISTERING -> "Disconnecting..."
                    RegistrationState.ERROR -> "Offline - waiting for network"
                    RegistrationState.OFFLINE -> "Offline"
                }
                currentReadyText = text
                updateReadyNotification(text)
                registrationActive =
                    st.state == RegistrationState.REGISTERED || st.state == RegistrationState.REGISTERING
                applyWakeLock()
            }
        }
        scope.launch {
            repo.calls.collect { list -> handleCalls(app, list) }
        }
    }

    // ---------------------------------------------------------------- registration upkeep

    private fun registerNetworkCallback(repo: SipRepository) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val switched = lastNetwork != null && lastNetwork != network
                val failed = repo.registrationStatus.value.state == RegistrationState.ERROR
                lastNetwork = network
                if (needReconnect || switched || failed) {
                    needReconnect = false
                    scheduleReconnect(repo)
                }
            }

            override fun onLost(network: Network) {
                if (network == lastNetwork) {
                    lastNetwork = null
                    needReconnect = true
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    private fun scheduleReconnect(repo: SipRepository) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2000) // let the new network settle
            withContext(Dispatchers.IO) { repo.reconnectActiveAccountIfIdle() }
        }
    }

    /** The CPU wake lock is the only battery-hungry part, so it is held only if the user turned "Keep awake" on. */
    private fun applyWakeLock() {
        val want = registrationActive && isKeepAwake(this)
        if (want) {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RMCaller:sip-keepalive")
                    .apply { setReferenceCounted(false) }
            }
            wakeLock?.let { if (!it.isHeld) it.acquire() }
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    // ---------------------------------------------------------------- incoming calls

    private fun handleCalls(app: VoxSipApplication, list: List<ActiveCallState>) {
        val incoming = list.firstOrNull { it.phase == CallPhase.INCOMING_RINGING }
        if (incoming == null) {
            stopRinging()
            cancelIncomingNotification()
            return
        }
        startRinging()
        if (!app.isInForeground) postIncomingNotification(incoming) else cancelIncomingNotification()
    }

    private fun postIncomingNotification(call: ActiveCallState) {
        if (incomingNotifiedFor == call.callId) return
        incomingNotifiedFor = call.callId

        val activityFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val openPi = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).apply { flags = activityFlags },
            piFlags
        )
        val answerPi = PendingIntent.getActivity(
            this, 11,
            Intent(this, MainActivity::class.java).apply {
                action = ACTION_ANSWER_CALL
                putExtra(EXTRA_CALL_ID, call.callId)
                flags = activityFlags
            },
            piFlags
        )
        val declinePi = PendingIntent.getService(
            this, 12,
            Intent(this, SipKeepAliveService::class.java).apply {
                action = ACTION_DECLINE
                putExtra(EXTRA_CALL_ID, call.callId)
            },
            piFlags
        )

        val notification = NotificationCompat.Builder(this, CH_INCOMING)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(call.peerDisplayName)
            .setContentText("Incoming SIP call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(120_000L)
            .setContentIntent(openPi)
            .setFullScreenIntent(openPi, true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePi)
            .addAction(android.R.drawable.ic_menu_call, "Answer", answerPi)
            .build()
        notificationManager.notify(ID_INCOMING, notification)
    }

    private fun cancelIncomingNotification() {
        if (incomingNotifiedFor != null) {
            incomingNotifiedFor = null
            notificationManager.cancel(ID_INCOMING)
        }
    }

    private fun startRinging() {
        if (ringing) return
        ringing = true
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val mode = am.ringerMode
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ringPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@SipKeepAliveService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        }
        if (mode != AudioManager.RINGER_MODE_SILENT) startVibration()
    }

    private fun stopRinging() {
        if (!ringing) return
        ringing = false
        runCatching { ringPlayer?.stop() }
        runCatching { ringPlayer?.release() }
        ringPlayer = null
        runCatching { (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel() }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        runCatching {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            val pattern = longArrayOf(0, 800, 800)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                vibrator.vibrate(pattern, 0)
            }
        }
    }

    // ---------------------------------------------------------------- notifications

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = notificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_READY, "Background connection", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps RM Caller connected so incoming calls can ring"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming SIP calls"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null) // the ringtone is played by the service itself
                enableVibration(false)
                setShowBadge(false)
            }
        )
    }

    private fun updateReadyNotification(text: String) {
        if (text == lastReadyText) return
        lastReadyText = text
        notificationManager.notify(ID_READY, buildReadyNotification(text))
    }

    private fun buildReadyNotification(text: String): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, SipKeepAliveService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val keepAwakePi = PendingIntent.getService(
            this, 2,
            Intent(this, SipKeepAliveService::class.java).apply { action = ACTION_TOGGLE_KEEP_AWAKE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_READY)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("RM Caller")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(openPi)
            .addAction(
                android.R.drawable.ic_lock_idle_alarm,
                if (isKeepAwake(this)) "Keep awake: ON" else "Keep awake: OFF",
                keepAwakePi
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Turn off", stopPi)
            .build()
    }

    // ---------------------------------------------------------------- lifecycle

    private fun stopAll() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        stopRinging()
        cancelIncomingNotification()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        scope.cancel()
        runCatching {
            networkCallback?.let {
                (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it)
            }
        }
        networkCallback = null
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        stopRinging()
        cancelIncomingNotification()
    }

    companion object {
        /** True while this service is alive; it plays the incoming-call ringtone itself. */
        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_STOP = "com.example.action.STOP_KEEPALIVE"
        const val ACTION_TOGGLE_KEEP_AWAKE = "com.example.action.TOGGLE_KEEP_AWAKE"
        const val ACTION_DECLINE = "com.example.action.DECLINE_CALL"
        const val ACTION_ANSWER_CALL = "com.example.action.ANSWER_CALL"
        const val EXTRA_CALL_ID = "com.example.extra.CALL_ID"

        private const val CH_READY = "rm_caller_background_v1"
        private const val CH_INCOMING = "rm_caller_incoming_v1"
        private const val ID_READY = 4202
        private const val ID_INCOMING = 4203
        private const val PREFS = "rm_caller_background"
        private const val KEY_WANTED = "keepalive_wanted"
        private const val KEY_KEEP_AWAKE = "keep_awake"

        /** Default OFF: no wake lock, lowest battery use. */
        fun isKeepAwake(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_KEEP_AWAKE, false)

        fun setKeepAwake(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_KEEP_AWAKE, on).apply()
        }

        fun isWanted(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WANTED, false)

        fun setWanted(context: Context, wanted: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WANTED, wanted).apply()
        }

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, SipKeepAliveService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SipKeepAliveService::class.java)) }
        }
    }
}

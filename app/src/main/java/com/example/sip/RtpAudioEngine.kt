package com.example.sip

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile

data class RtpLegStats(
    val packetsSent: Long = 0L,
    val packetsReceived: Long = 0L,
    val packetsLost: Long = 0L,
    val lateDropped: Long = 0L,
    val underruns: Long = 0L,
    val jitterMs: Double = 0.0,
    val jitterTargetMs: Int = 0,
    val codecName: String = "",
    val ioRateHz: Int = 0,
    val deviceUnderruns: Long = 0L
)

class RtpAudioEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val effectsManager = VoiceEffectsManager()
    private val wavRecorder = WavCallRecorder(context)

    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var toneGenerator: ToneGenerator? = null
    private var audioLoopJob: Job? = null
    private var recTimerJob: Job? = null
    private var audioDispatcher: ExecutorCoroutineDispatcher? = null
    private var focusRequest: AudioFocusRequest? = null
    private var callWakeLock: PowerManager.WakeLock? = null
    private var callWifiLock: WifiManager.WifiLock? = null

    // Playback is decoupled from the mic-paced loop: the loop only enqueues, a dedicated urgent-audio
    // thread does the (blocking) AudioTrack writes, so a slow write can never delay mic capture / RTP sending.
    private val speakerQueue = ArrayBlockingQueue<ShortArray>(8)
    private var speakerThread: Thread? = null

    @Volatile
    private var droppedSpeakerFrames: Long = 0L

    @Volatile
    private var ioRateHz: Int = 0

    /** Set by SipEngine so audio diagnostics show up in the SIP Protocol Trace console. */
    @Volatile
    var diagnosticLogger: ((String) -> Unit)? = null

    private companion object {
        /** Hardware capture/playback rate. 16000 = filtered in-app to/from the 8 kHz codec domain; 8000 = legacy behaviour. */
        const val IO_RATE_HZ = 8000

        /**
         * false = the playback is written directly from the audio loop (the original, proven timing).
         * true  = a separate speaker thread with a queue (experimental).
         */
        const val USE_SPEAKER_THREAD = false
    }

    @Volatile
    private var isMuted: Boolean = false

    @Volatile
    private var isConferenceMode: Boolean = false

    @Volatile
    private var isAudioRunning: Boolean = false

    private val legs = ConcurrentHashMap<String, RtpLeg>()

    private val _legStats = MutableStateFlow<Map<String, RtpLegStats>>(emptyMap())
    val legStats: StateFlow<Map<String, RtpLegStats>> = _legStats.asStateFlow()

    private val _effectsStatus = MutableStateFlow(AudioEffectsStatus())
    val effectsStatus: StateFlow<AudioEffectsStatus> = _effectsStatus.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingSeconds = MutableStateFlow(0L)
    val recordingSeconds: StateFlow<Long> = _recordingSeconds.asStateFlow()

    private val _audioRouteState = MutableStateFlow(AudioRouteState())
    val audioRouteState: StateFlow<AudioRouteState> = _audioRouteState.asStateFlow()

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val btConnected = addedDevices?.any { isBluetoothAudioDevice(it) } == true
            refreshAudioRoutes(autoRouteBluetoothIfConnected = isAudioRunning && btConnected)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshAudioRoutes(autoRouteBluetoothIfConnected = false)
        }
    }

    init {
        runCatching {
            audioManager.registerAudioDeviceCallback(
                audioDeviceCallback,
                Handler(Looper.getMainLooper())
            )
            refreshAudioRoutes(autoRouteBluetoothIfConnected = false)
        }
    }

    /**
     * Sequence-aware jitter buffer working on 8 kHz PCM. Drops late/duplicate packets, conceals short losses
     * by repeating the last frame with fade-out, and adapts its target depth (60..120 ms) to underruns.
     */
    private class JitterBuffer {
        private val lock = Any()
        private var data = ShortArray(0)
        private var primed = false
        private var expectedSeq = -1
        private var lastFrame: ShortArray? = null
        private var consecutiveMisses = 0
        private var fadeInPending = false
        private var targetSamples = MIN_TARGET
        private var lastUnderrunAtMs = 0L
        private var lastAdjustAtMs = 0L

        @Volatile var lost = 0L
        @Volatile var late = 0L
        @Volatile var underruns = 0L
        val targetMs: Int get() = targetSamples / 8

        private fun scaled(src: ShortArray, gain: Float, n: Int): ShortArray =
            ShortArray(n) { i -> if (i < src.size) (src[i] * gain).toInt().toShort() else 0 }

        fun push(seq: Int, frame: ShortArray) = synchronized(lock) {
            if (expectedSeq >= 0) {
                val diff = ((seq - expectedSeq) shl 16) shr 16
                if (diff in -100..-1) {
                    late++
                    return@synchronized
                }
                if (diff in 1..100) {
                    lost += diff
                    val last = lastFrame
                    if (last != null) {
                        data += scaled(last, 0.7f, last.size)
                        if (diff >= 2) data += scaled(last, 0.4f, last.size)
                    }
                }
            }
            expectedSeq = (seq + 1) and 0xFFFF
            lastFrame = frame
            data += frame
            val maxSamples = targetSamples + 640
            if (data.size > maxSamples) {
                val drop = (((data.size - maxSamples) + 159) / 160) * 160
                data = data.copyOfRange(minOf(drop, data.size), data.size)
            }
        }

        fun pop(n: Int, nowMs: Long, jitterMs: Double = 0.0): ShortArray? = synchronized(lock) {
            // Follow the measured network jitter: depth ~ 2.5 x jitter + 40 ms, in whole 20 ms frames.
            val wanted = ((((jitterMs * 2.5 + 40.0) * 8.0).toInt() + 159) / 160 * 160).coerceIn(MIN_TARGET, MAX_TARGET)
            if (wanted > targetSamples) {
                targetSamples = wanted
                lastAdjustAtMs = nowMs
            }
            if (!primed) {
                if (data.size < targetSamples) return@synchronized null
                primed = true
            }
            if (data.size < n) {
                underruns++
                consecutiveMisses++
                lastUnderrunAtMs = nowMs
                val last = lastFrame
                fadeInPending = true
                val plc = if (consecutiveMisses == 1 && last != null) {
                    val fadeSamples = minOf(64, n) // 8 ms fade-out @ 8 kHz
                    ShortArray(n) { i ->
                        if (i < fadeSamples && i < last.size) {
                            (last[i].toInt() * (fadeSamples - 1 - i) / fadeSamples).toShort()
                        } else {
                            0
                        }
                    }
                } else {
                    null
                }
                if (consecutiveMisses >= 3) {
                    primed = false
                    targetSamples = minOf(MAX_TARGET, targetSamples + 160)
                    lastAdjustAtMs = nowMs
                    consecutiveMisses = 0
                }
                return@synchronized plc
            }
            consecutiveMisses = 0
            if (targetSamples > MIN_TARGET && nowMs - lastUnderrunAtMs > 15000 && nowMs - lastAdjustAtMs > 15000) {
                targetSamples -= 160
                lastAdjustAtMs = nowMs
            }
            val out = data.copyOf(n)
            data = data.copyOfRange(n, data.size)
            if (fadeInPending) {
                fadeInPending = false
                val fadeSamples = minOf(64, n) // 8 ms fade-in @ 8 kHz
                for (i in 0 until fadeSamples) {
                    out[i] = (out[i].toInt() * (i + 1) / fadeSamples).toShort()
                }
            }
            out
        }

        private companion object {
            const val MIN_TARGET = 800  // 100 ms: 4G/Wi-Fi bursts of 40-80 ms are normal
            const val MAX_TARGET = 1440 // 180 ms
        }
    }

    private class RtpLeg(
        val callId: String,
        val socket: DatagramSocket,
        var remoteAddress: InetAddress? = null,
        var remotePort: Int = 0,
        var codec: AudioCodec = AudioCodec.PCMU,
        var payloadType: Int = 0,
        @Volatile var isHeld: Boolean = false,
        @Volatile var packetsSent: Long = 0L,
        @Volatile var packetsReceived: Long = 0L,
        var sequenceNumber: Int = SecureRandom().nextInt(65535),
        var rtpTimestamp: Long = SecureRandom().nextInt().toLong() and 0xFFFFFFFFL,
        val ssrc: Int = SecureRandom().nextInt(),
        val opusCodec: OpusStreamCodec? = null,
        val jitter: JitterBuffer = JitterBuffer(),
        val hissGate: RxHissGate = RxHissGate(),
        @Volatile var lastRxAtMs: Long = 0L,
        @Volatile var jitterMs: Double = 0.0,
        var prevArrivalMs: Long = 0L,
        var prevTs: Long = 0L,
        var firstRxLogged: Boolean = false,
        var badPtLogged: Boolean = false,
        var recvJob: Job? = null
    )

    fun prepareLegPort(callId: String): Int {
        legs[callId]?.let { existing ->
            return existing.socket.localPort
        }
        val socket = DatagramSocket(0).apply { soTimeout = 400 }
        legs[callId] = RtpLeg(callId = callId, socket = socket)
        return socket.localPort
    }

    fun startOrUpdateLeg(
        callId: String,
        remoteIp: String,
        remotePort: Int,
        codec: AudioCodec,
        payloadType: Int,
        isHeld: Boolean,
        speakerOn: Boolean
    ) {
        val existing = legs[callId]
        val socket = existing?.socket ?: DatagramSocket(0).apply { soTimeout = 400 }
        val resolvedAddr = runCatching { InetAddress.getByName(remoteIp) }.getOrNull()

        val opus = if (codec == AudioCodec.OPUS) {
            (existing?.opusCodec ?: OpusStreamCodec()).takeIf { it.start() }
        } else {
            existing?.opusCodec?.stop()
            null
        }
        val prevCodec = existing?.codec
        val prevPt = existing?.payloadType
        val effectiveCodec = if (codec == AudioCodec.OPUS && opus == null) AudioCodec.PCMU else codec
        val effectivePt = if (codec == AudioCodec.OPUS && opus == null) AudioCodec.PCMU.payloadType else payloadType

        val leg = existing?.apply {
            this.remoteAddress = resolvedAddr
            this.remotePort = remotePort
            this.codec = effectiveCodec
            this.payloadType = effectivePt
            this.isHeld = isHeld
        } ?: RtpLeg(
            callId = callId,
            socket = socket,
            remoteAddress = resolvedAddr,
            remotePort = remotePort,
            codec = effectiveCodec,
            payloadType = effectivePt,
            isHeld = isHeld,
            opusCodec = opus
        )
        legs[callId] = leg

        if (prevCodec != effectiveCodec || prevPt != effectivePt) {
            if (codec != effectiveCodec) {
                diagnosticLogger?.invoke("Audio: Opus requested but not usable on this device, falling back to PCMU")
            }
            diagnosticLogger?.invoke(
                "Audio: negotiated codec ${effectiveCodec.label} PT=$effectivePt (${effectiveCodec.rtpmap}), ptime=20ms, " +
                    "remote media ${remoteIp}:${remotePort}"
            )
        }

        if (leg.recvJob == null) {
            startLegReceiveLoop(leg)
        }
        ensureHardwareAudioStarted(speakerOn)
    }

    fun setLegHeld(callId: String, held: Boolean) {
        legs[callId]?.isHeld = held
    }

    fun setConferenceMode(enabled: Boolean) {
        isConferenceMode = enabled
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
    }

    fun setSpeakerphone(enabled: Boolean) {
        setAudioRoute(if (enabled) AudioOutputRoute.SPEAKER else AudioOutputRoute.EARPIECE)
    }

    @Suppress("DEPRECATION")
    fun setAudioRoute(route: AudioOutputRoute) {
        runCatching {
            refreshAudioRoutes(autoRouteBluetoothIfConnected = false)
            if (route == AudioOutputRoute.BLUETOOTH && !_audioRouteState.value.isBluetoothAvailable) {
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (route) {
                    AudioOutputRoute.BLUETOOTH -> {
                        val btDev = findCommunicationBluetoothDevice()
                        if (btDev != null) {
                            audioManager.setCommunicationDevice(btDev)
                        }
                    }
                    AudioOutputRoute.SPEAKER -> {
                        val spk = audioManager.availableCommunicationDevices
                            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        if (spk != null) {
                            audioManager.setCommunicationDevice(spk)
                        } else {
                            audioManager.isSpeakerphoneOn = true
                        }
                    }
                    AudioOutputRoute.EARPIECE -> {
                        val ear = audioManager.availableCommunicationDevices
                            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                        if (ear != null) {
                            audioManager.setCommunicationDevice(ear)
                        } else {
                            audioManager.clearCommunicationDevice()
                        }
                    }
                }
            } else {
                when (route) {
                    AudioOutputRoute.BLUETOOTH -> {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                    AudioOutputRoute.SPEAKER -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = true
                    }
                    AudioOutputRoute.EARPIECE -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                }
            }
            _audioRouteState.value = _audioRouteState.value.copy(activeRoute = route)
        }
    }

    fun refreshAudioRoutes(autoRouteBluetoothIfConnected: Boolean = false) {
        runCatching {
            val btDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                findCommunicationBluetoothDevice()
                    ?: audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull { isBluetoothAudioDevice(it) }
            } else {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { isBluetoothAudioDevice(it) }
            }
            val btAvailable = btDevice != null
            val btName = btDevice?.productName?.toString()?.takeIf { it.isNotBlank() }

            var nextRoute = _audioRouteState.value.activeRoute
            if (!btAvailable && nextRoute == AudioOutputRoute.BLUETOOTH) {
                nextRoute = AudioOutputRoute.EARPIECE
                if (isAudioRunning) {
                    applyHardwareRouteFallbackToEarpiece()
                }
            } else if (btAvailable && autoRouteBluetoothIfConnected && nextRoute != AudioOutputRoute.SPEAKER) {
                nextRoute = AudioOutputRoute.BLUETOOTH
            }

            _audioRouteState.value = AudioRouteState(
                activeRoute = nextRoute,
                isBluetoothAvailable = btAvailable,
                bluetoothDeviceName = btName
            )

            if (btAvailable && autoRouteBluetoothIfConnected && nextRoute == AudioOutputRoute.BLUETOOTH) {
                setAudioRoute(AudioOutputRoute.BLUETOOTH)
            }
        }
    }

    private fun applyHardwareRouteFallbackToEarpiece() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val ear = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (ear != null) audioManager.setCommunicationDevice(ear)
                else audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                run {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                }
            }
        }
    }

    private fun findCommunicationBluetoothDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return audioManager.availableCommunicationDevices.firstOrNull { device ->
            isBluetoothAudioDevice(device)
        }
    }

    private fun isBluetoothAudioDevice(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    device.type == AudioDeviceInfo.TYPE_HEARING_AID)
        }
    }

    fun startRecording(peerName: String, peerUri: String): Boolean {
        if (wavRecorder.isRecording) return true
        val ok = wavRecorder.start(peerName, peerUri)
        _isRecording.value = ok
        if (!ok) {
            diagnosticLogger?.invoke("Recording: could not start (${wavRecorder.lastError})")
        } else if (!isAudioRunning) {
            diagnosticLogger?.invoke("Recording: started but the audio loop is not running, nothing will be captured until a call is active")
        }
        if (ok) {
            _recordingSeconds.value = 0L
            recTimerJob?.cancel()
            recTimerJob = scope.launch {
                while (isActive && _isRecording.value) {
                    delay(1000)
                    _recordingSeconds.value += 1
                }
            }
        }
        return ok
    }

    fun stopRecording(): CompletedRecording? {
        recTimerJob?.cancel()
        recTimerJob = null
        val completed = wavRecorder.stop()
        _isRecording.value = false
        _recordingSeconds.value = 0L
        if (completed != null) {
            if (completed.fileSizeBytes <= 44L) {
                diagnosticLogger?.invoke("Recording: WARNING file has no audio data (0 frames were written)")
            } else {
                diagnosticLogger?.invoke("Recording: saved ${completed.fileSizeBytes} bytes, ~${completed.durationSeconds}s")
            }
            if (wavRecorder.lastError.isNotEmpty()) {
                diagnosticLogger?.invoke("Recording: last error was ${wavRecorder.lastError}")
            }
            if (completed.fileSizeBytes > 44L) {
                scope.launch(Dispatchers.IO) {
                    val msg = wavRecorder.exportToPublicStorage(java.io.File(completed.filePath))
                    diagnosticLogger?.invoke("Recording: $msg")
                }
            }
        }
        return completed
    }

    fun removeLeg(callId: String) {
        val leg = legs.remove(callId) ?: return
        leg.recvJob?.cancel()
        leg.opusCodec?.stop()
        runCatching { leg.socket.close() }
        publishStats()

        if (legs.isEmpty()) {
            stopAllAudio()
        }
    }

    fun stopAllAudio() {
        isAudioRunning = false
        isConferenceMode = false
        audioLoopJob?.cancel()
        audioLoopJob = null
        audioDispatcher?.close()
        audioDispatcher = null
        releaseCallLocks()
        speakerThread?.interrupt()
        speakerThread = null
        speakerQueue.clear()

        legs.values.forEach { leg ->
            leg.recvJob?.cancel()
            leg.opusCodec?.stop()
            runCatching { leg.socket.close() }
        }
        legs.clear()
        _legStats.value = emptyMap()

        effectsManager.release()
        _effectsStatus.value = AudioEffectsStatus()

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        runCatching { toneGenerator?.release() }
        toneGenerator = null

        restoreAudioSession()
        AudioLevels.reset()
    }

    fun sendDtmf(digit: Char) {
        val code = when (digit.uppercaseChar()) {
            in '0'..'9' -> digit - '0'
            '*' -> 10
            '#' -> 11
            'A' -> 12
            'B' -> 13
            'C' -> 14
            'D' -> 15
            else -> return
        }
        playLocalDtmfTone(digit)
        val activeLegs = legs.values.filter { !it.isHeld && it.remoteAddress != null && it.remotePort > 0 }
        if (activeLegs.isEmpty()) return

        scope.launch {
            activeLegs.forEach { leg ->
                val addr = leg.remoteAddress ?: return@forEach
                val eventTs = leg.rtpTimestamp
                val packets = listOf(
                    Triple(true, false, 160),
                    Triple(false, false, 320),
                    Triple(false, true, 480)
                )
                for ((marker, isEnd, duration) in packets) {
                    val payload = ByteArray(4)
                    payload[0] = code.toByte()
                    payload[1] = if (isEnd) 0x8A.toByte() else 0x0A.toByte()
                    payload[2] = ((duration shr 8) and 0xFF).toByte()
                    payload[3] = (duration and 0xFF).toByte()
                    val rtpPacket = buildRtpPacket(
                        payloadType = 101,
                        marker = marker,
                        seq = leg.sequenceNumber++ and 0xFFFF,
                        timestamp = eventTs,
                        ssrc = leg.ssrc,
                        payload = payload,
                        payloadLen = 4
                    )
                    runCatching {
                        leg.socket.send(DatagramPacket(rtpPacket, rtpPacket.size, addr, leg.remotePort))
                    }
                    delay(20)
                }
            }
        }
    }

    fun playLocalDtmfTone(digit: Char) {
        val toneType = when (digit.uppercaseChar()) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        runCatching {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_DTMF, 55).also {
                toneGenerator = it
            }
            tg.startTone(toneType, 110)
        }
    }

    /** Keeps the CPU awake and Wi-Fi out of power-save mode for the duration of a call (released in stopAllAudio). */
    @Suppress("DEPRECATION")
    private fun acquireCallLocks() {
        runCatching {
            if (callWakeLock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                callWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RMCaller:call")
                    .apply { setReferenceCounted(false) }
            }
            callWakeLock?.let { if (!it.isHeld) it.acquire(4 * 60 * 60 * 1000L) }
        }
        runCatching {
            if (callWifiLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                callWifiLock = wm.createWifiLock(mode, "RMCaller:call").apply { setReferenceCounted(false) }
            }
            callWifiLock?.let { if (!it.isHeld) it.acquire() }
        }
    }

    private fun releaseCallLocks() {
        runCatching { callWakeLock?.let { if (it.isHeld) it.release() } }
        runCatching { callWifiLock?.let { if (it.isHeld) it.release() } }
    }

    private fun createRecorder(rate: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val bufBytes = maxOf(minBuf, (rate / 50) * 2 * 4) // at least 4 frames (80 ms) of headroom
        return runCatching {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                _effectsStatus.value = effectsManager.attachToSession(rec.audioSessionId)
                rec.startRecording()
                audioRecord = rec
                rec
            } else {
                rec.release()
                null
            }
        }.getOrNull()
    }

    private fun createTrack(rate: Int): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val bufBytes = maxOf(minBuf, (rate / 10) * 2) // at least 100 ms
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build().also {
                    it.play()
                    audioTrack = it
                }
        }.getOrNull()
    }

    private fun ensureHardwareAudioStarted(speakerOn: Boolean) {
        if (isAudioRunning) {
            if (_audioRouteState.value.activeRoute != AudioOutputRoute.BLUETOOTH) {
                setSpeakerphone(speakerOn)
            }
            return
        }
        isAudioRunning = true
        acquireCallLocks()
        configureAudioSession(speakerOn)

        // Dedicated high-priority thread so the 20 ms audio deadline is not missed under CPU load.
        val dispatcher = Executors.newSingleThreadExecutor { r ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                r.run()
            }, "rtp-audio")
        }.asCoroutineDispatcher()
        audioDispatcher = dispatcher

        audioLoopJob = scope.launch(dispatcher) {
            val frameSamples = 160 // 20 ms @ 8 kHz (codec domain)

            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            var captureRate = IO_RATE_HZ
            var recorderTmp = if (hasMic) createRecorder(captureRate) else null
            if (recorderTmp == null && hasMic && captureRate != 8000) {
                captureRate = 8000
                recorderTmp = createRecorder(captureRate)
            }
            var recorder: AudioRecord? = recorderTmp

            var playRate = IO_RATE_HZ
            var trackTmp = createTrack(playRate)
            if (trackTmp == null && playRate != 8000) {
                playRate = 8000
                trackTmp = createTrack(playRate)
            }
            val track: AudioTrack? = trackTmp

            val down = if (captureRate == 16000) FirDecimator2() else null
            val up = if (playRate == 16000) FirInterpolator2() else null
            val micRaw = ShortArray(frameSamples * captureRate / 8000)
            val playBuf = ShortArray(frameSamples * playRate / 8000)
            ioRateHz = captureRate
            diagnosticLogger?.invoke(
                "Audio I/O: capture=${if (recorder != null) "${captureRate}Hz" else "none"}, playback=${if (track != null) "${playRate}Hz" else "none"}, " +
                    "source=VOICE_COMMUNICATION, mode=IN_COMMUNICATION, route=${_audioRouteState.value.activeRoute}. " +
                    _effectsStatus.value.report
            )
            val txProcessor = TxVoiceProcessor()
            diagnosticLogger?.invoke("Audio: TX leveler + RX hiss gate enabled")

            val micBuffer = ShortArray(frameSamples)
            val silence = ShortArray(frameSamples)
            var firstTx = true
            var lastMicReopenAt = 0L
            var nextTickMs = System.currentTimeMillis()
            var statsTick = 0
            var lateLoops = 0
            var maxLoopMs = 0L
            var lastLoopLogAt = System.currentTimeMillis()

            speakerQueue.clear()
            if (track != null && USE_SPEAKER_THREAD) {
                // ~40 ms of silence as a cushion: a single late loop iteration no longer starves the speaker.
                val lead = ShortArray(playBuf.size)
                repeat(2) { runCatching { track.write(lead, 0, lead.size) } }
                val writer = Thread({
                    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                    try {
                        while (!Thread.currentThread().isInterrupted && isAudioRunning) {
                            val frame = speakerQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                            track.write(frame, 0, frame.size)
                        }
                    } catch (_: InterruptedException) {
                    } catch (_: Throwable) {
                    }
                }, "rtp-speaker")
                writer.isDaemon = true
                speakerThread = writer
                writer.start()
            }

            if (track != null && !USE_SPEAKER_THREAD) {
                // ~40 ms of silence as a cushion so one late loop iteration does not starve the speaker.
                val lead = ShortArray(playBuf.size)
                repeat(2) { runCatching { track.write(lead, 0, lead.size) } }
            }

            while (isActive && isAudioRunning) {
                val frameStart = System.currentTimeMillis()
                val activeLegs = legs.values.filter { !it.isHeld && it.remoteAddress != null && it.remotePort > 0 }

                val nearPcm = if (recorder != null && !isMuted && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    nextTickMs = System.currentTimeMillis() // microphone-paced again
                    val read = recorder.read(micRaw, 0, micRaw.size)
                    if (read > 0) {
                        if (read < micRaw.size) java.util.Arrays.fill(micRaw, read, micRaw.size, 0.toShort())
                        if (down != null) down.process(micRaw, micBuffer) else System.arraycopy(micRaw, 0, micBuffer, 0, frameSamples)
                        txProcessor.process(micBuffer, frameSamples)
                        micBuffer
                    } else {
                        // A dead recorder must not silence the whole call: reopen it (at most every 500 ms).
                        if (read < 0 && System.currentTimeMillis() - lastMicReopenAt > 500) {
                            lastMicReopenAt = System.currentTimeMillis()
                            runCatching { recorder?.stop() }
                            runCatching { recorder?.release() }
                            audioRecord = null
                            recorder = createRecorder(captureRate)
                            diagnosticLogger?.invoke("Audio: microphone read error $read, reopened=${recorder != null}")
                        }
                        delay(10)
                        silence
                    }
                } else {
                    // Muted / no microphone: keep an exact 20 ms clock. A plain delay(20) plus the processing time made every
                    // frame slightly longer than 20 ms, so the call sent fewer packets than expected and the jitter
                    // buffer kept overflowing: audible as constant stuttering in both directions (worst in conferences).
                    nextTickMs += 20L
                    val wait = nextTickMs - System.currentTimeMillis()
                    if (wait > 0L) delay(wait) else if (wait < -100L) nextTickMs = System.currentTimeMillis()
                    silence
                }
                if (isMuted) AudioLevels.postMicSilence() else AudioLevels.postMic(nearPcm, frameSamples)

                // Mix far-end audio for speaker playback (and call recording)
                val farMix = ShortArray(frameSamples)
                val now = System.currentTimeMillis()
                val farFrames = HashMap<String, ShortArray>()
                for (leg in activeLegs) {
                    leg.jitter.pop(frameSamples, now, leg.jitterMs)?.let { frame ->
                        leg.hissGate.process(frame, frame.size)
                        farFrames[leg.callId] = frame
                    }
                }
                for (leg in activeLegs) {
                    val far = farFrames[leg.callId]
                    if (far != null) {
                        for (i in 0 until minOf(frameSamples, far.size)) {
                            farMix[i] = (farMix[i].toInt() + far[i].toInt())
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                .toShort()
                        }
                    }
                }
                AudioLevels.postSpeaker(farMix, frameSamples)
                if (activeLegs.isNotEmpty() && track != null) {
                    val out = if (up != null) {
                        up.process(farMix, playBuf)
                        playBuf.copyOf()
                    } else {
                        farMix
                    }
                    if (USE_SPEAKER_THREAD) {
                        if (!speakerQueue.offer(out)) {
                            speakerQueue.poll() // the live edge wins over stale audio
                            droppedSpeakerFrames++
                            speakerQueue.offer(out)
                        }
                    } else {
                        track.write(out, 0, out.size)
                    }
                }

                if (wavRecorder.isRecording) {
                    wavRecorder.writeMixedFrame(nearPcm, farMix)
                }

                // Transmit to each un-held leg (if conference mode, mix other legs' audio + near mic)
                for (leg in activeLegs) {
                    val txPcm = if (isConferenceMode && activeLegs.size > 1) {
                        val mixed = ShortArray(frameSamples) { idx -> nearPcm[idx] }
                        for (other in activeLegs) {
                            val otherFar = farFrames[other.callId]
                            if (other.callId != leg.callId && otherFar != null) {
                                for (i in 0 until minOf(frameSamples, otherFar.size)) {
                                    mixed[i] = (mixed[i].toInt() + otherFar[i].toInt())
                                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                        .toShort()
                                }
                            }
                        }
                        mixed
                    } else {
                        nearPcm
                    }

                    val encoded: ByteArray? = when (leg.codec) {
                        AudioCodec.OPUS -> leg.opusCodec?.encode8kToOpus(txPcm, frameSamples)
                        AudioCodec.PCMU, AudioCodec.PCMA -> G711Codec.encode(txPcm, frameSamples, leg.codec)
                    }
                    if (encoded == null) {
                        // Never send PCMU bytes under an Opus payload type; skip this frame instead.
                        leg.rtpTimestamp = (leg.rtpTimestamp + 960) and 0xFFFFFFFFL
                        continue
                    }
                    val packet = buildRtpPacket(
                        payloadType = leg.payloadType,
                        marker = firstTx,
                        seq = leg.sequenceNumber++ and 0xFFFF,
                        timestamp = leg.rtpTimestamp,
                        ssrc = leg.ssrc,
                        payload = encoded,
                        payloadLen = encoded.size
                    )
                    leg.rtpTimestamp = (leg.rtpTimestamp + if (leg.codec == AudioCodec.OPUS) 960 else frameSamples) and 0xFFFFFFFFL
                    val addr = leg.remoteAddress
                    if (addr != null) {
                        runCatching {
                            leg.socket.send(DatagramPacket(packet, packet.size, addr, leg.remotePort))
                            leg.packetsSent += 1
                        }
                    }
                }
                firstTx = false
                // Publishing the stats every 20 ms re-created the call list and recomposed the UI 50x per second,
                // which steals CPU from the audio thread. Twice a second is plenty.
                if (++statsTick >= 25) {
                    statsTick = 0
                    publishStats()
                }

                val elapsed = System.currentTimeMillis() - frameStart
                if (elapsed > 35L) lateLoops++
                if (elapsed > maxLoopMs) maxLoopMs = elapsed
                val nowLog = System.currentTimeMillis()
                if (nowLog - lastLoopLogAt >= 10_000L) {
                    lastLoopLogAt = nowLog
                    if (activeLegs.isNotEmpty()) {
                        diagnosticLogger?.invoke(
                            "Audio loop: late(>35ms)=$lateLoops max=${maxLoopMs}ms speaker-drops=$droppedSpeakerFrames"
                        )
                    }
                    lateLoops = 0
                    maxLoopMs = 0L
                }
                if (recorder == null || isMuted) {
                    // already delayed
                } else if (elapsed < 18) {
                    delay(18 - elapsed)
                }
            }
        }
    }

    private fun startLegReceiveLoop(leg: RtpLeg) {
        leg.recvJob?.cancel()
        leg.recvJob = scope.launch {
            val buf = ByteArray(1500)
            // Incoming audio must not wait behind UI work: packets handled late become gaps in the speech.
            val previousPriority = runCatching { Process.getThreadPriority(Process.myTid()) }
                .getOrDefault(Process.THREAD_PRIORITY_DEFAULT)
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            try {
                while (isActive && !leg.socket.isClosed) {
                    runCatching {
                        val packet = DatagramPacket(buf, buf.size)
                        leg.socket.receive(packet)
                        if (packet.length > 12 && !leg.isHeld) {
                            val version = (buf[0].toInt() ushr 6) and 0x03
                            if (version == 2) {
                                val cc = buf[0].toInt() and 0x0F
                                val pt = buf[1].toInt() and 0x7F
                                val headerSize = 12 + cc * 4
                                if (packet.length > headerSize && pt != 101) {
                                    val decoded = when {
                                        pt == 0 -> G711Codec.decode(buf, headerSize, packet.length - headerSize, AudioCodec.PCMU)
                                        pt == 8 -> G711Codec.decode(buf, headerSize, packet.length - headerSize, AudioCodec.PCMA)
                                        leg.codec == AudioCodec.OPUS && pt == leg.payloadType -> {
                                            leg.opusCodec?.decodeOpusTo8k(buf, headerSize, packet.length - headerSize)
                                        }
                                        else -> null
                                    }
                                    if (decoded != null && decoded.isNotEmpty()) {
                                        val nowRx = System.currentTimeMillis()
                                        val seq = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
                                        val ts = ((buf[4].toLong() and 0xFF) shl 24) or ((buf[5].toLong() and 0xFF) shl 16) or
                                            ((buf[6].toLong() and 0xFF) shl 8) or (buf[7].toLong() and 0xFF)
                                        if (leg.prevArrivalMs != 0L) {
                                            val clock = if (pt == 0 || pt == 8) 8000.0 else 48000.0
                                            val dArrival = (nowRx - leg.prevArrivalMs).toDouble()
                                            val dTs = (ts - leg.prevTs).toInt().toDouble() * 1000.0 / clock
                                            leg.jitterMs += (Math.abs(dArrival - dTs) - leg.jitterMs) / 16.0
                                        }
                                        leg.prevArrivalMs = nowRx
                                        leg.prevTs = ts
                                        leg.jitter.push(seq, decoded)
                                        leg.lastRxAtMs = nowRx
                                        leg.packetsReceived += 1
                                    } else if (!leg.badPtLogged && pt != leg.payloadType && pt != 0 && pt != 8) {
                                        leg.badPtLogged = true
                                        diagnosticLogger?.invoke("RTP: received payload type $pt that does not match the negotiated codec (${leg.codec.name}/${leg.payloadType}); frames are being dropped")
                                    }
                                    if (!leg.firstRxLogged) {
                                        leg.firstRxLogged = true
                                        diagnosticLogger?.invoke("RTP: first packet received from ${packet.address?.hostAddress}:${packet.port}, PT=$pt")
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                runCatching { Process.setThreadPriority(previousPriority) }
            }
        }
    }

    private fun publishStats() {
        _legStats.value = legs.mapValues { (_, leg) ->
            RtpLegStats(
                packetsSent = leg.packetsSent,
                packetsReceived = leg.packetsReceived,
                packetsLost = leg.jitter.lost,
                lateDropped = leg.jitter.late,
                underruns = leg.jitter.underruns,
                jitterMs = leg.jitterMs,
                jitterTargetMs = leg.jitter.targetMs,
                codecName = "${leg.codec.name}/${leg.payloadType}",
                ioRateHz = ioRateHz,
                deviceUnderruns = droppedSpeakerFrames +
                    (runCatching { audioTrack?.underrunCount?.toLong() }.getOrNull() ?: 0L)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun configureAudioSession(speakerOn: Boolean) {
        runCatching {
            previousAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            requestCallAudioFocus()
            refreshAudioRoutes(autoRouteBluetoothIfConnected = false)
            val initialRoute = when {
                _audioRouteState.value.isBluetoothAvailable && !speakerOn -> AudioOutputRoute.BLUETOOTH
                speakerOn -> AudioOutputRoute.SPEAKER
                else -> AudioOutputRoute.EARPIECE
            }
            setAudioRoute(initialRoute)
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioSession() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = previousAudioMode
            _audioRouteState.value = _audioRouteState.value.copy(activeRoute = AudioOutputRoute.EARPIECE)
        }
        abandonCallAudioFocus()
    }

    @Suppress("DEPRECATION")
    private fun requestCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { }
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                audioManager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                audioManager.abandonAudioFocus(null)
            }
        }
    }

    private fun buildRtpPacket(
        payloadType: Int,
        marker: Boolean,
        seq: Int,
        timestamp: Long,
        ssrc: Int,
        payload: ByteArray,
        payloadLen: Int
    ): ByteArray {
        val bb = ByteBuffer.allocate(12 + payloadLen)
        bb.put(0x80.toByte())
        val ptByte = (if (marker) 0x80 else 0x00) or (payloadType and 0x7F)
        bb.put(ptByte.toByte())
        bb.putShort(seq.toShort())
        bb.putInt(timestamp.toInt())
        bb.putInt(ssrc)
        bb.put(payload, 0, payloadLen)
        return bb.array()
    }
}

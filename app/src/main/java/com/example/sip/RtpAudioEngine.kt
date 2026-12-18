package com.example.sip

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlin.concurrent.Volatile

data class RtpLegStats(
    val packetsSent: Long = 0L,
    val packetsReceived: Long = 0L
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

    /** Collects incoming audio and hands it out in steady 20 ms frames, so network jitter doesn't cause repeats or gaps. */
    private class JitterBuffer {
        private val lock = Any()
        private var data = ShortArray(0)
        private var primed = false

        fun push(frame: ShortArray) = synchronized(lock) {
            data += frame
            if (data.size > MAX_SAMPLES) data = data.copyOfRange(data.size - MAX_SAMPLES, data.size)
        }

        fun pop(n: Int): ShortArray? = synchronized(lock) {
            if (!primed) {
                if (data.size < PRIME_SAMPLES) return@synchronized null
                primed = true
            }
            if (data.size < n) {
                primed = false
                return@synchronized null
            }
            val out = data.copyOf(n)
            data = data.copyOfRange(n, data.size)
            out
        }

        private companion object {
            const val PRIME_SAMPLES = 480  // wait for 60 ms before playing
            const val MAX_SAMPLES = 1600   // never hold more than 200 ms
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
        @Volatile var lastRxAtMs: Long = 0L,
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

    private fun ensureHardwareAudioStarted(speakerOn: Boolean) {
        if (isAudioRunning) {
            if (_audioRouteState.value.activeRoute != AudioOutputRoute.BLUETOOTH) {
                setSpeakerphone(speakerOn)
            }
            return
        }
        isAudioRunning = true
        configureAudioSession(speakerOn)

        audioLoopJob = scope.launch {
            val sampleRate = 8000
            val frameSamples = 160

            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            val minRecBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(frameSamples * 4)

            val recorder = if (hasMic) {
                runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minRecBuf
                    ).also { rec ->
                        if (rec.state == AudioRecord.STATE_INITIALIZED) {
                            _effectsStatus.value = effectsManager.attachToSession(rec.audioSessionId)
                            rec.startRecording()
                            audioRecord = rec
                        } else {
                            rec.release()
                        }
                    }
                }.getOrNull()
            } else null

            val minPlayBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(320 * 4)

            val track = runCatching {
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
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minPlayBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build().also {
                        it.play()
                        audioTrack = it
                    }
            }.getOrNull()

            val micBuffer = ShortArray(frameSamples)
            val silence = ShortArray(frameSamples)
            var firstTx = true

            while (isActive && isAudioRunning) {
                val frameStart = System.currentTimeMillis()
                val activeLegs = legs.values.filter { !it.isHeld && it.remoteAddress != null && it.remotePort > 0 }

                val nearPcm = if (recorder != null && !isMuted && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = recorder.read(micBuffer, 0, frameSamples)
                    if (read > 0) micBuffer else silence
                } else {
                    delay(20)
                    silence
                }

                // Mix far-end audio for speaker playback (and call recording)
                val farMix = ShortArray(frameSamples)
                val now = System.currentTimeMillis()
                val farFrames = HashMap<String, ShortArray>()
                for (leg in activeLegs) {
                    leg.jitter.pop(frameSamples)?.let { farFrames[leg.callId] = it }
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
                if (activeLegs.isNotEmpty()) {
                    track?.write(farMix, 0, frameSamples)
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
                publishStats()

                val elapsed = System.currentTimeMillis() - frameStart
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
                                    leg.jitter.push(decoded)
                                    leg.lastRxAtMs = System.currentTimeMillis()
                                    leg.packetsReceived += 1
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun publishStats() {
        _legStats.value = legs.mapValues { (_, leg) ->
            RtpLegStats(packetsSent = leg.packetsSent, packetsReceived = leg.packetsReceived)
        }
    }

    @Suppress("DEPRECATION")
    private fun configureAudioSession(speakerOn: Boolean) {
        runCatching {
            previousAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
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

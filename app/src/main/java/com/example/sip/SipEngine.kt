package com.example.sip

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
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
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSocketFactory

class SipEngine(
    context: Context,
    private val onCallCompleted: (CompletedCallRecord) -> Unit,
    private val onRecordingCompleted: (CompletedRecording) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val rtpEngine = RtpAudioEngine(context)

    private val _registrationStatus = MutableStateFlow(SipRegistrationStatus())
    val registrationStatus: StateFlow<SipRegistrationStatus> = _registrationStatus.asStateFlow()

    private val _calls = MutableStateFlow<List<ActiveCallState>>(emptyList())
    val calls: StateFlow<List<ActiveCallState>> = _calls.asStateFlow()

    private val _isConferenceMode = MutableStateFlow(false)
    val isConferenceMode: StateFlow<Boolean> = _isConferenceMode.asStateFlow()

    private val _sipLogs = MutableStateFlow<List<SipLogEntry>>(emptyList())
    val sipLogs: StateFlow<List<SipLogEntry>> = _sipLogs.asStateFlow()

    val isRecording: StateFlow<Boolean> = rtpEngine.isRecording
    val recordingSeconds: StateFlow<Long> = rtpEngine.recordingSeconds
    val audioRouteState: StateFlow<AudioRouteState> = rtpEngine.audioRouteState

    private val logIdGen = AtomicLong(1L)
    private val cseqGen = AtomicInteger(1)

    private var activeAccount: SipAccountConfig? = null
    private var udpSocket: DatagramSocket? = null
    private var tcpSocket: Socket? = null
    private var tcpOut: OutputStream? = null

    private var readerJob: Job? = null
    private var refreshJob: Job? = null
    private var callTimerJob: Job? = null
    private var statsSyncJob: Job? = null
    private var ringbackTone: ToneGenerator? = null

    private var localIp: String = "127.0.0.1"
    private var localPort: Int = 5060
    private var regCallId: String = ""
    private var regFromTag: String = ""
    private var regAuthAttempted: Boolean = false
    private var unregisteringAuthAttempted: Boolean = false
    private var globalSpeakerOn: Boolean = false
    private var globalMuted: Boolean = false

    private val dialogs = ConcurrentHashMap<String, CallDialog>()

    private data class CallDialog(
        val callId: String,
        val peerUri: String,
        val peerDisplayName: String,
        val direction: CallDirection,
        val fromHeader: String,
        var toHeader: String,
        val fromTag: String,
        var toTag: String?,
        var inviteBranch: String,
        var inviteCseq: Int,
        var remoteContactUri: String,
        var routeHeaders: List<String> = emptyList(),
        var remoteSdp: RemoteSdp? = null,
        var incomingInvite: SipMessage? = null,
        var localRtpPort: Int = 0,
        var inviteAuthAttempted: Boolean = false,
        var connectedAtMs: Long? = null,
        val startedAtMs: Long = System.currentTimeMillis()
    )

    private val lastRtpStatsLogAt = HashMap<String, Long>()

    init {
        rtpEngine.diagnosticLogger = { msg -> appendLog("SYS", msg, "") }
        statsSyncJob = scope.launch {
            rtpEngine.legStats.collect { statsMap ->
                val nowMs = System.currentTimeMillis()
                for ((id, st) in statsMap) {
                    if (st.packetsSent > 0 && nowMs - (lastRtpStatsLogAt[id] ?: 0L) >= 10_000L) {
                        lastRtpStatsLogAt[id] = nowMs
                        val total = st.packetsReceived + st.packetsLost
                        val lossPct = if (total > 0) st.packetsLost * 100.0 / total else 0.0
                        appendLog(
                            "SYS",
                            "RTP ${st.codecName}: tx=${st.packetsSent} rx=${st.packetsReceived} " +
                                "lost=${st.packetsLost} (${"%.1f".format(lossPct)}%) late=${st.lateDropped} " +
                                "jitter=${"%.1f".format(st.jitterMs)}ms underruns=${st.underruns} " +
                                "buf=${st.jitterTargetMs}ms io=${st.ioRateHz}Hz spk-underruns=${st.deviceUnderruns}",
                            ""
                        )
                    }
                }
                val effects = rtpEngine.effectsStatus.value
                val recording = rtpEngine.isRecording.value
                val recSec = rtpEngine.recordingSeconds.value
                _calls.value = _calls.value.map { call ->
                    val s = statsMap[call.callId]
                    call.copy(
                        packetsSent = s?.packetsSent ?: call.packetsSent,
                        packetsReceived = s?.packetsReceived ?: call.packetsReceived,
                        echoCancellationActive = effects.aecActive,
                        noiseSuppressionActive = effects.nsActive,
                        isRecording = recording,
                        recordingSeconds = recSec,
                        isInConference = _isConferenceMode.value
                    )
                }
            }
        }
    }

    fun register(account: SipAccountConfig) {
        scope.launch {
            stopTransportInternal()
            activeAccount = account
            regAuthAttempted = false
            unregisteringAuthAttempted = false
            cseqGen.set(1)

            _registrationStatus.value = SipRegistrationStatus(
                accountId = account.id,
                accountLabel = account.label,
                sipAor = account.sipAor,
                state = RegistrationState.REGISTERING,
                message = "Connecting ${account.domain}:${account.port} (${account.transport.label})..."
            )

            val resolvedIp = discoverLocalIp()
            var advertisedIp = resolvedIp

            try {
                val (targetHost, targetPort) = parseTargetHostPort(account)
                when (account.transport) {
                    SipTransport.UDP -> {
                        val sock = DatagramSocket().apply { soTimeout = 0 }
                        udpSocket = sock
                        val advertisedPort = sock.localPort

                        if (account.stunServer.isNotBlank()) {
                            val parts = account.stunServer.split(":")
                            val stunHost = parts[0].trim()
                            val stunPort = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 3478
                            val mapped = StunClient.discoverMappedAddress(stunHost, stunPort)
                            if (mapped != null) {
                                advertisedIp = mapped.first
                                appendLog("SYS", "STUN mapped endpoint: ${mapped.first}:${mapped.second}", "STUN $stunHost:$stunPort")
                                _registrationStatus.value = _registrationStatus.value.copy(
                                    mappedEndpoint = "${mapped.first}:${mapped.second}"
                                )
                            }
                        }
                        localIp = advertisedIp
                        localPort = advertisedPort
                        startUdpReader(sock)
                    }
                    SipTransport.TCP, SipTransport.TLS -> {
                        val sock = if (account.transport == SipTransport.TLS) {
                            SSLSocketFactory.getDefault().createSocket()
                        } else {
                            Socket()
                        }
                        sock.connect(InetSocketAddress(targetHost, targetPort), 6000)
                        tcpSocket = sock
                        tcpOut = sock.getOutputStream()
                        localIp = sock.localAddress?.hostAddress ?: resolvedIp
                        localPort = sock.localPort
                        startTcpReader(sock)
                    }
                }

                regCallId = SipProtocol.newCallId(localIp)
                regFromTag = SipProtocol.newTag()
                sendRegisterMessage(account, account.registerExpirySec, authHeader = null)
                startRefreshAndKeepaliveLoop(account)
            } catch (e: Exception) {
                appendLog("SYS", "Registration failed: ${e.message}", e.stackTraceToString())
                _registrationStatus.value = _registrationStatus.value.copy(
                    state = RegistrationState.ERROR,
                    message = e.message ?: "Unable to connect to ${account.domain}:${account.port}"
                )
            }
        }
    }

    fun unregister() {
        scope.launch {
            val account = activeAccount
            if (account == null || _registrationStatus.value.state == RegistrationState.OFFLINE) {
                stopTransportInternal()
                _registrationStatus.value = SipRegistrationStatus(state = RegistrationState.OFFLINE, message = "Offline")
                return@launch
            }
            unregisteringAuthAttempted = false
            _registrationStatus.value = _registrationStatus.value.copy(
                state = RegistrationState.UNREGISTERING,
                message = "Disconnecting..."
            )
            runCatching {
                sendRegisterMessage(account, expires = 0, authHeader = null)
                delay(500)
            }
            stopTransportInternal()
            activeAccount = null
            _registrationStatus.value = SipRegistrationStatus(
                accountId = account.id,
                accountLabel = account.label,
                sipAor = account.sipAor,
                state = RegistrationState.OFFLINE,
                message = "Disconnected"
            )
        }
    }

    fun makeCall(dialInput: String) {
        val account = activeAccount
        if (account == null || _registrationStatus.value.state != RegistrationState.REGISTERED) {
            appendLog("SYS", "Cannot place call: No registered SIP line.", "")
            return
        }

        scope.launch {
            // Put any currently active call on hold before adding a new call
            if (!_isConferenceMode.value) {
                _calls.value.filter { it.phase == CallPhase.ACTIVE }.forEach { active ->
                    setHoldInternal(active.callId, hold = true)
                }
            }

            val targetUri = SipProtocol.normalizeTargetUri(dialInput, account.domain)
            val displayName = dialInput.trim().removePrefix("sip:").substringBefore('@').ifBlank { targetUri }
            val callId = SipProtocol.newCallId(localIp)
            val fromTag = SipProtocol.newTag()
            val branch = SipProtocol.newBranch()
            val cseq = cseqGen.getAndIncrement()
            val rtpPort = rtpEngine.prepareLegPort(callId)
            val sdp = SipProtocol.buildSdp(
                localIp = localIp,
                rtpPort = rtpPort,
                preferredCodec = account.preferredCodec,
                includeOpus = OpusCodecAvailability.isSupported
            )

            val aor = "sip:${account.username}@${account.domain}"
            val display = if (account.label.isNotBlank()) "\"${account.label}\" " else ""
            val fromHeader = "$display<$aor>;tag=$fromTag"

            dialogs[callId] = CallDialog(
                callId = callId,
                peerUri = targetUri,
                peerDisplayName = displayName,
                direction = CallDirection.OUTGOING,
                fromHeader = fromHeader,
                toHeader = "<$targetUri>",
                fromTag = fromTag,
                toTag = null,
                inviteBranch = branch,
                inviteCseq = cseq,
                remoteContactUri = targetUri,
                localRtpPort = rtpPort
            )

            val newCall = ActiveCallState(
                callId = callId,
                peerUri = targetUri,
                peerDisplayName = displayName,
                direction = CallDirection.OUTGOING,
                phase = CallPhase.OUTGOING_DIALING,
                codec = account.preferredCodec,
                transport = account.transport,
                isMuted = globalMuted,
                isSpeakerOn = globalSpeakerOn,
                isInConference = _isConferenceMode.value,
                isRecording = rtpEngine.isRecording.value,
                statusNote = "Dialing $targetUri..."
            )
            _calls.value = _calls.value + newCall

            val inviteMsg = SipProtocol.buildInvite(
                account = account,
                targetUri = targetUri,
                localIp = localIp,
                localPort = localPort,
                callId = callId,
                cseq = cseq,
                fromTag = fromTag,
                branch = branch,
                sdpBody = sdp
            )
            sendRawSip(inviteMsg, "INVITE $targetUri")
        }
    }

    fun answerIncomingCall(callId: String) {
        val account = activeAccount ?: return
        val dialog = dialogs[callId] ?: return
        val invite = dialog.incomingInvite ?: return

        scope.launch {
            stopRingback()
            if (!_isConferenceMode.value) {
                _calls.value.filter { it.callId != callId && it.phase == CallPhase.ACTIVE }.forEach { active ->
                    setHoldInternal(active.callId, hold = true)
                }
            }

            val rtpPort = rtpEngine.prepareLegPort(callId)
            dialog.localRtpPort = rtpPort
            val negotiatedCodec = dialog.remoteSdp?.codec ?: account.preferredCodec
            val sdpAnswer = SipProtocol.buildSdp(
                localIp = localIp,
                rtpPort = rtpPort,
                preferredCodec = negotiatedCodec,
                includeOpus = OpusCodecAvailability.isSupported,
                onlyCodec = if (dialog.remoteSdp != null) negotiatedCodec else null,
                onlyPayloadType = dialog.remoteSdp?.negotiatedPayloadType
            )
            val toTag = dialog.toTag ?: SipProtocol.newTag().also { dialog.toTag = it }

            val okResponse = SipProtocol.buildResponse(
                request = invite,
                statusCode = 200,
                reasonPhrase = "OK",
                localIp = localIp,
                localPort = localPort,
                localUsername = account.username,
                transport = account.transport,
                toTag = toTag,
                sdpBody = sdpAnswer
            )
            sendRawSip(okResponse, "200 OK (Answer)")

            dialog.connectedAtMs = System.currentTimeMillis()
            updateCallState(callId) {
                it.copy(
                    phase = CallPhase.ACTIVE,
                    isHeld = false,
                    codec = negotiatedCodec,
                    statusNote = "Connected"
                )
            }
            ensureCallTimerRunning()

            dialog.remoteSdp?.let { remote ->
                rtpEngine.startOrUpdateLeg(
                    callId = callId,
                    remoteIp = remote.mediaIp,
                    remotePort = remote.mediaPort,
                    codec = negotiatedCodec,
                    payloadType = remote.negotiatedPayloadType,
                    isHeld = false,
                    speakerOn = globalSpeakerOn
                )
            }
        }
    }

    fun declineIncomingCall(callId: String) {
        val account = activeAccount ?: return
        val dialog = dialogs[callId] ?: return
        val invite = dialog.incomingInvite ?: return
        scope.launch {
            val decline = SipProtocol.buildResponse(
                request = invite,
                statusCode = 603,
                reasonPhrase = "Decline",
                localIp = localIp,
                localPort = localPort,
                localUsername = account.username,
                transport = account.transport,
                toTag = dialog.toTag ?: SipProtocol.newTag()
            )
            sendRawSip(decline, "603 Decline")
            finishCall(callId, isMissed = false, statusCode = 603)
        }
    }

    fun endCall(callId: String) {
        val account = activeAccount
        val dialog = dialogs[callId] ?: return
        val callState = _calls.value.firstOrNull { it.callId == callId } ?: return
        appendLog("SYS", "Call ended from THIS phone (hang up / app)", "")

        scope.launch {
            updateCallState(callId) { it.copy(phase = CallPhase.ENDING, statusNote = "Ending...") }
            if (account != null) {
                when (callState.phase) {
                    CallPhase.OUTGOING_DIALING, CallPhase.OUTGOING_RINGING -> {
                        val cancelMsg = SipProtocol.buildCancel(
                            requestUri = dialog.peerUri,
                            transport = account.transport,
                            localIp = localIp,
                            localPort = localPort,
                            fromHeader = dialog.fromHeader,
                            toHeader = dialog.toHeader,
                            callId = dialog.callId,
                            cseq = dialog.inviteCseq,
                            branch = dialog.inviteBranch
                        )
                        sendRawSip(cancelMsg, "CANCEL ${dialog.peerUri}")
                    }
                    CallPhase.INCOMING_RINGING -> {
                        dialog.incomingInvite?.let { inv ->
                            val decline = SipProtocol.buildResponse(
                                request = inv,
                                statusCode = 603,
                                reasonPhrase = "Decline",
                                toTag = dialog.toTag ?: SipProtocol.newTag()
                            )
                            sendRawSip(decline, "603 Decline")
                        }
                    }
                    else -> {
                        val byeFrom = if (dialog.direction == CallDirection.OUTGOING) dialog.fromHeader else dialog.toHeader
                        val byeTo = if (dialog.direction == CallDirection.OUTGOING) dialog.toHeader else dialog.fromHeader
                        val byeMsg = SipProtocol.buildBye(
                            requestUri = dialog.remoteContactUri,
                            transport = account.transport,
                            localIp = localIp,
                            localPort = localPort,
                            fromHeader = byeFrom,
                            toHeader = byeTo,
                            callId = dialog.callId,
                            cseq = cseqGen.getAndIncrement(),
                            routeHeaders = dialog.routeHeaders
                        )
                        sendRawSip(byeMsg, "BYE ${dialog.remoteContactUri}")
                    }
                }
            }
            finishCall(callId, isMissed = false, statusCode = 200)
        }
    }

    fun endAllCalls() {
        _calls.value.map { it.callId }.forEach { endCall(it) }
    }

    fun toggleMute() {
        globalMuted = !globalMuted
        rtpEngine.setMuted(globalMuted)
        _calls.value = _calls.value.map { it.copy(isMuted = globalMuted) }
    }

    fun toggleSpeaker() {
        val currentRoute = rtpEngine.audioRouteState.value.activeRoute
        val next = if (currentRoute == AudioOutputRoute.SPEAKER) {
            AudioOutputRoute.EARPIECE
        } else {
            AudioOutputRoute.SPEAKER
        }
        setAudioRoute(next)
    }

    fun setAudioRoute(route: AudioOutputRoute) {
        globalSpeakerOn = (route == AudioOutputRoute.SPEAKER)
        rtpEngine.setAudioRoute(route)
        _calls.value = _calls.value.map { it.copy(isSpeakerOn = globalSpeakerOn) }
    }

    fun refreshAudioRoutes() {
        rtpEngine.refreshAudioRoutes(autoRouteBluetoothIfConnected = false)
    }

    fun holdActiveCallsForAddCall(): List<String> {
        if (_isConferenceMode.value) return emptyList()
        val activeIds = _calls.value
            .filter { it.phase == CallPhase.ACTIVE && !it.isHeld }
            .map { it.callId }
        if (activeIds.isNotEmpty()) {
            scope.launch {
                activeIds.forEach { setHoldInternal(it, hold = true) }
            }
        }
        return activeIds
    }

    fun resumeCallsAfterAddCancelled(callIds: List<String>) {
        if (callIds.isEmpty()) return
        scope.launch {
            if (_calls.value.size <= 1) {
                callIds.forEach { callId ->
                    val call = _calls.value.firstOrNull { it.callId == callId }
                    if (call != null && call.phase == CallPhase.ON_HOLD && call.isHeld) {
                        setHoldInternal(callId, hold = false)
                    }
                }
            }
        }
    }

    fun toggleHold(callId: String) {
        val current = _calls.value.firstOrNull { it.callId == callId } ?: return
        if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.ON_HOLD) return
        scope.launch {
            setHoldInternal(callId, hold = !current.isHeld)
        }
    }

    fun swapToCall(targetCallId: String) {
        scope.launch {
            _isConferenceMode.value = false
            rtpEngine.setConferenceMode(false)
            _calls.value = _calls.value.map { it.copy(isInConference = false) }
            _calls.value.forEach { call ->
                if (call.callId == targetCallId && call.phase == CallPhase.ON_HOLD) {
                    setHoldInternal(call.callId, hold = false)
                } else if (call.callId != targetCallId && call.phase == CallPhase.ACTIVE) {
                    setHoldInternal(call.callId, hold = true)
                }
            }
        }
    }

    fun mergeConference() {
        val mergeable = _calls.value.filter { it.phase == CallPhase.ACTIVE || it.phase == CallPhase.ON_HOLD }
        if (mergeable.size < 2) return
        scope.launch {
            _isConferenceMode.value = true
            rtpEngine.setConferenceMode(true)
            mergeable.filter { it.isHeld }.forEach { heldCall ->
                setHoldInternal(heldCall.callId, hold = false)
            }
            _calls.value = _calls.value.map { call ->
                if (call.phase == CallPhase.ACTIVE || call.phase == CallPhase.ON_HOLD) {
                    call.copy(isInConference = true)
                } else call
            }
            appendLog("SYS", "Conference bridge active (${mergeable.size} participants)", "")
        }
    }

    fun toggleRecording() {
        if (rtpEngine.isRecording.value) {
            val saved = rtpEngine.stopRecording()
            if (saved != null) {
                onRecordingCompleted(saved)
                appendLog("SYS", "Call recording saved: ${saved.fileName}", "")
            }
        } else {
            val primary = _calls.value.firstOrNull { it.phase == CallPhase.ACTIVE } ?: _calls.value.firstOrNull()
            val label = if (_isConferenceMode.value) "Conference_${_calls.value.size}way" else primary?.peerDisplayName ?: "SIP_Call"
            val uri = primary?.peerUri ?: "sip:conference"
            val started = rtpEngine.startRecording(label, uri)
            if (started) {
                appendLog("SYS", "Call recording started", "")
            }
        }
        val recNow = rtpEngine.isRecording.value
        _calls.value = _calls.value.map { it.copy(isRecording = recNow) }
    }

    fun sendDtmf(digit: Char) {
        rtpEngine.sendDtmf(digit)
        val account = activeAccount ?: return
        val targets = _calls.value.filter { it.phase == CallPhase.ACTIVE }
        scope.launch {
            targets.forEach { call ->
                val dialog = dialogs[call.callId] ?: return@forEach
                val infoFrom = if (dialog.direction == CallDirection.OUTGOING) dialog.fromHeader else dialog.toHeader
                val infoTo = if (dialog.direction == CallDirection.OUTGOING) dialog.toHeader else dialog.fromHeader
                val infoMsg = SipProtocol.buildDtmfInfo(
                    requestUri = dialog.remoteContactUri,
                    transport = account.transport,
                    localIp = localIp,
                    localPort = localPort,
                    fromHeader = infoFrom,
                    toHeader = infoTo,
                    callId = dialog.callId,
                    cseq = cseqGen.getAndIncrement(),
                    digit = digit
                )
                sendRawSip(infoMsg, "INFO DTMF '$digit'")
            }
        }
    }

    fun clearLogs() {
        _sipLogs.value = emptyList()
    }

    private fun setHoldInternal(callId: String, hold: Boolean) {
        val account = activeAccount ?: return
        val dialog = dialogs[callId] ?: return
        val current = _calls.value.firstOrNull { it.callId == callId } ?: return
        if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.ON_HOLD) return

        rtpEngine.setLegHeld(callId, hold)
        updateCallState(callId) {
            it.copy(
                isHeld = hold,
                phase = if (hold) CallPhase.ON_HOLD else CallPhase.ACTIVE,
                statusNote = if (hold) "On Hold" else "Connected"
            )
        }

        val sdpDir = if (hold) "sendonly" else "sendrecv"
        val sdp = SipProtocol.buildSdp(
            localIp = localIp,
            rtpPort = dialog.localRtpPort,
            preferredCodec = current.codec,
            direction = sdpDir,
            includeOpus = OpusCodecAvailability.isSupported,
            onlyCodec = current.codec,
            onlyPayloadType = dialog.remoteSdp?.takeIf { it.codec == current.codec }?.negotiatedPayloadType
        )
        val reInvite = SipProtocol.buildInvite(
            account = account,
            targetUri = dialog.remoteContactUri,
            localIp = localIp,
            localPort = localPort,
            callId = dialog.callId,
            cseq = cseqGen.getAndIncrement(),
            fromTag = dialog.fromTag,
            branch = SipProtocol.newBranch(),
            sdpBody = sdp,
            toTag = dialog.toTag
        )
        sendRawSip(reInvite, "re-INVITE ($sdpDir)")
    }

    private fun startRefreshAndKeepaliveLoop(account: SipAccountConfig) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            var secondsTick = 0
            val refreshAt = (account.registerExpirySec * 0.75).toInt().coerceAtLeast(30)
            while (isActive) {
                delay(1000)
                secondsTick++
                val reg = _registrationStatus.value
                if (reg.state == RegistrationState.REGISTERED) {
                    val remaining = (reg.expiresRemainingSec - 1).coerceAtLeast(0)
                    _registrationStatus.value = reg.copy(expiresRemainingSec = remaining)
                    if (secondsTick % 25 == 0) {
                        val opt = SipProtocol.buildOptions(
                            account = account,
                            localIp = localIp,
                            localPort = localPort,
                            callId = regCallId,
                            cseq = cseqGen.getAndIncrement(),
                            fromTag = regFromTag
                        )
                        sendRawSip(opt, "OPTIONS keepalive")
                    }
                    if (secondsTick >= refreshAt || remaining <= 5) {
                        secondsTick = 0
                        regAuthAttempted = false
                        sendRegisterMessage(account, account.registerExpirySec, authHeader = null)
                    }
                }
            }
        }
    }

    private suspend fun sendRegisterMessage(
        account: SipAccountConfig,
        expires: Int,
        authHeader: Pair<String, String>?
    ) {
        val raw = SipProtocol.buildRegister(
            account = account,
            localIp = localIp,
            localPort = localPort,
            callId = regCallId,
            cseq = cseqGen.getAndIncrement(),
            fromTag = regFromTag,
            expires = expires,
            authHeader = authHeader
        )
        val label = if (expires == 0) "REGISTER (Unregister)" else if (authHeader != null) "REGISTER (Auth)" else "REGISTER"
        sendRawSip(raw, label)
    }

    private fun startUdpReader(socket: DatagramSocket) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val buf = ByteArray(8192)
            while (isActive && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    handleIncomingRawSip(String(packet.data, 0, packet.length, Charsets.UTF_8))
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }
    }

    private fun startTcpReader(socket: Socket) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val input = BufferedInputStream(socket.getInputStream())
            val buffer = StringBuilder()
            val chunk = ByteArray(4096)
            while (isActive && !socket.isClosed) {
                try {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    buffer.append(String(chunk, 0, read, Charsets.UTF_8))
                    drainSipFrames(buffer)
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun drainSipFrames(buffer: StringBuilder) {
        while (true) {
            val rawStr = buffer.toString()
            val sepIdx = rawStr.indexOf("\r\n\r\n")
            if (sepIdx < 0) return
            val headersPart = rawStr.substring(0, sepIdx)
            val contentLength = Regex("""Content-Length\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(headersPart)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val totalEnd = sepIdx + 4 + contentLength
            if (rawStr.length < totalEnd) return
            val frame = rawStr.substring(0, totalEnd)
            buffer.delete(0, totalEnd)
            handleIncomingRawSip(frame)
        }
    }

    private fun handleIncomingRawSip(raw: String) {
        if (raw.trim().isEmpty()) return
        val msg = SipProtocol.parseMessage(raw) ?: return
        val summary = if (msg.isRequest) "${msg.method} ${msg.requestUri}" else "${msg.statusCode} ${msg.reasonPhrase}"
        appendLog("RX", summary, raw)
        if (msg.isRequest) handleIncomingRequest(msg) else handleIncomingResponse(msg)
    }

    private fun handleIncomingRequest(req: SipMessage) {
        val account = activeAccount ?: return
        val callId = req.callId ?: return
        when (req.method) {
            "INVITE" -> {
                val existing = dialogs[callId]
                if (existing != null) {
                    // A repeated INVITE for a call that has not been answered yet must NEVER get a 200 OK:
                    // a 200 confirms the call, so the caller is told "answered" and billing starts even though
                    // the user is still looking at the ringing screen. Only keep it ringing.
                    val stillRinging = existing.direction == CallDirection.INCOMING &&
                        _calls.value.firstOrNull { it.callId == callId }?.phase == CallPhase.INCOMING_RINGING
                    if (stillRinging) {
                        existing.incomingInvite = req // final answer must use the newest INVITE transaction
                        if (req.body.isNotBlank()) {
                            SipProtocol.parseRemoteSdp(
                                req.body,
                                OpusCodecAvailability.isSupported,
                                SipProtocol.localCodecPreference(account.preferredCodec, OpusCodecAvailability.isSupported)
                            )?.let { existing.remoteSdp = it }
                        }
                        sendRawSip(
                            SipProtocol.buildResponse(
                                request = req,
                                statusCode = 180,
                                reasonPhrase = "Ringing",
                                localIp = localIp,
                                localPort = localPort,
                                localUsername = account.username,
                                transport = account.transport,
                                toTag = existing.toTag
                            ),
                            "180 Ringing (repeated INVITE)"
                        )
                        return
                    }
                    val ok = SipProtocol.buildResponse(
                        request = req,
                        statusCode = 200,
                        reasonPhrase = "OK",
                        localIp = localIp,
                        localPort = localPort,
                        localUsername = account.username,
                        transport = account.transport,
                        toTag = existing.toTag,
                        sdpBody = SipProtocol.buildSdp(
                            localIp = localIp,
                            rtpPort = existing.localRtpPort,
                            preferredCodec = existing.remoteSdp?.codec ?: account.preferredCodec,
                            includeOpus = OpusCodecAvailability.isSupported,
                            onlyCodec = existing.remoteSdp?.codec,
                            onlyPayloadType = existing.remoteSdp?.negotiatedPayloadType
                        )
                    )
                    sendRawSip(ok, "200 OK (re-INVITE)")
                    return
                }

                val fromHeader = req.firstHeader("From") ?: ""
                val peerUri = SipProtocol.extractUriFromHeader(fromHeader) ?: "sip:unknown"
                val peerName = SipProtocol.extractDisplayName(fromHeader) ?: peerUri
                val toTag = SipProtocol.newTag()
                val remoteContact = SipProtocol.extractUriFromHeader(req.firstHeader("Contact")) ?: peerUri
                val remoteSdp = SipProtocol.parseRemoteSdp(
                    req.body,
                    OpusCodecAvailability.isSupported,
                    SipProtocol.localCodecPreference(account.preferredCodec, OpusCodecAvailability.isSupported)
                )
                val routes = req.allHeaders("Record-Route").reversed()

                dialogs[callId] = CallDialog(
                    callId = callId,
                    peerUri = peerUri,
                    peerDisplayName = peerName,
                    direction = CallDirection.INCOMING,
                    fromHeader = fromHeader,
                    toHeader = "${req.firstHeader("To") ?: "<${account.sipAor}>"};tag=$toTag",
                    fromTag = SipProtocol.extractToTag(fromHeader) ?: "",
                    toTag = toTag,
                    inviteBranch = "",
                    inviteCseq = req.cseqNumber ?: 1,
                    remoteContactUri = remoteContact,
                    routeHeaders = routes,
                    remoteSdp = remoteSdp,
                    incomingInvite = req
                )

                sendRawSip(SipProtocol.buildResponse(req, 100, "Trying"), "100 Trying")
                sendRawSip(
                    SipProtocol.buildResponse(
                        request = req,
                        statusCode = 180,
                        reasonPhrase = "Ringing",
                        localIp = localIp,
                        localPort = localPort,
                        localUsername = account.username,
                        transport = account.transport,
                        toTag = toTag
                    ),
                    "180 Ringing"
                )

                val incomingState = ActiveCallState(
                    callId = callId,
                    peerUri = peerUri,
                    peerDisplayName = peerName,
                    direction = CallDirection.INCOMING,
                    phase = CallPhase.INCOMING_RINGING,
                    codec = remoteSdp?.codec ?: account.preferredCodec,
                    transport = account.transport,
                    isMuted = globalMuted,
                    isSpeakerOn = globalSpeakerOn,
                    statusNote = "Incoming SIP call"
                )
                _calls.value = _calls.value + incomingState
                // The background service plays the real ringtone; keep the plain tone only as a fallback.
                if (!com.example.service.SipKeepAliveService.isRunning) startRingback(isIncoming = true)
            }
            "CANCEL" -> {
                val dialog = dialogs[callId]
                sendRawSip(SipProtocol.buildResponse(req, 200, "OK"), "200 OK (CANCEL)")
                if (dialog != null) {
                    dialog.incomingInvite?.let { inv ->
                        sendRawSip(SipProtocol.buildResponse(inv, 487, "Request Terminated", toTag = dialog.toTag), "487 Terminated")
                    }
                    finishCall(callId, isMissed = true, statusCode = 487)
                }
            }
            "BYE" -> {
                sendRawSip(SipProtocol.buildResponse(req, 200, "OK"), "200 OK (BYE)")
                if (dialogs.containsKey(callId)) {
                    appendLog("SYS", "Call ended by the OTHER side (BYE received)", "")
                    finishCall(callId, isMissed = false, statusCode = 200)
                }
            }
            "OPTIONS", "INFO" -> {
                sendRawSip(SipProtocol.buildResponse(req, 200, "OK"), "200 OK (${req.method})")
            }
        }
    }

    private fun handleIncomingResponse(resp: SipMessage) {
        val account = activeAccount ?: return
        val code = resp.statusCode ?: return
        when (resp.cseqMethod?.uppercase()) {
            "REGISTER" -> handleRegisterResponse(account, resp, code)
            "INVITE" -> handleInviteResponse(account, resp, code)
        }
    }

    private fun handleRegisterResponse(account: SipAccountConfig, resp: SipMessage, code: Int) {
        val isUnregister = _registrationStatus.value.state == RegistrationState.UNREGISTERING
        when (code) {
            in 100..199 -> Unit
            200 -> {
                if (isUnregister) return
                val expiresHeader = resp.firstHeader("Expires")?.trim()?.toIntOrNull()
                    ?: Regex("""expires=(\d+)""", RegexOption.IGNORE_CASE)
                        .find(resp.firstHeader("Contact") ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: account.registerExpirySec

                _registrationStatus.value = _registrationStatus.value.copy(
                    state = RegistrationState.REGISTERED,
                    statusCode = 200,
                    message = "Registered on ${account.domain}",
                    expiresRemainingSec = expiresHeader,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            }
            401, 407 -> {
                val alreadyAttempted = if (isUnregister) unregisteringAuthAttempted else regAuthAttempted
                val challenge = SipProtocol.parseChallenge(resp)
                if (!alreadyAttempted && challenge != null) {
                    if (isUnregister) unregisteringAuthAttempted = true else regAuthAttempted = true
                    val authHeader = SipProtocol.buildAuthorizationHeader(
                        challenge = challenge,
                        username = account.effectiveAuthUsername,
                        password = account.password,
                        method = "REGISTER",
                        digestUri = "sip:${account.domain}"
                    )
                    scope.launch {
                        sendRegisterMessage(
                            account = account,
                            expires = if (isUnregister) 0 else account.registerExpirySec,
                            authHeader = authHeader
                        )
                    }
                } else {
                    _registrationStatus.value = _registrationStatus.value.copy(
                        state = RegistrationState.ERROR,
                        statusCode = code,
                        message = "Authentication failed ($code ${resp.reasonPhrase ?: ""})".trim()
                    )
                }
            }
            else -> {
                _registrationStatus.value = _registrationStatus.value.copy(
                    state = RegistrationState.ERROR,
                    statusCode = code,
                    message = "SIP $code: ${resp.reasonPhrase ?: "Registration rejected"}"
                )
            }
        }
    }

    private fun handleInviteResponse(account: SipAccountConfig, resp: SipMessage, code: Int) {
        val callId = resp.callId ?: return
        val dialog = dialogs[callId] ?: return

        val toHeader = resp.firstHeader("To")
        if (!toHeader.isNullOrBlank()) {
            dialog.toHeader = toHeader
            dialog.toTag = SipProtocol.extractToTag(toHeader) ?: dialog.toTag
        }

        when (code) {
            100 -> updateCallState(callId) {
                it.copy(phase = CallPhase.OUTGOING_DIALING, statusNote = "Trying...")
            }
            180, 183 -> {
                updateCallState(callId) {
                    it.copy(phase = CallPhase.OUTGOING_RINGING, statusNote = "Ringing...")
                }
                startRingback(isIncoming = false)
                SipProtocol.parseRemoteSdp(resp.body, OpusCodecAvailability.isSupported)?.let {
                    dialog.remoteSdp = it
                }
            }
            200 -> {
                stopRingback()
                val contactUri = SipProtocol.extractUriFromHeader(resp.firstHeader("Contact")) ?: dialog.peerUri
                dialog.remoteContactUri = contactUri
                dialog.routeHeaders = resp.allHeaders("Record-Route").reversed()

                val ack = SipProtocol.buildAck(
                    requestUri = contactUri,
                    transport = account.transport,
                    localIp = localIp,
                    localPort = localPort,
                    fromHeader = dialog.fromHeader,
                    toHeader = dialog.toHeader,
                    callId = dialog.callId,
                    cseq = resp.cseqNumber ?: dialog.inviteCseq,
                    routeHeaders = dialog.routeHeaders
                )
                sendRawSip(ack, "ACK $contactUri")

                val remoteSdp = SipProtocol.parseRemoteSdp(resp.body, OpusCodecAvailability.isSupported) ?: dialog.remoteSdp
                dialog.remoteSdp = remoteSdp

                if (dialog.connectedAtMs == null) {
                    dialog.connectedAtMs = System.currentTimeMillis()
                    ensureCallTimerRunning()
                }
                val codec = remoteSdp?.codec ?: account.preferredCodec
                val currentlyHeld = _calls.value.firstOrNull { it.callId == callId }?.isHeld == true
                updateCallState(callId) {
                    it.copy(
                        phase = if (currentlyHeld) CallPhase.ON_HOLD else CallPhase.ACTIVE,
                        codec = codec,
                        statusNote = if (currentlyHeld) "On Hold" else "Connected"
                    )
                }
                if (remoteSdp != null) {
                    rtpEngine.startOrUpdateLeg(
                        callId = callId,
                        remoteIp = remoteSdp.mediaIp,
                        remotePort = remoteSdp.mediaPort,
                        codec = codec,
                        payloadType = remoteSdp.negotiatedPayloadType,
                        isHeld = currentlyHeld,
                        speakerOn = globalSpeakerOn
                    )
                }
            }
            401, 407 -> {
                val ack = SipProtocol.buildAck(
                    requestUri = dialog.peerUri,
                    transport = account.transport,
                    localIp = localIp,
                    localPort = localPort,
                    fromHeader = dialog.fromHeader,
                    toHeader = dialog.toHeader,
                    callId = dialog.callId,
                    cseq = resp.cseqNumber ?: dialog.inviteCseq,
                    branch = dialog.inviteBranch
                )
                sendRawSip(ack, "ACK ($code)")

                val challenge = SipProtocol.parseChallenge(resp)
                if (!dialog.inviteAuthAttempted && challenge != null) {
                    dialog.inviteAuthAttempted = true
                    val authHeader = SipProtocol.buildAuthorizationHeader(
                        challenge = challenge,
                        username = account.effectiveAuthUsername,
                        password = account.password,
                        method = "INVITE",
                        digestUri = dialog.peerUri
                    )
                    val newBranch = SipProtocol.newBranch()
                    val newCseq = cseqGen.getAndIncrement()
                    dialog.inviteBranch = newBranch
                    dialog.inviteCseq = newCseq

                    val sdp = SipProtocol.buildSdp(
                        localIp = localIp,
                        rtpPort = dialog.localRtpPort,
                        preferredCodec = account.preferredCodec,
                        includeOpus = OpusCodecAvailability.isSupported
                    )
                    val authInvite = SipProtocol.buildInvite(
                        account = account,
                        targetUri = dialog.peerUri,
                        localIp = localIp,
                        localPort = localPort,
                        callId = dialog.callId,
                        cseq = newCseq,
                        fromTag = dialog.fromTag,
                        branch = newBranch,
                        sdpBody = sdp,
                        authHeader = authHeader
                    )
                    sendRawSip(authInvite, "INVITE (Auth)")
                } else {
                    finishCall(callId, isMissed = false, statusCode = code)
                }
            }
            else -> {
                if (code >= 300) {
                    val ack = SipProtocol.buildAck(
                        requestUri = dialog.peerUri,
                        transport = account.transport,
                        localIp = localIp,
                        localPort = localPort,
                        fromHeader = dialog.fromHeader,
                        toHeader = dialog.toHeader,
                        callId = dialog.callId,
                        cseq = resp.cseqNumber ?: dialog.inviteCseq,
                        branch = dialog.inviteBranch
                    )
                    sendRawSip(ack, "ACK ($code)")
                    finishCall(callId, isMissed = false, statusCode = code)
                }
            }
        }
    }

    private fun finishCall(callId: String, isMissed: Boolean, statusCode: Int?) {
        val dialog = dialogs.remove(callId)
        val callState = _calls.value.firstOrNull { it.callId == callId }
        _calls.value = _calls.value.filterNot { it.callId == callId }
        rtpEngine.removeLeg(callId)

        if (_calls.value.none { it.phase == CallPhase.INCOMING_RINGING || it.phase == CallPhase.OUTGOING_RINGING }) {
            stopRingback()
        }
        if (_calls.value.size < 2 && _isConferenceMode.value) {
            _isConferenceMode.value = false
            rtpEngine.setConferenceMode(false)
            _calls.value = _calls.value.map { it.copy(isInConference = false) }
        }
        if (_calls.value.isEmpty()) {
            globalSpeakerOn = false
            callTimerJob?.cancel()
            callTimerJob = null
            if (rtpEngine.isRecording.value) {
                rtpEngine.stopRecording()?.let(onRecordingCompleted)
            }
        }

        if (dialog != null) {
            val durationSec = dialog.connectedAtMs?.let {
                ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0L)
            } ?: callState?.durationSeconds ?: 0L
            onCallCompleted(
                CompletedCallRecord(
                    peerUri = dialog.peerUri,
                    peerName = dialog.peerDisplayName,
                    direction = dialog.direction,
                    isMissed = isMissed,
                    durationSeconds = durationSec,
                    statusCode = statusCode,
                    accountLabel = activeAccount?.label ?: "SIP",
                    timestampMs = dialog.startedAtMs
                )
            )
        }
    }

    private fun updateCallState(callId: String, transform: (ActiveCallState) -> ActiveCallState) {
        _calls.value = _calls.value.map { if (it.callId == callId) transform(it) else it }
    }

    private fun ensureCallTimerRunning() {
        if (callTimerJob?.isActive == true) return
        callTimerJob = scope.launch {
            while (isActive && _calls.value.isNotEmpty()) {
                delay(1000)
                _calls.value = _calls.value.map { call ->
                    if (call.phase == CallPhase.ACTIVE || call.phase == CallPhase.ON_HOLD) {
                        call.copy(durationSeconds = call.durationSeconds + 1)
                    } else call
                }
            }
        }
    }

    private fun startRingback(isIncoming: Boolean) {
        stopRingback()
        runCatching {
            // 45 (of 100) made the ringing tone very quiet; use the full tone level. The loudness still follows the
            // phone's call volume (volume buttons while it rings).
            val tg = ToneGenerator(
                if (isIncoming) AudioManager.STREAM_RING else AudioManager.STREAM_VOICE_CALL,
                ToneGenerator.MAX_VOLUME
            )
            ringbackTone = tg
            tg.startTone(ToneGenerator.TONE_SUP_RINGTONE)
        }
    }

    private fun stopRingback() {
        runCatching {
            ringbackTone?.stopTone()
            ringbackTone?.release()
        }
        ringbackTone = null
    }

    private fun sendRawSip(raw: String, summary: String) {
        val account = activeAccount ?: return
        scope.launch {
            try {
                val (host, port) = parseTargetHostPort(account)
                val bytes = raw.toByteArray(Charsets.UTF_8)
                when (account.transport) {
                    SipTransport.UDP -> {
                        val sock = udpSocket ?: return@launch
                        sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(host), port))
                    }
                    SipTransport.TCP, SipTransport.TLS -> {
                        val out = tcpOut ?: return@launch
                        synchronized(out) {
                            out.write(bytes)
                            out.flush()
                        }
                    }
                }
                appendLog("TX", summary, raw)
            } catch (e: Exception) {
                appendLog("SYS", "Send error ($summary): ${e.message}", "")
            }
        }
    }

    private fun parseTargetHostPort(account: SipAccountConfig): Pair<String, Int> {
        val proxy = account.outboundProxy.trim()
        return if (proxy.isNotEmpty()) {
            val parts = proxy.split(":")
            parts[0].trim() to (parts.getOrNull(1)?.trim()?.toIntOrNull() ?: account.port)
        } else {
            account.domain.trim() to account.port
        }
    }

    private fun appendLog(direction: String, summary: String, raw: String) {
        val entry = SipLogEntry(
            id = logIdGen.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            summary = summary,
            rawMessage = SipProtocol.redactSecretsForLog(raw)
        )
        _sipLogs.value = (listOf(entry) + _sipLogs.value).take(80)
    }

    private fun stopTransportInternal() {
        refreshJob?.cancel()
        refreshJob = null
        readerJob?.cancel()
        readerJob = null
        callTimerJob?.cancel()
        callTimerJob = null
        stopRingback()
        if (rtpEngine.isRecording.value) {
            rtpEngine.stopRecording()?.let(onRecordingCompleted)
        }
        rtpEngine.stopAllAudio()
        dialogs.clear()
        _calls.value = emptyList()
        _isConferenceMode.value = false
        runCatching { udpSocket?.close() }
        udpSocket = null
        runCatching { tcpSocket?.close() }
        tcpSocket = null
        tcpOut = null
    }

    private fun discoverLocalIp(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank()) return host
                    }
                }
            }
            "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }
}

package com.example.sip

enum class SipTransport(val label: String, val defaultPort: Int) {
    UDP("UDP", 5060),
    TCP("TCP", 5060),
    TLS("TLS", 5061)
}

enum class AudioCodec(
    val payloadType: Int,
    val rtpmap: String,
    val clockRate: Int,
    val label: String
) {
    OPUS(111, "opus/48000/2", 48000, "Opus HD"),
    PCMU(0, "PCMU/8000", 8000, "G.711 µ-law (PCMU)"),
    PCMA(8, "PCMA/8000", 8000, "G.711 A-law (PCMA)")
}

enum class RegistrationState {
    OFFLINE,
    REGISTERING,
    REGISTERED,
    UNREGISTERING,
    ERROR
}

enum class CallPhase {
    IDLE,
    OUTGOING_DIALING,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    ACTIVE,
    ON_HOLD,
    ENDING
}

enum class CallDirection {
    OUTGOING,
    INCOMING
}

enum class AudioOutputRoute(val label: String) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth")
}

data class AudioRouteState(
    val activeRoute: AudioOutputRoute = AudioOutputRoute.EARPIECE,
    val isBluetoothAvailable: Boolean = false,
    val bluetoothDeviceName: String? = null
)

data class SipAccountConfig(
    val id: Long = 0L,
    val label: String,
    val username: String,
    val authUsername: String = "",
    val password: String,
    val domain: String,
    val port: Int = 5060,
    val transport: SipTransport = SipTransport.UDP,
    val outboundProxy: String = "",
    val stunServer: String = "stun.l.google.com:19302",
    val registerExpirySec: Int = 300,
    val preferredCodec: AudioCodec = AudioCodec.PCMU,
    val isActive: Boolean = true
) {
    val effectiveAuthUsername: String
        get() = authUsername.ifBlank { username }

    val sipAor: String
        get() = "sip:$username@$domain"
}

data class SipRegistrationStatus(
    val accountId: Long? = null,
    val accountLabel: String = "",
    val sipAor: String = "",
    val state: RegistrationState = RegistrationState.OFFLINE,
    val statusCode: Int? = null,
    val message: String = "Not connected",
    val mappedEndpoint: String? = null,
    val expiresRemainingSec: Int = 0,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

data class ActiveCallState(
    val callId: String,
    val peerUri: String,
    val peerDisplayName: String,
    val direction: CallDirection,
    val phase: CallPhase,
    val codec: AudioCodec = AudioCodec.PCMU,
    val transport: SipTransport = SipTransport.UDP,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isHeld: Boolean = false,
    val isInConference: Boolean = false,
    val isRecording: Boolean = false,
    val recordingSeconds: Long = 0L,
    val echoCancellationActive: Boolean = false,
    val noiseSuppressionActive: Boolean = false,
    val durationSeconds: Long = 0L,
    val packetsSent: Long = 0L,
    val packetsReceived: Long = 0L,
    val statusNote: String = ""
)

data class SipLogEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: String,
    val summary: String,
    val rawMessage: String
)

data class CompletedCallRecord(
    val peerUri: String,
    val peerName: String,
    val direction: CallDirection,
    val isMissed: Boolean,
    val durationSeconds: Long,
    val statusCode: Int?,
    val accountLabel: String,
    val timestampMs: Long
)

data class CompletedRecording(
    val filePath: String,
    val fileName: String,
    val peerName: String,
    val peerUri: String,
    val durationSeconds: Long,
    val fileSizeBytes: Long,
    val timestampMs: Long
)

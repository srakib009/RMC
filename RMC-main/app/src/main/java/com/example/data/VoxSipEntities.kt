package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.sip.AudioCodec
import com.example.sip.SipAccountConfig
import com.example.sip.SipTransport

@Entity(tableName = "sip_accounts")
data class SipAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val username: String,
    val authUsername: String,
    val encryptedPassword: String,
    val domain: String,
    val port: Int,
    val transport: String,
    val outboundProxy: String,
    val stunServer: String,
    val registerExpirySec: Int,
    val preferredCodec: String,
    val isActive: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toConfig(): SipAccountConfig = SipAccountConfig(
        id = id,
        label = label,
        username = username,
        authUsername = authUsername,
        password = CredentialCipher.decrypt(encryptedPassword),
        domain = domain,
        port = port,
        transport = runCatching { SipTransport.valueOf(transport) }.getOrDefault(SipTransport.UDP),
        outboundProxy = outboundProxy,
        stunServer = stunServer,
        registerExpirySec = registerExpirySec,
        preferredCodec = runCatching { AudioCodec.valueOf(preferredCodec) }.getOrDefault(AudioCodec.PCMU),
        isActive = isActive
    )

    companion object {
        fun fromConfig(config: SipAccountConfig): SipAccountEntity = SipAccountEntity(
            id = config.id,
            label = config.label,
            username = config.username,
            authUsername = config.authUsername,
            encryptedPassword = CredentialCipher.encrypt(config.password),
            domain = config.domain,
            port = config.port,
            transport = config.transport.name,
            outboundProxy = config.outboundProxy,
            stunServer = config.stunServer,
            registerExpirySec = config.registerExpirySec,
            preferredCodec = config.preferredCodec.name,
            isActive = config.isActive
        )
    }
}

@Entity(tableName = "call_logs")
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val peerUri: String,
    val peerName: String,
    val direction: String, // OUTGOING, INCOMING
    val isMissed: Boolean,
    val durationSeconds: Long,
    val statusCode: Int?,
    val accountLabel: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "sip_contacts")
data class SipContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val sipAddress: String,
    val note: String = "",
    val isFavorite: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val filePath: String,
    val fileName: String,
    val peerName: String,
    val peerUri: String,
    val durationSeconds: Long,
    val fileSizeBytes: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

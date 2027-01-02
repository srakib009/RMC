package com.example.data

import android.content.Context
import com.example.sip.ActiveCallState
import com.example.sip.AudioOutputRoute
import com.example.sip.AudioRouteState
import com.example.sip.SipAccountConfig
import com.example.sip.SipEngine
import com.example.sip.SipLogEntry
import com.example.sip.SipRegistrationStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

class SipRepository(
    private val context: Context,
    database: VoxSipDatabase,
    val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountDao = database.sipAccountDao()
    private val callLogDao = database.callLogDao()
    private val contactDao = database.sipContactDao()
    private val recordingDao = database.callRecordingDao()
    private val amarIpManager = AmarIpBalanceManager(context, settingsStore)

    val sipEngine: SipEngine = SipEngine(
        context = context,
        onCallCompleted = { completed ->
            scope.launch {
                callLogDao.insert(
                    CallLogEntity(
                        peerUri = completed.peerUri,
                        peerName = completed.peerName,
                        direction = completed.direction.name,
                        isMissed = completed.isMissed,
                        durationSeconds = completed.durationSeconds,
                        statusCode = completed.statusCode,
                        accountLabel = completed.accountLabel,
                        timestampMs = completed.timestampMs
                    )
                )
            }
            amarIpManager.refreshBalanceInBackground()
            // Billing can lag a few seconds behind the end of the call, so check once more.
            scope.launch {
                kotlinx.coroutines.delay(8_000L)
                amarIpManager.refreshBalanceInBackground()
            }
        },
        onRecordingCompleted = { rec ->
            scope.launch {
                recordingDao.insert(
                    CallRecordingEntity(
                        filePath = rec.filePath,
                        fileName = rec.fileName,
                        peerName = rec.peerName,
                        peerUri = rec.peerUri,
                        durationSeconds = rec.durationSeconds,
                        fileSizeBytes = rec.fileSizeBytes,
                        timestampMs = rec.timestampMs
                    )
                )
            }
        }
    )

    val accounts: Flow<List<SipAccountConfig>> = accountDao.observeAll().map { list ->
        list.map { it.toConfig() }
    }

    val callLogs: Flow<List<CallLogEntity>> = callLogDao.observeAll()
    val contacts: Flow<List<SipContactEntity>> = contactDao.observeAll()
    val callRecordings: Flow<List<CallRecordingEntity>> = recordingDao.observeAll()

    val registrationStatus: StateFlow<SipRegistrationStatus> = sipEngine.registrationStatus
    val calls: StateFlow<List<ActiveCallState>> = sipEngine.calls
    val isConferenceMode: StateFlow<Boolean> = sipEngine.isConferenceMode
    val isRecording: StateFlow<Boolean> = sipEngine.isRecording
    val recordingSeconds: StateFlow<Long> = sipEngine.recordingSeconds
    val audioRouteState: StateFlow<AudioRouteState> = sipEngine.audioRouteState
    val sipLogs: StateFlow<List<SipLogEntry>> = sipEngine.sipLogs
    val amarIpBalance: StateFlow<AmarIpBalanceState> = amarIpManager.state

    suspend fun autoRegisterIfEnabled() {
        val prefs = settingsStore.settings.first()
        if (!prefs.autoRegisterOnLaunch) return
        val active = accountDao.getActiveAccount()?.toConfig() ?: return
        sipEngine.register(active)
    }

    suspend fun saveAndActivateAccount(config: SipAccountConfig): Long {
        val entity = SipAccountEntity.fromConfig(config.copy(isActive = true))
        val id = if (config.id == 0L) {
            accountDao.insert(entity)
        } else {
            accountDao.update(entity)
            config.id
        }
        accountDao.setOnlyActive(id)
        val savedConfig = config.copy(id = id, isActive = true)
        sipEngine.register(savedConfig)
        return id
    }

    suspend fun activateAndRegister(account: SipAccountConfig) {
        accountDao.setOnlyActive(account.id)
        sipEngine.register(account.copy(isActive = true))
    }

    fun disconnectActiveAccount() {
        sipEngine.unregister()
    }

    /** Re-registers the active account after a network change, unless a call is in progress. */
    suspend fun reconnectActiveAccountIfIdle() {
        if (sipEngine.calls.value.isNotEmpty()) return
        val active = accountDao.getActiveAccount()?.toConfig() ?: return
        sipEngine.register(active)
    }

    suspend fun deleteAccount(accountId: Long) {
        val active = accountDao.getActiveAccount()
        if (active?.id == accountId) {
            sipEngine.unregister()
        }
        accountDao.deleteById(accountId)
    }

    fun makeCall(dialInput: String) = sipEngine.makeCall(dialInput)

    private val keypadPrefs by lazy { context.getSharedPreferences("rm_caller_keypad", Context.MODE_PRIVATE) }

    /** The most recently dialed number (survives app restarts), or "" if none. */
    fun lastDialedNumber(): String = keypadPrefs.getString("last_dialed", "").orEmpty()

    fun saveLastDialedNumber(number: String) {
        keypadPrefs.edit().putString("last_dialed", number).apply()
    }
    fun answerCall(callId: String) = sipEngine.answerIncomingCall(callId)
    fun declineCall(callId: String) = sipEngine.declineIncomingCall(callId)
    fun endCall(callId: String) = sipEngine.endCall(callId)
    fun endAllCalls() = sipEngine.endAllCalls()
    fun toggleMute() = sipEngine.toggleMute()
    fun toggleSpeaker() = sipEngine.toggleSpeaker()
    fun setAudioRoute(route: AudioOutputRoute) = sipEngine.setAudioRoute(route)
    fun refreshAudioRoutes() = sipEngine.refreshAudioRoutes()
    fun holdActiveCallsForAddCall(): List<String> = sipEngine.holdActiveCallsForAddCall()
    fun resumeCallsAfterAddCancelled(callIds: List<String>) = sipEngine.resumeCallsAfterAddCancelled(callIds)
    fun toggleHold(callId: String) = sipEngine.toggleHold(callId)
    fun swapToCall(callId: String) = sipEngine.swapToCall(callId)
    fun mergeConference() = sipEngine.mergeConference()
    fun toggleRecording() = sipEngine.toggleRecording()
    fun sendDtmf(digit: Char) = sipEngine.sendDtmf(digit)
    fun playDialpadTone(digit: Char) = sipEngine.rtpEngine.playLocalDtmfTone(digit)
    fun clearSipLogs() = sipEngine.clearLogs()
    fun refreshAmarIpBalance(allowWebViewFallback: Boolean = false) =
        amarIpManager.refreshBalanceInBackground(allowWebViewFallback)
    fun refreshAmarIpBalanceIfStale() = amarIpManager.refreshBalanceIfStale()
    fun onAmarIpPortalEvaluated(
        balance: String?,
        loggedIn: Boolean,
        cookieHeader: String? = null,
        portalUrl: String? = null
    ) = amarIpManager.onPortalPageEvaluated(balance, loggedIn, cookieHeader, portalUrl, confirmed = true)

    suspend fun deleteCallLog(id: Long) = callLogDao.deleteById(id)
    suspend fun clearCallLogs() = callLogDao.clearAll()

    suspend fun saveContact(contact: SipContactEntity) {
        if (contact.id == 0L) contactDao.insert(contact) else contactDao.update(contact)
    }

    suspend fun toggleContactFavorite(contact: SipContactEntity) {
        contactDao.update(contact.copy(isFavorite = !contact.isFavorite))
    }

    suspend fun deleteContact(id: Long) = contactDao.deleteById(id)

    suspend fun deleteRecording(recording: CallRecordingEntity) {
        recordingDao.deleteById(recording.id)
        val recordingsDir = File(context.filesDir, "call_recordings").canonicalFile
        val target = File(recording.filePath).canonicalFile
        if (target.path.startsWith(recordingsDir.path + File.separator)) {
            runCatching { target.delete() }
        }
    }
}

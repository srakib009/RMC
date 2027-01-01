package com.example.ui

import android.content.Context
import android.media.MediaPlayer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AmarIpBalanceState
import com.example.data.AppThemeMode
import com.example.data.CallLogEntity
import com.example.data.CallRecordingEntity
import com.example.data.ContactNameResolver
import com.example.data.DevicePhoneContact
import com.example.data.PhoneContactsProvider
import com.example.data.SipContactEntity
import com.example.data.SipRepository
import com.example.data.VoxSipSettings
import com.example.sip.ActiveCallState
import com.example.sip.AudioOutputRoute
import com.example.sip.AudioRouteState
import com.example.sip.CallDirection
import com.example.sip.SipAccountConfig
import com.example.sip.SipLogEntry
import com.example.sip.SipRegistrationStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CallHistoryFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    OUTGOING("Outgoing"),
    INCOMING("Incoming")
}

data class RecordingPlaybackState(
    val playingId: Long? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)

class VoxSipViewModel(private val repository: SipRepository) : ViewModel() {

    val accounts: StateFlow<List<SipAccountConfig>> = repository.accounts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val registrationStatus: StateFlow<SipRegistrationStatus> = repository.registrationStatus
    val calls: StateFlow<List<ActiveCallState>> = repository.calls
    val isConferenceMode: StateFlow<Boolean> = repository.isConferenceMode
    val isRecording: StateFlow<Boolean> = repository.isRecording
    val recordingSeconds: StateFlow<Long> = repository.recordingSeconds
    val audioRouteState: StateFlow<AudioRouteState> = repository.audioRouteState
    val sipLogs: StateFlow<List<SipLogEntry>> = repository.sipLogs
    val amarIpBalance: StateFlow<AmarIpBalanceState> = repository.amarIpBalance

    val callRecordings: StateFlow<List<CallRecordingEntity>> = repository.callRecordings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<VoxSipSettings> = repository.settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VoxSipSettings())

    private val _recentFilter = MutableStateFlow(CallHistoryFilter.ALL)
    val recentFilter: StateFlow<CallHistoryFilter> = _recentFilter.asStateFlow()

    val filteredCallLogs: StateFlow<List<CallLogEntity>> = combine(
        repository.callLogs,
        _recentFilter
    ) { logs, filter ->
        when (filter) {
            CallHistoryFilter.ALL -> logs
            CallHistoryFilter.MISSED -> logs.filter { it.isMissed }
            CallHistoryFilter.OUTGOING -> logs.filter { it.direction == CallDirection.OUTGOING.name }
            CallHistoryFilter.INCOMING -> logs.filter { it.direction == CallDirection.INCOMING.name && !it.isMissed }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _contactSearchQuery = MutableStateFlow("")
    val contactSearchQuery: StateFlow<String> = _contactSearchQuery.asStateFlow()

    private val _phoneContacts = MutableStateFlow<List<DevicePhoneContact>>(emptyList())
    private val _isLoadingPhoneContacts = MutableStateFlow(false)
    val isLoadingPhoneContacts: StateFlow<Boolean> = _isLoadingPhoneContacts.asStateFlow()

    val contactNames: StateFlow<ContactNameResolver> = combine(repository.contacts, _phoneContacts) { sip, phone ->
        ContactNameResolver(sip, phone)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ContactNameResolver())

    val filteredContacts: StateFlow<List<SipContactEntity>> = combine(
        repository.contacts,
        _contactSearchQuery
    ) { contacts, query ->
        val q = query.trim()
        if (q.isEmpty()) contacts
        else contacts.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.sipAddress.contains(q, ignoreCase = true) ||
                it.note.contains(q, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredPhoneContacts: StateFlow<List<DevicePhoneContact>> = combine(
        _phoneContacts,
        _contactSearchQuery
    ) { phoneList, query ->
        val q = query.trim()
        if (q.isEmpty()) phoneList
        else phoneList.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.phoneNumber.contains(q, ignoreCase = true) ||
                it.dialNumber.contains(q, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // The keypad starts out showing the last dialed number (like a conventional dialer). While it is only
    // "auto-filled" (isRedial = true) the first typed digit replaces it, so a new number always takes priority.
    private val _dialInput = MutableStateFlow(repository.lastDialedNumber())
    val dialInput: StateFlow<String> = _dialInput.asStateFlow()

    private val _dialInputIsRedial = MutableStateFlow(_dialInput.value.isNotEmpty())
    val dialInputIsRedial: StateFlow<Boolean> = _dialInputIsRedial.asStateFlow()

    private val _isUriKeyboardMode = MutableStateFlow(false)
    val isUriKeyboardMode: StateFlow<Boolean> = _isUriKeyboardMode.asStateFlow()

    private val _playbackState = MutableStateFlow(RecordingPlaybackState())
    val playbackState: StateFlow<RecordingPlaybackState> = _playbackState.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var playbackTickerJob: Job? = null

    fun appendDialChar(char: Char) {
        if (_dialInputIsRedial.value) {
            _dialInput.value = char.toString()
            _dialInputIsRedial.value = false
        } else {
            _dialInput.value += char
        }
        if (settings.value.dtmfTonesEnabled) {
            repository.playDialpadTone(char)
        }
    }

    fun backspaceDialInput() {
        val current = _dialInput.value
        _dialInputIsRedial.value = false
        if (current.isNotEmpty()) {
            _dialInput.value = current.dropLast(1)
        }
    }

    fun clearDialInput() {
        _dialInputIsRedial.value = false
        _dialInput.value = ""
    }

    fun setDialInput(value: String) {
        _dialInputIsRedial.value = false
        _dialInput.value = value
    }

    fun toggleUriKeyboardMode() {
        _isUriKeyboardMode.value = !_isUriKeyboardMode.value
    }

    fun setRecentFilter(filter: CallHistoryFilter) {
        _recentFilter.value = filter
    }

    fun setContactSearchQuery(query: String) {
        _contactSearchQuery.value = query
    }

    fun refreshPhoneContacts(context: Context) {
        val appContext = context.applicationContext
        if (!PhoneContactsProvider.hasReadContactsPermission(appContext)) {
            _phoneContacts.value = emptyList()
            _isLoadingPhoneContacts.value = false
            return
        }
        viewModelScope.launch {
            _isLoadingPhoneContacts.value = true
            _phoneContacts.value = PhoneContactsProvider.loadPhoneContacts(appContext)
            _isLoadingPhoneContacts.value = false
        }
    }

    fun placeCall(target: String = _dialInput.value) {
        val trimmed = target.trim()
        if (trimmed.isEmpty()) return
        repository.makeCall(trimmed)
        rememberLastDialed(trimmed)
    }

    /** Only a real call attempt (non-empty, contains a digit/letter) updates the last dialed number. */
    private fun rememberLastDialed(number: String) {
        if (!number.any { it.isLetterOrDigit() }) return
        repository.saveLastDialedNumber(number)
        _dialInput.value = number
        _dialInputIsRedial.value = true
    }

    fun answerCall(callId: String) = repository.answerCall(callId)
    fun declineCall(callId: String) = repository.declineCall(callId)
    fun endCall(callId: String) = repository.endCall(callId)
    fun endAllCalls() = repository.endAllCalls()
    private var heldForAddCallIds: List<String> = emptyList()

    fun toggleMute() = repository.toggleMute()
    fun toggleSpeaker() = repository.toggleSpeaker()
    fun selectAudioRoute(route: AudioOutputRoute) = repository.setAudioRoute(route)
    fun refreshAudioRoutes() = repository.refreshAudioRoutes()

    fun beginAddCall() {
        heldForAddCallIds = repository.holdActiveCallsForAddCall()
    }

    fun cancelAddCall() {
        if (heldForAddCallIds.isNotEmpty()) {
            repository.resumeCallsAfterAddCancelled(heldForAddCallIds)
            heldForAddCallIds = emptyList()
        }
    }

    // Add call -> the new call is merged into a conference automatically as soon as it is answered,
    // so the user no longer has to find and press "Merge". The manual Merge button still works.
    private var autoMergeArmed = false
    private var autoMergeSawNewCall = false
    private var autoMergeArmedAtMs = 0L

    init {
        viewModelScope.launch {
            repository.calls.collect { calls -> handleAutoMerge(calls) }
        }
    }

    private fun handleAutoMerge(calls: List<ActiveCallState>) {
        if (!autoMergeArmed) return
        val newCallPending = calls.any {
            it.phase == com.example.sip.CallPhase.OUTGOING_DIALING ||
                it.phase == com.example.sip.CallPhase.OUTGOING_RINGING ||
                it.phase == com.example.sip.CallPhase.CONNECTING
        }
        if (newCallPending) {
            autoMergeSawNewCall = true
            return
        }
        // Merge as soon as two calls are connected. The first call may still be switching to "hold" at this
        // moment, so ACTIVE and ON_HOLD both count (mergeConference() accepts both as well).
        val mergeable = calls.count {
            it.phase == com.example.sip.CallPhase.ACTIVE || it.phase == com.example.sip.CallPhase.ON_HOLD
        }
        if (autoMergeSawNewCall) {
            if (mergeable >= 2) {
                autoMergeArmed = false
                repository.mergeConference()
            } else if (calls.size < 2) {
                autoMergeArmed = false // the new call failed or was ended before it connected
            }
        } else if (System.currentTimeMillis() - autoMergeArmedAtMs > 20_000L) {
            autoMergeArmed = false // the call never started (e.g. dialing failed)
        }
    }

    fun dialAddedCall(target: String) {
        heldForAddCallIds = emptyList()
        autoMergeArmed = true
        autoMergeSawNewCall = false
        autoMergeArmedAtMs = System.currentTimeMillis()
        placeCall(target)
    }

    fun toggleHold(callId: String) = repository.toggleHold(callId)
    fun swapToCall(callId: String) = repository.swapToCall(callId)
    fun mergeConference() = repository.mergeConference()
    fun toggleRecording() = repository.toggleRecording()
    fun sendInCallDtmf(digit: Char) = repository.sendDtmf(digit)

    fun saveAndActivateAccount(config: SipAccountConfig) {
        viewModelScope.launch { repository.saveAndActivateAccount(config) }
    }

    fun activateAccount(account: SipAccountConfig) {
        viewModelScope.launch { repository.activateAndRegister(account) }
    }

    fun disconnectAccount() = repository.disconnectActiveAccount()

    fun deleteAccount(accountId: Long) {
        viewModelScope.launch { repository.deleteAccount(accountId) }
    }

    fun saveContact(contact: SipContactEntity) {
        viewModelScope.launch { repository.saveContact(contact) }
    }

    fun toggleFavorite(contact: SipContactEntity) {
        viewModelScope.launch { repository.toggleContactFavorite(contact) }
    }

    fun deleteContact(id: Long) {
        viewModelScope.launch { repository.deleteContact(id) }
    }

    fun clearCallLogs() {
        viewModelScope.launch { repository.clearCallLogs() }
    }

    fun clearSipLogs() = repository.clearSipLogs()

    fun refreshAmarIpBalance(allowWebViewFallback: Boolean = false) =
        repository.refreshAmarIpBalance(allowWebViewFallback)

    fun refreshAmarIpBalanceIfStale() = repository.refreshAmarIpBalanceIfStale()

    fun onAmarIpPortalEvaluated(
        balance: String?,
        loggedIn: Boolean,
        cookieHeader: String? = null,
        portalUrl: String? = null
    ) = repository.onAmarIpPortalEvaluated(balance, loggedIn, cookieHeader, portalUrl)

    fun playOrPauseRecording(recording: CallRecordingEntity) {
        val cur = _playbackState.value
        if (cur.playingId == recording.id && mediaPlayer != null) {
            val mp = mediaPlayer!!
            if (mp.isPlaying) {
                mp.pause()
                _playbackState.value = cur.copy(isPlaying = false)
            } else {
                mp.start()
                _playbackState.value = cur.copy(isPlaying = true)
                startPlaybackTicker()
            }
            return
        }

        stopPlayback()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(recording.filePath)
                prepare()
                start()
                setOnCompletionListener {
                    stopPlayback()
                }
            }
            mediaPlayer = mp
            _playbackState.value = RecordingPlaybackState(
                playingId = recording.id,
                isPlaying = true,
                positionMs = 0,
                durationMs = mp.duration.coerceAtLeast(1)
            )
            startPlaybackTicker()
        }.onFailure {
            stopPlayback()
        }
    }

    fun seekRecording(positionMs: Int) {
        runCatching {
            mediaPlayer?.seekTo(positionMs)
            _playbackState.value = _playbackState.value.copy(positionMs = positionMs)
        }
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        if (_playbackState.value.playingId == recording.id) {
            stopPlayback()
        }
        viewModelScope.launch {
            repository.deleteRecording(recording)
        }
    }

    private fun startPlaybackTicker() {
        playbackTickerJob?.cancel()
        playbackTickerJob = viewModelScope.launch {
            while (isActive) {
                val mp = mediaPlayer ?: break
                if (!mp.isPlaying) break
                _playbackState.value = _playbackState.value.copy(
                    positionMs = mp.currentPosition,
                    durationMs = mp.duration.coerceAtLeast(1)
                )
                delay(200)
            }
        }
    }

    private fun stopPlayback() {
        playbackTickerJob?.cancel()
        playbackTickerJob = null
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        _playbackState.value = RecordingPlaybackState()
    }

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { repository.settingsStore.setThemeMode(mode) }
    }

    fun setDtmfTonesEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setDtmfTonesEnabled(enabled) }
    }

    fun setAutoRegisterOnLaunch(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setAutoRegisterOnLaunch(enabled) }
    }

    class Factory(private val repository: SipRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VoxSipViewModel(repository) as T
        }
    }
}

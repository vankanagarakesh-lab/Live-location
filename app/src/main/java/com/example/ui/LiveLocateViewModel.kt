package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LatestLocation
import com.example.data.LiveConnectionState
import com.example.data.LiveLocatePreferences
import com.example.data.LiveLocateRepository
import com.example.data.LocationPermission
import com.example.data.LocationRequest
import com.example.data.LocationSession
import com.example.data.LookupOutcome
import com.example.data.PermissionStatus
import com.example.data.RequestStatus
import com.example.data.SessionStatus
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.location.LiveLocationStateHolder
import com.example.location.ServiceTelemetrySnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

sealed interface IncomingConsentState {
    data object Idle : IncomingConsentState
    data object Loading : IncomingConsentState
    data class Review(val request: LocationRequest) : IncomingConsentState
    data class ApprovedReady(val permission: LocationPermission) : IncomingConsentState
    data class Declined(val requesterName: String) : IncomingConsentState
    data class Error(val message: String) : IncomingConsentState
}

data class WatchedTargetSnapshot(
    val permission: LocationPermission? = null,
    val session: LocationSession? = null,
    val location: LatestLocation? = null,
    val connectionState: LiveConnectionState = LiveConnectionState.OFFLINE,
    val lastUpdateAgeMs: Long? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class LiveLocateViewModel(
    private val repository: LiveLocateRepository,
    private val preferences: LiveLocatePreferences,
    val currentUserId: String,
    val currentUserName: String,
    val currentUserEmail: String
) : ViewModel() {

    val serviceTelemetry: StateFlow<ServiceTelemetrySnapshot> = LiveLocationStateHolder.telemetry

    val staleTimeoutSeconds: StateFlow<Long> = preferences.staleTimeoutSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LiveLocatePreferences.DEFAULT_STALE_TIMEOUT_SEC)

    val offlineTimeoutSeconds: StateFlow<Long> = preferences.offlineTimeoutSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LiveLocatePreferences.DEFAULT_OFFLINE_TIMEOUT_SEC)

    val savedPhoneNumber: StateFlow<String> = preferences.savedPhoneNumber
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

    val myProfile: StateFlow<UserProfile?> = repository.observeMyProfile(currentUserId)
        .catch { error ->
            unwrapOrThrowCancellation(error)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val requesterAuthorizations: StateFlow<UiState<List<LocationPermission>>> =
        repository.observeRequesterAuthorizations(currentUserId)
            .map<List<LocationPermission>, UiState<List<LocationPermission>>> { UiState.Success(it) }
            .catch { error ->
                val msg = unwrapOrThrowCancellation(error)
                emit(UiState.Error(msg))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val targetAuthorizations: StateFlow<UiState<List<LocationPermission>>> =
        repository.observeTargetAuthorizations(currentUserId)
            .map<List<LocationPermission>, UiState<List<LocationPermission>>> { UiState.Success(it) }
            .catch { error ->
                val msg = unwrapOrThrowCancellation(error)
                emit(UiState.Error(msg))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val sentRequests: StateFlow<UiState<List<LocationRequest>>> =
        repository.observeSentRequests(currentUserId)
            .map<List<LocationRequest>, UiState<List<LocationRequest>>> { UiState.Success(it) }
            .catch { error ->
                val msg = unwrapOrThrowCancellation(error)
                emit(UiState.Error(msg))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _lookupQuery = MutableStateFlow("")
    val lookupQuery: StateFlow<String> = _lookupQuery.asStateFlow()

    private val _isLookingUp = MutableStateFlow(false)
    val isLookingUp: StateFlow<Boolean> = _isLookingUp.asStateFlow()

    private val _lookupError = MutableStateFlow<String?>(null)
    val lookupError: StateFlow<String?> = _lookupError.asStateFlow()

    private val _generatedRequest = MutableStateFlow<LocationRequest?>(null)
    val generatedRequest: StateFlow<LocationRequest?> = _generatedRequest.asStateFlow()

    private val _incomingConsentState = MutableStateFlow<IncomingConsentState>(IncomingConsentState.Idle)
    val incomingConsentState: StateFlow<IncomingConsentState> = _incomingConsentState.asStateFlow()

    private val _selectedTargetPermission = MutableStateFlow<LocationPermission?>(null)
    val selectedTargetPermission: StateFlow<LocationPermission?> = _selectedTargetPermission.asStateFlow()

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000L)
        }
    }

    val watchedTargetState: StateFlow<WatchedTargetSnapshot> =
        _selectedTargetPermission.flatMapLatest { selected ->
            if (selected == null) {
                flowOf(WatchedTargetSnapshot())
            } else {
                val permFlow = repository.observePermissionDoc(currentUserId, selected.targetId)
                    .map<LocationPermission?, Pair<LocationPermission?, String?>> { it to null }
                    .catch { error ->
                        val msg = unwrapOrThrowCancellation(error)
                        emit(null to msg)
                    }

                permFlow.flatMapLatest { (perm, permErr) ->
                    val status = PermissionStatus.safeParse(perm?.status)
                    if (perm == null || status == PermissionStatus.REVOKED) {
                        flowOf(
                            WatchedTargetSnapshot(
                                permission = perm ?: selected,
                                connectionState = LiveConnectionState.REVOKED,
                                errorMessage = permErr ?: "Location access has been revoked by the target."
                            )
                        )
                    } else {
                        val sessionFlow = repository.observeLocationSession(selected.targetId)
                            .map<LocationSession?, Pair<LocationSession?, String?>> { it to null }
                            .catch { error ->
                                val msg = unwrapOrThrowCancellation(error)
                                emit(null to msg)
                            }
                        val locationFlow = repository.observeLatestLocation(selected.targetId)
                            .map<LatestLocation?, Pair<LatestLocation?, String?>> { it to null }
                            .catch { error ->
                                val msg = unwrapOrThrowCancellation(error)
                                emit(null to msg)
                            }
                        combine(
                            sessionFlow,
                            locationFlow,
                            tickerFlow,
                            staleTimeoutSeconds,
                            offlineTimeoutSeconds
                        ) { (session, sessionErr), (location, locErr), nowMs, staleSec, offlineSec ->
                            computeWatchedSnapshot(
                                permission = perm,
                                session = session,
                                location = location,
                                nowMs = nowMs,
                                staleTimeoutMs = staleSec * 1000L,
                                offlineTimeoutMs = offlineSec * 1000L,
                                errorMessage = sessionErr ?: locErr
                            )
                        }
                    }
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), WatchedTargetSnapshot())

    init {
        viewModelScope.launch {
            val savedPhone = preferences.savedPhoneNumber.stateIn(viewModelScope).value
            repository.ensureUserProfile(
                displayName = currentUserName,
                email = currentUserEmail,
                phoneNumber = savedPhone
            )
        }
    }

    fun updateLookupQuery(value: String) {
        _lookupQuery.value = value
        _lookupError.value = null
    }

    fun dismissGeneratedRequest() {
        _generatedRequest.value = null
    }

    fun submitTrackLookup() {
        val raw = _lookupQuery.value.trim()
        if (raw.isBlank()) {
            _lookupError.value = "Enter an email address or phone number."
            return
        }
        viewModelScope.launch {
            _isLookingUp.value = true
            _lookupError.value = null
            _generatedRequest.value = null
            val result = repository.lookupTargetByIdentifier(raw)
            result.fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is LookupOutcome.Authorized -> {
                            _isLookingUp.value = false
                            _selectedTargetPermission.value = outcome.permission
                        }
                        is LookupOutcome.NeedsConsent -> {
                            val reqResult = repository.createConsentRequest(
                                targetHint = outcome.targetHint,
                                preResolvedTargetId = outcome.preResolvedTargetId
                            )
                            _isLookingUp.value = false
                            reqResult.fold(
                                onSuccess = { req -> _generatedRequest.value = req },
                                onFailure = { err ->
                                    _lookupError.value = friendlyError(err, "Unable to create consent request.")
                                }
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _isLookingUp.value = false
                    _lookupError.value = friendlyError(err, "Lookup failed. Please check the identifier.")
                }
            )
        }
    }

    fun selectTargetForMap(permission: LocationPermission) {
        _selectedTargetPermission.value = permission
    }

    fun closeMapViewer() {
        _selectedTargetPermission.value = null
    }

    fun openConsentLink(rawInput: String) {
        val token = LiveLocateRepository.extractTokenFromInput(rawInput)
        if (token.length < 12) {
            _incomingConsentState.value = IncomingConsentState.Error("That request link is invalid or incomplete.")
            return
        }
        viewModelScope.launch {
            _incomingConsentState.value = IncomingConsentState.Loading
            val res = repository.getLocationRequest(token)
            res.fold(
                onSuccess = { req ->
                    if (req == null) {
                        _incomingConsentState.value = IncomingConsentState.Error("Location request was not found or has expired.")
                    } else {
                        when (RequestStatus.safeParse(req.status)) {
                            RequestStatus.PENDING -> {
                                _incomingConsentState.value = IncomingConsentState.Review(req)
                            }
                            RequestStatus.APPROVED -> {
                                _incomingConsentState.value = IncomingConsentState.Error("This consent link has already been approved.")
                            }
                            RequestStatus.DECLINED -> {
                                _incomingConsentState.value = IncomingConsentState.Declined(req.requesterName)
                            }
                            RequestStatus.EXPIRED -> {
                                _incomingConsentState.value = IncomingConsentState.Error("This location request has expired.")
                            }
                        }
                    }
                },
                onFailure = { err ->
                    _incomingConsentState.value = IncomingConsentState.Error(
                        friendlyError(err, "Could not load the location request.")
                    )
                }
            )
        }
    }

    fun approveConsentRequest(request: LocationRequest) {
        viewModelScope.launch {
            _incomingConsentState.value = IncomingConsentState.Loading
            val contact = savedPhoneNumber.value.ifBlank { currentUserEmail }
            val res = repository.approveConsentRequest(request, contact)
            res.fold(
                onSuccess = { perm ->
                    _incomingConsentState.value = IncomingConsentState.ApprovedReady(perm)
                },
                onFailure = { err ->
                    _incomingConsentState.value = IncomingConsentState.Error(
                        friendlyError(err, "Unable to save authorization. Please try again.")
                    )
                }
            )
        }
    }

    fun declineConsentRequest(request: LocationRequest) {
        viewModelScope.launch {
            _incomingConsentState.value = IncomingConsentState.Loading
            val res = repository.declineConsentRequest(request.id)
            res.fold(
                onSuccess = {
                    _incomingConsentState.value = IncomingConsentState.Declined(request.requesterName)
                },
                onFailure = { err ->
                    _incomingConsentState.value = IncomingConsentState.Error(
                        friendlyError(err, "Unable to decline request.")
                    )
                }
            )
        }
    }

    fun clearIncomingConsent() {
        _incomingConsentState.value = IncomingConsentState.Idle
    }

    fun revokeAuthorization(permissionId: String, onRevoked: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.revokeAuthorization(permissionId)
            if (res.isSuccess) {
                onRevoked()
            }
        }
    }

    fun savePhoneIdentifier(phone: String) {
        viewModelScope.launch {
            preferences.savePhoneNumber(phone)
            repository.ensureUserProfile(
                displayName = currentUserName,
                email = currentUserEmail,
                phoneNumber = phone
            )
        }
    }

    fun updateTimeouts(staleSec: Long, offlineSec: Long) {
        viewModelScope.launch {
            preferences.updateTimeouts(staleSec, offlineSec)
        }
    }

    private fun computeWatchedSnapshot(
        permission: LocationPermission,
        session: LocationSession?,
        location: LatestLocation?,
        nowMs: Long,
        staleTimeoutMs: Long,
        offlineTimeoutMs: Long,
        errorMessage: String?
    ): WatchedTargetSnapshot {
        val lastUpdateMillis = maxOf(
            location?.gpsTimestamp ?: 0L,
            session?.lastUpdateAt?.toDate()?.time ?: 0L
        ).takeIf { it > 0L }

        val lastHeartbeatMillis = session?.lastHeartbeatAt?.toDate()?.time ?: 0L
        val freshestSignalMs = maxOf(lastUpdateMillis ?: 0L, lastHeartbeatMillis)
        val ageFromUpdateMs = lastUpdateMillis?.let { (nowMs - it).coerceAtLeast(0L) }
        val ageFromSignalMs = if (freshestSignalMs > 0L) (nowMs - freshestSignalMs).coerceAtLeast(0L) else null

        val sessionStatus = SessionStatus.safeParse(session?.status)
        val connectionState = when {
            session == null -> LiveConnectionState.OFFLINE
            sessionStatus == SessionStatus.STOPPED -> LiveConnectionState.STOPPED
            sessionStatus == SessionStatus.OFFLINE -> LiveConnectionState.OFFLINE
            ageFromSignalMs == null -> LiveConnectionState.OFFLINE
            ageFromSignalMs > offlineTimeoutMs -> LiveConnectionState.OFFLINE
            ageFromSignalMs > staleTimeoutMs -> LiveConnectionState.STALE
            else -> LiveConnectionState.LIVE
        }

        return WatchedTargetSnapshot(
            permission = permission,
            session = session,
            location = location,
            connectionState = connectionState,
            lastUpdateAgeMs = ageFromUpdateMs,
            errorMessage = errorMessage
        )
    }

    private fun unwrapOrThrowCancellation(error: Throwable): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        return friendlyError(rootError, "Unable to sync live status.")
    }

    private fun friendlyError(error: Throwable, fallback: String): String {
        val msg = error.message.orEmpty()
        return when {
            msg.contains("PERMISSION_DENIED", ignoreCase = true) ->
                "Access is restricted or authorization was revoked."
            msg.contains("UNAVAILABLE", ignoreCase = true) || msg.contains("network", ignoreCase = true) ->
                "Network connection unavailable. Check your internet connection."
            else -> fallback
        }
    }
}

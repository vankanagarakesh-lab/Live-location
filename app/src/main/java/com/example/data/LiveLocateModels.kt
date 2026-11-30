package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class RequestStatus {
    PENDING, APPROVED, DECLINED, EXPIRED;

    companion object {
        fun safeParse(raw: String?): RequestStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class PermissionStatus {
    ACTIVE, REVOKED;

    companion object {
        fun safeParse(raw: String?): PermissionStatus =
            entries.firstOrNull { it.name == raw } ?: REVOKED
    }
}

enum class SessionStatus {
    ACTIVE, STALE, OFFLINE, STOPPED;

    companion object {
        fun safeParse(raw: String?): SessionStatus =
            entries.firstOrNull { it.name == raw } ?: OFFLINE
    }
}

enum class LiveConnectionState {
    LIVE,
    STALE,
    OFFLINE,
    STOPPED,
    REVOKED
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class IdentityLookup(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val identifierType: String = "EMAIL",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LocationRequest(
    @DocumentId val id: String = "",
    val requesterId: String = "",
    val requesterName: String = "",
    val requesterContact: String = "",
    val targetHint: String = "",
    val targetId: String = "",
    val status: String = RequestStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LocationPermission(
    @DocumentId val id: String = "",
    val requesterId: String = "",
    val requesterName: String = "",
    val requesterContact: String = "",
    val targetId: String = "",
    val targetName: String = "",
    val targetContact: String = "",
    val status: String = PermissionStatus.ACTIVE.name,
    val requestToken: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val revokedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LocationSession(
    @DocumentId val id: String = "",
    val targetId: String = "",
    val status: String = SessionStatus.OFFLINE.name,
    val deviceId: String = "",
    @ServerTimestamp val startedAt: Timestamp? = null,
    @ServerTimestamp val lastUpdateAt: Timestamp? = null,
    @ServerTimestamp val lastHeartbeatAt: Timestamp? = null,
    val endedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TrailPoint(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val ts: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class LatestLocation(
    @DocumentId val id: String = "",
    val targetId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracy: Double = 0.0,
    val speed: Double = 0.0,
    val heading: Double = 0.0,
    val gpsTimestamp: Long = 0L,
    val trail: List<TrailPoint> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface LookupOutcome {
    data class Authorized(
        val permission: LocationPermission,
        val targetDisplayName: String
    ) : LookupOutcome

    data class NeedsConsent(
        val targetHint: String,
        val preResolvedTargetId: String?,
        val preResolvedName: String?
    ) : LookupOutcome
}

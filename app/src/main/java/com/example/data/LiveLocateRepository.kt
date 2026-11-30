package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class LiveLocateRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val secureRandom = SecureRandom()

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfile(
        displayName: String,
        email: String,
        phoneNumber: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val safeName = displayName.trim().ifBlank { email.substringBefore("@").ifBlank { "LiveLocate User" } }.take(80)
        val safeEmail = email.trim().take(160)
        val safePhone = phoneNumber.trim().take(32)
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "phoneNumber" to safePhone,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "phoneNumber" to safePhone,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (safeEmail.isNotBlank()) {
                upsertIdentityHash(uid, safeName, safeEmail, "EMAIL")
            }
            if (safePhone.isNotBlank()) {
                upsertIdentityHash(uid, safeName, safePhone, "PHONE")
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun upsertIdentityHash(
        uid: String,
        displayName: String,
        rawIdentifier: String,
        identifierType: String
    ) {
        val hash = hashIdentifier(rawIdentifier, forcePhone = identifierType == "PHONE") ?: return
        val docRef = db.collection("identity_lookup").document(hash)
        val existing = docRef.get().await()
        if (existing.exists()) {
            if (existing.getString("userId") == uid) {
                docRef.update(
                    mapOf(
                        "displayName" to displayName,
                        "identifierType" to identifierType,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } else {
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "identifierType" to identifierType,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun lookupTargetByIdentifier(rawInput: String): Result<LookupOutcome> {
        val cleaned = rawInput.trim()
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter an email address or phone number."))
        }
        return try {
            val requesterUid = requireUserId()
            val hash = hashIdentifier(cleaned)
                ?: return Result.failure(IllegalArgumentException("Enter a valid email or phone number."))
            val lookupSnap = db.collection("identity_lookup").document(hash).get().await()
            if (!lookupSnap.exists()) {
                return Result.success(
                    LookupOutcome.NeedsConsent(
                        targetHint = cleaned,
                        preResolvedTargetId = null,
                        preResolvedName = null
                    )
                )
            }
            val targetId = lookupSnap.getString("userId").orEmpty()
            val targetName = lookupSnap.getString("displayName").orEmpty().ifBlank { cleaned }
            if (targetId.isBlank()) {
                return Result.success(LookupOutcome.NeedsConsent(cleaned, null, null))
            }
            val permId = "${requesterUid}__${targetId}"
            val permSnap = db.collection("location_permissions").document(permId).get().await()
            if (permSnap.exists()) {
                val permission = permSnap.toObject(
                    LocationPermission::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (permission != null && PermissionStatus.safeParse(permission.status) == PermissionStatus.ACTIVE) {
                    return Result.success(
                        LookupOutcome.Authorized(
                            permission = permission,
                            targetDisplayName = permission.targetName.ifBlank { targetName }
                        )
                    )
                }
            }
            Result.success(
                LookupOutcome.NeedsConsent(
                    targetHint = cleaned,
                    preResolvedTargetId = targetId,
                    preResolvedName = targetName
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "identity_lookup")
            Result.failure(e)
        }
    }

    suspend fun createConsentRequest(
        targetHint: String,
        preResolvedTargetId: String? = null
    ): Result<LocationRequest> {
        val requester = auth.currentUser
            ?: return Result.failure(IllegalStateException("You must sign in first."))
        val safeHint = targetHint.trim().take(160)
        if (safeHint.isBlank()) {
            return Result.failure(IllegalArgumentException("Target identifier cannot be blank."))
        }
        val token = generateSecureToken()
        val path = "location_requests/$token"
        return try {
            val requesterName = requester.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: requester.email?.substringBefore("@")
                ?: "LiveLocate User"
            val requesterContact = requester.email?.trim()?.takeIf { it.isNotBlank() }
                ?: requesterName
            val payload = mapOf(
                "requesterId" to requester.uid,
                "requesterName" to requesterName.take(80),
                "requesterContact" to requesterContact.take(160),
                "targetHint" to safeHint,
                "targetId" to (preResolvedTargetId?.take(128) ?: ""),
                "status" to RequestStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("location_requests").document(token).set(payload).await()
            val created = db.collection("location_requests").document(token).get().await()
                .toObject(LocationRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: LocationRequest(
                    id = token,
                    requesterId = requester.uid,
                    requesterName = requesterName,
                    requesterContact = requesterContact,
                    targetHint = safeHint,
                    targetId = preResolvedTargetId.orEmpty(),
                    status = RequestStatus.PENDING.name
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun getLocationRequest(token: String): Result<LocationRequest?> {
        val cleanToken = extractTokenFromInput(token)
        if (cleanToken.length < 12) {
            return Result.failure(IllegalArgumentException("Invalid or incomplete request link."))
        }
        val path = "location_requests/$cleanToken"
        return try {
            requireUserId()
            val snap = db.collection("location_requests").document(cleanToken).get().await()
            if (!snap.exists()) {
                Result.success(null)
            } else {
                Result.success(
                    snap.toObject(
                        LocationRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun approveConsentRequest(
        request: LocationRequest,
        targetPhoneOrEmail: String
    ): Result<LocationPermission> {
        val targetUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Sign in with Google first."))
        val token = request.id
        val permId = "${request.requesterId}__${targetUser.uid}"
        return try {
            val targetName = (targetUser.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: targetUser.email?.substringBefore("@")
                ?: "LiveLocate User").take(80)
            val targetContact = targetPhoneOrEmail.trim()
                .ifBlank { targetUser.email ?: targetName }
                .take(160)

            // 1. Update request if still PENDING
            if (RequestStatus.safeParse(request.status) == RequestStatus.PENDING) {
                db.collection("location_requests").document(token).update(
                    mapOf(
                        "targetId" to targetUser.uid,
                        "status" to RequestStatus.APPROVED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // 2. Create or re-activate persistent authorization
            val permRef = db.collection("location_permissions").document(permId)
            val existingPerm = permRef.get().await()
            if (existingPerm.exists()) {
                permRef.update(
                    mapOf(
                        "status" to PermissionStatus.ACTIVE.name,
                        "requestToken" to token,
                        "requesterName" to request.requesterName.take(80),
                        "requesterContact" to request.requesterContact.take(160),
                        "targetName" to targetName,
                        "targetContact" to targetContact,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                permRef.set(
                    mapOf(
                        "requesterId" to request.requesterId,
                        "requesterName" to request.requesterName.take(80),
                        "requesterContact" to request.requesterContact.take(160),
                        "targetId" to targetUser.uid,
                        "targetName" to targetName,
                        "targetContact" to targetContact,
                        "status" to PermissionStatus.ACTIVE.name,
                        "requestToken" to token,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val saved = permRef.get().await().toObject(
                LocationPermission::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: LocationPermission(
                id = permId,
                requesterId = request.requesterId,
                requesterName = request.requesterName,
                requesterContact = request.requesterContact,
                targetId = targetUser.uid,
                targetName = targetName,
                targetContact = targetContact,
                status = PermissionStatus.ACTIVE.name,
                requestToken = token
            )
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "location_permissions/$permId")
            Result.failure(e)
        }
    }

    suspend fun declineConsentRequest(token: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            db.collection("location_requests").document(token).update(
                mapOf(
                    "targetId" to uid,
                    "status" to RequestStatus.DECLINED.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "location_requests/$token")
            Result.failure(e)
        }
    }

    suspend fun revokeAuthorization(permissionId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("location_permissions").document(permissionId).update(
                mapOf(
                    "status" to PermissionStatus.REVOKED.name,
                    "revokedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "location_permissions/$permissionId")
            Result.failure(e)
        }
    }

    fun observeMyProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    fun observeSentRequests(requesterId: String): Flow<List<LocationRequest>> = flow {
        val path = "location_requests"
        emitAll(
            db.collection(path)
                .whereEqualTo("requesterId", requesterId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(LocationRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, requesterId)
                    throw error
                }
        )
    }

    fun observeRequesterAuthorizations(requesterId: String): Flow<List<LocationPermission>> = flow {
        val path = "location_permissions"
        emitAll(
            db.collection(path)
                .whereEqualTo("requesterId", requesterId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(LocationPermission::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, requesterId)
                    throw error
                }
        )
    }

    fun observeTargetAuthorizations(targetId: String): Flow<List<LocationPermission>> = flow {
        val path = "location_permissions"
        emitAll(
            db.collection(path)
                .whereEqualTo("targetId", targetId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(LocationPermission::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, targetId)
                    throw error
                }
        )
    }

    fun observePermissionDoc(requesterId: String, targetId: String): Flow<LocationPermission?> = flow {
        val permId = "${requesterId}__${targetId}"
        val path = "location_permissions/$permId"
        emitAll(
            db.collection("location_permissions").document(permId)
                .snapshots()
                .map { it.toObject(LocationPermission::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, requesterId)
                    throw error
                }
        )
    }

    fun observeLocationSession(targetId: String): Flow<LocationSession?> = flow {
        val uid = auth.currentUser?.uid ?: ""
        val path = "location_sessions/$targetId"
        emitAll(
            db.collection("location_sessions").document(targetId)
                .snapshots()
                .map { it.toObject(LocationSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeLatestLocation(targetId: String): Flow<LatestLocation?> = flow {
        val uid = auth.currentUser?.uid ?: ""
        val path = "latest_locations/$targetId"
        emitAll(
            db.collection("latest_locations").document(targetId)
                .snapshots()
                .map { it.toObject(LatestLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    // --- Foreground Location Service writes (Target device) ---

    suspend fun startOrResumeSession(deviceId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "location_sessions/$uid"
        return try {
            val docRef = db.collection("location_sessions").document(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "status" to SessionStatus.ACTIVE.name,
                        "deviceId" to deviceId.take(128),
                        "startedAt" to FieldValue.serverTimestamp(),
                        "lastUpdateAt" to FieldValue.serverTimestamp(),
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "targetId" to uid,
                        "status" to SessionStatus.ACTIVE.name,
                        "deviceId" to deviceId.take(128),
                        "startedAt" to FieldValue.serverTimestamp(),
                        "lastUpdateAt" to FieldValue.serverTimestamp(),
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun pushRealGpsLocation(
        latitude: Double,
        longitude: Double,
        accuracy: Double,
        speed: Double,
        heading: Double,
        gpsTimestamp: Long,
        deviceId: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val safeLat = latitude.coerceIn(-90.0, 90.0)
        val safeLng = longitude.coerceIn(-180.0, 180.0)
        val safeAccuracy = accuracy.coerceIn(0.0, 10000.0)
        val safeSpeed = speed.coerceIn(0.0, 500.0)
        val safeHeading = ((heading % 360.0) + 360.0) % 360.0
        val safeTs = if (gpsTimestamp > 0L) gpsTimestamp else System.currentTimeMillis()
        val locPath = "latest_locations/$uid"

        return try {
            val locRef = db.collection("latest_locations").document(uid)
            val existingSnap = locRef.get().await()
            val existingLoc = if (existingSnap.exists()) {
                existingSnap.toObject(LatestLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null

            val currentTrail = existingLoc?.trail.orEmpty().toMutableList()
            val lastPoint = currentTrail.lastOrNull()
            val shouldAppend = lastPoint == null ||
                distanceMeters(lastPoint.lat, lastPoint.lng, safeLat, safeLng) >= 3.0
            if (shouldAppend) {
                currentTrail.add(TrailPoint(lat = safeLat, lng = safeLng, ts = safeTs))
            }
            val boundedTrail = currentTrail.takeLast(25).map { point ->
                mapOf("lat" to point.lat, "lng" to point.lng, "ts" to point.ts)
            }

            if (existingSnap.exists()) {
                locRef.update(
                    mapOf(
                        "latitude" to safeLat,
                        "longitude" to safeLng,
                        "accuracy" to safeAccuracy,
                        "speed" to safeSpeed,
                        "heading" to safeHeading,
                        "gpsTimestamp" to safeTs,
                        "trail" to boundedTrail,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                locRef.set(
                    mapOf(
                        "targetId" to uid,
                        "latitude" to safeLat,
                        "longitude" to safeLng,
                        "accuracy" to safeAccuracy,
                        "speed" to safeSpeed,
                        "heading" to safeHeading,
                        "gpsTimestamp" to safeTs,
                        "trail" to boundedTrail,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Update session lastUpdateAt + lastHeartbeatAt
            val sessionRef = db.collection("location_sessions").document(uid)
            val sessionSnap = sessionRef.get().await()
            if (sessionSnap.exists()) {
                sessionRef.update(
                    mapOf(
                        "status" to SessionStatus.ACTIVE.name,
                        "lastUpdateAt" to FieldValue.serverTimestamp(),
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                sessionRef.set(
                    mapOf(
                        "targetId" to uid,
                        "status" to SessionStatus.ACTIVE.name,
                        "deviceId" to deviceId.take(128),
                        "startedAt" to FieldValue.serverTimestamp(),
                        "lastUpdateAt" to FieldValue.serverTimestamp(),
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, locPath)
            Result.failure(e)
        }
    }

    suspend fun sendHeartbeat(deviceId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "location_sessions/$uid"
        return try {
            val sessionRef = db.collection("location_sessions").document(uid)
            val snap = sessionRef.get().await()
            if (snap.exists()) {
                sessionRef.update(
                    mapOf(
                        "status" to SessionStatus.ACTIVE.name,
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                startOrResumeSession(deviceId)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markSessionStopped(status: SessionStatus): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "location_sessions/$uid"
        return try {
            val sessionRef = db.collection("location_sessions").document(uid)
            val snap = sessionRef.get().await()
            if (snap.exists()) {
                sessionRef.update(
                    mapOf(
                        "status" to status.name,
                        "endedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun handleFlowError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    private fun generateSecureToken(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val chars = CharArray(24)
        for (i in chars.indices) {
            chars[i] = alphabet[secureRandom.nextInt(alphabet.length)]
        }
        return String(chars)
    }

    companion object {
        fun buildDeepLinkUrl(token: String): String = "https://livelocate.app/request/$token"
        fun buildAppSchemeUrl(token: String): String = "livelocate://request/$token"

        fun extractTokenFromInput(input: String): String {
            val trimmed = input.trim()
            return when {
                trimmed.contains("/request/") -> trimmed.substringAfterLast("/request/").substringBefore("?").substringBefore("/")
                trimmed.startsWith("livelocate://request/") -> trimmed.substringAfter("livelocate://request/").substringBefore("?")
                else -> trimmed
            }.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        }

        fun hashIdentifier(raw: String, forcePhone: Boolean = false): String? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val canonical = if (!forcePhone && trimmed.contains("@")) {
                "email:${trimmed.lowercase()}"
            } else {
                val digits = trimmed.filter { it.isDigit() }
                if (digits.length < 7) return null
                "phone:$digits"
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}

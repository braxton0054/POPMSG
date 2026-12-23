package com.example.online.data

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.example.data.gradientPairForKey
import com.example.online.crypto.OnlineCrypto
import com.example.online.crypto.OnlineSessionStore
import com.example.online.service.OnlineConnectionService
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Handles Google/Firebase session bootstrap, profile sync, phone/handle claims, and sign-out.
 */
internal class OnlineSessionManager(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val dao: OnlineDao,
    private val crypto: OnlineCrypto,
    private val sessionStore: OnlineSessionStore,
    private val isBackgroundOnlineEnabled: () -> Boolean,
    private val onSessionReady: (userId: String, localPublicKeyB64: String) -> Unit,
    private val onBeforeLogout: () -> Unit,
    private val emitEvent: (String) -> Unit
) {
    private val sessionMutex = Mutex()

    private val _session = MutableStateFlow<OnlineAuthSession?>(null)
    val session: StateFlow<OnlineAuthSession?> = _session.asStateFlow()

    fun clearSession() {
        _session.value = null
    }

    suspend fun restoreSession() {
        val firebaseUser = auth.currentUser ?: return
        initializeSessionForUser(
            uid = firebaseUser.uid,
            email = firebaseUser.email.orEmpty(),
            displayName = firebaseUser.displayName.orEmpty()
        )
    }

    suspend fun initializeSessionForUser(
        uid: String,
        email: String,
        displayName: String
    ): Result<OnlineAuthSession> = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            if (auth.currentUser?.uid != uid) {
                return@withLock Result.failure(IllegalStateException("Signed-in user mismatch"))
            }
            val userDocRef = db.collection("users").document(uid)
            val profileDocRef = db.collection("profiles").document(uid)
            var currentPath = userDocRef.path

            try {
                val (localPub, localFp) = crypto.getOrCreateIdentityKeyPair(uid)
                val now = System.currentTimeMillis()
                val snapshot = userDocRef.get().await()

                val user: OnlineDirectoryUser = if (snapshot.exists()) {
                    val existingUsername = snapshot.getString("username")
                        ?.takeIf { it.isNotBlank() }
                        ?: email.substringBefore('@').ifBlank { "user_${uid.take(6)}" }
                    val handleKey = snapshot.getString("handleKey")
                        ?.takeIf { it.isNotBlank() }
                        ?: OnlineHandleHelper.toDirectoryHandleKey(existingUsername)
                            .ifBlank { "user_${uid.take(6)}" }
                    val existingDisplay = snapshot.getString("displayName")
                        ?.takeIf { it.isNotBlank() }
                        ?: displayName.ifBlank { existingUsername }
                    val existingBio = snapshot.getString("bio").orEmpty().take(256)
                    val (defaultStart, defaultEnd) = gradientPairForKey(uid)
                    val gradStart = (snapshot.get("avatarGradientStart") as? Number)?.toLong() ?: defaultStart
                    val gradEnd = (snapshot.get("avatarGradientEnd") as? Number)?.toLong() ?: defaultEnd
                    val createdTs = snapshot.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val createdMs = createdTs?.toDate()?.time ?: now

                    if (createdTs != null && snapshot.getString("handleKey") != null) {
                        val updateFields = mapOf(
                            "username" to existingUsername.take(64),
                            "handleKey" to handleKey,
                            "publicKeyB64" to localPub,
                            "publicKeyFingerprint" to localFp,
                            "isOnline" to true,
                            "lastSeenAt" to now,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        currentPath = userDocRef.path
                        userDocRef.update(updateFields).await()

                        currentPath = profileDocRef.path
                        val profileSnap = profileDocRef.get().await()
                        if (profileSnap.exists() && profileSnap.getTimestamp("createdAt") != null) {
                            profileDocRef.update(updateFields).await()
                        } else {
                            profileDocRef.set(
                                buildProfilePayload(
                                    uid, existingUsername, handleKey, existingDisplay, existingBio,
                                    localPub, localFp, gradStart, gradEnd, now, createdTs
                                )
                            ).await()
                        }

                        val dirRef = db.collection("directory").document(handleKey)
                        currentPath = dirRef.path
                        val dirSnap = dirRef.get().await()
                        if (dirSnap.exists() && dirSnap.getString("userId") == uid) {
                            dirRef.update(
                                mapOf(
                                    "username" to existingUsername.take(64),
                                    "displayName" to existingDisplay.take(128),
                                    "publicKeyB64" to localPub,
                                    "publicKeyFingerprint" to localFp,
                                    "isOnline" to true,
                                    "lastSeenAt" to now,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        } else if (!dirSnap.exists()) {
                            dirRef.set(
                                buildProfilePayload(
                                    uid, existingUsername, handleKey, existingDisplay, existingBio,
                                    localPub, localFp, gradStart, gradEnd, now, createdTs
                                )
                            ).await()
                        }
                    } else {
                        val fullPayload = buildProfilePayload(
                            uid, existingUsername, handleKey, existingDisplay, existingBio,
                            localPub, localFp, gradStart, gradEnd, now, FieldValue.serverTimestamp()
                        )
                        currentPath = userDocRef.path
                        userDocRef.delete().await()
                        userDocRef.set(fullPayload).await()
                        currentPath = profileDocRef.path
                        if (profileDocRef.get().await().exists()) profileDocRef.delete().await()
                        profileDocRef.set(fullPayload).await()
                        val dirRef = db.collection("directory").document(handleKey)
                        currentPath = dirRef.path
                        if (!dirRef.get().await().exists()) {
                            dirRef.set(fullPayload).await()
                        }
                    }

                    OnlineDirectoryUser(
                        userId = uid,
                        username = existingUsername,
                        displayName = existingDisplay,
                        bio = existingBio,
                        publicKeyB64 = localPub,
                        publicKeyFingerprint = localFp,
                        avatarGradientStart = gradStart,
                        avatarGradientEnd = gradEnd,
                        isOnline = true,
                        lastSeenAt = now,
                        createdAt = createdMs
                    )
                } else {
                    val baseHandle = email.substringBefore('@').trim().ifBlank { "user_${uid.take(6)}" }.take(48)
                    val baseKey = OnlineHandleHelper.toDirectoryHandleKey(baseHandle).ifBlank { "user_${uid.take(8)}" }
                    currentPath = "directory/$baseKey"
                    val baseTakenByOther = runCatching {
                        val snap = db.collection("directory").document(baseKey).get().await()
                        snap.exists() && snap.getString("userId") != uid
                    }.getOrDefault(false)

                    val finalHandle = if (baseTakenByOther) "${baseHandle.take(40)}_${uid.take(5).lowercase()}" else baseHandle
                    val finalKey = if (baseTakenByOther) "${baseKey.take(48)}_${uid.take(5).lowercase()}" else baseKey
                    val finalDisplay = displayName.ifBlank { finalHandle }.take(128)
                    val (gradStart, gradEnd) = gradientPairForKey(uid)

                    val payload = buildProfilePayload(
                        uid, finalHandle, finalKey, finalDisplay, "",
                        localPub, localFp, gradStart, gradEnd, now, FieldValue.serverTimestamp()
                    )

                    currentPath = userDocRef.path
                    userDocRef.set(payload).await()
                    currentPath = profileDocRef.path
                    profileDocRef.set(payload).await()
                    currentPath = "directory/$finalKey"
                    db.collection("directory").document(finalKey).set(payload).await()

                    OnlineDirectoryUser(
                        userId = uid,
                        username = finalHandle,
                        displayName = finalDisplay,
                        bio = "",
                        publicKeyB64 = localPub,
                        publicKeyFingerprint = localFp,
                        avatarGradientStart = gradStart,
                        avatarGradientEnd = gradEnd,
                        isOnline = true,
                        lastSeenAt = now,
                        createdAt = now
                    )
                }

                dao.upsertProfile(
                    OnlineProfileEntity(
                        userId = user.userId,
                        username = user.username,
                        displayName = user.displayName,
                        bio = user.bio,
                        publicKeyB64 = localPub,
                        publicKeyFingerprint = localFp,
                        avatarGradientStart = user.avatarGradientStart,
                        avatarGradientEnd = user.avatarGradientEnd,
                        createdAt = user.createdAt,
                        lastSeenAt = now
                    )
                )

                val session = OnlineAuthSession(
                    userId = user.userId,
                    email = email,
                    username = user.username,
                    displayName = user.displayName,
                    publicKeyB64 = localPub,
                    publicKeyFingerprint = localFp,
                    accessToken = "firebase_auth_token",
                    refreshToken = ""
                )
                sessionStore.saveSession(session)
                _session.value = session
                onSessionReady(user.userId, localPub)
                OnlineConnectionService.syncServiceState(
                    context = context,
                    isSignedIn = true,
                    backgroundEnabled = isBackgroundOnlineEnabled()
                )
                Result.success(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                emitEvent(e.localizedMessage ?: "Failed to sync Online Chat profile")
                Result.failure(e)
            }
        }
    }

    suspend fun updatePhoneUsername(rawPhoneOrHandle: String): Result<OnlineAuthSession> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                val (cleanHandle, newHandleKey) = OnlineHandleHelper.validatePhoneOrHandle(rawPhoneOrHandle)
                    .getOrElse { return@withLock Result.failure(it) }

                var currentPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
                try {
                    val uid = auth.currentUser?.uid
                        ?: throw IllegalStateException("Please sign in with Google first.")
                    val current = _session.value
                        ?: return@withLock Result.failure(IllegalStateException("Session is still loading, try again."))

                    val newDirRef = db.collection("directory").document(newHandleKey)
                    currentPath = newDirRef.path
                    val existingDir = newDirRef.get().await()
                    if (existingDir.exists() && existingDir.getString("userId") != uid) {
                        return@withLock Result.failure(
                            IllegalStateException("That phone number or handle is already claimed by another user.")
                        )
                    }

                    val now = System.currentTimeMillis()
                    val userDocRef = db.collection("users").document(uid)
                    val profileDocRef = db.collection("profiles").document(uid)
                    currentPath = userDocRef.path
                    val userSnap = userDocRef.get().await()
                    val oldHandleKey = userSnap.getString("handleKey")
                        ?: OnlineHandleHelper.toDirectoryHandleKey(current.username)
                    val createdTs = userSnap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val bio = userSnap.getString("bio").orEmpty()
                    val (defaultS, defaultE) = gradientPairForKey(uid)
                    val gradStart = (userSnap.get("avatarGradientStart") as? Number)?.toLong() ?: defaultS
                    val gradEnd = (userSnap.get("avatarGradientEnd") as? Number)?.toLong() ?: defaultE

                    val updateFields = mapOf(
                        "username" to cleanHandle,
                        "handleKey" to newHandleKey,
                        "isOnline" to true,
                        "lastSeenAt" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    userDocRef.update(updateFields).await()

                    currentPath = profileDocRef.path
                    if (profileDocRef.get().await().exists()) {
                        profileDocRef.update(updateFields).await()
                    } else {
                        profileDocRef.set(
                            buildProfilePayload(
                                uid, cleanHandle, newHandleKey, current.displayName, bio,
                                current.publicKeyB64, current.publicKeyFingerprint,
                                gradStart, gradEnd, now, createdTs ?: FieldValue.serverTimestamp()
                            )
                        ).await()
                    }

                    currentPath = newDirRef.path
                    if (existingDir.exists()) {
                        newDirRef.update(
                            mapOf(
                                "username" to cleanHandle,
                                "displayName" to current.displayName.take(128),
                                "publicKeyB64" to current.publicKeyB64,
                                "publicKeyFingerprint" to current.publicKeyFingerprint,
                                "isOnline" to true,
                                "lastSeenAt" to now,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        newDirRef.set(
                            buildProfilePayload(
                                uid, cleanHandle, newHandleKey, current.displayName, bio,
                                current.publicKeyB64, current.publicKeyFingerprint,
                                gradStart, gradEnd, now, createdTs ?: FieldValue.serverTimestamp()
                            )
                        ).await()
                    }

                    if (oldHandleKey.isNotBlank() && oldHandleKey != newHandleKey) {
                        val oldDirRef = db.collection("directory").document(oldHandleKey)
                        currentPath = oldDirRef.path
                        val oldSnap = oldDirRef.get().await()
                        if (oldSnap.exists() && oldSnap.getString("userId") == uid) {
                            oldDirRef.delete().await()
                        }
                    }

                    val existingRoomProfile = dao.getProfile(uid)
                    dao.upsertProfile(
                        OnlineProfileEntity(
                            userId = uid,
                            username = cleanHandle,
                            displayName = current.displayName,
                            bio = bio,
                            publicKeyB64 = current.publicKeyB64,
                            publicKeyFingerprint = current.publicKeyFingerprint,
                            avatarGradientStart = existingRoomProfile?.avatarGradientStart ?: gradStart,
                            avatarGradientEnd = existingRoomProfile?.avatarGradientEnd ?: gradEnd,
                            createdAt = existingRoomProfile?.createdAt ?: (createdTs?.toDate()?.time ?: now),
                            lastSeenAt = now
                        )
                    )

                    val updatedSession = current.copy(username = cleanHandle)
                    sessionStore.saveSession(updatedSession)
                    _session.value = updatedSession
                    Result.success(updatedSession)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.UPDATE, currentPath)
                    Result.failure(e)
                }
            }
        }

    suspend fun logout(credentialManager: CredentialManager? = null) = withContext(Dispatchers.IO + NonCancellable) {
        val current = _session.value
        val activeUid = auth.currentUser?.uid ?: current?.userId
        onBeforeLogout()
        if (!activeUid.isNullOrBlank()) {
            val offlineUpdate = mapOf(
                "isOnline" to false,
                "lastSeenAt" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                db.collection("users").document(activeUid).update(offlineUpdate).await()
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "users/$activeUid")
            }
            try {
                db.collection("profiles").document(activeUid).update(offlineUpdate).await()
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "profiles/$activeUid")
            }
            val handleKey = current?.username?.let { OnlineHandleHelper.toDirectoryHandleKey(it) }.orEmpty()
            if (handleKey.isNotBlank()) {
                try {
                    db.collection("directory").document(handleKey).update(offlineUpdate).await()
                } catch (_: Exception) {
                }
            }
        }
        try {
            credentialManager?.clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Exception) {
        } finally {
            sessionStore.clear()
            _session.value = null
            auth.signOut()
        }
    }

    private fun buildProfilePayload(
        uid: String,
        username: String,
        handleKey: String,
        displayName: String,
        bio: String,
        publicKeyB64: String,
        fingerprint: String,
        gradStart: Long,
        gradEnd: Long,
        now: Long,
        createdAtValue: Any
    ): Map<String, Any> = mapOf(
        "userId" to uid,
        "username" to username.take(64),
        "handleKey" to handleKey.take(128),
        "displayName" to displayName.take(128),
        "bio" to bio.take(256),
        "publicKeyB64" to publicKeyB64.take(512),
        "publicKeyFingerprint" to fingerprint.take(128),
        "avatarGradientStart" to gradStart,
        "avatarGradientEnd" to gradEnd,
        "isOnline" to true,
        "lastSeenAt" to now,
        "createdAt" to createdAtValue,
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

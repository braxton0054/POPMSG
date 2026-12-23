package com.example.online.data

import android.content.Context
import com.example.data.gradientPairForKey
import com.example.data.normalizeAddressKey
import com.example.sms.SmsDataSource
import com.example.sms.SmsPermissions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Manages directory search, peer lookup by address, local contact resolution,
 * presence refresh, and conversation CRUD for Online Chat.
 */
internal class OnlineDirectoryManager(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val dao: OnlineDao
) {
    private val _discoveredPeersByAddressKey = MutableStateFlow<Map<String, OnlineDirectoryUser>>(emptyMap())
    val discoveredPeersByAddressKey: StateFlow<Map<String, OnlineDirectoryUser>> =
        _discoveredPeersByAddressKey.asStateFlow()

    suspend fun searchUsers(query: String): Result<List<OnlineDirectoryUser>> = withContext(Dispatchers.IO) {
        val raw = query.trim()
        if (raw.isBlank()) return@withContext Result.success(emptyList())

        var currentPath = "directory"
        try {
            val meUid = auth.currentUser?.uid
                ?: throw IllegalStateException("Please sign in with Google first.")
            val results = linkedMapOf<String, OnlineDirectoryUser>()

            val handleKey = OnlineHandleHelper.toDirectoryHandleKey(raw)
            if (handleKey.isNotBlank()) {
                val dirRef = db.collection("directory").document(handleKey)
                currentPath = dirRef.path
                val dirSnap = dirRef.get().await()
                if (dirSnap.exists()) {
                    parseDirectoryDoc(dirSnap, meUid)?.let { results[it.userId] = it }
                }
            }

            val cleanedId = raw.removePrefix("@").trim()
            if (results.isEmpty() && Regex("^[a-zA-Z0-9_\\-]{8,128}$").matches(cleanedId) && cleanedId != meUid) {
                val profRef = db.collection("profiles").document(cleanedId)
                currentPath = profRef.path
                val profSnap = profRef.get().await()
                if (profSnap.exists()) {
                    parseDirectoryDoc(profSnap, meUid)?.let { results[it.userId] = it }
                }
            }

            Result.success(results.values.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, currentPath)
            Result.failure(e)
        }
    }

    suspend fun lookupOnlinePeerByAddress(rawAddress: String): OnlineDirectoryUser? =
        withContext(Dispatchers.IO) {
            val addrKey = normalizeAddressKey(rawAddress)
            val handleKey = OnlineHandleHelper.toDirectoryHandleKey(rawAddress)
            val meUid = auth.currentUser?.uid

            if (!meUid.isNullOrBlank() && handleKey.isNotBlank()) {
                val dirRef = db.collection("directory").document(handleKey)
                try {
                    val snap = dirRef.get().await()
                    if (snap.exists()) {
                        parseDirectoryDoc(snap, meUid)?.let { found ->
                            cacheDiscoveredPeer(addrKey, found)
                            return@withContext found
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.GET, dirRef.path)
                }
            }

            if (addrKey.isNotBlank()) {
                val localContact = dao.getContactsList().firstOrNull {
                    normalizeAddressKey(it.username) == addrKey
                }
                if (localContact != null && localContact.userId != meUid) {
                    val user = OnlineDirectoryUser(
                        userId = localContact.userId,
                        username = localContact.username,
                        displayName = localContact.displayName,
                        bio = localContact.bio,
                        publicKeyB64 = localContact.publicKeyB64,
                        publicKeyFingerprint = localContact.publicKeyFingerprint,
                        avatarGradientStart = localContact.avatarGradientStart,
                        avatarGradientEnd = localContact.avatarGradientEnd,
                        isOnline = localContact.isOnline,
                        lastSeenAt = localContact.lastSeenAt
                    )
                    cacheDiscoveredPeer(addrKey, user)
                    return@withContext user
                }
                val localConv = dao.getConversationsList().firstOrNull {
                    normalizeAddressKey(it.peerUsername) == addrKey
                }
                if (localConv != null && localConv.peerUserId != meUid) {
                    val user = OnlineDirectoryUser(
                        userId = localConv.peerUserId,
                        username = localConv.peerUsername,
                        displayName = localConv.peerDisplayName,
                        publicKeyB64 = localConv.peerPublicKeyB64,
                        publicKeyFingerprint = localConv.peerFingerprint,
                        avatarGradientStart = localConv.avatarGradientStart,
                        avatarGradientEnd = localConv.avatarGradientEnd
                    )
                    cacheDiscoveredPeer(addrKey, user)
                    return@withContext user
                }
            }
            null
        }

    suspend fun resolveLocalContactDisplayName(phoneUsername: String, defaultName: String): String {
        return withContext(Dispatchers.IO) {
            if (!SmsPermissions.hasReadContacts(context)) return@withContext defaultName
            val deviceContacts = SmsDataSource(context).loadDeviceContacts()
            val normalizedTarget = normalizeAddressKey(phoneUsername)
            val matched = deviceContacts.firstOrNull { normalizeAddressKey(it.phoneNumber) == normalizedTarget }
            matched?.displayName?.takeIf { it.isNotBlank() } ?: defaultName
        }
    }

    suspend fun addContact(user: OnlineDirectoryUser) = withContext(Dispatchers.IO) {
        val existing = dao.getContact(user.userId)
        val resolvedName = resolveLocalContactDisplayName(user.username, user.displayName)
        dao.upsertContact(
            OnlineContactEntity(
                userId = user.userId,
                username = user.username,
                displayName = resolvedName,
                bio = user.bio,
                publicKeyB64 = user.publicKeyB64,
                publicKeyFingerprint = user.publicKeyFingerprint,
                avatarGradientStart = user.avatarGradientStart,
                avatarGradientEnd = user.avatarGradientEnd,
                isOnline = user.isOnline,
                lastSeenAt = user.lastSeenAt,
                keyVerified = existing?.keyVerified ?: false
            )
        )
    }

    suspend fun removeContact(userId: String) = withContext(Dispatchers.IO) {
        dao.deleteContact(userId)
    }

    suspend fun verifyContactKey(userId: String, verified: Boolean) = withContext(Dispatchers.IO) {
        dao.setContactKeyVerified(userId, verified)
    }

    suspend fun refreshContactsPresence() = withContext(Dispatchers.IO) {
        if (auth.currentUser?.uid.isNullOrBlank()) return@withContext
        val convIds = dao.getContactIds()
        convIds.forEach { uid ->
            val path = "profiles/$uid"
            try {
                val doc = db.collection("profiles").document(uid).get().await()
                if (doc.exists()) {
                    val online = doc.getBoolean("isOnline") ?: false
                    val lastSeen = (doc.get("lastSeenAt") as? Number)?.toLong() ?: 0L
                    dao.updateContactPresence(uid, online, lastSeen)
                    val uname = doc.getString("username").orEmpty()
                    val remoteDname = doc.getString("displayName").orEmpty()
                    if (uname.isNotBlank()) {
                        val resolvedName = resolveLocalContactDisplayName(uname, remoteDname.ifBlank { uname })
                        val existingContact = dao.getContact(uid)
                        if (existingContact != null &&
                            (existingContact.username != uname || existingContact.displayName != resolvedName)
                        ) {
                            dao.upsertContact(
                                existingContact.copy(
                                    username = uname,
                                    displayName = resolvedName,
                                    isOnline = online,
                                    lastSeenAt = lastSeen
                                )
                            )
                        }
                        val existingConv = dao.getConversation(uid)
                        if (existingConv != null &&
                            (existingConv.peerUsername != uname || existingConv.peerDisplayName != resolvedName)
                        ) {
                            dao.upsertConversation(
                                existingConv.copy(
                                    peerUsername = uname,
                                    peerDisplayName = resolvedName
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, path)
            }
        }
    }

    suspend fun ensureConversation(user: OnlineDirectoryUser): OnlineConversationEntity =
        withContext(Dispatchers.IO) {
            val resolvedName = resolveLocalContactDisplayName(user.username, user.displayName)
            val resolvedUser = user.copy(displayName = resolvedName)
            addContact(resolvedUser)
            val existing = dao.getConversation(user.userId)
            if (existing != null) {
                val updated = existing.copy(
                    peerUsername = user.username,
                    peerDisplayName = resolvedName,
                    peerPublicKeyB64 = user.publicKeyB64.ifBlank { existing.peerPublicKeyB64 },
                    peerFingerprint = user.publicKeyFingerprint.ifBlank { existing.peerFingerprint }
                )
                dao.upsertConversation(updated)
                return@withContext updated
            }
            val created = OnlineConversationEntity(
                peerUserId = user.userId,
                peerUsername = user.username,
                peerDisplayName = resolvedName,
                peerPublicKeyB64 = user.publicKeyB64,
                peerFingerprint = user.publicKeyFingerprint,
                avatarGradientStart = user.avatarGradientStart,
                avatarGradientEnd = user.avatarGradientEnd
            )
            dao.upsertConversation(created)
            created
        }

    suspend fun ensureConversationFromContact(contact: OnlineContactEntity): OnlineConversationEntity =
        ensureConversation(
            OnlineDirectoryUser(
                userId = contact.userId,
                username = contact.username,
                displayName = contact.displayName,
                bio = contact.bio,
                publicKeyB64 = contact.publicKeyB64,
                publicKeyFingerprint = contact.publicKeyFingerprint,
                avatarGradientStart = contact.avatarGradientStart,
                avatarGradientEnd = contact.avatarGradientEnd,
                isOnline = contact.isOnline,
                lastSeenAt = contact.lastSeenAt
            )
        )

    suspend fun ensureLocalConversationExists(peerUserId: String) {
        if (dao.getConversation(peerUserId) != null) return
        val contact = dao.getContact(peerUserId)
        if (contact != null) {
            ensureConversationFromContact(contact)
            return
        }
        val path = "profiles/$peerUserId"
        val remote = try {
            val doc = db.collection("profiles").document(peerUserId).get().await()
            if (doc.exists()) {
                val (s, e) = gradientPairForKey(peerUserId)
                OnlineDirectoryUser(
                    userId = peerUserId,
                    username = doc.getString("username").orEmpty(),
                    displayName = doc.getString("displayName").orEmpty(),
                    bio = doc.getString("bio").orEmpty(),
                    publicKeyB64 = doc.getString("publicKeyB64").orEmpty(),
                    publicKeyFingerprint = doc.getString("publicKeyFingerprint").orEmpty(),
                    avatarGradientStart = (doc.get("avatarGradientStart") as? Number)?.toLong() ?: s,
                    avatarGradientEnd = (doc.get("avatarGradientEnd") as? Number)?.toLong() ?: e
                )
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            null
        }

        if (remote != null) {
            ensureConversation(remote)
            return
        }
        val (s, e) = gradientPairForKey(peerUserId)
        dao.upsertConversation(
            OnlineConversationEntity(
                peerUserId = peerUserId,
                peerUsername = peerUserId,
                peerDisplayName = peerUserId,
                peerPublicKeyB64 = "",
                peerFingerprint = "",
                avatarGradientStart = s,
                avatarGradientEnd = e
            )
        )
    }

    suspend fun getConversationByPeerId(peerUserId: String): OnlineConversationEntity? =
        withContext(Dispatchers.IO) { dao.getConversation(peerUserId) }

    suspend fun clearUnread(peerUserId: String) = withContext(Dispatchers.IO) {
        dao.clearUnread(peerUserId)
    }

    suspend fun deleteConversation(peerUserId: String) = withContext(Dispatchers.IO) {
        dao.deleteMessagesForConversation(peerUserId)
        dao.deleteConversation(peerUserId)
    }

    private suspend fun parseDirectoryDoc(doc: DocumentSnapshot, myUid: String): OnlineDirectoryUser? {
        val uid = doc.getString("userId")?.takeIf { it.isNotBlank() } ?: doc.id
        if (uid == myUid) return null
        val uname = doc.getString("username").orEmpty()
        val dname = doc.getString("displayName").orEmpty().ifBlank { uname }
        val resolvedName = resolveLocalContactDisplayName(uname, dname)
        val (defaultS, defaultE) = gradientPairForKey(uid)
        val createdMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: 0L
        return OnlineDirectoryUser(
            userId = uid,
            username = uname,
            displayName = resolvedName,
            bio = doc.getString("bio").orEmpty(),
            publicKeyB64 = doc.getString("publicKeyB64").orEmpty(),
            publicKeyFingerprint = doc.getString("publicKeyFingerprint").orEmpty(),
            avatarGradientStart = (doc.get("avatarGradientStart") as? Number)?.toLong() ?: defaultS,
            avatarGradientEnd = (doc.get("avatarGradientEnd") as? Number)?.toLong() ?: defaultE,
            isOnline = doc.getBoolean("isOnline") ?: false,
            lastSeenAt = (doc.get("lastSeenAt") as? Number)?.toLong() ?: 0L,
            createdAt = createdMs
        )
    }

    private fun cacheDiscoveredPeer(addrKey: String, user: OnlineDirectoryUser) {
        val keys = buildSet {
            if (addrKey.isNotBlank()) add(addrKey)
            val peerAddr = normalizeAddressKey(user.username)
            if (peerAddr.isNotBlank()) add(peerAddr)
        }
        if (keys.isEmpty()) return
        _discoveredPeersByAddressKey.value = _discoveredPeersByAddressKey.value.toMutableMap().apply {
            keys.forEach { put(it, user) }
        }
    }
}

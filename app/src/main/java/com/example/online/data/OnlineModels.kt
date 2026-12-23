package com.example.online.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.normalizeAddressKey

enum class OnlineMessageType {
    TEXT,
    FILE,
    VOICE
}

enum class OnlineMessageStatus {
    PENDING,
    SENDING,
    SENT_P2P,
    DELIVERED,
    FAILED
}

enum class OnlineTransferStatus {
    NONE,
    QUEUED,
    TRANSFERRING,
    COMPLETED,
    CANCELLED,
    FAILED
}

enum class PeerConnectionStatus(val label: String) {
    OFFLINE("Offline"),
    SIGNALING("Connecting…"),
    CONNECTING("Connecting…"),
    CONNECTED_P2P("Online"),
    UNREACHABLE_NAT("Unavailable"),
    FAILED("Not Connected")
}

enum class OnlineHubSection {
    CHATS,
    CALLS,
    SEARCH,
    CONTACTS,
    PROFILE
}

object OnlineHandleHelper {
    private val VALID_FIRESTORE_ID = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
    private val INVALID_KEY_CHARS = Regex("[^a-zA-Z0-9_\\-]+")

    fun isLikelyPhoneNumber(username: String): Boolean {
        val trimmed = username.trim()
        return trimmed.count { it.isDigit() } >= 7 && trimmed.none { it.isLetter() }
    }

    fun toDirectoryHandleKey(rawInput: String): String {
        val stripped = rawInput.trim().removePrefix("@").trim()
        if (stripped.isEmpty()) return ""
        val normalized = normalizeAddressKey(stripped)
        val sanitized = INVALID_KEY_CHARS.replace(normalized, "_")
            .trim('_')
            .take(64)
        return if (VALID_FIRESTORE_ID.matches(sanitized)) sanitized else ""
    }

    fun validatePhoneOrHandle(rawInput: String): Result<Pair<String, String>> = runCatching {
        val cleaned = rawInput.trim().removePrefix("@").trim()
        require(cleaned.length in 3..64) { "Enter a valid phone number or handle (3–64 characters)." }
        require(!cleaned.contains('/')) { "Phone number or handle cannot contain '/'." }
        if (cleaned.none { it.isLetter() }) {
            val digitCount = cleaned.count { it.isDigit() }
            require(digitCount in 7..20) { "Enter a valid phone number (7–20 digits)." }
        } else {
            val alnumCount = cleaned.count { it.isLetterOrDigit() }
            require(alnumCount >= 3) { "Handle must include at least 3 letters or digits." }
        }
        val key = toDirectoryHandleKey(cleaned)
        require(VALID_FIRESTORE_ID.matches(key)) { "Unable to normalize phone number or handle." }
        cleaned to key
    }
}

/**
 * Local-only cache of the authenticated user's profile.
 */
@Entity(tableName = "online_profile")
data class OnlineProfileEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val displayName: String,
    val bio: String = "",
    val publicKeyB64: String,
    val publicKeyFingerprint: String,
    val avatarGradientStart: Long,
    val avatarGradientEnd: Long,
    val createdAt: Long,
    val lastSeenAt: Long = System.currentTimeMillis()
)

/**
 * Local-only contact book for discovered Online Chat peers.
 */
@Entity(tableName = "online_contacts")
data class OnlineContactEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val displayName: String,
    val bio: String = "",
    val publicKeyB64: String,
    val publicKeyFingerprint: String,
    val avatarGradientStart: Long,
    val avatarGradientEnd: Long,
    val isOnline: Boolean = false,
    val lastSeenAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val keyVerified: Boolean = false
)

/**
 * Local-only private conversation summary. Never synced to Firestore.
 */
@Entity(tableName = "online_conversations")
data class OnlineConversationEntity(
    @PrimaryKey val peerUserId: String,
    val peerUsername: String,
    val peerDisplayName: String,
    val peerPublicKeyB64: String,
    val peerFingerprint: String,
    val avatarGradientStart: Long,
    val avatarGradientEnd: Long,
    val lastMessagePreview: String = "",
    val lastMessageTime: Long = 0L,
    val unreadCount: Int = 0,
    val pendingCount: Int = 0,
    val themeId: String = "berry_pop",
    val disappearAfterSeconds: Int = 0
)

/**
 * Local-only private chat message & file transfer record.
 * NEVER stored in Firestore or any cloud database.
 */
@Entity(
    tableName = "online_messages",
    indices = [Index("conversationUserId"), Index("status")]
)
data class OnlineMessageEntity(
    @PrimaryKey val messageId: String,
    val conversationUserId: String,
    val senderUserId: String,
    val recipientUserId: String,
    val type: String = OnlineMessageType.TEXT.name,
    val textBody: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = OnlineMessageStatus.PENDING.name,
    val isOutgoing: Boolean = true,
    val fileId: String? = null,
    val fileName: String? = null,
    val fileMimeType: String? = null,
    val fileSizeBytes: Long = 0L,
    val localFilePath: String? = null,
    val transferProgress: Float = 0f,
    val transferStatus: String = OnlineTransferStatus.NONE.name,
    val payloadSha256: String? = null,
    val errorDetail: String? = null,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val expiresAtMs: Long? = null,
    val audioDurationSec: Int = 0
)

/**
 * Public discovery model returned from Firestore (`/profiles` & `/directory`).
 * Contains ONLY minimal account/discovery metadata — never messages or files.
 */
data class OnlineDirectoryUser(
    val userId: String,
    val username: String,
    val displayName: String,
    val bio: String = "",
    val publicKeyB64: String = "",
    val publicKeyFingerprint: String = "",
    val avatarGradientStart: Long = 0xFFFF3D8E,
    val avatarGradientEnd: Long = 0xFF7B2FFF,
    val isOnline: Boolean = false,
    val lastSeenAt: Long = 0L,
    val createdAt: Long = 0L
)

data class OnlineAuthSession(
    val userId: String,
    val email: String,
    val username: String,
    val displayName: String,
    val publicKeyB64: String,
    val publicKeyFingerprint: String,
    val accessToken: String,
    val refreshToken: String
)

data class FileTransferProgress(
    val fileId: String,
    val messageId: String,
    val fileName: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val status: OnlineTransferStatus,
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

data class ManualPairingState(
    val peerUserId: String,
    val peerDisplayName: String,
    val generatedOfferCode: String = "",
    val generatedAnswerCode: String = "",
    val statusMessage: String = "",
    val isBusy: Boolean = false
)

enum class OnlineCallOutcome {
    INCOMING_ANSWERED,
    OUTGOING_ANSWERED,
    MISSED,
    NO_ANSWER,
    NOT_REACHABLE,
    DECLINED
}

/**
 * Local-only history of PopMsg Online Calls & Missed Calls.
 * Never reads or modifies system device call logs.
 */
@Entity(
    tableName = "online_call_logs",
    indices = [Index("startedAt"), Index("outcome"), Index("isSeen")]
)
data class OnlineCallLogEntity(
    @PrimaryKey val callId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val peerPhoneNumber: String,
    val isOutgoing: Boolean,
    val outcome: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Int = 0,
    val recordingPath: String? = null,
    val isSeen: Boolean = true
)

enum class OnlineCallStatus {
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    ACTIVE,
    FAILED,
    ENDED
}

enum class OnlineCallConnectionState(val label: String) {
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    FAILED("Failed")
}

data class OnlineCallState(
    val callId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val peerPhoneNumber: String,
    val isOutgoing: Boolean,
    val status: OnlineCallStatus,
    val connectionState: OnlineCallConnectionState = OnlineCallConnectionState.CONNECTING,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isRecording: Boolean = false,
    val recordingStartedAtMs: Long? = null,
    val isPeerRecording: Boolean = false,
    val peerRecordingStartedAtMs: Long? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val connectedAtMs: Long? = null,
    val statusNote: String = "",
    val errorMessage: String? = null,
    val isTerminating: Boolean = false
)

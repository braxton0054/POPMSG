package com.example.util

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.data.AppDatabase
import com.example.data.MessageReactionEntity
import com.example.data.QuickReplyEntity
import com.example.data.ScheduledSmsEntity
import com.example.data.ThreadMetaEntity
import com.example.online.data.OnlineCallLogEntity
import com.example.online.data.OnlineContactEntity
import com.example.online.data.OnlineConversationEntity
import com.example.online.data.OnlineDatabase
import com.example.online.data.OnlineMessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BackupRestoreSummary(
    val threadMetaCount: Int,
    val reactionCount: Int,
    val quickReplyCount: Int,
    val scheduledSmsCount: Int,
    val onlineConversationCount: Int,
    val onlineMessageCount: Int,
    val onlineContactCount: Int,
    val onlineCallLogCount: Int
)

/**
 * Zero-permission encrypted backup & restore using Storage Access Framework URIs.
 * Encrypts JSON snapshots with PBKDF2WithHmacSHA256 (310,000 iterations, random 16-byte salt)
 * + AES-256-GCM (random 12-byte IV, authenticated header "POPB1").
 *
 * Intentionally excludes vault PIN hashes/salts and auth session tokens.
 */
object EncryptedBackupManager {
    private const val HEADER = "POPB1"
    private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 310_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    fun encryptPayload(plainJson: String, password: String, iterations: Int = ITERATIONS): ByteArray {
        require(password.length >= 6) { "Use a backup password of at least 6 characters." }
        val salt = ByteArray(SALT_BYTES)
        val iv = ByteArray(IV_BYTES)
        val rng = SecureRandom()
        rng.nextBytes(salt)
        rng.nextBytes(iv)

        val key = deriveAesKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val aad = "$HEADER:$iterations".toByteArray(StandardCharsets.UTF_8)
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plainJson.toByteArray(StandardCharsets.UTF_8))

        val envelope = JSONObject()
            .put("h", HEADER)
            .put("i", iterations)
            .put("s", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ct", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        return envelope.toString().toByteArray(StandardCharsets.UTF_8)
    }

    fun decryptPayload(backupBytes: ByteArray, password: String): String {
        require(password.isNotEmpty()) { "Enter your backup password." }
        val envelope = runCatching {
            JSONObject(String(backupBytes, StandardCharsets.UTF_8))
        }.getOrElse {
            throw IllegalArgumentException("This file is not a valid PopMsg encrypted backup.")
        }
        val header = envelope.optString("h")
        require(header == HEADER) { "Unsupported backup file format." }
        val iterations = envelope.optInt("i", ITERATIONS)
        require(iterations in 1_000..2_000_000) { "Invalid backup key derivation settings." }

        val salt = Base64.decode(envelope.getString("s"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val ct = Base64.decode(envelope.getString("ct"), Base64.NO_WRAP)
        require(salt.size == SALT_BYTES && iv.size == IV_BYTES && ct.size > 16) {
            "Corrupted backup file."
        }

        val key = deriveAesKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("$HEADER:$iterations".toByteArray(StandardCharsets.UTF_8))
        val plain = runCatching { cipher.doFinal(ct) }.getOrElse {
            throw IllegalArgumentException("Wrong password or corrupted backup file.")
        }
        return String(plain, StandardCharsets.UTF_8)
    }

    private fun deriveAesKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val encoded = SecretKeyFactory.getInstance(PBKDF2_ALGO).generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    suspend fun exportToUri(context: Context, uri: Uri, password: String): Result<BackupRestoreSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val appDao = AppDatabase.getInstance(context).chatDao()
                val onlineDao = OnlineDatabase.getInstance(context).onlineDao()

                val threadMeta = appDao.getAllThreadMetaOnce()
                val reactions = appDao.getAllReactionsOnce()
                val quickReplies = appDao.getQuickRepliesOnce()
                val scheduled = appDao.getAllScheduledSmsOnce()
                val onlineConvs = onlineDao.getConversationsList()
                val onlineMsgs = onlineDao.getAllMessagesOnce()
                val onlineContacts = onlineDao.getContactsList()
                val onlineCalls = onlineDao.getAllCallLogsOnce()

                val json = JSONObject()
                    .put("version", 1)
                    .put("exportedAt", System.currentTimeMillis())
                    .put("threadMeta", JSONArray().apply {
                        threadMeta.forEach { m ->
                            put(
                                JSONObject()
                                    .put("addressKey", m.addressKey)
                                    .put("themeId", m.themeId)
                                    .put("wallpaperPatternId", m.wallpaperPatternId)
                                    .put("isPinned", m.isPinned)
                                    .put("isHidden", m.isHidden)
                                    .put("lastSeenTimestamp", m.lastSeenTimestamp)
                                    .put("preferredSimSubId", m.preferredSimSubId ?: JSONObject.NULL)
                            )
                        }
                    })
                    .put("reactions", JSONArray().apply {
                        reactions.forEach { r ->
                            put(JSONObject().put("messageKey", r.messageKey).put("reaction", r.reaction))
                        }
                    })
                    .put("quickReplies", JSONArray().apply {
                        quickReplies.forEach { q ->
                            put(JSONObject().put("id", q.id).put("text", q.text).put("sortOrder", q.sortOrder))
                        }
                    })
                    .put("scheduledSms", JSONArray().apply {
                        scheduled.forEach { s ->
                            put(
                                JSONObject()
                                    .put("id", s.id)
                                    .put("addressKey", s.addressKey)
                                    .put("rawAddress", s.rawAddress)
                                    .put("displayName", s.displayName)
                                    .put("body", s.body)
                                    .put("scheduledAtMs", s.scheduledAtMs)
                                    .put("subscriptionId", s.subscriptionId ?: JSONObject.NULL)
                                    .put("status", s.status)
                                    .put("errorDetail", s.errorDetail ?: JSONObject.NULL)
                                    .put("createdAtMs", s.createdAtMs)
                            )
                        }
                    })
                    .put("onlineConversations", JSONArray().apply {
                        onlineConvs.forEach { c ->
                            put(
                                JSONObject()
                                    .put("peerUserId", c.peerUserId)
                                    .put("peerUsername", c.peerUsername)
                                    .put("peerDisplayName", c.peerDisplayName)
                                    .put("peerPublicKeyB64", c.peerPublicKeyB64)
                                    .put("peerFingerprint", c.peerFingerprint)
                                    .put("avatarGradientStart", c.avatarGradientStart)
                                    .put("avatarGradientEnd", c.avatarGradientEnd)
                                    .put("lastMessagePreview", c.lastMessagePreview)
                                    .put("lastMessageTime", c.lastMessageTime)
                                    .put("unreadCount", c.unreadCount)
                                    .put("pendingCount", c.pendingCount)
                                    .put("themeId", c.themeId)
                                    .put("disappearAfterSeconds", c.disappearAfterSeconds)
                            )
                        }
                    })
                    .put("onlineMessages", JSONArray().apply {
                        onlineMsgs.forEach { m ->
                            put(
                                JSONObject()
                                    .put("messageId", m.messageId)
                                    .put("conversationUserId", m.conversationUserId)
                                    .put("senderUserId", m.senderUserId)
                                    .put("recipientUserId", m.recipientUserId)
                                    .put("type", m.type)
                                    .put("textBody", m.textBody)
                                    .put("timestamp", m.timestamp)
                                    .put("status", m.status)
                                    .put("isOutgoing", m.isOutgoing)
                                    .put("fileName", m.fileName ?: JSONObject.NULL)
                                    .put("fileMimeType", m.fileMimeType ?: JSONObject.NULL)
                                    .put("fileSizeBytes", m.fileSizeBytes)
                                    .put("replyToMessageId", m.replyToMessageId ?: JSONObject.NULL)
                                    .put("replyToPreview", m.replyToPreview ?: JSONObject.NULL)
                                    .put("expiresAtMs", m.expiresAtMs ?: JSONObject.NULL)
                                    .put("audioDurationSec", m.audioDurationSec)
                            )
                        }
                    })
                    .put("onlineContacts", JSONArray().apply {
                        onlineContacts.forEach { c ->
                            put(
                                JSONObject()
                                    .put("userId", c.userId)
                                    .put("username", c.username)
                                    .put("displayName", c.displayName)
                                    .put("bio", c.bio)
                                    .put("publicKeyB64", c.publicKeyB64)
                                    .put("publicKeyFingerprint", c.publicKeyFingerprint)
                                    .put("avatarGradientStart", c.avatarGradientStart)
                                    .put("avatarGradientEnd", c.avatarGradientEnd)
                                    .put("addedAt", c.addedAt)
                                    .put("keyVerified", c.keyVerified)
                            )
                        }
                    })
                    .put("onlineCallLogs", JSONArray().apply {
                        onlineCalls.forEach { l ->
                            put(
                                JSONObject()
                                    .put("callId", l.callId)
                                    .put("peerUserId", l.peerUserId)
                                    .put("peerDisplayName", l.peerDisplayName)
                                    .put("peerPhoneNumber", l.peerPhoneNumber)
                                    .put("isOutgoing", l.isOutgoing)
                                    .put("outcome", l.outcome)
                                    .put("startedAt", l.startedAt)
                                    .put("endedAt", l.endedAt)
                                    .put("durationSeconds", l.durationSeconds)
                                    .put("isSeen", l.isSeen)
                            )
                        }
                    })

                val encrypted = encryptPayload(json.toString(), password)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(encrypted)
                    out.flush()
                } ?: error("Could not open backup destination.")

                BackupRestoreSummary(
                    threadMetaCount = threadMeta.size,
                    reactionCount = reactions.size,
                    quickReplyCount = quickReplies.size,
                    scheduledSmsCount = scheduled.size,
                    onlineConversationCount = onlineConvs.size,
                    onlineMessageCount = onlineMsgs.size,
                    onlineContactCount = onlineContacts.size,
                    onlineCallLogCount = onlineCalls.size
                )
            }
        }

    suspend fun importFromUri(context: Context, uri: Uri, password: String): Result<BackupRestoreSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArrayOutputStream()
                    input.copyTo(buf)
                    buf.toByteArray()
                } ?: error("Could not read selected backup file.")

                val plain = decryptPayload(bytes, password)
                val root = JSONObject(plain)

                val appDao = AppDatabase.getInstance(context).chatDao()
                val onlineDao = OnlineDatabase.getInstance(context).onlineDao()

                val threadMetaArr = root.optJSONArray("threadMeta") ?: JSONArray()
                for (i in 0 until threadMetaArr.length()) {
                    val o = threadMetaArr.getJSONObject(i)
                    appDao.upsertThreadMeta(
                        ThreadMetaEntity(
                            addressKey = o.getString("addressKey"),
                            themeId = o.optString("themeId", "violet"),
                            wallpaperPatternId = o.optString("wallpaperPatternId", "minimal"),
                            isPinned = o.optBoolean("isPinned", false),
                            isHidden = o.optBoolean("isHidden", false),
                            lastSeenTimestamp = o.optLong("lastSeenTimestamp", 0L),
                            preferredSimSubId = if (o.isNull("preferredSimSubId")) null else o.optInt("preferredSimSubId")
                        )
                    )
                }

                val reactionsArr = root.optJSONArray("reactions") ?: JSONArray()
                for (i in 0 until reactionsArr.length()) {
                    val o = reactionsArr.getJSONObject(i)
                    appDao.upsertReaction(MessageReactionEntity(o.getString("messageKey"), o.getString("reaction")))
                }

                val qrArr = root.optJSONArray("quickReplies") ?: JSONArray()
                for (i in 0 until qrArr.length()) {
                    val o = qrArr.getJSONObject(i)
                    appDao.upsertQuickReply(
                        QuickReplyEntity(
                            id = o.getString("id"),
                            text = o.getString("text"),
                            sortOrder = o.optInt("sortOrder", i)
                        )
                    )
                }

                val schedArr = root.optJSONArray("scheduledSms") ?: JSONArray()
                for (i in 0 until schedArr.length()) {
                    val o = schedArr.getJSONObject(i)
                    appDao.upsertScheduledSms(
                        ScheduledSmsEntity(
                            id = o.getString("id"),
                            addressKey = o.getString("addressKey"),
                            rawAddress = o.getString("rawAddress"),
                            displayName = o.optString("displayName", o.getString("rawAddress")),
                            body = o.getString("body"),
                            scheduledAtMs = o.getLong("scheduledAtMs"),
                            subscriptionId = if (o.isNull("subscriptionId")) null else o.optInt("subscriptionId"),
                            status = o.optString("status", "PENDING"),
                            errorDetail = if (o.isNull("errorDetail")) null else o.optString("errorDetail"),
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                }

                val convArr = root.optJSONArray("onlineConversations") ?: JSONArray()
                for (i in 0 until convArr.length()) {
                    val o = convArr.getJSONObject(i)
                    onlineDao.upsertConversation(
                        OnlineConversationEntity(
                            peerUserId = o.getString("peerUserId"),
                            peerUsername = o.optString("peerUsername", ""),
                            peerDisplayName = o.optString("peerDisplayName", ""),
                            peerPublicKeyB64 = o.optString("peerPublicKeyB64", ""),
                            peerFingerprint = o.optString("peerFingerprint", ""),
                            avatarGradientStart = o.optLong("avatarGradientStart", 0L),
                            avatarGradientEnd = o.optLong("avatarGradientEnd", 0L),
                            lastMessagePreview = o.optString("lastMessagePreview", ""),
                            lastMessageTime = o.optLong("lastMessageTime", 0L),
                            unreadCount = o.optInt("unreadCount", 0),
                            pendingCount = o.optInt("pendingCount", 0),
                            themeId = o.optString("themeId", "violet"),
                            disappearAfterSeconds = o.optInt("disappearAfterSeconds", 0)
                        )
                    )
                }

                val msgArr = root.optJSONArray("onlineMessages") ?: JSONArray()
                for (i in 0 until msgArr.length()) {
                    val o = msgArr.getJSONObject(i)
                    onlineDao.upsertMessage(
                        OnlineMessageEntity(
                            messageId = o.getString("messageId"),
                            conversationUserId = o.getString("conversationUserId"),
                            senderUserId = o.getString("senderUserId"),
                            recipientUserId = o.getString("recipientUserId"),
                            type = o.optString("type", "TEXT"),
                            textBody = o.optString("textBody", ""),
                            timestamp = o.optLong("timestamp", 0L),
                            status = o.optString("status", "DELIVERED"),
                            isOutgoing = o.optBoolean("isOutgoing", false),
                            fileName = if (o.isNull("fileName")) null else o.optString("fileName"),
                            fileMimeType = if (o.isNull("fileMimeType")) null else o.optString("fileMimeType"),
                            fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                            replyToMessageId = if (o.isNull("replyToMessageId")) null else o.optString("replyToMessageId"),
                            replyToPreview = if (o.isNull("replyToPreview")) null else o.optString("replyToPreview"),
                            expiresAtMs = if (o.isNull("expiresAtMs")) null else o.optLong("expiresAtMs"),
                            audioDurationSec = o.optInt("audioDurationSec", 0)
                        )
                    )
                }

                val contactArr = root.optJSONArray("onlineContacts") ?: JSONArray()
                for (i in 0 until contactArr.length()) {
                    val o = contactArr.getJSONObject(i)
                    onlineDao.upsertContact(
                        OnlineContactEntity(
                            userId = o.getString("userId"),
                            username = o.optString("username", ""),
                            displayName = o.optString("displayName", ""),
                            bio = o.optString("bio", ""),
                            publicKeyB64 = o.optString("publicKeyB64", ""),
                            publicKeyFingerprint = o.optString("publicKeyFingerprint", ""),
                            avatarGradientStart = o.optLong("avatarGradientStart", 0L),
                            avatarGradientEnd = o.optLong("avatarGradientEnd", 0L),
                            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                            keyVerified = o.optBoolean("keyVerified", false)
                        )
                    )
                }

                val callArr = root.optJSONArray("onlineCallLogs") ?: JSONArray()
                for (i in 0 until callArr.length()) {
                    val o = callArr.getJSONObject(i)
                    onlineDao.insertCallLog(
                        OnlineCallLogEntity(
                            callId = o.getString("callId"),
                            peerUserId = o.getString("peerUserId"),
                            peerDisplayName = o.optString("peerDisplayName", ""),
                            peerPhoneNumber = o.optString("peerPhoneNumber", ""),
                            isOutgoing = o.optBoolean("isOutgoing", false),
                            outcome = o.optString("outcome", "MISSED"),
                            startedAt = o.optLong("startedAt", 0L),
                            endedAt = o.optLong("endedAt", 0L),
                            durationSeconds = o.optInt("durationSeconds", 0),
                            isSeen = o.optBoolean("isSeen", true)
                        )
                    )
                }

                BackupRestoreSummary(
                    threadMetaCount = threadMetaArr.length(),
                    reactionCount = reactionsArr.length(),
                    quickReplyCount = qrArr.length(),
                    scheduledSmsCount = schedArr.length(),
                    onlineConversationCount = convArr.length(),
                    onlineMessageCount = msgArr.length(),
                    onlineContactCount = contactArr.length(),
                    onlineCallLogCount = callArr.length()
                )
            }
        }
}

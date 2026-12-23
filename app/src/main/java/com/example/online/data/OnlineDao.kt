package com.example.online.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OnlineDao {
    // Profile
    @Query("SELECT * FROM online_profile WHERE userId = :userId LIMIT 1")
    fun observeProfile(userId: String): Flow<OnlineProfileEntity?>

    @Query("SELECT * FROM online_profile WHERE userId = :userId LIMIT 1")
    suspend fun getProfile(userId: String): OnlineProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: OnlineProfileEntity)

    @Query("DELETE FROM online_profile")
    suspend fun clearProfiles()

    // Contacts
    @Query("SELECT * FROM online_contacts ORDER BY isOnline DESC, displayName COLLATE NOCASE ASC")
    fun observeContacts(): Flow<List<OnlineContactEntity>>

    @Query("SELECT * FROM online_contacts WHERE userId = :userId LIMIT 1")
    suspend fun getContact(userId: String): OnlineContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContact(contact: OnlineContactEntity)

    @Query("DELETE FROM online_contacts WHERE userId = :userId")
    suspend fun deleteContact(userId: String)

    @Query("SELECT userId FROM online_contacts")
    suspend fun getContactIds(): List<String>

    @Query("SELECT * FROM online_contacts")
    suspend fun getContactsList(): List<OnlineContactEntity>

    @Query("UPDATE online_contacts SET isOnline = :isOnline, lastSeenAt = :lastSeenAt WHERE userId = :userId")
    suspend fun updateContactPresence(userId: String, isOnline: Boolean, lastSeenAt: Long)

    @Query("UPDATE online_contacts SET keyVerified = :verified WHERE userId = :userId")
    suspend fun setContactKeyVerified(userId: String, verified: Boolean)

    // Conversations
    @Query("SELECT * FROM online_conversations ORDER BY lastMessageTime DESC")
    fun observeConversations(): Flow<List<OnlineConversationEntity>>

    @Query("SELECT * FROM online_conversations WHERE peerUserId = :peerUserId LIMIT 1")
    suspend fun getConversation(peerUserId: String): OnlineConversationEntity?

    @Query("SELECT * FROM online_conversations")
    suspend fun getConversationsList(): List<OnlineConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: OnlineConversationEntity)

    @Query("UPDATE online_conversations SET unreadCount = 0 WHERE peerUserId = :peerUserId")
    suspend fun clearUnread(peerUserId: String)

    @Query("UPDATE online_conversations SET lastMessagePreview = :preview, lastMessageTime = :time, unreadCount = unreadCount + :unreadDelta WHERE peerUserId = :peerUserId")
    suspend fun touchConversation(peerUserId: String, preview: String, time: Long, unreadDelta: Int)

    @Query("UPDATE online_conversations SET pendingCount = (SELECT COUNT(*) FROM online_messages WHERE conversationUserId = :peerUserId AND isOutgoing = 1 AND status IN ('PENDING', 'FAILED')) WHERE peerUserId = :peerUserId")
    suspend fun recomputePendingCount(peerUserId: String)

    @Query("UPDATE online_conversations SET themeId = :themeId WHERE peerUserId = :peerUserId")
    suspend fun updateConversationTheme(peerUserId: String, themeId: String)

    @Query("UPDATE online_conversations SET disappearAfterSeconds = :seconds WHERE peerUserId = :peerUserId")
    suspend fun updateDisappearTimer(peerUserId: String, seconds: Int)

    @Query("DELETE FROM online_conversations WHERE peerUserId = :peerUserId")
    suspend fun deleteConversation(peerUserId: String)

    // Messages (strictly local SQLite — never synced to Firestore)
    @Query("SELECT * FROM online_messages WHERE conversationUserId = :peerUserId ORDER BY timestamp ASC")
    fun observeMessages(peerUserId: String): Flow<List<OnlineMessageEntity>>

    @Query("SELECT * FROM online_messages ORDER BY timestamp ASC")
    suspend fun getAllMessagesOnce(): List<OnlineMessageEntity>

    @Query("SELECT * FROM online_messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessage(messageId: String): OnlineMessageEntity?

    @Query("SELECT * FROM online_messages WHERE fileId = :fileId LIMIT 1")
    suspend fun getMessageByFileId(fileId: String): OnlineMessageEntity?

    @Query("SELECT * FROM online_messages WHERE conversationUserId = :peerUserId AND isOutgoing = 1 AND status IN ('PENDING', 'FAILED') ORDER BY timestamp ASC")
    suspend fun getPendingOutgoingForPeer(peerUserId: String): List<OnlineMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: OnlineMessageEntity)

    @Query("UPDATE online_messages SET status = :status, errorDetail = :error WHERE messageId = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: String, error: String? = null)

    @Query("UPDATE online_messages SET transferProgress = :progress, transferStatus = :transferStatus, localFilePath = COALESCE(:localPath, localFilePath), status = COALESCE(:msgStatus, status), errorDetail = :error WHERE messageId = :messageId")
    suspend fun updateFileTransfer(
        messageId: String,
        progress: Float,
        transferStatus: String,
        localPath: String? = null,
        msgStatus: String? = null,
        error: String? = null
    )

    @Query("DELETE FROM online_messages WHERE conversationUserId = :peerUserId")
    suspend fun deleteMessagesForConversation(peerUserId: String)

    @Query("DELETE FROM online_messages WHERE messageId = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("DELETE FROM online_messages WHERE expiresAtMs IS NOT NULL AND expiresAtMs <= :nowMs")
    suspend fun deleteExpiredMessages(nowMs: Long): Int

    // Online Call Logs & Missed Calls (strictly app-internal Room records)
    @Query("SELECT * FROM online_call_logs ORDER BY startedAt DESC")
    fun observeCallLogs(): Flow<List<OnlineCallLogEntity>>

    @Query("SELECT * FROM online_call_logs ORDER BY startedAt DESC")
    suspend fun getAllCallLogsOnce(): List<OnlineCallLogEntity>

    @Query("SELECT COUNT(*) FROM online_call_logs WHERE outcome = 'MISSED' AND isSeen = 0")
    fun observeUnseenMissedCallCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLog(log: OnlineCallLogEntity)

    @Query("UPDATE online_call_logs SET isSeen = 1 WHERE outcome = 'MISSED' AND isSeen = 0")
    suspend fun markMissedCallsSeen()

    @Query("DELETE FROM online_call_logs WHERE callId = :callId")
    suspend fun deleteCallLog(callId: String)

    @Query("DELETE FROM online_call_logs")
    suspend fun clearCallLogs()
}

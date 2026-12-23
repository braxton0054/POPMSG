package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM thread_meta")
    fun observeAllThreadMeta(): Flow<List<ThreadMetaEntity>>

    @Query("SELECT * FROM thread_meta WHERE addressKey = :addressKey LIMIT 1")
    suspend fun getThreadMeta(addressKey: String): ThreadMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertThreadMeta(meta: ThreadMetaEntity)

    @Query("SELECT * FROM message_reactions")
    fun observeAllReactions(): Flow<List<MessageReactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReaction(entity: MessageReactionEntity)

    @Query("DELETE FROM message_reactions WHERE messageKey = :messageKey")
    suspend fun deleteReaction(messageKey: String)

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM thread_meta")
    suspend fun getAllThreadMetaOnce(): List<ThreadMetaEntity>

    @Query("SELECT * FROM message_reactions")
    suspend fun getAllReactionsOnce(): List<MessageReactionEntity>

    @Query("SELECT * FROM scheduled_sms ORDER BY scheduledAtMs ASC")
    fun observeAllScheduledSms(): Flow<List<ScheduledSmsEntity>>

    @Query("SELECT * FROM scheduled_sms WHERE addressKey = :addressKey AND status = 'PENDING' ORDER BY scheduledAtMs ASC")
    fun observePendingScheduledForThread(addressKey: String): Flow<List<ScheduledSmsEntity>>

    @Query("SELECT * FROM scheduled_sms WHERE status = 'PENDING' ORDER BY scheduledAtMs ASC")
    suspend fun getPendingScheduledSmsOnce(): List<ScheduledSmsEntity>

    @Query("SELECT * FROM scheduled_sms WHERE id = :id LIMIT 1")
    suspend fun getScheduledSmsById(id: String): ScheduledSmsEntity?

    @Query("SELECT * FROM scheduled_sms")
    suspend fun getAllScheduledSmsOnce(): List<ScheduledSmsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScheduledSms(item: ScheduledSmsEntity)

    @Query("DELETE FROM scheduled_sms WHERE id = :id")
    suspend fun deleteScheduledSms(id: String)

    @Query("SELECT * FROM quick_replies ORDER BY sortOrder ASC, text COLLATE NOCASE ASC")
    fun observeQuickReplies(): Flow<List<QuickReplyEntity>>

    @Query("SELECT * FROM quick_replies ORDER BY sortOrder ASC, text COLLATE NOCASE ASC")
    suspend fun getQuickRepliesOnce(): List<QuickReplyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuickReply(item: QuickReplyEntity)

    @Query("DELETE FROM quick_replies WHERE id = :id")
    suspend fun deleteQuickReply(id: String)
}

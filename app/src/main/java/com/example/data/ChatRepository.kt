package com.example.data

import com.example.sms.SmsDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ChatRepository(
    private val dao: ChatDao,
    private val smsDataSource: SmsDataSource
) {
    val threadMeta: Flow<List<ThreadMetaEntity>> = dao.observeAllThreadMeta()
    val messageReactions: Flow<List<MessageReactionEntity>> = dao.observeAllReactions()
    val settings: Flow<AppSettingsEntity?> = dao.observeSettings()
    val scheduledSms: Flow<List<ScheduledSmsEntity>> = dao.observeAllScheduledSms()
    val quickReplies: Flow<List<QuickReplyEntity>> = dao.observeQuickReplies()

    fun observeSmsChanges(): Flow<Unit> = smsDataSource.observeSmsChanges()

    suspend fun ensureDefaultSettings() {
        if (dao.getSettings() == null) {
            dao.upsertSettings(AppSettingsEntity())
        }
        if (dao.getQuickRepliesOnce().isEmpty()) {
            DefaultQuickReplies.forEach { dao.upsertQuickReply(it) }
        }
    }

    suspend fun loadRealThreads(
        metaMap: Map<String, ThreadMetaEntity>,
        defaultThemeId: String,
        defaultWallpaperId: String
    ): List<SmsThread> = smsDataSource.loadThreads(metaMap, defaultThemeId, defaultWallpaperId)

    suspend fun loadRealMessages(
        addressKey: String,
        rawAddress: String,
        reactionMap: Map<String, String>
    ): List<SmsMessageItem> = smsDataSource.loadMessagesForAddress(addressKey, rawAddress, reactionMap)

    suspend fun loadRealContacts(): List<DeviceContact> = smsDataSource.loadDeviceContacts()

    suspend fun loadActiveSims(): List<SimLineInfo> = smsDataSource.loadActiveSims()

    fun clearContactCache() = smsDataSource.clearContactCache()

    suspend fun sendRealSms(
        phoneNumber: String,
        body: String,
        tempId: String,
        subscriptionId: Int? = null
    ): Result<Long?> =
        withContext(Dispatchers.IO) { smsDataSource.sendRealSms(phoneNumber, body, tempId, subscriptionId) }

    suspend fun sendRealMms(
        phoneNumber: String,
        textBody: String?,
        attachments: List<OutgoingMmsAttachment>,
        tempId: String,
        subscriptionId: Int? = null
    ): Result<Long?> =
        withContext(Dispatchers.IO) {
            smsDataSource.sendRealMms(phoneNumber, textBody, attachments, tempId, subscriptionId)
        }

    suspend fun markThreadReadInSystem(address: String): Int =
        withContext(Dispatchers.IO) { smsDataSource.markAddressReadSync(address) }

    suspend fun markAllThreadsReadInSystem(): Int =
        smsDataSource.markAllRead()

    suspend fun deleteMessageFromSystem(smsProviderId: Long, isMms: Boolean = false): Boolean =
        smsDataSource.deleteMessage(smsProviderId, isMms)

    suspend fun deleteThreadFromSystem(addressKey: String, threadId: Long?): Int =
        smsDataSource.deleteThread(addressKey, threadId)

    suspend fun setThreadTheme(addressKey: String, themeId: String) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        dao.upsertThreadMeta(current.copy(themeId = themeId))
    }

    suspend fun setThreadWallpaper(addressKey: String, patternId: String) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        dao.upsertThreadMeta(current.copy(wallpaperPatternId = patternId))
    }

    suspend fun togglePin(addressKey: String) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        dao.upsertThreadMeta(current.copy(isPinned = !current.isPinned))
    }

    suspend fun toggleHidden(addressKey: String): Boolean {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        val nextHidden = !current.isHidden
        dao.upsertThreadMeta(current.copy(isHidden = nextHidden))
        return nextHidden
    }

    suspend fun setHidden(addressKey: String, hidden: Boolean) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        if (current.isHidden != hidden) {
            dao.upsertThreadMeta(current.copy(isHidden = hidden))
        }
    }

    suspend fun getThreadMeta(addressKey: String): ThreadMetaEntity? =
        dao.getThreadMeta(addressKey)

    suspend fun getSettingsOnce(): AppSettingsEntity =
        dao.getSettings() ?: AppSettingsEntity()

    suspend fun markThreadSeen(addressKey: String) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        dao.upsertThreadMeta(current.copy(lastSeenTimestamp = System.currentTimeMillis()))
    }

    suspend fun toggleReaction(messageKey: String, emoji: String, currentReaction: String?) {
        if (currentReaction == emoji) {
            dao.deleteReaction(messageKey)
        } else {
            dao.upsertReaction(MessageReactionEntity(messageKey = messageKey, reaction = emoji))
        }
    }

    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        val current = dao.getSettings() ?: AppSettingsEntity()
        dao.upsertSettings(transform(current))
    }

    suspend fun setPreferredSim(addressKey: String, subscriptionId: Int?) {
        val current = dao.getThreadMeta(addressKey) ?: ThreadMetaEntity(addressKey = addressKey)
        dao.upsertThreadMeta(current.copy(preferredSimSubId = subscriptionId))
    }

    suspend fun loadMpesaTransactions() = smsDataSource.loadAllMpesaTransactions()

    suspend fun saveScheduledSms(item: ScheduledSmsEntity) {
        dao.upsertScheduledSms(item)
    }

    suspend fun deleteScheduledSms(id: String) {
        dao.deleteScheduledSms(id)
    }

    suspend fun upsertQuickReply(item: QuickReplyEntity) {
        dao.upsertQuickReply(item)
    }

    suspend fun deleteQuickReply(id: String) {
        dao.deleteQuickReply(id)
    }
}

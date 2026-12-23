package com.example.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.data.DeviceContact
import com.example.data.MessageDeliveryState
import com.example.data.OutgoingMmsAttachment
import com.example.data.SimLineInfo
import com.example.data.SmsMessageItem
import com.example.data.SmsThread
import com.example.data.ThreadMetaEntity
import com.example.data.gradientPairForKey
import com.example.data.normalizeAddressKey
import com.example.ui.theme.ChatThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object SmsPermissions {
    fun hasReadSms(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSendSms(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasReceiveSms(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasReadContacts(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasReadPhoneState(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    fun hasPostNotifications(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun hasRequiredSmsPermissions(context: Context): Boolean =
        hasReadSms(context) && hasSendSms(context) && hasReceiveSms(context)

    fun requiredPermissionArray(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.RECEIVE_MMS,
            Manifest.permission.RECEIVE_WAP_PUSH,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }
}

private data class ContactLookup(
    val displayName: String,
    val photoUri: String?,
    val found: Boolean = true
)

private val CONTACT_NOT_FOUND = ContactLookup(displayName = "", photoUri = null, found = false)

class SmsDataSource(private val context: Context) {

    private val contentResolver = context.contentResolver
    private val contactCache = ConcurrentHashMap<String, ContactLookup>()

    fun observeSmsChanges(): Flow<Unit> = callbackFlow {
        if (!SmsPermissions.hasReadSms(context)) {
            close()
            return@callbackFlow
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(Telephony.MmsSms.CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        awaitClose {
            contentResolver.unregisterContentObserver(observer)
        }
    }

    suspend fun loadThreads(
        metaMap: Map<String, ThreadMetaEntity>,
        defaultThemeId: String,
        defaultWallpaperId: String
    ): List<SmsThread> = withContext(Dispatchers.IO) {
        if (!SmsPermissions.hasReadSms(context)) return@withContext emptyList()

        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ
        )

        val isDefault = DefaultSmsHelper.isDefaultSmsApp(context)
        val buckets = linkedMapOf<String, MutableThreadAcc>()
        try {
            contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                if (addrIdx < 0) return@use

                while (cursor.moveToNext()) {
                    val rawAddr = cursor.getString(addrIdx)?.trim().orEmpty()
                    if (rawAddr.isEmpty()) continue
                    val key = normalizeAddressKey(rawAddr)
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val threadId = if (threadIdx >= 0) cursor.getLong(threadIdx) else null
                    val meta = metaMap[key]

                    val acc = buckets.getOrPut(key) {
                        MutableThreadAcc(
                            addressKey = key,
                            rawAddress = rawAddr,
                            threadId = threadId,
                            lastBody = if (type == Telephony.Sms.MESSAGE_TYPE_SENT ||
                                type == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
                                type == Telephony.Sms.MESSAGE_TYPE_QUEUED
                            ) "You: $body" else body,
                            lastDate = date,
                            unreadCount = 0
                        )
                    }
                    val effectivelyUnread = type == Telephony.Sms.MESSAGE_TYPE_INBOX &&
                        !isRead &&
                        (isDefault || date > (meta?.lastSeenTimestamp ?: 0L))
                    if (effectivelyUnread) {
                        acc.unreadCount += 1
                    }
                }
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        // Merge MMS conversations so multimedia messages appear directly in the inbox
        val lastSeenMap = metaMap.mapValues { it.value.lastSeenTimestamp }
        val mmsSummaries = MmsHelper.loadMmsThreadSummaries(context, lastSeenMap)
        for (mms in mmsSummaries) {
            val existing = buckets[mms.addressKey]
            if (existing == null) {
                buckets[mms.addressKey] = MutableThreadAcc(
                    addressKey = mms.addressKey,
                    rawAddress = mms.rawAddress,
                    threadId = mms.threadId,
                    lastBody = mms.lastPreview,
                    lastDate = mms.lastDateMs,
                    unreadCount = mms.unreadCount
                )
            } else {
                existing.unreadCount += mms.unreadCount
                if (mms.lastDateMs >= existing.lastDate) {
                    buckets[mms.addressKey] = existing.copy(
                        lastBody = mms.lastPreview,
                        lastDate = mms.lastDateMs,
                        threadId = existing.threadId ?: mms.threadId
                    )
                }
            }
        }

        buckets.values.map { acc ->
            val lookup = resolveContact(acc.rawAddress)
            val meta = metaMap[acc.addressKey]
            val (gradStart, gradEnd) = gradientPairForKey(acc.addressKey)
            val fallbackTheme = ChatThemePreset.entries[
                (acc.addressKey.hashCode() and 0x7FFFFFFF) % ChatThemePreset.entries.size
            ].id
            SmsThread(
                addressKey = acc.addressKey,
                rawAddress = acc.rawAddress,
                displayName = lookup?.displayName ?: acc.rawAddress,
                photoUri = lookup?.photoUri,
                avatarGradientStart = gradStart,
                avatarGradientEnd = gradEnd,
                themeId = meta?.themeId ?: defaultThemeId.ifBlank { fallbackTheme },
                wallpaperPatternId = meta?.wallpaperPatternId ?: defaultWallpaperId,
                isPinned = meta?.isPinned ?: false,
                isHidden = meta?.isHidden ?: false,
                unreadCount = acc.unreadCount,
                lastMessagePreview = acc.lastBody,
                lastMessageTime = acc.lastDate,
                threadId = acc.threadId
            )
        }.sortedWith(
            compareByDescending<SmsThread> { it.isPinned }
                .thenByDescending { it.lastMessageTime }
        )
    }

    suspend fun loadMessagesForAddress(
        addressKey: String,
        rawAddress: String,
        reactionMap: Map<String, String>
    ): List<SmsMessageItem> = withContext(Dispatchers.IO) {
        if (!SmsPermissions.hasReadSms(context)) return@withContext emptyList()

        val contactName = resolveContact(rawAddress)?.displayName ?: rawAddress
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.STATUS,
            Telephony.Sms.SUBSCRIPTION_ID
        )

        val result = mutableListOf<SmsMessageItem>()
        try {
            contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
                if (addrIdx < 0) return@use

                while (cursor.moveToNext()) {
                    val addr = cursor.getString(addrIdx)?.trim().orEmpty()
                    if (addr.isEmpty()) continue
                    if (normalizeAddressKey(addr) != addressKey) continue

                    val smsId = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE
                    val subId = if (subIdx >= 0 && !cursor.isNull(subIdx)) {
                        cursor.getInt(subIdx).takeIf { it >= 0 }
                    } else null
                    val isOutgoing = type == Telephony.Sms.MESSAGE_TYPE_SENT ||
                        type == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
                        type == Telephony.Sms.MESSAGE_TYPE_QUEUED ||
                        type == Telephony.Sms.MESSAGE_TYPE_FAILED
                    val delivery = when {
                        type == Telephony.Sms.MESSAGE_TYPE_FAILED -> MessageDeliveryState.FAILED
                        type == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
                            type == Telephony.Sms.MESSAGE_TYPE_QUEUED -> MessageDeliveryState.SENDING
                        status == Telephony.Sms.STATUS_COMPLETE -> MessageDeliveryState.DELIVERED
                        else -> MessageDeliveryState.SENT
                    }
                    val msgKey = "sms_$smsId"
                    result.add(
                        SmsMessageItem(
                            id = msgKey,
                            smsProviderId = smsId,
                            addressKey = addressKey,
                            senderName = if (isOutgoing) "You" else contactName,
                            body = body,
                            isOutgoing = isOutgoing,
                            timestamp = date,
                            reaction = reactionMap[msgKey],
                            deliveryState = delivery,
                            isRead = isRead,
                            subscriptionId = subId
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        val mmsItems = MmsHelper.loadMmsMessagesForAddress(context, addressKey, contactName, reactionMap)
        (result + mmsItems).sortedBy { it.timestamp }
    }

    suspend fun loadActiveSims(): List<SimLineInfo> = withContext(Dispatchers.IO) {
        if (!SmsPermissions.hasReadPhoneState(context)) return@withContext emptyList()
        try {
            val manager = context.getSystemService(SubscriptionManager::class.java)
                ?: return@withContext emptyList()
            val list = manager.activeSubscriptionInfoList.orEmpty()
            list.map { info ->
                SimLineInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex.coerceAtLeast(0),
                    displayName = info.displayName?.toString().orEmpty(),
                    carrierName = info.carrierName?.toString().orEmpty()
                )
            }.sortedBy { it.slotIndex }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Marks all unread inbox SMS rows matching the given address as READ=1, SEEN=1 in the system DB.
     * Effective when PopMsg holds Default SMS App role.
     */
    fun markAddressReadSync(rawOrNormalizedAddress: String): Int {
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return 0
        val targetKey = normalizeAddressKey(rawOrNormalizedAddress)
        var updated = 0
        try {
            val idsToUpdate = mutableListOf<Long>()
            contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS),
                "${Telephony.Sms.READ} = 0",
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val addr = cursor.getString(1).orEmpty()
                    if (normalizeAddressKey(addr) == targetKey) {
                        idsToUpdate.add(cursor.getLong(0))
                    }
                }
            }
            if (idsToUpdate.isNotEmpty()) {
                val values = ContentValues().apply {
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.SEEN, 1)
                }
                idsToUpdate.forEach { id ->
                    updated += contentResolver.update(
                        Telephony.Sms.CONTENT_URI,
                        values,
                        "${Telephony.Sms._ID} = ?",
                        arrayOf(id.toString())
                    )
                }
            }
        } catch (_: Exception) {
        }
        return updated
    }

    suspend fun markAllRead(): Int = withContext(Dispatchers.IO) {
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return@withContext 0
        try {
            val values = ContentValues().apply {
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
            }
            contentResolver.update(
                Telephony.Sms.Inbox.CONTENT_URI,
                values,
                "${Telephony.Sms.READ} = 0 OR ${Telephony.Sms.SEEN} = 0",
                null
            )
        } catch (_: Exception) {
            0
        }
    }

    suspend fun deleteMessage(smsProviderId: Long, isMms: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return@withContext false
        if (isMms) {
            return@withContext MmsHelper.deleteMmsMessage(context, smsProviderId)
        }
        try {
            val deleted = contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?",
                arrayOf(smsProviderId.toString())
            )
            deleted > 0
        } catch (_: Exception) {
            false
        }
    }

    fun sendRealMms(
        phoneNumber: String,
        textBody: String?,
        attachments: List<OutgoingMmsAttachment>,
        tempId: String,
        subscriptionId: Int? = null
    ): Result<Long?> = MmsHelper.sendMms(context, phoneNumber, textBody, attachments, tempId, subscriptionId)

    suspend fun deleteThread(addressKey: String, threadId: Long?): Int = withContext(Dispatchers.IO) {
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return@withContext 0
        try {
            if (threadId != null && threadId > 0L) {
                return@withContext contentResolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    "${Telephony.Sms.THREAD_ID} = ?",
                    arrayOf(threadId.toString())
                )
            }
            val ids = mutableListOf<Long>()
            contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val addr = cursor.getString(1).orEmpty()
                    if (normalizeAddressKey(addr) == addressKey) {
                        ids.add(cursor.getLong(0))
                    }
                }
            }
            var total = 0
            ids.forEach { id ->
                total += contentResolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    "${Telephony.Sms._ID} = ?",
                    arrayOf(id.toString())
                )
            }
            total
        } catch (_: Exception) {
            0
        }
    }

    suspend fun loadDeviceContacts(): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (!SmsPermissions.hasReadContacts(context)) return@withContext emptyList()

        val seenKeys = mutableSetOf<String>()
        val contacts = mutableListOf<DeviceContact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI
        )

        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)

                while (cursor.moveToNext()) {
                    val number = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    if (number.isEmpty()) continue
                    val key = normalizeAddressKey(number)
                    if (!seenKeys.add(key)) continue
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else key.hashCode().toLong()
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else number
                    val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    val (gs, ge) = gradientPairForKey(key)
                    contacts.add(
                        DeviceContact(
                            id = id,
                            displayName = name.ifEmpty { number },
                            phoneNumber = number,
                            addressKey = key,
                            photoUri = photo,
                            gradientStart = gs,
                            gradientEnd = ge
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        }
        contacts
    }

    fun clearContactCache() {
        contactCache.clear()
    }

    private fun resolveContact(phoneNumber: String): ContactLookup? {
        if (!SmsPermissions.hasReadContacts(context)) return null
        val key = normalizeAddressKey(phoneNumber)
        contactCache[key]?.let { cached ->
            return if (cached.found) cached else null
        }

        var result: ContactLookup? = null
        try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            contentResolver.query(
                lookupUri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.trim().orEmpty()
                    val photo = cursor.getString(1)
                    if (name.isNotEmpty()) {
                        result = ContactLookup(name, photo, found = true)
                    }
                }
            }
        } catch (_: Exception) {
            result = null
        }
        contactCache[key] = result ?: CONTACT_NOT_FOUND
        return result
    }

    /**
     * Sends a real SMS via SmsManager, persists into content://sms/sent when Default SMS App,
     * and wires BOTH sent + carrier delivery report receivers.
     */
    fun sendRealSms(
        phoneNumber: String,
        messageBody: String,
        tempId: String,
        subscriptionId: Int? = null
    ): Result<Long?> {
        if (!SmsPermissions.hasSendSms(context)) {
            return Result.failure(SecurityException("SEND_SMS permission not granted"))
        }
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty() || messageBody.isBlank()) {
            return Result.failure(IllegalArgumentException("Recipient and message are required"))
        }

        val isDefault = DefaultSmsHelper.isDefaultSmsApp(context)
        var insertedUri: Uri? = null
        if (isDefault) {
            try {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, cleanNumber)
                    put(Telephony.Sms.BODY, messageBody)
                    put(Telephony.Sms.DATE, System.currentTimeMillis())
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.SEEN, 1)
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                    put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING)
                    if (subscriptionId != null && subscriptionId >= 0) {
                        put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
                    }
                }
                insertedUri = contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            } catch (_: Exception) {
            }
        }
        val insertedId = insertedUri?.lastPathSegment?.toLongOrNull()

        return try {
            val smsManager: SmsManager = resolveSmsManager(subscriptionId)

            val baseRequestCode = (tempId.hashCode() and 0x0FFFFFFF)
            val statusKey = if (insertedId != null) "sms_$insertedId" else tempId

            fun createStatusPendingIntent(action: String, partOffset: Int): PendingIntent {
                val intent = Intent(context, SmsStatusReceiver::class.java).apply {
                    this.action = action
                    putExtra(SmsStatusReceiver.EXTRA_TEMP_ID, tempId)
                    putExtra(SmsStatusReceiver.EXTRA_STATUS_KEY, statusKey)
                    putExtra(SmsStatusReceiver.EXTRA_IS_DEFAULT, isDefault)
                    insertedUri?.let { putExtra(SmsStatusReceiver.EXTRA_SMS_URI, it.toString()) }
                }
                return PendingIntent.getBroadcast(
                    context,
                    baseRequestCode + partOffset,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val parts = smsManager.divideMessage(messageBody)
            if (parts.size > 1) {
                val sentIntents = ArrayList<PendingIntent>(parts.size)
                val deliveryIntents = ArrayList<PendingIntent>(parts.size)
                for (i in parts.indices) {
                    sentIntents.add(createStatusPendingIntent(SmsStatusReceiver.ACTION_SMS_SENT, i * 2))
                    deliveryIntents.add(createStatusPendingIntent(SmsStatusReceiver.ACTION_SMS_DELIVERED, i * 2 + 1))
                }
                smsManager.sendMultipartTextMessage(cleanNumber, null, parts, sentIntents, deliveryIntents)
            } else {
                val sentIntent = createStatusPendingIntent(SmsStatusReceiver.ACTION_SMS_SENT, 0)
                val deliveryIntent = createStatusPendingIntent(SmsStatusReceiver.ACTION_SMS_DELIVERED, 1)
                smsManager.sendTextMessage(cleanNumber, null, messageBody, sentIntent, deliveryIntent)
            }
            Result.success(insertedId)
        } catch (e: Exception) {
            if (isDefault && insertedUri != null) {
                try {
                    contentResolver.update(
                        insertedUri,
                        ContentValues().apply { put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED) },
                        null,
                        null
                    )
                } catch (_: Exception) {
                }
            }
            Result.failure(e)
        }
    }

    private fun resolveSmsManager(subscriptionId: Int?): SmsManager {
        if (subscriptionId != null && subscriptionId >= 0) {
            try {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                        .createForSubscriptionId(subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
                }
            } catch (_: Exception) {
                // Fall back to default SMS manager if selected subscription is unavailable.
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }

    /**
     * Reads official M-Pesa SMS messages strictly on-device for the local M-Pesa summary view.
     */
    suspend fun loadAllMpesaTransactions(): List<MpesaTransaction> = withContext(Dispatchers.IO) {
        if (!SmsPermissions.hasReadSms(context) && !DefaultSmsHelper.isDefaultSmsApp(context)) {
            return@withContext emptyList()
        }
        val results = mutableListOf<MpesaTransaction>()
        try {
            val projection = arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE
            )
            contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                "${Telephony.Sms.TYPE} = ?",
                arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    val addr = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    if (!SmartMessageAnalyzer.isOfficialMpesaSender(addr)) continue
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val id = if (idIdx >= 0) "mpesa_${cursor.getLong(idIdx)}" else "mpesa_$date"
                    SmartMessageAnalyzer.parseMpesaTransaction(id, addr, body, date)?.let {
                        results.add(it)
                    }
                }
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        results.sortedByDescending { it.timestamp }
    }

    private data class MutableThreadAcc(
        val addressKey: String,
        val rawAddress: String,
        val threadId: Long?,
        val lastBody: String,
        val lastDate: Long,
        var unreadCount: Int
    )
}

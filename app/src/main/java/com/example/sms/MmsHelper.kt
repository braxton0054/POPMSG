package com.example.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import com.example.data.MessageDeliveryState
import com.example.data.MmsAttachment
import com.example.data.OutgoingMmsAttachment
import com.example.data.SmsMessageItem
import com.example.data.normalizeAddressKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

data class MmsThreadSummary(
    val addressKey: String,
    val rawAddress: String,
    val threadId: Long?,
    val lastPreview: String,
    val lastDateMs: Long,
    val isOutgoing: Boolean,
    val unreadCount: Int
)

private val MmsReceiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

object MmsHelper {
    private const val PDU_DIR_NAME = "mms_pdus"
    private const val MEDIA_DIR_NAME = "mms_media"
    private const val MAX_MMS_IMAGE_BYTES = 550 * 1024
    private const val MAX_MMS_AUDIO_BYTES = 850 * 1024
    private const val ADDR_TYPE_FROM = 137 // PduHeaders.FROM
    private const val ADDR_TYPE_TO = 151   // PduHeaders.TO

    fun fileProviderAuthority(context: Context): String = "${context.packageName}.online.fileprovider"

    private fun pduDir(context: Context): File = File(context.filesDir, PDU_DIR_NAME).apply { mkdirs() }
    private fun mediaDir(context: Context): File = File(context.filesDir, MEDIA_DIR_NAME).apply { mkdirs() }

    /**
     * Initiates carrier MMS download via SmsManager.downloadMultimediaMessage using a FileProvider URI.
     */
    fun triggerIncomingMmsDownload(
        context: Context,
        notification: MmsNotificationInfo,
        subscriptionId: Int? = null
    ): Result<Unit> = runCatching {
        val safeTx = notification.transactionId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank {
            UUID.randomUUID().toString().take(10)
        }
        val targetFile = File(pduDir(context), "dl_${safeTx}.pdu")
        if (targetFile.exists()) targetFile.delete()
        targetFile.createNewFile()

        val contentUri = FileProvider.getUriForFile(context, fileProviderAuthority(context), targetFile)
        val callbackIntent = Intent(context, MmsDownloadReceiver::class.java).apply {
            action = MmsDownloadReceiver.ACTION_MMS_DOWNLOADED
            putExtra(MmsDownloadReceiver.EXTRA_PDU_FILE, targetFile.absolutePath)
            putExtra(MmsDownloadReceiver.EXTRA_FALLBACK_FROM, notification.from)
            putExtra(MmsDownloadReceiver.EXTRA_FALLBACK_SUBJECT, notification.subject)
            putExtra(MmsDownloadReceiver.EXTRA_TX_ID, safeTx)
        }
        val reqCode = (safeTx.hashCode() and 0x0FFFFFFF).coerceAtLeast(2000)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reqCode,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val smsManager = resolveSmsManager(context, subscriptionId)
        smsManager.downloadMultimediaMessage(
            context,
            notification.contentLocation,
            contentUri,
            null,
            pendingIntent
        )
    }

    /**
     * Parses a downloaded M-Retrieve.conf PDU and persists its sender, text, image, and audio parts
     * into Android's Telephony.Mms provider (with local fallback copies in filesDir/mms_media).
     */
    fun persistIncomingMms(
        context: Context,
        pduFile: File,
        fallbackFrom: String,
        fallbackSubject: String
    ): Pair<String, String>? {
        if (!pduFile.exists() || pduFile.length() == 0L) return null
        val bytes = runCatching { pduFile.readBytes() }.getOrNull() ?: return null
        val parsed = MmsPduCodec.parseRetrieveConf(bytes) ?: return null

        val sender = parsed.from.ifBlank { fallbackFrom }.ifBlank { "Unknown" }
        val subject = parsed.subject.ifBlank { fallbackSubject }
        val nowMs = parsed.dateMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val nowSec = nowMs / 1000L

        val textParts = parsed.parts.filter { it.mimeType.startsWith("text/plain") && !it.text.isNullOrBlank() }
        val mediaParts = parsed.parts.filter {
            it.mimeType.startsWith("image/") || it.mimeType.startsWith("audio/")
        }
        val summaryPreview = buildPreview(
            text = textParts.joinToString("\n") { it.text.orEmpty() }.ifBlank { subject },
            hasImage = mediaParts.any { it.mimeType.startsWith("image/") },
            hasAudio = mediaParts.any { it.mimeType.startsWith("audio/") }
        )

        val resolver = context.contentResolver
        var insertedMmsId: Long? = null
        if (DefaultSmsHelper.isDefaultSmsApp(context)) {
            runCatching {
                val values = ContentValues().apply {
                    put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
                    put(Telephony.Mms.DATE, nowSec)
                    put(Telephony.Mms.DATE_SENT, nowSec)
                    put(Telephony.Mms.READ, 0)
                    put(Telephony.Mms.SEEN, 0)
                    put(Telephony.Mms.MESSAGE_TYPE, 132) // M-Retrieve.conf
                    put(Telephony.Mms.MMS_VERSION, 19)   // 1.3
                    if (subject.isNotBlank()) put(Telephony.Mms.SUBJECT, subject)
                }
                val uri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values)
                insertedMmsId = uri?.lastPathSegment?.toLongOrNull()
            }
        }

        val mmsId = insertedMmsId
        if (mmsId != null && mmsId > 0L) {
            insertMmsAddress(context, mmsId, sender, ADDR_TYPE_FROM)
            parsed.parts.forEachIndexed { idx, part ->
                insertMmsPart(
                    context = context,
                    mmsId = mmsId,
                    seq = idx,
                    mimeType = part.mimeType,
                    fileName = part.fileName,
                    text = part.text,
                    data = part.data
                )
            }
        } else {
            // Save local media copies when provider insertion is unavailable
            mediaParts.forEachIndexed { idx, part ->
                runCatching {
                    val safeName = part.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val localFile = File(mediaDir(context), "mms_${nowMs}_${idx}_$safeName")
                    FileOutputStream(localFile).use { it.write(part.data) }
                }
            }
        }

        runCatching { pduFile.delete() }
        return sender to summaryPreview
    }

    /**
     * Builds an M-Send.req PDU containing optional text + image/audio attachments, writes an Outbox
     * record when Default SMS App, and dispatches via SmsManager.sendMultimediaMessage.
     */
    fun sendMms(
        context: Context,
        phoneNumber: String,
        textBody: String?,
        attachments: List<OutgoingMmsAttachment>,
        tempId: String,
        subscriptionId: Int? = null
    ): Result<Long?> {
        if (!SmsPermissions.hasSendSms(context)) {
            return Result.failure(SecurityException("SEND_SMS permission not granted"))
        }
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty() || (textBody.isNullOrBlank() && attachments.isEmpty())) {
            return Result.failure(IllegalArgumentException("Recipient and message or attachment are required"))
        }

        return runCatching {
            val encodedParts = attachments.map { att ->
                val uri = Uri.parse(att.uriString)
                val data = readAndCompactAttachmentBytes(context, uri, att.mimeType)
                    ?: throw IllegalStateException("Could not read attachment ${att.fileName}")
                val finalMime = if (att.mimeType.startsWith("image/") && att.mimeType != "image/gif") {
                    "image/jpeg"
                } else {
                    att.mimeType
                }
                val finalName = if (finalMime == "image/jpeg" && !att.fileName.endsWith(".jpg", ignoreCase = true)) {
                    "${att.fileName.substringBeforeLast('.')}.jpg"
                } else {
                    att.fileName
                }
                OutgoingMmsPart(mimeType = finalMime, fileName = finalName, data = data)
            }

            val txId = "tx_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val pduBytes = MmsPduCodec.buildSendReq(
                toAddress = cleanNumber,
                textBody = textBody?.trim()?.takeIf { it.isNotEmpty() },
                attachments = encodedParts,
                transactionId = txId
            )

            val pduFile = File(pduDir(context), "send_${txId}.pdu")
            FileOutputStream(pduFile).use { it.write(pduBytes) }
            val contentUri = FileProvider.getUriForFile(context, fileProviderAuthority(context), pduFile)

            var insertedMmsId: Long? = null
            var insertedMmsUri: Uri? = null
            val isDefault = DefaultSmsHelper.isDefaultSmsApp(context)
            if (isDefault) {
                runCatching {
                    val nowSec = System.currentTimeMillis() / 1000L
                    val values = ContentValues().apply {
                        put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_OUTBOX)
                        put(Telephony.Mms.DATE, nowSec)
                        put(Telephony.Mms.READ, 1)
                        put(Telephony.Mms.SEEN, 1)
                        put(Telephony.Mms.MESSAGE_TYPE, 128) // M-Send.req
                        put(Telephony.Mms.MMS_VERSION, 19)
                        if (subscriptionId != null && subscriptionId >= 0) {
                            put(Telephony.Mms.SUBSCRIPTION_ID, subscriptionId)
                        }
                    }
                    insertedMmsUri = context.contentResolver.insert(Telephony.Mms.Outbox.CONTENT_URI, values)
                    insertedMmsId = insertedMmsUri?.lastPathSegment?.toLongOrNull()
                }
                val mmsId = insertedMmsId
                if (mmsId != null && mmsId > 0L) {
                    insertMmsAddress(context, mmsId, cleanNumber, ADDR_TYPE_TO)
                    var seq = 0
                    if (!textBody.isNullOrBlank()) {
                        insertMmsPart(
                            context = context,
                            mmsId = mmsId,
                            seq = seq++,
                            mimeType = "text/plain",
                            fileName = "text_0.txt",
                            text = textBody.trim(),
                            data = textBody.trim().toByteArray(StandardCharsets.UTF_8)
                        )
                    }
                    encodedParts.forEach { part ->
                        insertMmsPart(
                            context = context,
                            mmsId = mmsId,
                            seq = seq++,
                            mimeType = part.mimeType,
                            fileName = part.fileName,
                            text = null,
                            data = part.data
                        )
                    }
                }
            }

            val statusKey = if (insertedMmsId != null) "mms_$insertedMmsId" else tempId
            val sentIntent = Intent(context, MmsSentReceiver::class.java).apply {
                action = MmsSentReceiver.ACTION_MMS_SENT
                putExtra(MmsSentReceiver.EXTRA_TEMP_ID, tempId)
                putExtra(MmsSentReceiver.EXTRA_STATUS_KEY, statusKey)
                putExtra(MmsSentReceiver.EXTRA_PDU_FILE, pduFile.absolutePath)
                putExtra(MmsSentReceiver.EXTRA_IS_DEFAULT, isDefault)
                insertedMmsUri?.let { putExtra(MmsSentReceiver.EXTRA_MMS_URI, it.toString()) }
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                (tempId.hashCode() and 0x0FFFFFFF).coerceAtLeast(3000),
                sentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            val smsManager = resolveSmsManager(context, subscriptionId)
            smsManager.sendMultimediaMessage(context, contentUri, null, null, pendingIntent)
            insertedMmsId
        }
    }

    fun resolveAttachmentMeta(context: Context, uri: Uri, fallbackMime: String): OutgoingMmsAttachment {
        val detectedMime = context.contentResolver.getType(uri)?.ifBlank { fallbackMime } ?: fallbackMime
        var displayName = ""
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        displayName = cursor.getString(0).orEmpty()
                    }
                }
        }
        val safeName = displayName.ifBlank {
            when {
                detectedMime.startsWith("image/") -> "photo_${System.currentTimeMillis() % 10000}.jpg"
                detectedMime.startsWith("audio/") -> "audio_${System.currentTimeMillis() % 10000}.m4a"
                else -> "attachment_${System.currentTimeMillis() % 10000}"
            }
        }
        return OutgoingMmsAttachment(
            uriString = uri.toString(),
            mimeType = detectedMime,
            fileName = safeName
        )
    }

    fun loadMmsThreadSummaries(
        context: Context,
        metaLastSeenByKey: Map<String, Long>
    ): List<MmsThreadSummary> {
        if (!SmsPermissions.hasReadSms(context)) return emptyList()
        val isDefault = DefaultSmsHelper.isDefaultSmsApp(context)
        val result = linkedMapOf<String, MmsThreadSummary>()
        val projection = arrayOf(
            Telephony.Mms._ID,
            Telephony.Mms.THREAD_ID,
            Telephony.Mms.DATE,
            Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ,
            Telephony.Mms.SUBJECT
        )
        runCatching {
            context.contentResolver.query(
                Telephony.Mms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Mms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
                val threadIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
                val subjIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val box = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    val isOutgoing = box != Telephony.Mms.MESSAGE_BOX_INBOX
                    val rawAddress = loadMmsAddress(context, mmsId, isOutgoing) ?: continue
                    val key = normalizeAddressKey(rawAddress)
                    val dateSec = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val dateMs = if (dateSec in 1L..99_999_999_999L) dateSec * 1000L else dateSec
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val threadId = if (threadIdx >= 0) cursor.getLong(threadIdx) else null
                    val subject = if (subjIdx >= 0) cursor.getString(subjIdx).orEmpty() else ""

                    val effectivelyUnread = !isOutgoing && !isRead &&
                        (isDefault || dateMs > (metaLastSeenByKey[key] ?: 0L))

                    val existing = result[key]
                    if (existing == null) {
                        val parts = loadMmsParts(context, mmsId)
                        val text = parts.filter { it.isText && !it.text.isNullOrBlank() }
                            .joinToString(" ") { it.text.orEmpty() }
                            .ifBlank { subject }
                        val preview = buildPreview(
                            text = text,
                            hasImage = parts.any { it.isImage },
                            hasAudio = parts.any { it.isAudio }
                        )
                        result[key] = MmsThreadSummary(
                            addressKey = key,
                            rawAddress = rawAddress,
                            threadId = threadId,
                            lastPreview = if (isOutgoing) "You: $preview" else preview,
                            lastDateMs = dateMs,
                            isOutgoing = isOutgoing,
                            unreadCount = if (effectivelyUnread) 1 else 0
                        )
                    } else if (effectivelyUnread) {
                        result[key] = existing.copy(unreadCount = existing.unreadCount + 1)
                    }
                }
            }
        }
        return result.values.toList()
    }

    fun loadMmsMessagesForAddress(
        context: Context,
        addressKey: String,
        contactName: String,
        reactionMap: Map<String, String>
    ): List<SmsMessageItem> {
        if (!SmsPermissions.hasReadSms(context)) return emptyList()
        val list = mutableListOf<SmsMessageItem>()
        val projection = arrayOf(
            Telephony.Mms._ID,
            Telephony.Mms.DATE,
            Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ,
            Telephony.Mms.SUBJECT,
            Telephony.Mms.SUBSCRIPTION_ID
        )
        runCatching {
            context.contentResolver.query(
                Telephony.Mms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Mms.DATE} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
                val subjIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT)
                val subIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val box = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    val isOutgoing = box != Telephony.Mms.MESSAGE_BOX_INBOX
                    val addr = loadMmsAddress(context, mmsId, isOutgoing) ?: continue
                    if (normalizeAddressKey(addr) != addressKey) continue

                    val dateSec = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val dateMs = if (dateSec in 1L..99_999_999_999L) dateSec * 1000L else dateSec
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subject = if (subjIdx >= 0) cursor.getString(subjIdx).orEmpty() else ""
                    val subId = if (subIdx >= 0 && !cursor.isNull(subIdx)) {
                        cursor.getInt(subIdx).takeIf { it >= 0 }
                    } else null

                    val parts = loadMmsParts(context, mmsId)
                    val textBody = parts.filter { it.isText && !it.text.isNullOrBlank() }
                        .joinToString("\n") { it.text.orEmpty() }
                        .ifBlank { subject }
                    val mediaAttachments = parts.filter { it.isImage || it.isAudio }
                    val delivery = when (box) {
                        Telephony.Mms.MESSAGE_BOX_FAILED -> MessageDeliveryState.FAILED
                        Telephony.Mms.MESSAGE_BOX_OUTBOX -> MessageDeliveryState.SENDING
                        else -> MessageDeliveryState.SENT
                    }
                    val msgKey = "mms_$mmsId"
                    list.add(
                        SmsMessageItem(
                            id = msgKey,
                            smsProviderId = mmsId,
                            addressKey = addressKey,
                            senderName = if (isOutgoing) "You" else contactName,
                            body = textBody,
                            isOutgoing = isOutgoing,
                            timestamp = dateMs,
                            reaction = reactionMap[msgKey],
                            deliveryState = delivery,
                            isRead = isRead,
                            subscriptionId = subId,
                            isMms = true,
                            attachments = mediaAttachments
                        )
                    )
                }
            }
        }
        return list
    }

    fun deleteMmsMessage(context: Context, mmsId: Long): Boolean {
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return false
        return runCatching {
            val uri = Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, mmsId.toString())
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    private fun loadMmsAddress(context: Context, mmsId: Long, isOutgoing: Boolean): String? {
        val targetType = if (isOutgoing) ADDR_TYPE_TO else ADDR_TYPE_FROM
        val addrUri = Uri.parse("content://mms/$mmsId/addr")
        var fallback: String? = null
        runCatching {
            context.contentResolver.query(
                addrUri,
                arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val addr = cursor.getString(0)?.trim().orEmpty()
                    val type = cursor.getInt(1)
                    if (addr.isEmpty() || addr.equals("insert-address-token", ignoreCase = true)) continue
                    if (type == targetType) return MmsPduCodec.cleanAddress(addr)
                    if (fallback == null) fallback = MmsPduCodec.cleanAddress(addr)
                }
            }
        }
        return fallback
    }

    private fun loadMmsParts(context: Context, mmsId: Long): List<MmsAttachment> {
        val partUri = Uri.parse("content://mms/$mmsId/part")
        val list = mutableListOf<MmsAttachment>()
        runCatching {
            context.contentResolver.query(
                partUri,
                arrayOf(
                    Telephony.Mms.Part._ID,
                    Telephony.Mms.Part.CONTENT_TYPE,
                    Telephony.Mms.Part.TEXT,
                    Telephony.Mms.Part.NAME,
                    Telephony.Mms.Part._DATA
                ),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val partId = cursor.getString(0) ?: continue
                    val mime = cursor.getString(1)?.lowercase().orEmpty()
                    if (mime == "application/smil" || mime.isBlank()) continue
                    val rawText = cursor.getString(2)
                    val name = cursor.getString(3)
                    val dataPath = cursor.getString(4)
                    val contentPartUri = Uri.parse("content://mms/part/$partId")
                    val text = if (mime.startsWith("text/plain")) {
                        if (!rawText.isNullOrBlank()) rawText
                        else if (!dataPath.isNullOrBlank()) readTextFromPartUri(context, contentPartUri)
                        else null
                    } else null

                    list.add(
                        MmsAttachment(
                            partId = partId,
                            mimeType = mime,
                            text = text,
                            uriString = if (mime.startsWith("image/") || mime.startsWith("audio/")) {
                                contentPartUri.toString()
                            } else null,
                            fileName = name
                        )
                    )
                }
            }
        }
        return list
    }

    private fun readTextFromPartUri(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            String(stream.readBytes(), StandardCharsets.UTF_8)
        }
    }.getOrNull()

    private fun insertMmsAddress(context: Context, mmsId: Long, address: String, type: Int) {
        runCatching {
            val values = ContentValues().apply {
                put(Telephony.Mms.Addr.MSG_ID, mmsId)
                put(Telephony.Mms.Addr.ADDRESS, MmsPduCodec.cleanAddress(address))
                put(Telephony.Mms.Addr.TYPE, type)
                put(Telephony.Mms.Addr.CHARSET, 106) // UTF-8
            }
            context.contentResolver.insert(Uri.parse("content://mms/$mmsId/addr"), values)
        }
    }

    private fun insertMmsPart(
        context: Context,
        mmsId: Long,
        seq: Int,
        mimeType: String,
        fileName: String,
        text: String?,
        data: ByteArray
    ) {
        runCatching {
            val values = ContentValues().apply {
                put(Telephony.Mms.Part.MSG_ID, mmsId)
                put(Telephony.Mms.Part.SEQ, seq)
                put(Telephony.Mms.Part.CONTENT_TYPE, mimeType)
                put(Telephony.Mms.Part.NAME, fileName)
                put(Telephony.Mms.Part.CONTENT_LOCATION, fileName)
                put(Telephony.Mms.Part.CONTENT_ID, "<part_$seq>")
                if (mimeType.startsWith("text/plain") && text != null) {
                    put(Telephony.Mms.Part.CHARSET, 106)
                    put(Telephony.Mms.Part.TEXT, text)
                }
            }
            val partUri = context.contentResolver.insert(Uri.parse("content://mms/$mmsId/part"), values)
            if (partUri != null && !mimeType.startsWith("text/plain") && data.isNotEmpty()) {
                context.contentResolver.openOutputStream(partUri)?.use { out ->
                    out.write(data)
                }
            }
        }
    }

    private fun readAndCompactAttachmentBytes(context: Context, uri: Uri, mimeType: String): ByteArray? {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null

        if (mimeType.startsWith("image/") && mimeType != "image/gif") {
            return compressImageForMms(raw)
        }
        if (mimeType.startsWith("audio/") && raw.size > MAX_MMS_AUDIO_BYTES) {
            throw IllegalStateException("Audio clip is too large for MMS (max ~850 KB)")
        }
        return raw
    }

    private fun compressImageForMms(raw: ByteArray): ByteArray {
        if (raw.size <= MAX_MMS_IMAGE_BYTES) return raw
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return raw
        return try {
            var quality = 82
            var outBytes = raw
            while (quality >= 35) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
                outBytes = out.toByteArray()
                if (outBytes.size <= MAX_MMS_IMAGE_BYTES) break
                quality -= 12
            }
            outBytes
        } finally {
            bmp.recycle()
        }
    }

    private fun buildPreview(text: String, hasImage: Boolean, hasAudio: Boolean): String = when {
        text.isNotBlank() && hasImage -> "Photo · $text"
        text.isNotBlank() && hasAudio -> "Audio · $text"
        text.isNotBlank() -> text
        hasImage && hasAudio -> "Photo & audio (MMS)"
        hasImage -> "Photo (MMS)"
        hasAudio -> "Audio (MMS)"
        else -> "MMS message"
    }

    private fun resolveSmsManager(context: Context, subscriptionId: Int?): SmsManager {
        if (subscriptionId != null && subscriptionId >= 0) {
            runCatching {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
                }
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }
}

/**
 * Receives completion callback for SmsManager.downloadMultimediaMessage.
 */
class MmsDownloadReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_MMS_DOWNLOADED = "com.example.sms.ACTION_MMS_DOWNLOADED"
        const val EXTRA_PDU_FILE = "extra_pdu_file"
        const val EXTRA_FALLBACK_FROM = "extra_fallback_from"
        const val EXTRA_FALLBACK_SUBJECT = "extra_fallback_subject"
        const val EXTRA_TX_ID = "extra_tx_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_DOWNLOADED) return
        val appContext = context.applicationContext
        val pduPath = intent.getStringExtra(EXTRA_PDU_FILE).orEmpty()
        val fallbackFrom = intent.getStringExtra(EXTRA_FALLBACK_FROM).orEmpty()
        val fallbackSubject = intent.getStringExtra(EXTRA_FALLBACK_SUBJECT).orEmpty()
        val ok = resultCode == Activity.RESULT_OK

        val pendingResult = goAsync()
        MmsReceiverScope.launch {
            try {
                val pduFile = File(pduPath)
                if (!ok) {
                    runCatching { pduFile.delete() }
                    SmsNotificationHelper.showSystemInfoNotification(
                        context = appContext,
                        notifId = 900_003,
                        title = "MMS Download Failed",
                        body = "Could not download multimedia message from ${fallbackFrom.ifBlank { "sender" }}. Check mobile data and try again."
                    )
                    return@launch
                }
                val saved = MmsHelper.persistIncomingMms(appContext, pduFile, fallbackFrom, fallbackSubject)
                if (saved != null) {
                    val (sender, preview) = saved
                    val now = System.currentTimeMillis()
                    SmsEventBus.emitIncoming(IncomingSmsEvent(sender, preview, now))
                    SmsNotificationHelper.showIncomingNotification(appContext, sender, preview, now)
                } else {
                    SmsNotificationHelper.showSystemInfoNotification(
                        context = appContext,
                        notifId = 900_003,
                        title = "MMS Message",
                        body = "Received a multimedia message from ${fallbackFrom.ifBlank { "sender" }}."
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Receives completion callback for SmsManager.sendMultimediaMessage.
 */
class MmsSentReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_MMS_SENT = "com.example.sms.ACTION_MMS_SENT"
        const val EXTRA_TEMP_ID = "extra_temp_id"
        const val EXTRA_STATUS_KEY = "extra_status_key"
        const val EXTRA_PDU_FILE = "extra_pdu_file"
        const val EXTRA_MMS_URI = "extra_mms_uri"
        const val EXTRA_IS_DEFAULT = "extra_is_default"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_SENT) return
        val ok = resultCode == Activity.RESULT_OK
        val tempId = intent.getStringExtra(EXTRA_TEMP_ID).orEmpty()
        val statusKey = intent.getStringExtra(EXTRA_STATUS_KEY).orEmpty().ifEmpty { tempId }
        val pduPath = intent.getStringExtra(EXTRA_PDU_FILE).orEmpty()
        val mmsUriStr = intent.getStringExtra(EXTRA_MMS_URI)
        val isDefault = intent.getBooleanExtra(EXTRA_IS_DEFAULT, false)
        val appContext = context.applicationContext

        val pendingResult = goAsync()
        MmsReceiverScope.launch {
            try {
                if (pduPath.isNotBlank()) runCatching { File(pduPath).delete() }
                if (isDefault && !mmsUriStr.isNullOrBlank()) {
                    runCatching {
                        val values = ContentValues().apply {
                            put(
                                Telephony.Mms.MESSAGE_BOX,
                                if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED
                            )
                        }
                        appContext.contentResolver.update(Uri.parse(mmsUriStr), values, null, null)
                    }
                }
                if (statusKey.isNotEmpty()) {
                    SmsEventBus.emitStatus(SmsStatusEvent(statusKey, false, ok))
                }
                if (tempId.isNotEmpty() && tempId != statusKey) {
                    SmsEventBus.emitStatus(SmsStatusEvent(tempId, false, ok))
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

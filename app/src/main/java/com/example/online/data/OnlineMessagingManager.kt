package com.example.online.data

import android.content.Context
import android.net.Uri
import com.example.online.crypto.OnlineCrypto
import com.example.online.service.OnlineNotificationHelper
import com.example.online.util.OnlineFileHelper
import com.example.online.webrtc.WebRtcPeerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Handles P2P encrypted text messages, voice notes, chunked file transfers,
 * disappearing message timers, pending queue flushing, and incoming peer data callbacks.
 */
internal class OnlineMessagingManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val dao: OnlineDao,
    private val peerManager: WebRtcPeerManager,
    private val sessionFlow: StateFlow<OnlineAuthSession?>,
    private val isNotificationsEnabled: () -> Boolean,
    private val ensureLocalConversationExists: suspend (String) -> Unit
) {
    private val _activeTransfers = MutableStateFlow<Map<String, FileTransferProgress>>(emptyMap())
    val activeTransfers: StateFlow<Map<String, FileTransferProgress>> = _activeTransfers.asStateFlow()

    private val pendingUris = ConcurrentHashMap<String, Uri>()

    suspend fun sendTextMessage(
        peer: OnlineConversationEntity,
        rawText: String,
        replyToMessageId: String? = null,
        replyToPreview: String? = null
    ) = withContext(Dispatchers.IO) {
        val me = sessionFlow.value ?: return@withContext
        val text = rawText.trim()
        if (text.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        dao.deleteExpiredMessages(now)
        val latestConv = dao.getConversation(peer.peerUserId) ?: peer
        val timerSec = latestConv.disappearAfterSeconds
        val expiresAtMs = if (timerSec > 0) now + timerSec * 1000L else null
        val messageId = "m_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        dao.upsertMessage(
            OnlineMessageEntity(
                messageId = messageId,
                conversationUserId = peer.peerUserId,
                senderUserId = me.userId,
                recipientUserId = peer.peerUserId,
                type = OnlineMessageType.TEXT.name,
                textBody = text,
                timestamp = now,
                status = OnlineMessageStatus.PENDING.name,
                isOutgoing = true,
                replyToMessageId = replyToMessageId,
                replyToPreview = replyToPreview?.take(120),
                expiresAtMs = expiresAtMs
            )
        )
        dao.touchConversation(peer.peerUserId, text.take(80), now, unreadDelta = 0)

        val sent = peerManager.sendTextMessage(
            peerUserId = peer.peerUserId,
            peerPublicKeyB64 = latestConv.peerPublicKeyB64,
            messageId = messageId,
            text = text,
            timestamp = now,
            replyToMessageId = replyToMessageId,
            replyToPreview = replyToPreview?.take(120),
            expiresAtMs = expiresAtMs
        )
        dao.updateMessageStatus(
            messageId = messageId,
            status = if (sent) OnlineMessageStatus.SENT_P2P.name else OnlineMessageStatus.PENDING.name,
            error = if (sent) null else "Waiting for contact to come online"
        )
        dao.recomputePendingCount(peer.peerUserId)
    }

    suspend fun retryMessage(peer: OnlineConversationEntity, message: OnlineMessageEntity) =
        withContext(Dispatchers.IO) {
            val sent = peerManager.sendTextMessage(
                peerUserId = peer.peerUserId,
                peerPublicKeyB64 = peer.peerPublicKeyB64,
                messageId = message.messageId,
                text = message.textBody,
                timestamp = message.timestamp,
                replyToMessageId = message.replyToMessageId,
                replyToPreview = message.replyToPreview,
                expiresAtMs = message.expiresAtMs
            )
            dao.updateMessageStatus(
                messageId = message.messageId,
                status = if (sent) OnlineMessageStatus.SENT_P2P.name else OnlineMessageStatus.PENDING.name,
                error = if (sent) null else "Waiting for contact to come online"
            )
            dao.recomputePendingCount(peer.peerUserId)
        }

    suspend fun sendVoiceNote(
        peer: OnlineConversationEntity,
        file: File,
        durationSec: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val me = sessionFlow.value
            ?: return@withContext Result.failure(IllegalStateException("Sign in first"))
        if (!file.exists() || file.length() <= 0L) {
            return@withContext Result.failure(IllegalStateException("Voice note recording is empty"))
        }
        val latestConv = dao.getConversation(peer.peerUserId) ?: peer
        val now = System.currentTimeMillis()
        val expiresAtMs = if (latestConv.disappearAfterSeconds > 0) {
            now + latestConv.disappearAfterSeconds * 1000L
        } else null
        val fileId = "v_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val messageId = "m_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val safeName = "voice_note_${durationSec.coerceAtLeast(1)}s_$now.m4a"
        val sizeBytes = file.length()
        val preview = "Voice note (${durationSec.coerceAtLeast(1)}s)"
        val transferUri = Uri.fromFile(file)
        pendingUris[messageId] = transferUri

        dao.upsertMessage(
            OnlineMessageEntity(
                messageId = messageId,
                conversationUserId = peer.peerUserId,
                senderUserId = me.userId,
                recipientUserId = peer.peerUserId,
                type = OnlineMessageType.VOICE.name,
                textBody = preview,
                timestamp = now,
                status = OnlineMessageStatus.PENDING.name,
                isOutgoing = true,
                fileId = fileId,
                fileName = safeName,
                fileMimeType = "audio/mp4",
                fileSizeBytes = sizeBytes,
                localFilePath = file.absolutePath,
                transferProgress = 0f,
                transferStatus = OnlineTransferStatus.QUEUED.name,
                expiresAtMs = expiresAtMs,
                audioDurationSec = durationSec.coerceAtLeast(1)
            )
        )
        dao.touchConversation(peer.peerUserId, preview, now, unreadDelta = 0)
        dao.recomputePendingCount(peer.peerUserId)

        if (!peerManager.isPeerConnected(peer.peerUserId)) {
            dao.updateFileTransfer(
                messageId = messageId,
                progress = 0f,
                transferStatus = OnlineTransferStatus.QUEUED.name,
                msgStatus = OnlineMessageStatus.PENDING.name,
                error = "Waiting for contact to come online"
            )
            return@withContext Result.failure(
                IllegalStateException("Voice note saved locally — connect to send.")
            )
        }

        launchFileSend(latestConv, messageId, fileId, transferUri, safeName, "audio/mp4", sizeBytes)
        Result.success(Unit)
    }

    suspend fun setDisappearTimer(peer: OnlineConversationEntity, seconds: Int) =
        withContext(Dispatchers.IO) {
            val safeSeconds = seconds.coerceAtLeast(0)
            dao.updateDisappearTimer(peer.peerUserId, safeSeconds)
            peerManager.sendDisappearTimer(peer.peerUserId, peer.peerPublicKeyB64, safeSeconds)
        }

    suspend fun deleteMessage(peerUserId: String, messageId: String) =
        withContext(Dispatchers.IO) {
            dao.deleteMessage(messageId)
            dao.recomputePendingCount(peerUserId)
        }

    suspend fun purgeExpiredMessages() = withContext(Dispatchers.IO) {
        dao.deleteExpiredMessages(System.currentTimeMillis())
    }

    suspend fun sendFile(peer: OnlineConversationEntity, uri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            val me = sessionFlow.value
                ?: return@withContext Result.failure(IllegalStateException("Sign in first"))
            val meta = OnlineFileHelper.inspectAndValidateUri(context, uri).getOrElse {
                return@withContext Result.failure(it)
            }

            val latestConv = dao.getConversation(peer.peerUserId) ?: peer
            val fileId = "f_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val messageId = "m_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val now = System.currentTimeMillis()
            val expiresAtMs = if (latestConv.disappearAfterSeconds > 0) {
                now + latestConv.disappearAfterSeconds * 1000L
            } else null

            val localCopy = runCatching {
                val target = OnlineFileHelper.resolveSafeLocalFile(context, fileId, meta.fileName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                target
            }.getOrNull()

            val transferUri = localCopy?.let { Uri.fromFile(it) } ?: uri
            pendingUris[messageId] = transferUri

            val preview = "${OnlineFileHelper.mimeCategoryEmoji(meta.mimeType, meta.fileName)} ${meta.fileName}"
            dao.upsertMessage(
                OnlineMessageEntity(
                    messageId = messageId,
                    conversationUserId = peer.peerUserId,
                    senderUserId = me.userId,
                    recipientUserId = peer.peerUserId,
                    type = OnlineMessageType.FILE.name,
                    textBody = preview,
                    timestamp = now,
                    status = OnlineMessageStatus.PENDING.name,
                    isOutgoing = true,
                    fileId = fileId,
                    fileName = meta.fileName,
                    fileMimeType = meta.mimeType,
                    fileSizeBytes = meta.sizeBytes,
                    localFilePath = localCopy?.absolutePath,
                    transferProgress = 0f,
                    transferStatus = OnlineTransferStatus.QUEUED.name,
                    expiresAtMs = expiresAtMs
                )
            )
            dao.touchConversation(peer.peerUserId, preview, now, unreadDelta = 0)
            dao.recomputePendingCount(peer.peerUserId)

            if (!peerManager.isPeerConnected(peer.peerUserId)) {
                dao.updateFileTransfer(
                    messageId = messageId,
                    progress = 0f,
                    transferStatus = OnlineTransferStatus.QUEUED.name,
                    msgStatus = OnlineMessageStatus.PENDING.name,
                    error = "Waiting for contact to come online"
                )
                return@withContext Result.failure(
                    IllegalStateException("File saved locally — sends once connected.")
                )
            }

            launchFileSend(latestConv, messageId, fileId, transferUri, meta.fileName, meta.mimeType, meta.sizeBytes)
            Result.success(Unit)
        }

    fun cancelFileTransfer(peerUserId: String, fileId: String, messageId: String) {
        peerManager.cancelFileTransfer(peerUserId, fileId, messageId)
    }

    suspend fun flushPendingQueue(peerUserId: String) {
        dao.deleteExpiredMessages(System.currentTimeMillis())
        val conv = dao.getConversation(peerUserId) ?: return
        val pending = dao.getPendingOutgoingForPeer(peerUserId)
        for (msg in pending) {
            if (msg.type == OnlineMessageType.TEXT.name && msg.textBody.isNotBlank()) {
                val sent = peerManager.sendTextMessage(
                    peerUserId = peerUserId,
                    peerPublicKeyB64 = conv.peerPublicKeyB64,
                    messageId = msg.messageId,
                    text = msg.textBody,
                    timestamp = msg.timestamp,
                    replyToMessageId = msg.replyToMessageId,
                    replyToPreview = msg.replyToPreview,
                    expiresAtMs = msg.expiresAtMs
                )
                if (sent) {
                    dao.updateMessageStatus(msg.messageId, OnlineMessageStatus.SENT_P2P.name, null)
                }
            }
        }
        dao.recomputePendingCount(peerUserId)
    }

    fun onTextReceived(
        peerUserId: String,
        messageId: String,
        text: String,
        timestamp: Long,
        replyToMessageId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null
    ) {
        scope.launch(Dispatchers.IO) {
            val me = sessionFlow.value ?: return@launch
            dao.deleteExpiredMessages(System.currentTimeMillis())
            ensureLocalConversationExists(peerUserId)
            val conv = dao.getConversation(peerUserId)
            val effectiveExpiry = expiresAtMs ?: conv?.disappearAfterSeconds?.takeIf { it > 0 }?.let {
                timestamp + it * 1000L
            }
            dao.upsertMessage(
                OnlineMessageEntity(
                    messageId = messageId,
                    conversationUserId = peerUserId,
                    senderUserId = peerUserId,
                    recipientUserId = me.userId,
                    type = OnlineMessageType.TEXT.name,
                    textBody = text,
                    timestamp = timestamp,
                    status = OnlineMessageStatus.DELIVERED.name,
                    isOutgoing = false,
                    replyToMessageId = replyToMessageId,
                    replyToPreview = replyToPreview,
                    expiresAtMs = effectiveExpiry
                )
            )
            dao.touchConversation(peerUserId, text.take(80), timestamp, unreadDelta = 1)
            if (isNotificationsEnabled() && !OnlineRepositoryProvider.isAppInForeground.value) {
                OnlineNotificationHelper.showIncomingOnlineMessageNotification(
                    context = context,
                    peerUserId = peerUserId,
                    displayName = conv?.peerDisplayName.orEmpty(),
                    phoneNumber = conv?.peerUsername.orEmpty(),
                    body = text
                )
            }
        }
    }

    fun onDisappearTimerChanged(peerUserId: String, seconds: Int) {
        scope.launch(Dispatchers.IO) {
            ensureLocalConversationExists(peerUserId)
            dao.updateDisappearTimer(peerUserId, seconds.coerceAtLeast(0))
        }
    }

    fun onMessageAckReceived(peerUserId: String, messageId: String) {
        scope.launch(Dispatchers.IO) {
            dao.updateMessageStatus(messageId, OnlineMessageStatus.DELIVERED.name, null)
            dao.recomputePendingCount(peerUserId)
        }
    }

    fun onIncomingFileStarted(
        peerUserId: String,
        fileId: String,
        messageId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        expectedSha256: String
    ) {
        scope.launch(Dispatchers.IO) {
            val me = sessionFlow.value ?: return@launch
            ensureLocalConversationExists(peerUserId)
            val conv = dao.getConversation(peerUserId)
            val now = System.currentTimeMillis()
            val isVoice = mimeType.startsWith("audio/") && fileName.startsWith("voice_note_")
            val durationFromName = if (isVoice) {
                Regex("voice_note_(\\d+)s_").find(fileName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            } else 0
            val expiresAtMs = conv?.disappearAfterSeconds?.takeIf { it > 0 }?.let {
                now + it * 1000L
            }
            val preview = if (isVoice) {
                if (durationFromName > 0) "Voice note (${durationFromName}s)" else "Voice note"
            } else {
                "${OnlineFileHelper.mimeCategoryEmoji(mimeType, fileName)} $fileName"
            }
            dao.upsertMessage(
                OnlineMessageEntity(
                    messageId = messageId,
                    conversationUserId = peerUserId,
                    senderUserId = peerUserId,
                    recipientUserId = me.userId,
                    type = if (isVoice) OnlineMessageType.VOICE.name else OnlineMessageType.FILE.name,
                    textBody = preview,
                    timestamp = now,
                    status = OnlineMessageStatus.SENDING.name,
                    isOutgoing = false,
                    fileId = fileId,
                    fileName = fileName,
                    fileMimeType = mimeType,
                    fileSizeBytes = totalBytes,
                    transferProgress = 0f,
                    transferStatus = OnlineTransferStatus.TRANSFERRING.name,
                    payloadSha256 = expectedSha256,
                    expiresAtMs = expiresAtMs,
                    audioDurationSec = durationFromName
                )
            )
            dao.touchConversation(peerUserId, preview, now, unreadDelta = 1)
            updateTransferMap(
                FileTransferProgress(fileId, messageId, fileName, 0L, totalBytes, OnlineTransferStatus.TRANSFERRING)
            )
            if (isNotificationsEnabled() && !OnlineRepositoryProvider.isAppInForeground.value) {
                OnlineNotificationHelper.showIncomingOnlineMessageNotification(
                    context = context,
                    peerUserId = peerUserId,
                    displayName = conv?.peerDisplayName.orEmpty(),
                    phoneNumber = conv?.peerUsername.orEmpty(),
                    body = preview
                )
            }
        }
    }

    fun onFileProgress(
        fileId: String,
        messageId: String,
        fileName: String,
        bytesTransferred: Long,
        totalBytes: Long
    ) {
        val fraction = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
        updateTransferMap(
            FileTransferProgress(fileId, messageId, fileName, bytesTransferred, totalBytes, OnlineTransferStatus.TRANSFERRING)
        )
        scope.launch(Dispatchers.IO) {
            dao.updateFileTransfer(
                messageId = messageId,
                progress = fraction,
                transferStatus = OnlineTransferStatus.TRANSFERRING.name
            )
        }
    }

    fun onIncomingFileCompleted(fileId: String, messageId: String, localPath: String) {
        scope.launch(Dispatchers.IO) {
            dao.updateFileTransfer(
                messageId = messageId,
                progress = 1f,
                transferStatus = OnlineTransferStatus.COMPLETED.name,
                localPath = localPath,
                msgStatus = OnlineMessageStatus.DELIVERED.name,
                error = null
            )
            val msg = dao.getMessageByFileId(fileId)
            updateTransferMap(
                FileTransferProgress(
                    fileId, messageId, msg?.fileName ?: "file",
                    msg?.fileSizeBytes ?: 0L, msg?.fileSizeBytes ?: 0L,
                    OnlineTransferStatus.COMPLETED
                )
            )
        }
    }

    fun onFileCancelled(peerUserId: String, fileId: String, messageId: String, byPeer: Boolean) {
        scope.launch(Dispatchers.IO) {
            val targetId = messageId.ifBlank { dao.getMessageByFileId(fileId)?.messageId.orEmpty() }
            if (targetId.isNotBlank()) {
                dao.updateFileTransfer(
                    messageId = targetId,
                    progress = 0f,
                    transferStatus = OnlineTransferStatus.CANCELLED.name,
                    msgStatus = OnlineMessageStatus.FAILED.name,
                    error = if (byPeer) "Cancelled by peer" else "Cancelled"
                )
                dao.recomputePendingCount(peerUserId)
            }
            _activeTransfers.value = _activeTransfers.value.toMutableMap().apply { remove(fileId) }
        }
    }

    fun onFileFailed(peerUserId: String, fileId: String, messageId: String, error: String) {
        scope.launch(Dispatchers.IO) {
            dao.updateFileTransfer(
                messageId = messageId,
                progress = 0f,
                transferStatus = OnlineTransferStatus.FAILED.name,
                msgStatus = OnlineMessageStatus.FAILED.name,
                error = error
            )
            dao.recomputePendingCount(peerUserId)
            val msg = dao.getMessageByFileId(fileId)
            updateTransferMap(
                FileTransferProgress(
                    fileId, messageId, msg?.fileName ?: "file", 0L, msg?.fileSizeBytes ?: 0L,
                    OnlineTransferStatus.FAILED, errorMessage = error
                )
            )
        }
    }

    fun onFileAckReceived(peerUserId: String, messageId: String) {
        scope.launch(Dispatchers.IO) {
            dao.updateMessageStatus(messageId, OnlineMessageStatus.DELIVERED.name, null)
            dao.recomputePendingCount(peerUserId)
        }
    }

    fun onPeerPublicKeyUpdated(peerUserId: String, publicKeyB64: String) {
        scope.launch(Dispatchers.IO) {
            val fp = OnlineCrypto.computePublicKeyFingerprint(publicKeyB64)
            val existing = dao.getConversation(peerUserId)
            if (existing != null && existing.peerPublicKeyB64 != publicKeyB64) {
                dao.upsertConversation(existing.copy(peerPublicKeyB64 = publicKeyB64, peerFingerprint = fp))
            }
            val contact = dao.getContact(peerUserId)
            if (contact != null && contact.publicKeyB64 != publicKeyB64) {
                dao.upsertContact(contact.copy(publicKeyB64 = publicKeyB64, publicKeyFingerprint = fp, keyVerified = false))
            }
        }
    }

    private fun launchFileSend(
        peer: OnlineConversationEntity,
        messageId: String,
        fileId: String,
        uri: Uri,
        fileName: String,
        mimeType: String,
        sizeBytes: Long
    ) {
        scope.launch(Dispatchers.IO) {
            dao.updateFileTransfer(
                messageId = messageId,
                progress = 0f,
                transferStatus = OnlineTransferStatus.TRANSFERRING.name,
                msgStatus = OnlineMessageStatus.SENDING.name,
                error = null
            )
            updateTransferMap(
                FileTransferProgress(fileId, messageId, fileName, 0L, sizeBytes, OnlineTransferStatus.TRANSFERRING)
            )
            val result = peerManager.sendFile(
                peerUserId = peer.peerUserId,
                peerPublicKeyB64 = peer.peerPublicKeyB64,
                fileId = fileId,
                messageId = messageId,
                sourceUri = uri,
                fileName = fileName,
                mimeType = mimeType,
                totalBytes = sizeBytes
            )
            result.onSuccess {
                dao.updateFileTransfer(
                    messageId = messageId,
                    progress = 1f,
                    transferStatus = OnlineTransferStatus.COMPLETED.name,
                    msgStatus = OnlineMessageStatus.SENT_P2P.name,
                    error = null
                )
                updateTransferMap(
                    FileTransferProgress(fileId, messageId, fileName, sizeBytes, sizeBytes, OnlineTransferStatus.COMPLETED)
                )
                dao.recomputePendingCount(peer.peerUserId)
            }.onFailure { err ->
                if (err is InterruptedException) {
                    dao.updateFileTransfer(
                        messageId = messageId,
                        progress = 0f,
                        transferStatus = OnlineTransferStatus.CANCELLED.name,
                        msgStatus = OnlineMessageStatus.FAILED.name,
                        error = "Cancelled"
                    )
                }
            }
        }
    }

    private fun updateTransferMap(progress: FileTransferProgress) {
        _activeTransfers.value = _activeTransfers.value.toMutableMap().apply {
            put(progress.fileId, progress)
        }
    }
}

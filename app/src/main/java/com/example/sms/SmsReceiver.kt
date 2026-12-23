package com.example.sms

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppDatabase
import com.example.data.normalizeAddressKey
import com.example.util.TimeFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

data class IncomingSmsEvent(
    val address: String,
    val body: String,
    val timestamp: Long
)

data class SmsStatusEvent(
    val messageKey: String,
    val isDeliveredEvent: Boolean,
    val success: Boolean
)

object SmsEventBus {
    private val _incoming = MutableSharedFlow<IncomingSmsEvent>(extraBufferCapacity = 32)
    val incoming: SharedFlow<IncomingSmsEvent> = _incoming.asSharedFlow()

    private val _status = MutableSharedFlow<SmsStatusEvent>(extraBufferCapacity = 32)
    val status: SharedFlow<SmsStatusEvent> = _status.asSharedFlow()

    fun emitIncoming(event: IncomingSmsEvent) {
        _incoming.tryEmit(event)
    }

    fun emitStatus(event: SmsStatusEvent) {
        _status.tryEmit(event)
    }
}

private val ReceiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Manifest-registered receiver for SMS sent & carrier delivery reports.
 * Avoids dynamic BroadcastReceiver leaks and ReceiverCallNotAllowedException from notification inline replies.
 */
class SmsStatusReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SMS_SENT = "com.example.sms.ACTION_SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.example.sms.ACTION_SMS_DELIVERED"
        const val EXTRA_TEMP_ID = "extra_temp_id"
        const val EXTRA_STATUS_KEY = "extra_status_key"
        const val EXTRA_SMS_URI = "extra_sms_uri"
        const val EXTRA_IS_DEFAULT = "extra_is_default"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_SMS_SENT && action != ACTION_SMS_DELIVERED) return

        val ok = resultCode == Activity.RESULT_OK
        val tempId = intent.getStringExtra(EXTRA_TEMP_ID).orEmpty()
        val statusKey = intent.getStringExtra(EXTRA_STATUS_KEY).orEmpty().ifEmpty { tempId }
        val smsUriString = intent.getStringExtra(EXTRA_SMS_URI)
        val isDefault = intent.getBooleanExtra(EXTRA_IS_DEFAULT, false)
        val isDeliveredEvent = action == ACTION_SMS_DELIVERED
        val appContext = context.applicationContext

        val pendingResult = goAsync()
        ReceiverScope.launch {
            try {
                if (isDefault && !smsUriString.isNullOrBlank()) {
                    val uri = Uri.parse(smsUriString)
                    val values = ContentValues().apply {
                        if (isDeliveredEvent) {
                            if (ok) put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_COMPLETE)
                        } else {
                            put(
                                Telephony.Sms.TYPE,
                                if (ok) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_FAILED
                            )
                        }
                    }
                    if (values.size() > 0) {
                        try {
                            appContext.contentResolver.update(uri, values, null, null)
                        } catch (_: Exception) {
                        }
                    }
                }
                if (statusKey.isNotEmpty()) {
                    SmsEventBus.emitStatus(SmsStatusEvent(statusKey, isDeliveredEvent, ok))
                }
                if (tempId.isNotEmpty() && tempId != statusKey) {
                    SmsEventBus.emitStatus(SmsStatusEvent(tempId, isDeliveredEvent, ok))
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Mandatory Default SMS Receiver for android.provider.Telephony.SMS_DELIVER.
 * Persists real incoming SMS into content://sms/inbox and fires rich actionable notifications asynchronously.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val grouped = linkedMapOf<String, StringBuilder>()
        val now = System.currentTimeMillis()
        var dateSent = now

        for (sms in messages) {
            val sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: continue
            val text = sms.displayMessageBody ?: sms.messageBody ?: ""
            grouped.getOrPut(sender) { StringBuilder() }.append(text)
            if (sms.timestampMillis > 0L) {
                dateSent = sms.timestampMillis
            }
        }
        if (grouped.isEmpty()) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        ReceiverScope.launch {
            try {
                for ((address, bodyBuilder) in grouped) {
                    val body = bodyBuilder.toString()
                    try {
                        val values = ContentValues().apply {
                            put(Telephony.Sms.ADDRESS, address)
                            put(Telephony.Sms.BODY, body)
                            put(Telephony.Sms.DATE, now)
                            put(Telephony.Sms.DATE_SENT, dateSent)
                            put(Telephony.Sms.READ, 0)
                            put(Telephony.Sms.SEEN, 0)
                            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                        }
                        appContext.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
                    } catch (_: Exception) {
                    }

                    SmsEventBus.emitIncoming(IncomingSmsEvent(address, body, now))
                    SmsNotificationHelper.showIncomingNotification(appContext, address, body, now)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Fallback SMS_RECEIVED receiver used ONLY when PopMsg is NOT the default SMS app.
 * Prevents duplicate notifications when PopMsg holds ROLE_SMS.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (DefaultSmsHelper.isDefaultSmsApp(context)) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) return

        val grouped = linkedMapOf<String, StringBuilder>()
        var latestTimestamp = System.currentTimeMillis()
        for (sms in parts) {
            val sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: continue
            val text = sms.displayMessageBody ?: sms.messageBody ?: ""
            grouped.getOrPut(sender) { StringBuilder() }.append(text)
            if (sms.timestampMillis > 0L) {
                latestTimestamp = sms.timestampMillis
            }
        }
        if (grouped.isEmpty()) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        ReceiverScope.launch {
            try {
                for ((address, bodyBuilder) in grouped) {
                    val body = bodyBuilder.toString()
                    SmsEventBus.emitIncoming(IncomingSmsEvent(address, body, latestTimestamp))
                    SmsNotificationHelper.showIncomingNotification(appContext, address, body, latestTimestamp)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Mandatory Default SMS Receiver for incoming MMS / WAP_PUSH_DELIVER messages.
 */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val appContext = context.applicationContext
        val pduData = intent.getByteArrayExtra("data")
        val subId = intent.getIntExtra("subscription", -1).takeIf { it >= 0 }
        val pendingResult = goAsync()
        ReceiverScope.launch {
            try {
                val info = if (pduData != null) MmsPduCodec.parseNotificationInd(pduData) else null
                if (info != null) {
                    val downloadResult = MmsHelper.triggerIncomingMmsDownload(appContext, info, subId)
                    if (downloadResult.isFailure) {
                        SmsNotificationHelper.showSystemInfoNotification(
                            context = appContext,
                            notifId = 900_002,
                            title = "MMS from ${info.from.ifBlank { "Unknown" }}",
                            body = "Could not start MMS download. Check mobile data and try again."
                        )
                    }
                } else {
                    SmsNotificationHelper.showSystemInfoNotification(
                        context = appContext,
                        notifId = 900_002,
                        title = "MMS Message",
                        body = "Received a multimedia message, but its download link was unavailable."
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Handles inline quick-reply (RemoteInput) and "Mark as Read" actions from SMS notifications.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REPLY = "com.example.sms.ACTION_REPLY"
        const val ACTION_MARK_READ = "com.example.sms.ACTION_MARK_READ"
        const val ACTION_COPY_OTP = "com.example.sms.ACTION_COPY_OTP"
        const val EXTRA_ADDRESS = "extra_address"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_OTP_CODE = "extra_otp_code"
        const val KEY_TEXT_REPLY = "key_text_reply"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (action == ACTION_COPY_OTP) {
            val otp = intent.getStringExtra(EXTRA_OTP_CODE)?.trim().orEmpty()
            if (otp.isNotEmpty()) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("OTP Code", otp).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        description.extras = android.os.PersistableBundle().apply {
                            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                    }
                }
                clipboard?.setPrimaryClip(clip)
                SmsNotificationHelper.showSystemInfoNotification(
                    context = context,
                    notifId = if (notifId > 0) notifId else 902_001,
                    title = "Code copied",
                    body = "Verification code copied to clipboard."
                )
            }
            return
        }

        val address = intent.getStringExtra(EXTRA_ADDRESS)?.trim().orEmpty()
        val resolvedNotifId = if (notifId > 0) notifId else (address.hashCode() and 0x7FFFFFFF)
        if (address.isEmpty()) return

        val replyText = if (action == ACTION_REPLY) {
            RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(KEY_TEXT_REPLY)
                ?.toString()
                ?.trim()
                .orEmpty()
        } else {
            ""
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        ReceiverScope.launch {
            try {
                val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val dataSource = SmsDataSource(appContext)
                when (action) {
                    ACTION_MARK_READ -> {
                        dataSource.markAddressReadSync(address)
                        SmsEventBus.emitIncoming(IncomingSmsEvent(address, "", System.currentTimeMillis()))
                        manager?.cancel(resolvedNotifId)
                    }
                    ACTION_REPLY -> {
                        if (replyText.isNotEmpty()) {
                            dataSource.markAddressReadSync(address)
                            val tempKey = "notif_${System.nanoTime()}"
                            val sentOk = dataSource.sendRealSms(address, replyText, tempKey).isSuccess
                            if (sentOk) {
                                SmsNotificationHelper.showReplyConfirmation(appContext, replyText, resolvedNotifId)
                                SmsEventBus.emitIncoming(IncomingSmsEvent(address, replyText, System.currentTimeMillis()))
                            } else {
                                manager?.cancel(resolvedNotifId)
                            }
                        } else {
                            manager?.cancel(resolvedNotifId)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Mandatory Default SMS Service for Respond-via-Message (e.g., quick-reply when rejecting a call).
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == RESPOND_VIA_MESSAGE_ACTION) {
            val uri = intent.data
            val message = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val recipients = uri?.schemeSpecificPart
                ?.substringBefore("?")
                ?.split(";", ",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()

            if (message.isNotEmpty() && recipients.isNotEmpty()) {
                val appContext = applicationContext
                ReceiverScope.launch {
                    val dataSource = SmsDataSource(appContext)
                    recipients.forEach { recipient ->
                        dataSource.sendRealSms(recipient, message, "headless_${System.nanoTime()}")
                    }
                }
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    companion object {
        private const val RESPOND_VIA_MESSAGE_ACTION = "android.intent.action.RESPOND_VIA_MESSAGE"
    }
}

object SmsNotificationHelper {
    const val CHANNEL_ID = "popmsg_incoming_sms_v2"
    private const val CHANNEL_NAME = "SMS Messages"
    private const val GROUP_KEY = "com.example.sms.GROUP_MESSAGES"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant alerts for incoming SMS with quick reply"
                enableVibration(true)
                enableLights(true)
                lightColor = Color.parseColor("#FF2E93")
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    suspend fun showIncomingNotification(
        context: Context,
        sender: String,
        body: String,
        timestamp: Long
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        ensureChannel(context)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val addressKey = normalizeAddressKey(sender)
        val notifId = (addressKey.hashCode() and 0x0FFFFFFF).coerceAtLeast(1000)

        // Privacy mask for Hidden & Locked threads — never leak sender, photo, or body
        val isPrivateLocked = try {
            val dao = AppDatabase.getInstance(context).chatDao()
            val meta = dao.getThreadMeta(addressKey)
            val appSettings = dao.getSettings()
            meta?.isHidden == true && (appSettings?.hideLockedNotifications != false)
        } catch (_: Exception) {
            false
        }

        if (isPrivateLocked) {
            val lockedIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_LOCKED_VAULT, true)
            }
            val lockedPending = PendingIntent.getActivity(
                context,
                notifId + 77,
                lockedIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val privateNotif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_popmsg)
                .setColor(Color.parseColor("#7B2FFF"))
                .setContentTitle("Private message")
                .setContentText("Unlock your vault in PopMsg to view")
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(lockedPending)
                .build()
            notifySafely(manager, notifId, privateNotif)
            return
        }

        val (displayName, avatarBitmap) = resolveSenderDisplay(context, sender)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_SMS_ADDRESS, sender)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT_REPLY)
            .setLabel("Reply to $displayName")
            .build()
        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_REPLY
            putExtra(NotificationActionReceiver.EXTRA_ADDRESS, sender)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_popmsg,
            "Reply",
            replyPendingIntent
        ).addRemoteInput(remoteInput).setAllowGeneratedReplies(true).build()

        val readIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_READ
            putExtra(NotificationActionReceiver.EXTRA_ADDRESS, sender)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
        }
        val readPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            readIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val markReadAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_popmsg,
            "Mark read",
            readPendingIntent
        ).build()

        val person = Person.Builder()
            .setName(displayName)
            .setIcon(IconCompat.createWithBitmap(avatarBitmap))
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(
            Person.Builder().setName("You").build()
        ).addMessage(body, timestamp, person)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#7B2FFF"))
            .setLargeIcon(avatarBitmap)
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP_KEY)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)

        val otpCode = SmartMessageAnalyzer.extractOtp(body)
        if (!otpCode.isNullOrBlank()) {
            val copyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_COPY_OTP
                putExtra(NotificationActionReceiver.EXTRA_OTP_CODE, otpCode)
                putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val copyPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId + 3,
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_stat_popmsg,
                    "Copy $otpCode",
                    copyPendingIntent
                ).build()
            )
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
        }

        notifySafely(manager, notifId, builder.build())
    }

    fun showSystemInfoNotification(
        context: Context,
        notifId: Int,
        title: String,
        body: String
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#7B2FFF"))
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        notifySafely(manager, notifId, notif)
    }

    fun showReplyConfirmation(
        context: Context,
        replyText: String,
        notifId: Int
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val me = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(me)
            .addMessage("Sent: $replyText", System.currentTimeMillis(), me)

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#00C896"))
            .setStyle(style)
            .setSilent(true)
            .setTimeoutAfter(2500L)
            .setAutoCancel(true)
            .build()
        notifySafely(manager, notifId, notif)
    }

    fun sendTestNotification(context: Context): Boolean {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return false
        showSystemInfoNotification(
            context = context,
            notifId = 900_001,
            title = "PopMsg Alerts Active",
            body = "Notifications are ready! Incoming texts will pop up here with quick reply."
        )
        return true
    }

    private fun notifySafely(manager: NotificationManager, notifId: Int, notification: Notification) {
        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun resolveSenderDisplay(context: Context, address: String): Pair<String, Bitmap> {
        var name = address
        var photoBitmap: Bitmap? = null
        if (SmsPermissions.hasReadContacts(context)) {
            try {
                val uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(address)
                )
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        ContactsContract.PhoneLookup.DISPLAY_NAME,
                        ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val n = cursor.getString(0)?.trim().orEmpty()
                        if (n.isNotEmpty()) name = n
                        val p = cursor.getString(1)
                        if (!p.isNullOrBlank()) {
                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                            context.contentResolver.openInputStream(Uri.parse(p))?.use { stream ->
                                photoBitmap = BitmapFactory.decodeStream(stream, null, opts)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } catch (_: OutOfMemoryError) {
                photoBitmap = null
            }
        }
        val finalBitmap = photoBitmap ?: generateInitialsBitmap(name)
        return name to finalBitmap
    }

    private fun generateInitialsBitmap(name: String): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                Color.parseColor("#FF3D8E"),
                Color.parseColor("#7B2FFF"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 48f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val initials = TimeFormat.getInitials(name)
        val yPos = (size / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(initials, size / 2f, yPos, textPaint)
        return bmp
    }
}

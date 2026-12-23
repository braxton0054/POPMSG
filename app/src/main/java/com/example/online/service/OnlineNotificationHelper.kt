package com.example.online.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.sms.DefaultSmsHelper

object OnlineNotificationHelper {
    const val CHANNEL_SERVICE = "popmsg_online_service_v1"
    const val CHANNEL_INCOMING_CALL = "popmsg_online_calls_v2"
    private const val LEGACY_CHANNEL_INCOMING_CALL = "popmsg_online_calls_v1"
    const val CHANNEL_MISSED_CALL = "popmsg_online_missed_v1"
    const val CHANNEL_ONLINE_MESSAGE = "popmsg_online_messages_v1"

    const val NOTIF_ID_SERVICE = 710_001
    const val NOTIF_ID_INCOMING_CALL = 710_002
    private const val NOTIF_ID_MISSED_BASE = 720_000
    private const val NOTIF_ID_MESSAGE_BASE = 730_000

    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openOverlaySettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            DefaultSmsHelper.openAppSettingsIntent(context)
        }
    }

    fun extractInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            parts.size == 1 && parts[0].length >= 2 -> parts[0].take(2).uppercase()
            parts.size == 1 -> parts[0].take(1).uppercase()
            else -> "PM"
        }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING_CALL) }

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            "Online Connection",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps you reachable for Online Calls and messages on Wi-Fi or data"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }

        val callChannel = NotificationChannel(
            CHANNEL_INCOMING_CALL,
            "Incoming Online Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Pop-up & full-screen alerts for incoming PopMsg Online voice calls"
            // Sound & vibration are driven directly by CallRingtonePlayer so they stop immediately on answer/decline
            setSound(null, null)
            enableVibration(false)
            enableLights(true)
            lightColor = Color.parseColor("#00C896")
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            setShowBadge(true)
        }

        val missedChannel = NotificationChannel(
            CHANNEL_MISSED_CALL,
            "Missed Online Calls",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications for missed or unanswered Online Calls"
            enableVibration(true)
            enableLights(true)
            lightColor = Color.parseColor("#FF2E93")
            setShowBadge(true)
        }

        val msgChannel = NotificationChannel(
            CHANNEL_ONLINE_MESSAGE,
            "Online Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Incoming Online Chat messages and files when PopMsg is closed"
            enableVibration(true)
            enableLights(true)
            lightColor = Color.parseColor("#7B2FFF")
            setShowBadge(true)
        }

        manager.createNotificationChannels(
            listOf(serviceChannel, callChannel, missedChannel, msgChannel)
        )
    }

    fun buildServiceNotification(
        context: Context,
        isNetworkOnline: Boolean,
        signalingConnected: Boolean,
        networkLabel: String
    ): Notification {
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_TAB, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_SERVICE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when {
            isNetworkOnline && signalingConnected -> "Online · Active ($networkLabel)"
            isNetworkOnline -> "Connecting Online ($networkLabel)…"
            else -> "Waiting for Wi-Fi or mobile data"
        }
        val subtitle = if (isNetworkOnline) {
            "Ready to receive Online Calls and messages"
        } else {
            "Will go online automatically when internet returns"
        }
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#00C896"))
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .build()
    }

    fun buildIncomingCallNotification(
        context: Context,
        callId: String,
        peerUserId: String,
        displayName: String,
        phoneNumber: String
    ): Notification {
        ensureChannels(context)
        val callerName = displayName.ifBlank { phoneNumber.ifBlank { "Online User" } }
        val callerSubtitle = if (phoneNumber.isNotBlank() && phoneNumber != callerName) {
            "Online Call · $phoneNumber"
        } else if (phoneNumber.isNotBlank()) {
            "Online Call · $phoneNumber"
        } else {
            "Incoming Online Call"
        }

        val openCallIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_TAB, true)
            putExtra(MainActivity.EXTRA_AUTO_ANSWER_CALL, false)
            putExtra(MainActivity.EXTRA_CALL_ID, callId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            NOTIF_ID_INCOMING_CALL,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_TAB, true)
            putExtra(MainActivity.EXTRA_AUTO_ANSWER_CALL, true)
            putExtra(MainActivity.EXTRA_CALL_ID, callId)
        }
        val answerPending = PendingIntent.getActivity(
            context,
            NOTIF_ID_INCOMING_CALL + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, OnlineActionReceiver::class.java).apply {
            action = OnlineActionReceiver.ACTION_DECLINE_CALL
            putExtra(OnlineActionReceiver.EXTRA_CALL_ID, callId)
            putExtra(OnlineActionReceiver.EXTRA_PEER_USER_ID, peerUserId)
        }
        val declinePending = PendingIntent.getBroadcast(
            context,
            NOTIF_ID_INCOMING_CALL + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder()
            .setName(callerName)
            .setKey(peerUserId.ifBlank { callerName })
            .setImportant(true)
            .setIcon(IconCompat.createWithBitmap(createCallerAvatarBitmap(callerName)))
            .build()

        val callStyle = NotificationCompat.CallStyle.forIncomingCall(
            callerPerson,
            declinePending,
            answerPending
        )
            .setAnswerButtonColorHint(Color.parseColor("#00C896"))
            .setDeclineButtonColorHint(Color.parseColor("#E53935"))

        return NotificationCompat.Builder(context, CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#00C896"))
            .setContentTitle(callerName)
            .setContentText(callerSubtitle)
            .setSubText("Online Call")
            .setStyle(callStyle)
            .addPerson(callerPerson)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setWhen(System.currentTimeMillis())
            .setContentIntent(openPending)
            .setFullScreenIntent(openPending, true)
            .build()
    }

    fun showIncomingCallNotification(
        context: Context,
        callId: String,
        peerUserId: String,
        displayName: String,
        phoneNumber: String
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val notification = buildIncomingCallNotification(
            context = context,
            callId = callId,
            peerUserId = peerUserId,
            displayName = displayName,
            phoneNumber = phoneNumber
        )
        try {
            manager.notify(NOTIF_ID_INCOMING_CALL, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelIncomingCallNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        manager.cancel(NOTIF_ID_INCOMING_CALL)
    }

    fun showMissedCallNotification(
        context: Context,
        callId: String,
        peerUserId: String,
        displayName: String,
        phoneNumber: String,
        reasonTitle: String = "Missed Online Call"
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val notifId = NOTIF_ID_MISSED_BASE + (callId.hashCode() and 0x0FFF)
        val callerLabel = if (phoneNumber.isNotBlank() && phoneNumber != displayName) {
            "$displayName ($phoneNumber)"
        } else {
            displayName.ifBlank { phoneNumber.ifBlank { "Online User" } }
        }

        val openLogsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_CALLS, true)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openLogsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callBackIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_CALLS, true)
            putExtra(MainActivity.EXTRA_CALL_BACK_USER_ID, peerUserId)
            putExtra(MainActivity.EXTRA_CALL_BACK_NAME, displayName)
            putExtra(MainActivity.EXTRA_CALL_BACK_PHONE, phoneNumber)
        }
        val callBackPending = PendingIntent.getActivity(
            context,
            notifId + 1,
            callBackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_MISSED_CALL)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#FF2E93"))
            .setContentTitle(reasonTitle)
            .setContentText(callerLabel)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(R.drawable.ic_stat_popmsg, "Call Back", callBackPending)
            .build()

        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showIncomingOnlineMessageNotification(
        context: Context,
        peerUserId: String,
        displayName: String,
        phoneNumber: String,
        body: String
    ) {
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) return
        ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val notifId = NOTIF_ID_MESSAGE_BASE + (peerUserId.hashCode() and 0x0FFF)
        val senderLabel = displayName.ifBlank { phoneNumber.ifBlank { "Online User" } }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_PEER_ID, peerUserId)
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ONLINE_MESSAGE)
            .setSmallIcon(R.drawable.ic_stat_popmsg)
            .setColor(Color.parseColor("#7B2FFF"))
            .setContentTitle(senderLabel)
            .setContentText(body)
            .setSubText("Online Message")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun createCallerAvatarBitmap(displayName: String): Bitmap {
        val sizePx = 128
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                sizePx.toFloat(),
                sizePx.toFloat(),
                Color.parseColor("#7B2FFF"),
                Color.parseColor("#00C896"),
                Shader.TileMode.CLAMP
            )
        }
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 48f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val initials = extractInitials(displayName)
        val textY = radius - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, radius, textY, textPaint)
        return bitmap
    }
}

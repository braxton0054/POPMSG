package com.example.online.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.online.data.OnlineRepositoryProvider

/**
 * Floating WindowManager pop-up (`TYPE_APPLICATION_OVERLAY`) so incoming Online Calls
 * visibly pop up over any running application with Answer, Decline, and Tap-to-Expand controls.
 */
object IncomingCallOverlayWindow {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeOverlayView: View? = null

    @Volatile
    private var activeCallId: String? = null

    fun isShowing(): Boolean = activeOverlayView != null

    fun show(
        context: Context,
        callId: String,
        peerUserId: String,
        displayName: String,
        phoneNumber: String
    ) {
        val appCtx = context.applicationContext
        if (!OnlineNotificationHelper.canDrawOverlays(appCtx)) return

        mainHandler.post {
            if (!OnlineNotificationHelper.canDrawOverlays(appCtx)) return@post
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            removeCurrentView(wm)

            val rootView = buildCallPopupView(
                appCtx = appCtx,
                callId = callId,
                displayName = displayName,
                phoneNumber = phoneNumber
            )

            @Suppress("DEPRECATION")
            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            }

            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                flags,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(appCtx, 22)
            }

            runCatching {
                wm.addView(rootView, params)
                activeOverlayView = rootView
                activeCallId = callId
            }.onFailure {
                activeOverlayView = null
                activeCallId = null
            }
        }
    }

    fun dismiss(context: Context) {
        val appCtx = context.applicationContext
        val action = Runnable {
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            removeCurrentView(wm)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    private fun removeCurrentView(wm: WindowManager?) {
        val current = activeOverlayView
        activeOverlayView = null
        activeCallId = null
        if (current != null && wm != null) {
            runCatching { wm.removeViewImmediate(current) }
        }
    }

    private fun buildCallPopupView(
        appCtx: Context,
        callId: String,
        displayName: String,
        phoneNumber: String
    ): View {
        val resolvedName = displayName.ifBlank { phoneNumber.ifBlank { "Online User" } }
        val numberSubtitle = if (phoneNumber.isNotBlank() && phoneNumber != resolvedName) {
            phoneNumber
        } else if (phoneNumber.isNotBlank()) {
            phoneNumber
        } else {
            "Online User"
        }

        val outer = FrameLayout(appCtx).apply {
            setPadding(dp(appCtx, 14), dp(appCtx, 10), dp(appCtx, 14), dp(appCtx, 10))
        }

        val cardBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#161233"), Color.parseColor("#21164A"))
        ).apply {
            cornerRadius = dpF(appCtx, 24)
            setStroke(dp(appCtx, 2), Color.parseColor("#6638E0FF"))
        }

        val card = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            elevation = dpF(appCtx, 14)
            setPadding(dp(appCtx, 16), dp(appCtx, 14), dp(appCtx, 16), dp(appCtx, 16))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                openCallScreen(appCtx, autoAnswer = false, callId = callId)
            }
        }

        // Top badge row: "Online Call" + "Tap to expand"
        val badgeRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val badgeBg = GradientDrawable().apply {
            cornerRadius = dpF(appCtx, 14)
            setColor(Color.parseColor("#2E00C896"))
            setStroke(dp(appCtx, 1), Color.parseColor("#8800C896"))
        }
        val badgeText = TextView(appCtx).apply {
            text = "● Online Call"
            setTextColor(Color.parseColor("#00E5A9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            background = badgeBg
            setPadding(dp(appCtx, 10), dp(appCtx, 4), dp(appCtx, 10), dp(appCtx, 4))
        }

        val expandHint = TextView(appCtx).apply {
            text = "Tap to expand"
            setTextColor(Color.parseColor("#B5B1D9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        badgeRow.addView(badgeText)
        badgeRow.addView(expandHint)
        card.addView(badgeRow)

        // Caller info row: Initials avatar + Name + Real phone number
        val callerRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(appCtx, 12)
            }
        }

        val avatarBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#7B2FFF"), Color.parseColor("#00C896"))
        ).apply {
            shape = GradientDrawable.OVAL
        }
        val avatarView = TextView(appCtx).apply {
            text = OnlineNotificationHelper.extractInitials(resolvedName)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = avatarBg
            layoutParams = LinearLayout.LayoutParams(dp(appCtx, 50), dp(appCtx, 50)).apply {
                marginEnd = dp(appCtx, 12)
            }
        }

        val infoColumn = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val nameView = TextView(appCtx).apply {
            text = resolvedName
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val phoneView = TextView(appCtx).apply {
            text = numberSubtitle
            setTextColor(Color.parseColor("#6EE7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(appCtx, 2)
            }
        }

        val subStatusView = TextView(appCtx).apply {
            text = "Incoming voice call…"
            setTextColor(Color.parseColor("#C2BEDF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
        }

        infoColumn.addView(nameView)
        infoColumn.addView(phoneView)
        infoColumn.addView(subStatusView)
        callerRow.addView(avatarView)
        callerRow.addView(infoColumn)
        card.addView(callerRow)

        // Action row: Decline + Answer (min 48dp height each)
        val actionRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(appCtx, 14)
            }
        }

        val declineBg = GradientDrawable().apply {
            cornerRadius = dpF(appCtx, 24)
            setColor(Color.parseColor("#E53935"))
        }
        val declineBtn = TextView(appCtx).apply {
            text = "Decline"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = declineBg
            minHeight = dp(appCtx, 48)
            contentDescription = "Decline Online Call"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(appCtx, 48), 1f).apply {
                marginEnd = dp(appCtx, 8)
            }
            setOnClickListener {
                dismiss(appCtx)
                OnlineNotificationHelper.cancelIncomingCallNotification(appCtx)
                val repo = OnlineRepositoryProvider.getInstance(appCtx)
                val active = repo.callState.value
                if (active == null || active.callId == callId) {
                    repo.declineOrEndOnlineCall()
                }
            }
        }

        val answerBg = GradientDrawable().apply {
            cornerRadius = dpF(appCtx, 24)
            setColor(Color.parseColor("#00C896"))
        }
        val answerBtn = TextView(appCtx).apply {
            text = "Answer"
            setTextColor(Color.parseColor("#082419"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = answerBg
            minHeight = dp(appCtx, 48)
            contentDescription = "Answer Online Call"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(appCtx, 48), 1f).apply {
                marginStart = dp(appCtx, 8)
            }
            setOnClickListener {
                dismiss(appCtx)
                OnlineNotificationHelper.cancelIncomingCallNotification(appCtx)
                val hasMic = ContextCompat.checkSelfPermission(
                    appCtx,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                openCallScreen(appCtx, autoAnswer = true, callId = callId, hasMic = hasMic)
            }
        }

        actionRow.addView(declineBtn)
        actionRow.addView(answerBtn)
        card.addView(actionRow)

        outer.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return outer
    }

    private fun openCallScreen(
        appCtx: Context,
        autoAnswer: Boolean,
        callId: String,
        hasMic: Boolean = false
    ) {
        val intent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ONLINE_TAB, true)
            if (autoAnswer) {
                putExtra(MainActivity.EXTRA_AUTO_ANSWER_CALL, true)
                putExtra(MainActivity.EXTRA_CALL_ID, callId)
            }
        }
        // Start answer handshake right away if mic permission is already granted;
        // MainActivity handles prompting RECORD_AUDIO if not yet granted.
        if (autoAnswer && hasMic) {
            OnlineRepositoryProvider.getInstance(appCtx).answerOnlineCallAsync(callId)
        }
        runCatching { appCtx.startActivity(intent) }
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    private fun dpF(context: Context, value: Int): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        )
}

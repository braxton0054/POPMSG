package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppTab
import com.example.data.ThemeMode
import com.example.online.data.OnlineRepositoryProvider
import com.example.online.ui.OnlineChatViewModel
import com.example.ui.MainViewModel
import com.example.ui.navigation.PopMsgAppRoot
import com.example.ui.theme.PopMsgTheme

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SMS_ADDRESS = "extra_sms_address"
        const val EXTRA_OPEN_LOCKED_VAULT = "extra_open_locked_vault"
        const val EXTRA_OPEN_ONLINE_TAB = "extra_open_online_tab"
        const val EXTRA_OPEN_ONLINE_CALLS = "extra_open_online_calls"
        const val EXTRA_OPEN_ONLINE_PEER_ID = "extra_open_online_peer_id"
        const val EXTRA_AUTO_ANSWER_CALL = "extra_auto_answer_call"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CALL_BACK_USER_ID = "extra_call_back_user_id"
        const val EXTRA_CALL_BACK_NAME = "extra_call_back_name"
        const val EXTRA_CALL_BACK_PHONE = "extra_call_back_phone"
    }

    private val viewModel: MainViewModel by viewModels()
    private val onlineViewModel: OnlineChatViewModel by viewModels()
    private val openOnlineGateRequested = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val themeMode = ThemeMode.fromId(settings.themeModeId)
            val isDark = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            PopMsgTheme(darkTheme = isDark) {
                PopMsgAppRoot(
                    viewModel = viewModel,
                    onlineViewModel = onlineViewModel,
                    isDark = isDark,
                    forceOpenOnlineGate = openOnlineGateRequested.value,
                    onConsumeForceOpenOnlineGate = { openOnlineGateRequested.value = false }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        OnlineRepositoryProvider.setAppInForeground(this, true)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onPermissionsChanged()
    }

    override fun onStop() {
        OnlineRepositoryProvider.setAppInForeground(this, false)
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.lockVault()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_AUTO_ANSWER_CALL, false)) {
            val callId = intent.getStringExtra(EXTRA_CALL_ID)
            intent.removeExtra(EXTRA_AUTO_ANSWER_CALL)
            intent.removeExtra(EXTRA_CALL_ID)
            openOnlineGateRequested.value = true
            viewModel.selectTab(AppTab.CALLS)
            onlineViewModel.requestAutoAnswerCall(callId)
            return
        }
        val callBackUid = intent.getStringExtra(EXTRA_CALL_BACK_USER_ID)
        if (!callBackUid.isNullOrBlank()) {
            val callBackName = intent.getStringExtra(EXTRA_CALL_BACK_NAME).orEmpty()
            val callBackPhone = intent.getStringExtra(EXTRA_CALL_BACK_PHONE).orEmpty()
            intent.removeExtra(EXTRA_CALL_BACK_USER_ID)
            intent.removeExtra(EXTRA_CALL_BACK_NAME)
            intent.removeExtra(EXTRA_CALL_BACK_PHONE)
            openOnlineGateRequested.value = true
            viewModel.selectTab(AppTab.CALLS)
            onlineViewModel.startOnlineCall(callBackUid, callBackName, callBackPhone)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_ONLINE_CALLS, false)) {
            intent.removeExtra(EXTRA_OPEN_ONLINE_CALLS)
            openOnlineGateRequested.value = true
            viewModel.selectTab(AppTab.CALLS)
            return
        }
        val openPeerId = intent.getStringExtra(EXTRA_OPEN_ONLINE_PEER_ID)
        if (!openPeerId.isNullOrBlank()) {
            intent.removeExtra(EXTRA_OPEN_ONLINE_PEER_ID)
            openOnlineGateRequested.value = true
            viewModel.selectTab(AppTab.CHATS)
            onlineViewModel.openConversationByPeerId(openPeerId)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_ONLINE_TAB, false)) {
            intent.removeExtra(EXTRA_OPEN_ONLINE_TAB)
            openOnlineGateRequested.value = true
            viewModel.selectTab(AppTab.CHATS)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_LOCKED_VAULT, false)) {
            intent.removeExtra(EXTRA_OPEN_LOCKED_VAULT)
            viewModel.requestOpenLockedVault()
            return
        }
        val extraAddr = intent.getStringExtra(EXTRA_SMS_ADDRESS)
        if (!extraAddr.isNullOrBlank()) {
            intent.removeExtra(EXTRA_SMS_ADDRESS)
            viewModel.openThreadByAddress(extraAddr)
            return
        }
        val data = intent.data
        if ((intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_SEND) && data != null) {
            val schemeSpecific = data.schemeSpecificPart?.substringBefore("?")?.trim().orEmpty()
            if (schemeSpecific.isNotEmpty()) {
                intent.data = null
                viewModel.openThreadByAddress(schemeSpecific)
            }
        }
    }
}

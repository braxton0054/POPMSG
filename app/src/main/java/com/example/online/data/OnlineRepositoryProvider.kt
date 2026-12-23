package com.example.online.data

import android.content.Context
import com.example.online.service.OnlineConnectionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide holder for OnlineChatRepository and app foreground visibility state so
 * incoming Online Calls and messages continue arriving and notifying when the UI is closed.
 */
object OnlineRepositoryProvider {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var instance: OnlineChatRepository? = null

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    fun getInstance(context: Context): OnlineChatRepository =
        instance ?: synchronized(this) {
            instance ?: OnlineChatRepository(context.applicationContext, appScope).also {
                instance = it
            }
        }

    fun setAppInForeground(context: Context, inForeground: Boolean) {
        _isAppInForeground.value = inForeground
        val repo = getInstance(context)
        if (inForeground) {
            repo.onAppEnteredForeground()
        } else {
            repo.onAppEnteredBackground()
        }
        OnlineConnectionService.syncServiceState(
            context = context.applicationContext,
            isSignedIn = repo.session.value != null,
            backgroundEnabled = repo.isBackgroundOnlineEnabled.value
        )
    }
}

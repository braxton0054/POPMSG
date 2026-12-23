package com.example.online.service

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.online.data.OnlineRepositoryProvider
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service (`remoteMessaging`) keeping Firebase signaling & network presence alive
 * when Wi-Fi or mobile data is on so Online Calls and messages arrive even when the app is closed.
 */
class OnlineConnectionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val repo = OnlineRepositoryProvider.getInstance(applicationContext)
        promoteToForeground(
            isOnline = repo.isNetworkOnline.value,
            signalingConnected = repo.signalingConnected.value,
            networkLabel = repo.networkTypeLabel.value
        )
        observeRepositoryState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = OnlineRepositoryProvider.getInstance(applicationContext)
        if (!repo.isBackgroundOnlineEnabled.value || repo.session.value == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        promoteToForeground(
            isOnline = repo.isNetworkOnline.value,
            signalingConnected = repo.signalingConnected.value,
            networkLabel = repo.networkTypeLabel.value
        )
        repo.onNetworkConnectivityChanged()
        return START_STICKY
    }

    private fun observeRepositoryState() {
        observerJob?.cancel()
        val repo = OnlineRepositoryProvider.getInstance(applicationContext)
        observerJob = serviceScope.launch {
            combine(
                repo.session,
                repo.isBackgroundOnlineEnabled,
                repo.isNetworkOnline,
                repo.signalingConnected,
                repo.networkTypeLabel
            ) { session, bgEnabled, netOnline, sigConnected, netLabel ->
                ServiceUiState(session != null && bgEnabled, netOnline, sigConnected, netLabel)
            }.collect { state ->
                if (!state.shouldRun) {
                    stopSelf()
                } else {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    val notif = OnlineNotificationHelper.buildServiceNotification(
                        context = applicationContext,
                        isNetworkOnline = state.isNetworkOnline,
                        signalingConnected = state.signalingConnected,
                        networkLabel = state.networkLabel
                    )
                    runCatching {
                        manager?.notify(OnlineNotificationHelper.NOTIF_ID_SERVICE, notif)
                    }
                }
            }
        }
    }

    private fun promoteToForeground(
        isOnline: Boolean,
        signalingConnected: Boolean,
        networkLabel: String
    ) {
        val notification = OnlineNotificationHelper.buildServiceNotification(
            context = applicationContext,
            isNetworkOnline = isOnline,
            signalingConnected = signalingConnected,
            networkLabel = networkLabel
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    OnlineNotificationHelper.NOTIF_ID_SERVICE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                )
            } else {
                startForeground(OnlineNotificationHelper.NOTIF_ID_SERVICE, notification)
            }
        }.onFailure {
            stopSelf()
        }
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private data class ServiceUiState(
        val shouldRun: Boolean,
        val isNetworkOnline: Boolean,
        val signalingConnected: Boolean,
        val networkLabel: String
    )

    companion object {
        fun syncServiceState(context: Context, isSignedIn: Boolean, backgroundEnabled: Boolean) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, OnlineConnectionService::class.java)
            if (isSignedIn && backgroundEnabled) {
                runCatching {
                    ContextCompat.startForegroundService(appCtx, intent)
                }
            } else {
                runCatching {
                    appCtx.stopService(intent)
                }
            }
        }
    }
}

class OnlineActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DECLINE_CALL = "com.example.online.ACTION_DECLINE_CALL"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_PEER_USER_ID = "extra_peer_user_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DECLINE_CALL) return
        val appCtx = context.applicationContext
        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        OnlineNotificationHelper.cancelIncomingCallNotification(appCtx)
        IncomingCallOverlayWindow.dismiss(appCtx)
        val repo = OnlineRepositoryProvider.getInstance(appCtx)
        val active = repo.callState.value
        if (active == null || callId.isBlank() || active.callId == callId) {
            repo.declineOrEndOnlineCall()
        }
    }
}

class OnlineBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val appCtx = context.applicationContext
        val repo = OnlineRepositoryProvider.getInstance(appCtx)
        OnlineConnectionService.syncServiceState(
            context = appCtx,
            isSignedIn = Firebase.auth.currentUser != null,
            backgroundEnabled = repo.isBackgroundOnlineEnabled.value
        )
    }
}

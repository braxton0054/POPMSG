package com.example.online.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.online.service.OnlineConnectionService
import com.example.online.service.OnlineNotificationHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Tracks network connectivity state, transport label, background-online preference,
 * call-notification preference, and online presence synchronization.
 */
internal class OnlineNetworkMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val sessionFlow: StateFlow<OnlineAuthSession?>,
    private val onConnectSignaling: (String) -> Unit,
    private val isSignalingConnected: () -> Boolean,
    private val onRefreshContactsPresence: suspend () -> Unit
) {
    companion object {
        private const val PREFS_NAME = "popmsg_online_prefs"
        private const val KEY_BG_ONLINE_ENABLED = "background_online_enabled"
        private const val KEY_CALL_NOTIFICATIONS_ENABLED = "call_notifications_enabled"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isNetworkOnline = MutableStateFlow(checkCurrentNetworkOnline())
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()

    private val _networkTypeLabel = MutableStateFlow(resolveCurrentNetworkLabel())
    val networkTypeLabel: StateFlow<String> = _networkTypeLabel.asStateFlow()

    private val _isBackgroundOnlineEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_BG_ONLINE_ENABLED, true))
    val isBackgroundOnlineEnabled: StateFlow<Boolean> = _isBackgroundOnlineEnabled.asStateFlow()

    private val _isCallNotificationsEnabled =
        MutableStateFlow(prefs.getBoolean(KEY_CALL_NOTIFICATIONS_ENABLED, true))
    val isCallNotificationsEnabled: StateFlow<Boolean> = _isCallNotificationsEnabled.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkConnectivityChanged()

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            onNetworkConnectivityChanged()

        override fun onLost(network: Network) = onNetworkConnectivityChanged()
    }

    fun register() {
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
        }
    }

    fun unregister() {
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
    }

    fun onNetworkConnectivityChanged() {
        val wasOnline = _isNetworkOnline.value
        val nowOnline = checkCurrentNetworkOnline()
        val label = resolveCurrentNetworkLabel()
        _isNetworkOnline.value = nowOnline
        _networkTypeLabel.value = label

        val uid = auth.currentUser?.uid
        if (nowOnline && !uid.isNullOrBlank()) {
            onConnectSignaling(uid)
            if (!wasOnline || !isSignalingConnected()) {
                scope.launch(Dispatchers.IO) {
                    syncMyOnlinePresence(isOnline = true)
                    onRefreshContactsPresence()
                }
            }
        }
    }

    fun onAppEnteredForeground() {
        onNetworkConnectivityChanged()
        val uid = auth.currentUser?.uid
        if (!uid.isNullOrBlank() && _isNetworkOnline.value) {
            onConnectSignaling(uid)
            scope.launch(Dispatchers.IO) {
                syncMyOnlinePresence(isOnline = true)
            }
        }
    }

    fun setBackgroundOnlineEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BG_ONLINE_ENABLED, enabled).apply()
        _isBackgroundOnlineEnabled.value = enabled
        OnlineConnectionService.syncServiceState(
            context = context,
            isSignedIn = sessionFlow.value != null || auth.currentUser != null,
            backgroundEnabled = enabled
        )
        if (!enabled && !OnlineRepositoryProvider.isAppInForeground.value) {
            scope.launch(Dispatchers.IO) { syncMyOnlinePresence(isOnline = false) }
        } else if (enabled && _isNetworkOnline.value) {
            auth.currentUser?.uid?.let { uid ->
                onConnectSignaling(uid)
                scope.launch(Dispatchers.IO) { syncMyOnlinePresence(isOnline = true) }
            }
        }
    }

    fun setCallNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CALL_NOTIFICATIONS_ENABLED, enabled).apply()
        _isCallNotificationsEnabled.value = enabled
        if (!enabled) {
            OnlineNotificationHelper.cancelIncomingCallNotification(context)
        }
    }

    suspend fun syncMyOnlinePresence(isOnline: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        val now = System.currentTimeMillis()
        val update = mapOf(
            "isOnline" to isOnline,
            "lastSeenAt" to now,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        runCatching { db.collection("users").document(uid).update(update).await() }
        runCatching { db.collection("profiles").document(uid).update(update).await() }
        val handleKey = sessionFlow.value?.username?.let { OnlineHandleHelper.toDirectoryHandleKey(it) }.orEmpty()
        if (handleKey.isNotBlank()) {
            runCatching { db.collection("directory").document(handleKey).update(update).await() }
        }
    }

    private fun checkCurrentNetworkOnline(): Boolean {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun resolveCurrentNetworkLabel(): String {
        val cm = connectivityManager ?: return "Offline"
        val active = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(active) ?: return "Offline"
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "Offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Online"
        }
    }
}

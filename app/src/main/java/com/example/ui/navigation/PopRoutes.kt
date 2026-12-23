package com.example.ui.navigation

import android.net.Uri
import com.example.data.AppTab

/**
 * Type-safe string route constants and builders for Navigation Compose.
 * Uses Uri.encode/decode so phone numbers and peer IDs with special characters
 * round-trip safely without adding a kotlinx-serialization Gradle plugin.
 */
object PopRoutes {
    const val CHATS = "chats"
    const val CALLS = "calls"
    const val CONTACTS = "contacts"
    const val SETTINGS = "settings"
    const val MPESA = "mpesa"

    const val ARG_ADDRESS_KEY = "addressKey"
    const val ARG_PEER_USER_ID = "peerUserId"

    const val CHAT_THREAD = "chat/{$ARG_ADDRESS_KEY}"
    const val ONLINE_CHAT = "online_chat/{$ARG_PEER_USER_ID}"

    fun chatThread(addressKey: String): String =
        "chat/${Uri.encode(addressKey)}"

    fun onlineChat(peerUserId: String): String =
        "online_chat/${Uri.encode(peerUserId)}"

    fun decodeArg(raw: String?): String =
        raw?.let { Uri.decode(it) }.orEmpty()

    fun tabToRoute(tab: AppTab): String = when (tab) {
        AppTab.CHATS -> CHATS
        AppTab.CALLS -> CALLS
        AppTab.CONTACTS -> CONTACTS
        AppTab.SETTINGS -> SETTINGS
    }

    fun routeToTab(route: String?): AppTab? = when {
        route == CHATS -> AppTab.CHATS
        route == CALLS -> AppTab.CALLS
        route == CONTACTS -> AppTab.CONTACTS
        route == SETTINGS -> AppTab.SETTINGS
        else -> null
    }

    fun isTopLevel(route: String?): Boolean = routeToTab(route) != null
}

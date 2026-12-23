package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.ui.theme.ChatThemePreset

enum class WallpaperPattern(val id: String, val label: String, val emoji: String) {
    BUBBLES("bubbles", "Bubbles", "🫧"),
    SPARKLES("sparkles", "Sparkles", "✨"),
    HEARTS("hearts", "Hearts", "💖"),
    CONFETTI("confetti", "Confetti", "🎊"),
    MINIMAL("minimal", "Minimal", "☁️");

    companion object {
        fun fromId(id: String): WallpaperPattern =
            entries.firstOrNull { it.id == id } ?: BUBBLES
    }
}

enum class BubbleStyle(val id: String, val label: String, val cornerDp: Int) {
    PILL("pill", "Rounded", 20),
    SQUIRCLE("squircle", "Soft", 16),
    CRISP("crisp", "Crisp", 12);

    companion object {
        fun fromId(id: String): BubbleStyle =
            entries.firstOrNull { it.id == id } ?: PILL
    }
}

enum class MotionIntensity(val id: String, val label: String, val speedMultiplier: Float) {
    LIVELY("lively", "Standard", 1.0f),
    GENTLE("gentle", "Subtle", 0.5f),
    STILL("still", "Reduced", 0.0f);

    companion object {
        fun fromId(id: String): MotionIntensity =
            entries.firstOrNull { it.id == id } ?: GENTLE
    }
}

enum class ThemeMode(val id: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String): ThemeMode =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class ChatFilter(val label: String) {
    ALL("All"),
    PERSONAL("Personal"),
    TRANSACTIONS("Transactions"),
    OTPS("OTPs"),
    PROMOTIONS("Promotions"),
    UNREAD("Unread"),
    PINNED("Pinned"),
    HIDDEN("Hidden")
}

enum class VaultPinMode {
    UNLOCK,
    CREATE,
    CHANGE,
    DISABLE
}

enum class AppTab {
    CHATS,
    CALLS,
    CONTACTS,
    SETTINGS
}

enum class MessageDeliveryState {
    SENT,
    DELIVERED,
    SENDING,
    FAILED
}

data class QuickPopPhrase(
    val id: String,
    val label: String,
    val emoji: String,
    val smsText: String,
    val startHex: Long,
    val endHex: Long
)

/** Real SMS quick-send expressive phrases (sent as plain SMS text over the carrier). */
val QuickPopPhrases = listOf(
    QuickPopPhrase("boom", "BOOM!", "💥", "BOOM! 💥", 0xFFFF7A00, 0xFFFF2E63),
    QuickPopPhrase("love", "LOVE IT!", "💖", "Love it! 💖", 0xFFFF3D8E, 0xFF7B2FFF),
    QuickPopPhrase("omg", "NO WAY!", "🤩", "No way! 🤩", 0xFFFFC400, 0xFFFF6D00),
    QuickPopPhrase("omw", "ON MY WAY!", "🚀", "On my way! 🚀", 0xFF00C2FF, 0xFF4C4EFF),
    QuickPopPhrase("party", "PARTY!", "🎉", "Let's celebrate! 🎉", 0xFFAA00FF, 0xFFFF3D8E),
    QuickPopPhrase("gg", "HIGH FIVE!", "🙌", "High five! 🙌", 0xFF00C896, 0xFF00A8FF)
)

val ReactionEmojis = listOf("❤️", "😂", "🔥", "😮", "🎉", "😢")

/**
 * UI representation of a real SMS conversation thread read from Android Telephony.Sms.
 */
data class SmsThread(
    val addressKey: String,        // Normalized phone number / sender address
    val rawAddress: String,        // Display phone number or alphanumeric sender ID
    val displayName: String,       // Real contact name if resolved, otherwise rawAddress
    val photoUri: String? = null,  // Real contact thumbnail URI if available
    val avatarGradientStart: Long,
    val avatarGradientEnd: Long,
    val themeId: String,
    val wallpaperPatternId: String,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val unreadCount: Int = 0,
    val lastMessagePreview: String = "",
    val lastMessageTime: Long = 0L,
    val threadId: Long? = null
)

/**
 * Active SIM card / subscription line detected from Android SubscriptionManager.
 */
data class SimLineInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
) {
    val shortLabel: String get() = "SIM ${slotIndex + 1}"
    val fullLabel: String
        get() {
            val carrier = carrierName.ifBlank { displayName }.trim()
            return if (carrier.isNotEmpty() && !carrier.equals(shortLabel, ignoreCase = true)) {
                "$shortLabel · $carrier"
            } else {
                shortLabel
            }
        }
}

data class MmsAttachment(
    val partId: String,
    val mimeType: String,
    val text: String? = null,
    val uriString: String? = null,
    val fileName: String? = null
) {
    val isImage: Boolean get() = mimeType.startsWith("image/", ignoreCase = true)
    val isAudio: Boolean get() = mimeType.startsWith("audio/", ignoreCase = true)
    val isText: Boolean get() = mimeType.startsWith("text/", ignoreCase = true)
}

data class OutgoingMmsAttachment(
    val uriString: String,
    val mimeType: String,
    val fileName: String
)

/**
 * UI representation of a real SMS or MMS message row (or in-flight outgoing message).
 */
data class SmsMessageItem(
    val id: String,                // "sms_<id>", "mms_<id>", or "local_<uuid>"
    val smsProviderId: Long? = null,
    val addressKey: String,
    val senderName: String,
    val body: String,
    val isOutgoing: Boolean,
    val timestamp: Long,
    val reaction: String? = null,
    val deliveryState: MessageDeliveryState = MessageDeliveryState.SENT,
    val isRead: Boolean = true,
    val subscriptionId: Int? = null,
    val isMms: Boolean = false,
    val attachments: List<MmsAttachment> = emptyList()
)

/**
 * Real device contact read from Android ContactsContract.
 */
data class DeviceContact(
    val id: Long,
    val displayName: String,
    val phoneNumber: String,
    val addressKey: String,
    val photoUri: String? = null,
    val gradientStart: Long,
    val gradientEnd: Long
)

/**
 * Room Entity storing ONLY per-thread visual customization for real SMS addresses.
 * No fake messages or demo conversations are ever stored here.
 */
@Entity(tableName = "thread_meta")
data class ThreadMetaEntity(
    @PrimaryKey val addressKey: String,
    val themeId: String = ChatThemePreset.VIOLET.id,
    val wallpaperPatternId: String = WallpaperPattern.MINIMAL.id,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val lastSeenTimestamp: Long = 0L,
    val preferredSimSubId: Int? = null
)

enum class ScheduledSmsStatus {
    PENDING,
    SENT,
    FAILED,
    CANCELLED
}

@Entity(tableName = "scheduled_sms")
data class ScheduledSmsEntity(
    @PrimaryKey val id: String,
    val addressKey: String,
    val rawAddress: String,
    val displayName: String,
    val body: String,
    val scheduledAtMs: Long,
    val subscriptionId: Int? = null,
    val status: String = ScheduledSmsStatus.PENDING.name,
    val errorDetail: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "quick_replies")
data class QuickReplyEntity(
    @PrimaryKey val id: String,
    val text: String,
    val sortOrder: Int = 0
)

val DefaultQuickReplies = listOf(
    QuickReplyEntity("qr_class", "I'm in class, I'll call you back", 0),
    QuickReplyEntity("qr_omw", "On my way!", 1),
    QuickReplyEntity("qr_later", "Busy right now, I'll reply later", 2),
    QuickReplyEntity("qr_ok", "Got it, thanks!", 3)
)

/**
 * Room Entity storing local emoji reactions attached to real SMS message IDs.
 */
@Entity(tableName = "message_reactions")
data class MessageReactionEntity(
    @PrimaryKey val messageKey: String,
    val reaction: String
)

/**
 * Room Entity storing app-wide look & feel preferences.
 */
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val themeModeId: String = ThemeMode.SYSTEM.id,
    val defaultThemeId: String = ChatThemePreset.VIOLET.id,
    val bubbleStyleId: String = BubbleStyle.PILL.id,
    val wallpaperPatternId: String = WallpaperPattern.MINIMAL.id,
    val motionIntensityId: String = MotionIntensity.GENTLE.id,
    val vaultPinHash: String? = null,
    val vaultPinSalt: String? = null,
    val vaultFailedAttempts: Int = 0,
    val vaultLockoutUntil: Long = 0L,
    val hideLockedNotifications: Boolean = true,
    val requestDeliveryReports: Boolean = false
)

fun normalizeAddressKey(address: String): String {
    val trimmed = address.trim()
    val hasLetters = trimmed.any { it.isLetter() }
    if (hasLetters) return trimmed.lowercase()
    val digits = trimmed.filter { it.isDigit() }
    return if (digits.length > 10) digits.takeLast(10) else digits.ifEmpty { trimmed.lowercase() }
}

fun gradientPairForKey(key: String): Pair<Long, Long> {
    val presets = ChatThemePreset.entries
    val hash = key.hashCode() and 0x7FFFFFFF
    val preset = presets[hash % presets.size]
    val c = preset.outgoingLight
    val argb = ((c.red * 255).toInt() shl 16) or
        ((c.green * 255).toInt() shl 8) or
        (c.blue * 255).toInt() or (0xFF shl 24)
    val valLong = argb.toLong() and 0xFFFFFFFFL
    return valLong to valLong
}

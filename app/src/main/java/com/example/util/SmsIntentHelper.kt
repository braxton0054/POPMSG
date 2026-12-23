package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri

object SmsIntentHelper {
    /**
     * Launches the user's default system SMS app via zero-permission ACTION_SENDTO intent.
     * Fully compliant with Google Play Creator Program (no SEND_SMS or READ_SMS required).
     */
    fun openSystemSms(
        context: Context,
        phoneNumber: String,
        messageBody: String = "",
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val cleanNumber = phoneNumber.filter { it.isDigit() || it == '+' }
        val smsUri = Uri.parse("smsto:$cleanNumber")
        val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
            if (messageBody.isNotBlank()) {
                putExtra("sms_body", messageBody)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            onError?.invoke("No SMS app available on this device")
            false
        }
    }

    /**
     * Launches the system phone dialer using zero-permission ACTION_DIAL.
     */
    fun openSystemDialer(
        context: Context,
        phoneNumber: String,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val cleanNumber = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleanNumber.isBlank()) {
            onError?.invoke("Invalid phone number")
            return false
        }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanNumber")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            onError?.invoke("No Phone app available on this device")
            false
        }
    }
}

package com.example

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import com.example.sms.SmsDataSource
import com.example.sms.SmsEventBus
import com.example.sms.SmsStatusEvent
import com.example.sms.SmsStatusReceiver
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmsSendAndFailureTest {

    private lateinit var app: Application
    private lateinit var dataSource: SmsDataSource

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        shadowPm.setSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING, true)
        app.getSystemService(TelephonyManager::class.java)?.let {
            Shadows.shadowOf(it).setIsSmsCapable(true)
        }
        dataSource = SmsDataSource(app)
    }

    @Test
    fun sendRealSms_withoutSendPermission_failsWithSecurityException() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.SEND_SMS)

        val result = dataSource.sendRealSms(
            phoneNumber = "+15551234567",
            messageBody = "Hello",
            tempId = "tmp_no_perm"
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun sendRealSms_withEmptyRecipientOrBlankBody_failsWithIllegalArgumentException() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)

        val emptyRecipient = dataSource.sendRealSms(
            phoneNumber = "   ",
            messageBody = "Hello",
            tempId = "tmp_empty_to"
        )
        assertTrue(emptyRecipient.isFailure)
        assertTrue(emptyRecipient.exceptionOrNull() is IllegalArgumentException)

        val blankBody = dataSource.sendRealSms(
            phoneNumber = "+15551234567",
            messageBody = "   \n  ",
            tempId = "tmp_blank_body"
        )
        assertTrue(blankBody.isFailure)
        assertTrue(blankBody.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun sendRealSms_singlePart_succeedsAndDispatchesSmsManager() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)
        val smsManager = app.getSystemService(SmsManager::class.java).createForSubscriptionId(1)
        val shadowSmsManager = Shadows.shadowOf(smsManager)
        shadowSmsManager.clearLastSentTextMessageParams()

        val result = dataSource.sendRealSms(
            phoneNumber = " +15551234567 ",
            messageBody = "Short SMS message",
            tempId = "tmp_single_1",
            subscriptionId = 1
        )

        assertTrue("Expected SMS send success, got ${result.exceptionOrNull()}", result.isSuccess)
        val sentParams = shadowSmsManager.lastSentTextMessageParams
        assertEquals("+15551234567", sentParams.destinationAddress)
        assertEquals("Short SMS message", sentParams.text)
    }

    @Test
    fun sendRealSms_multipart_succeedsAndSplitsParts() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)
        val smsManager = app.getSystemService(SmsManager::class.java).createForSubscriptionId(1)
        val shadowSmsManager = Shadows.shadowOf(smsManager)
        shadowSmsManager.clearLastSentMultipartTextMessageParams()

        val longBody = "A".repeat(320)
        val result = dataSource.sendRealSms(
            phoneNumber = "+15557654321",
            messageBody = longBody,
            tempId = "tmp_multi_1",
            subscriptionId = 1
        )

        assertTrue("Expected multipart send success, got ${result.exceptionOrNull()}", result.isSuccess)
        val sentMulti = shadowSmsManager.lastSentMultipartTextMessageParams
        assertEquals("+15557654321", sentMulti.destinationAddress)
        assertTrue("Expected > 1 SMS part", sentMulti.parts.size > 1)
        assertEquals(longBody, sentMulti.parts.joinToString(""))
        assertEquals(sentMulti.parts.size, sentMulti.sentIntents.size)
        assertEquals(sentMulti.parts.size, sentMulti.deliveryIntents.size)
    }

    @Test
    fun sendRealSms_whenSmsServiceUnavailable_returnsFailureInsteadOfCrashing() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)
        // Default subscription without registered ISms service triggers UnsupportedOperationException on API 36
        val result = dataSource.sendRealSms(
            phoneNumber = "+15551234567",
            messageBody = "Hello",
            tempId = "tmp_no_service",
            subscriptionId = null
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun smsStatusReceiver_emitsSentSuccessEvent() = runBlocking {
        val statusDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000L) {
                SmsEventBus.status.first { it.messageKey == "sms_sent_ok" }
            }
        }

        val receiver = SmsStatusReceiver()
        val intent = Intent(app, SmsStatusReceiver::class.java).apply {
            action = SmsStatusReceiver.ACTION_SMS_SENT
            putExtra(SmsStatusReceiver.EXTRA_TEMP_ID, "tmp_ok")
            putExtra(SmsStatusReceiver.EXTRA_STATUS_KEY, "sms_sent_ok")
            putExtra(SmsStatusReceiver.EXTRA_IS_DEFAULT, false)
        }
        app.sendOrderedBroadcast(intent, null, receiver, null, Activity.RESULT_OK, null, null)
        Shadows.shadowOf(app.mainLooper).idle()

        val event: SmsStatusEvent = statusDeferred.await()
        assertFalse(event.isDeliveredEvent)
        assertTrue(event.success)
    }

    @Test
    fun smsStatusReceiver_emitsSentFailureEventsForCarrierErrors() = runBlocking {
        val errorCodes = listOf(
            "sms_fail_generic" to SmsManager.RESULT_ERROR_GENERIC_FAILURE,
            "sms_fail_no_service" to SmsManager.RESULT_ERROR_NO_SERVICE
        )

        for ((key, code) in errorCodes) {
            val statusDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000L) {
                    SmsEventBus.status.first { it.messageKey == key }
                }
            }

            val receiver = SmsStatusReceiver()
            val intent = Intent(app, SmsStatusReceiver::class.java).apply {
                action = SmsStatusReceiver.ACTION_SMS_SENT
                putExtra(SmsStatusReceiver.EXTRA_TEMP_ID, key)
                putExtra(SmsStatusReceiver.EXTRA_STATUS_KEY, key)
                putExtra(SmsStatusReceiver.EXTRA_IS_DEFAULT, false)
            }
            app.sendOrderedBroadcast(intent, null, receiver, null, code, null, null)
            Shadows.shadowOf(app.mainLooper).idle()

            val event = statusDeferred.await()
            assertFalse(event.isDeliveredEvent)
            assertFalse("Expected failure for result code $code", event.success)
        }
    }

    @Test
    fun smsStatusReceiver_emitsDeliveredSuccessAndFailureEvents() = runBlocking {
        val okDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000L) {
                SmsEventBus.status.first { it.messageKey == "sms_deliv_ok" }
            }
        }
        val okIntent = Intent(app, SmsStatusReceiver::class.java).apply {
            action = SmsStatusReceiver.ACTION_SMS_DELIVERED
            putExtra(SmsStatusReceiver.EXTRA_TEMP_ID, "sms_deliv_ok")
            putExtra(SmsStatusReceiver.EXTRA_STATUS_KEY, "sms_deliv_ok")
            putExtra(SmsStatusReceiver.EXTRA_IS_DEFAULT, false)
        }
        app.sendOrderedBroadcast(okIntent, null, SmsStatusReceiver(), null, Activity.RESULT_OK, null, null)
        Shadows.shadowOf(app.mainLooper).idle()

        val okEvent = okDeferred.await()
        assertTrue(okEvent.isDeliveredEvent)
        assertTrue(okEvent.success)

        val failDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000L) {
                SmsEventBus.status.first { it.messageKey == "sms_deliv_fail" }
            }
        }
        val failIntent = Intent(app, SmsStatusReceiver::class.java).apply {
            action = SmsStatusReceiver.ACTION_SMS_DELIVERED
            putExtra(SmsStatusReceiver.EXTRA_TEMP_ID, "sms_deliv_fail")
            putExtra(SmsStatusReceiver.EXTRA_STATUS_KEY, "sms_deliv_fail")
            putExtra(SmsStatusReceiver.EXTRA_IS_DEFAULT, false)
        }
        app.sendOrderedBroadcast(failIntent, null, SmsStatusReceiver(), null, Activity.RESULT_CANCELED, null, null)
        Shadows.shadowOf(app.mainLooper).idle()

        val failEvent = failDeferred.await()
        assertTrue(failEvent.isDeliveredEvent)
        assertFalse(failEvent.success)
    }
}

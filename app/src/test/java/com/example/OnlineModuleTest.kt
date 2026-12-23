package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.online.data.OnlineHandleHelper
import com.example.online.util.OnlineFileHelper
import com.example.online.webrtc.IcePayload
import com.example.online.webrtc.ManualSignalPacket
import com.example.online.webrtc.WebRtcSignalingClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

import kotlinx.coroutines.flow.first

@RunWith(RobolectricTestRunner::class)
class OnlineModuleTest {

    @Test
    fun normalizesPhoneNumbersAndValidatesHandleKeysForFirestoreRules() {
        val validFirestoreId = Regex("^[a-zA-Z0-9_\\-]{1,128}$")

        // Different formatting of the same phone number maps to the exact same Firestore directory key
        val k1 = OnlineHandleHelper.toDirectoryHandleKey("+1 (555) 123-4567")
        val k2 = OnlineHandleHelper.toDirectoryHandleKey("555-123-4567")
        val k3 = OnlineHandleHelper.toDirectoryHandleKey("15551234567")
        assertEquals(k1, k2)
        assertEquals(k2, k3)
        assertEquals("5551234567", k1)
        assertTrue(validFirestoreId.matches(k1))

        // Email-derived or dotted handles sanitize to Firestore-safe keys
        val emailKey = OnlineHandleHelper.toDirectoryHandleKey("Alice.Smith+work")
        assertEquals("alice_smith_work", emailKey)
        assertTrue(validFirestoreId.matches(emailKey))

        // Phone detection distinguishes phone numbers from email handles
        assertTrue(OnlineHandleHelper.isLikelyPhoneNumber("+254 712 345 678"))
        assertTrue(OnlineHandleHelper.isLikelyPhoneNumber("0712345678"))
        assertFalse(OnlineHandleHelper.isLikelyPhoneNumber("alice.smith"))

        // Validation accepts phone numbers and rejects invalid/short values
        val (cleanPhone, dirKey) = OnlineHandleHelper.validatePhoneOrHandle(" +1 555 234 5678 ").getOrThrow()
        assertEquals("+1 555 234 5678", cleanPhone)
        assertEquals("5552345678", dirKey)
        assertTrue(OnlineHandleHelper.validatePhoneOrHandle("12").isFailure)
        assertTrue(OnlineHandleHelper.validatePhoneOrHandle("bad/path").isFailure)
    }

    @Test
    fun formatsSimLineLabels() {
        val sim1 = com.example.data.SimLineInfo(subscriptionId = 1, slotIndex = 0, displayName = "Line 1", carrierName = "Vodafone")
        assertEquals("SIM 1", sim1.shortLabel)
        assertEquals("SIM 1 · Vodafone", sim1.fullLabel)
        val sim2 = com.example.data.SimLineInfo(subscriptionId = 2, slotIndex = 1, displayName = "SIM 2", carrierName = "")
        assertEquals("SIM 2", sim2.fullLabel)
    }

    @Test
    fun sanitizesFileNamesAndConfinesPaths() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sanitized = OnlineFileHelper.sanitizeFileName("../../evil/report?.pdf")
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains('/'))
        assertTrue(sanitized.endsWith(".pdf"))

        val safe = OnlineFileHelper.resolveSafeLocalFile(ctx, "f123", "../../../secret.txt")
        val base = OnlineFileHelper.getTransfersDir(ctx).canonicalPath + "/"
        assertTrue(safe.canonicalPath.startsWith(base))
    }

    @Test
    fun encodesAndDecodesManualPairingPacketRoundTrip() {
        val original = ManualSignalPacket(
            type = "offer",
            fromUserId = "u_alice",
            fromPublicKeyB64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
            sdp = "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
            iceCandidates = listOf(
                IcePayload("0", 0, "candidate:1 1 UDP 2122252543 192.0.2.1 54400 typ host")
            )
        )
        val encoded = WebRtcSignalingClient.encodeManualPacket(original)
        assertTrue(encoded.startsWith("POP1:"))
        val decoded = WebRtcSignalingClient.decodeManualPacket(encoded).getOrThrow()
        assertEquals(original.type, decoded.type)
        assertEquals(original.fromUserId, decoded.fromUserId)
        assertEquals(original.fromPublicKeyB64, decoded.fromPublicKeyB64)
        assertEquals(original.sdp, decoded.sdp)
        assertEquals(1, decoded.iceCandidates.size)
    }

    @Test
    fun validatesAllowedAndBlockedFileTypes() {
        assertTrue(OnlineFileHelper.isAllowedType("photo.jpg", "image/jpeg"))
        assertTrue(OnlineFileHelper.isAllowedType("doc.pdf", "application/pdf"))
        assertTrue(OnlineFileHelper.isAllowedType("report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertTrue(OnlineFileHelper.isAllowedType("clip.mp4", "video/mp4"))
        assertTrue(OnlineFileHelper.isAllowedType("voice.m4a", "audio/mp4"))
        assertFalse(OnlineFileHelper.isAllowedType("payload.apk", "application/vnd.android.package-archive"))
        assertFalse(OnlineFileHelper.isAllowedType("script.exe", "application/octet-stream"))
    }

    @Test
    fun preservesRealPhoneNumberInOnlineCallStateAndMatchesSmsThreadKey() {
        val smsRawAddress = "+1 (555) 890-1234"
        val dirKeyFromSms = OnlineHandleHelper.toDirectoryHandleKey(smsRawAddress)
        val dirKeyFromProfile = OnlineHandleHelper.toDirectoryHandleKey("+15558901234")
        assertEquals(dirKeyFromSms, dirKeyFromProfile)

        val callState = com.example.online.data.OnlineCallState(
            callId = "call_test_01",
            peerUserId = "uid_peer_01",
            peerDisplayName = "Maya Lin",
            peerPhoneNumber = "+1 555-890-1234",
            isOutgoing = true,
            status = com.example.online.data.OnlineCallStatus.OUTGOING_RINGING,
            isRecording = true,
            recordingStartedAtMs = 1000L
        )
        assertEquals("+1 555-890-1234", callState.peerPhoneNumber)
        assertEquals(com.example.online.data.OnlineCallStatus.OUTGOING_RINGING, callState.status)
        assertTrue(callState.isRecording)

        assertEquals("Online", com.example.online.data.PeerConnectionStatus.CONNECTED_P2P.label)
        assertEquals("Connecting…", com.example.online.data.PeerConnectionStatus.CONNECTING.label)
        assertFalse(com.example.online.data.PeerConnectionStatus.entries.any {
            it.label.contains("E2EE", ignoreCase = true) || it.label.contains("P2P", ignoreCase = true)
        })
    }

    @Test
    fun callAudioRecorderWritesValidRiffWavFile() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val recorder = com.example.online.webrtc.CallAudioRecorder(ctx)
        val startedFile = recorder.start().getOrThrow()
        assertTrue(recorder.isRecording)

        val pcmSample = ByteArray(640) { (it % 127).toByte() }
        recorder.writePcmFrame(pcmSample, frameSampleRate = 16000, frameChannelCount = 1)
        val stoppedFile = recorder.stop()
        assertFalse(recorder.isRecording)
        assertEquals(startedFile.absolutePath, stoppedFile?.absolutePath)
        assertTrue(stoppedFile != null && stoppedFile.exists())
        assertEquals(44L + 640L, stoppedFile!!.length())

        val bytes = stoppedFile.readBytes()
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        stoppedFile.delete()
    }

    @Test
    fun callLogsAndMissedCallsPersistAndClearInOnlineDatabase() = kotlinx.coroutines.runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            ctx,
            com.example.online.data.OnlineDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.onlineDao()
            dao.insertCallLog(
                com.example.online.data.OnlineCallLogEntity(
                    callId = "call_missed_1",
                    peerUserId = "uid_1",
                    peerDisplayName = "Maya",
                    peerPhoneNumber = "+15551234567",
                    isOutgoing = false,
                    outcome = com.example.online.data.OnlineCallOutcome.MISSED.name,
                    startedAt = 1000L,
                    endedAt = 1020L,
                    isSeen = false
                )
            )
            dao.insertCallLog(
                com.example.online.data.OnlineCallLogEntity(
                    callId = "call_no_ans_1",
                    peerUserId = "uid_2",
                    peerDisplayName = "Alex",
                    peerPhoneNumber = "+15559876543",
                    isOutgoing = true,
                    outcome = com.example.online.data.OnlineCallOutcome.NO_ANSWER.name,
                    startedAt = 2000L,
                    endedAt = 62000L,
                    isSeen = true
                )
            )

            val allLogs = dao.observeCallLogs().first()
            assertEquals(2, allLogs.size)
            assertEquals("call_no_ans_1", allLogs[0].callId)
            assertEquals("call_missed_1", allLogs[1].callId)
            assertEquals(1, dao.observeUnseenMissedCallCount().first())

            dao.markMissedCallsSeen()
            assertEquals(0, dao.observeUnseenMissedCallCount().first())

            dao.deleteCallLog("call_missed_1")
            assertEquals(1, dao.observeCallLogs().first().size)

            dao.clearCallLogs()
            assertTrue(dao.observeCallLogs().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun notificationAndTimeoutConstantsAreConfigured() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(60_000L, com.example.online.data.OnlineChatRepository.OUTGOING_RING_TIMEOUT_MS)
        assertTrue(com.example.online.data.OnlineHubSection.entries.contains(com.example.online.data.OnlineHubSection.CALLS))
        com.example.online.service.OnlineNotificationHelper.ensureChannels(ctx)
        val serviceNotif = com.example.online.service.OnlineNotificationHelper.buildServiceNotification(
            context = ctx,
            isNetworkOnline = true,
            signalingConnected = true,
            networkLabel = "Wi-Fi"
        )
        assertTrue(serviceNotif.extras != null)

        val incomingNotif = com.example.online.service.OnlineNotificationHelper.buildIncomingCallNotification(
            context = ctx,
            callId = "call_popup_01",
            peerUserId = "uid_maya",
            displayName = "Maya Lin",
            phoneNumber = "+1 555-890-1234"
        )
        assertEquals(android.app.Notification.CATEGORY_CALL, incomingNotif.category)
        assertTrue(incomingNotif.fullScreenIntent != null)
        assertEquals("ML", com.example.online.service.OnlineNotificationHelper.extractInitials("Maya Lin"))
        com.example.online.service.IncomingCallOverlayWindow.dismiss(ctx)
        assertFalse(com.example.online.service.IncomingCallOverlayWindow.isShowing())
    }
}

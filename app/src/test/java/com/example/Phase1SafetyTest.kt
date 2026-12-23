package com.example

import com.example.online.webrtc.TurnCredentialProvider
import com.example.sms.MmsPduCodec
import com.example.sms.OutgoingMmsPart
import com.example.util.VaultSecurity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
class Phase1SafetyTest {

    @Test
    fun vaultSecurity_hashesWith310kIterations_andVerifies() {
        val (hash, salt) = VaultSecurity.hashPin("4829")
        assertTrue("Hash should use v2:310000 prefix, got $hash", hash.startsWith("v2:310000:"))

        val okResult = VaultSecurity.verifyPinDetailed("4829", hash, salt)
        assertTrue(okResult.matched)
        assertFalse(okResult.needsUpgrade)

        val badResult = VaultSecurity.verifyPinDetailed("0000", hash, salt)
        assertFalse(badResult.matched)
        assertFalse(badResult.needsUpgrade)
    }

    @Test
    fun vaultSecurity_legacy10kHashVerifiesAndRequestsUpgrade() {
        val (legacyPrefixed, salt) = VaultSecurity.hashPin("1357", iterations = VaultSecurity.LEGACY_ITERATIONS)
        val rawLegacyHash = legacyPrefixed.substringAfterLast(':')

        val res = VaultSecurity.verifyPinDetailed("1357", rawLegacyHash, salt)
        assertTrue(res.matched)
        assertTrue(res.needsUpgrade)
    }

    @Test
    fun vaultSecurity_lockoutEscalatesAfterRepeatedFailures() {
        assertEquals(0L, VaultSecurity.lockoutDurationForAttempts(0))
        assertEquals(0L, VaultSecurity.lockoutDurationForAttempts(4))
        assertEquals(30_000L, VaultSecurity.lockoutDurationForAttempts(5))
        assertEquals(60_000L, VaultSecurity.lockoutDurationForAttempts(6))
        assertEquals(5 * 60_000L, VaultSecurity.lockoutDurationForAttempts(7))
        assertEquals(15 * 60_000L, VaultSecurity.lockoutDurationForAttempts(8))
        assertEquals(30 * 60_000L, VaultSecurity.lockoutDurationForAttempts(9))
        assertEquals(30 * 60_000L, VaultSecurity.lockoutDurationForAttempts(20))

        assertEquals("30s", VaultSecurity.formatLockoutDuration(30_000L))
        assertEquals("1m 15s", VaultSecurity.formatLockoutDuration(75_000L))
    }

    @Test
    fun mmsPduCodec_buildsAndParsesTextImageAudioParts() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22)
        val fakeAudio = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00)
        val pdu = MmsPduCodec.buildSendReq(
            toAddress = "+15551234567",
            textBody = "Hello MMS!",
            attachments = listOf(
                OutgoingMmsPart("image/jpeg", "photo.jpg", fakeJpeg),
                OutgoingMmsPart("audio/mpeg", "clip.mp3", fakeAudio)
            ),
            transactionId = "tx_test_123"
        )

        val parsed = MmsPduCodec.parseRetrieveConf(pdu, fallbackTimestampMs = 123456L)
        assertNotNull(parsed)
        assertEquals("tx_test_123", parsed!!.transactionId)
        assertEquals(3, parsed.parts.size)

        val textPart = parsed.parts.first { it.mimeType.startsWith("text/plain") }
        assertEquals("Hello MMS!", textPart.text)

        val imagePart = parsed.parts.first { it.mimeType == "image/jpeg" }
        assertArrayEquals(fakeJpeg, imagePart.data)

        val audioPart = parsed.parts.first { it.mimeType == "audio/mpeg" }
        assertArrayEquals(fakeAudio, audioPart.data)
    }

    @Test
    fun mmsPduCodec_parsesNotificationInd() {
        val out = ByteArrayOutputStream()
        out.write(0x8C); out.write(0x82) // m-notification-ind
        out.write(0x98); out.write("notif_tx_9".toByteArray(StandardCharsets.UTF_8)); out.write(0x00)
        out.write(0x8D); out.write(0x93) // version 1.3
        out.write(0x83); out.write("http://mmsc.carrier.test/m/123".toByteArray(StandardCharsets.UTF_8)); out.write(0x00)
        out.write(0x89) // From
        val fromStr = "+15559876543/TYPE=PLMN".toByteArray(StandardCharsets.UTF_8)
        out.write(fromStr.size + 2)
        out.write(0x80) // address-present-token
        out.write(fromStr)
        out.write(0x00)

        val info = MmsPduCodec.parseNotificationInd(out.toByteArray())
        assertNotNull(info)
        assertEquals("notif_tx_9", info!!.transactionId)
        assertEquals("http://mmsc.carrier.test/m/123", info.contentLocation)
        assertEquals("+15559876543", info.from)
    }

    @Test
    fun turnCredentialProvider_parsesIceServersAndFallsBackGracefully() = runBlocking {
        val now = 1_000_000L
        val json = """
            {
              "ttlSeconds": 600,
              "iceServers": [
                {
                  "urls": ["turn:turn.example.com:3478?transport=udp", "turns:turn.example.com:5349?transport=tcp"],
                  "username": "ephemeral_user",
                  "credential": "short_lived_token"
                }
              ]
            }
        """.trimIndent()
        val parsed = TurnCredentialProvider.parseTurnResponse(json, now)
        assertEquals(1, parsed.size)
        assertEquals(2, parsed[0].urls.size)
        assertEquals("ephemeral_user", parsed[0].username)
        assertEquals("short_lived_token", parsed[0].credential)
        assertEquals(now + 600_000L, parsed[0].expiresAtMs)

        // When unconfigured, gracefully falls back to default STUN servers only
        val provider = TurnCredentialProvider(credentialEndpoint = "", extraServerUrls = "")
        assertFalse(provider.isTurnEndpointConfigured())
        val fallback = provider.getIceServerConfigs()
        assertEquals(TurnCredentialProvider.DEFAULT_STUN_URLS.size, fallback.size)
        assertTrue(fallback.all { it.credential == null && it.urls.first().startsWith("stun:") })
    }
}

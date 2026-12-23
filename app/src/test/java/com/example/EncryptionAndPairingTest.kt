package com.example

import android.app.Application
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.online.crypto.OnlineCrypto
import com.example.online.webrtc.IcePayload
import com.example.online.webrtc.ManualSignalPacket
import com.example.online.webrtc.WebRtcSignalingClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream
import javax.crypto.KeyAgreement
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EncryptionAndPairingTest {

    private lateinit var crypto: OnlineCrypto

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        crypto = OnlineCrypto(app)
    }

    @Test
    fun identityFingerprint_isFormattedDistinctAndHandlesInvalidInput() {
        val kpA = crypto.generateKeyPairInMemory()
        val kpB = crypto.generateKeyPairInMemory()
        val pubA = crypto.publicKeyToBase64(kpA)
        val pubB = crypto.publicKeyToBase64(kpB)

        val fpA = OnlineCrypto.computePublicKeyFingerprint(pubA)
        val fpB = OnlineCrypto.computePublicKeyFingerprint(pubB)

        assertTrue("Expected 8 groups of 4 hex chars, got $fpA", Regex("^[0-9A-F]{4}( [0-9A-F]{4}){7}$").matches(fpA))
        assertNotEquals(fpA, fpB)
        assertEquals("INVALID-KEY", OnlineCrypto.computePublicKeyFingerprint("!!!not-valid-base64!!!"))
    }

    @Test
    fun pairSafetyNumber_isSymmetricTrimsWhitespaceAndDiffersAcrossPairs() {
        val pubA = crypto.publicKeyToBase64(crypto.generateKeyPairInMemory())
        val pubB = crypto.publicKeyToBase64(crypto.generateKeyPairInMemory())
        val pubC = crypto.publicKeyToBase64(crypto.generateKeyPairInMemory())

        val snAB = OnlineCrypto.computePairSafetyNumber(pubA, pubB)
        val snBA = OnlineCrypto.computePairSafetyNumber("  $pubB  ", "\n$pubA\t")
        val snAC = OnlineCrypto.computePairSafetyNumber(pubA, pubC)

        assertEquals(snAB, snBA)
        assertTrue("Expected 10 groups of 4 hex chars, got $snAB", Regex("^[0-9A-F]{4}( [0-9A-F]{4}){9}$").matches(snAB))
        assertNotEquals(snAB, snAC)
    }

    @Test
    fun encryptAndDecrypt_roundTripsBytesAndUtf8EmojiText_withUniqueIvs() {
        val key = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
        val aad = "chat:userA:userB"
        val raw = byteArrayOf(0, 1, 2, 3, 127, -128, -1)

        val c1 = crypto.encryptBytes(key, raw, aad)
        val c2 = crypto.encryptBytes(key, raw, aad)
        assertFalse("Identical plaintexts must produce distinct ciphertexts (random IV)", c1.contentEquals(c2))
        assertArrayEquals(raw, crypto.decryptBytes(key, c1, aad))
        assertArrayEquals(raw, crypto.decryptBytes(key, c2, aad))

        val emojiText = "Private message 🔐✨ café — 日本語"
        val encB64 = crypto.encryptTextToBase64(key, emojiText, aad)
        assertEquals(emojiText, crypto.decryptTextFromBase64(key, encB64, aad))
    }

    @Test
    fun decryptBytes_rejectsWrongAadBitFlipAndTruncatedCiphertext() {
        val key = SecretKeySpec(ByteArray(32) { (it * 3).toByte() }, "AES")
        val aad = "thread-1"
        val ciphertext = crypto.encryptBytes(key, "secret payload".toByteArray(StandardCharsets.UTF_8), aad)

        val wrongAad = runCatching { crypto.decryptBytes(key, ciphertext, "thread-2") }
        assertTrue("Wrong AAD must fail decryption", wrongAad.isFailure)

        val tampered = ciphertext.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0x01).toByte()
        val flipped = runCatching { crypto.decryptBytes(key, tampered, aad) }
        assertTrue("Tampered ciphertext must fail authentication", flipped.isFailure)

        val truncated = runCatching { crypto.decryptBytes(key, ByteArray(28), aad) }
        assertTrue("Truncated ciphertext (<= 28 bytes) must fail", truncated.isFailure)
    }

    @Test
    fun ecdhP256_derivesIdenticalSharedSecretOnBothSides() {
        val alice = crypto.generateKeyPairInMemory()
        val bob = crypto.generateKeyPairInMemory()

        val aliceKa = KeyAgreement.getInstance("ECDH").apply {
            init(alice.private)
            doPhase(bob.public, true)
        }
        val bobKa = KeyAgreement.getInstance("ECDH").apply {
            init(bob.private)
            doPhase(alice.public, true)
        }

        assertArrayEquals(aliceKa.generateSecret(), bobKa.generateSecret())
    }

    @Test
    fun manualPairingPacket_roundTripsOfferAndAnswerWithWhitespace() {
        val candidates = listOf(
            IcePayload("0", 0, "candidate:1 1 UDP 2130706431 192.0.2.1 54400 typ host"),
            IcePayload("1", 1, "candidate:2 1 TCP 1518280447 198.51.100.2 9 typ host tcptype active")
        )
        for (type in listOf("offer", "answer")) {
            val packet = ManualSignalPacket(
                type = type,
                fromUserId = "user_$type",
                fromPublicKeyB64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtest",
                sdp = "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\ns=-\r\n",
                iceCandidates = candidates
            )
            val encoded = WebRtcSignalingClient.encodeManualPacket(packet)
            assertTrue(encoded.startsWith("POP1:"))

            val decodedResult = WebRtcSignalingClient.decodeManualPacket("  \n$encoded\t  ")
            assertTrue("Expected decode success for $type, got ${decodedResult.exceptionOrNull()}", decodedResult.isSuccess)
            val decoded = decodedResult.getOrThrow()
            assertEquals(packet, decoded)
        }
    }

    @Test
    fun manualPairingPacket_rejectsMalformedOrUnsupportedPackets() {
        assertTrue(WebRtcSignalingClient.decodeManualPacket("BAD:abc").isFailure)
        assertTrue(WebRtcSignalingClient.decodeManualPacket("POP1:%%%invalid-b64%%%").isFailure)
        assertTrue(WebRtcSignalingClient.decodeManualPacket("POP1:" + Base64.encodeToString(byteArrayOf(1, 2, 3), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)).isFailure)

        fun gzipPop1(json: String): String {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(json.toByteArray(StandardCharsets.UTF_8)) }
            return "POP1:" + Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }

        // Unsupported packet type
        assertTrue(WebRtcSignalingClient.decodeManualPacket(gzipPop1("""{"t":"ping","u":"u1","s":"sdp"}""")).isFailure)
        // Missing required fields
        assertTrue(WebRtcSignalingClient.decodeManualPacket(gzipPop1("""{"t":"offer","u":"u1"}""")).isFailure)
    }
}

package com.example.online.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic engine for Online Chat:
 * - Device identity keys: ECDH P-256 (secp256r1) keypair per account.
 * - Private key protection: Wrapped at rest with an Android Keystore AES-256-GCM master key.
 * - E2EE transport: ECDH shared secret -> HKDF-SHA256 -> AES-256-GCM (random 12-byte IV + AAD).
 * - Public key verification: SHA-256 safety-number fingerprint.
 * (Authentication is handled strictly by Firebase Authentication with Google Sign-In.)
 */
class OnlineCrypto(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "popmsg_online_master_aes_v1"
        private const val GCM_TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
        private const val EC_CURVE = "secp256r1"
        private val HKDF_SALT = "popmsg-e2ee-p2p-v1".toByteArray(StandardCharsets.UTF_8)

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun computePublicKeyFingerprint(publicKeyB64: String): String {
            return try {
                val trimmed = publicKeyB64.trim()
                if (trimmed.isEmpty()) return "INVALID-KEY"
                val raw = Base64.decode(trimmed, Base64.NO_WRAP)
                if (raw.isEmpty()) return "INVALID-KEY"
                val reencoded = Base64.encodeToString(raw, Base64.NO_WRAP)
                if (reencoded != trimmed) return "INVALID-KEY"
                val digest = MessageDigest.getInstance("SHA-256").digest(raw)
                digest.take(16)
                    .joinToString("") { "%02X".format(it) }
                    .chunked(4)
                    .joinToString(" ")
            } catch (_: Exception) {
                "INVALID-KEY"
            }
        }

        fun computePairSafetyNumber(localPubB64: String, peerPubB64: String): String {
            val sorted = listOf(localPubB64.trim(), peerPubB64.trim()).sorted()
            val combined = (sorted[0] + "|" + sorted[1]).toByteArray(StandardCharsets.UTF_8)
            val digest = MessageDigest.getInstance("SHA-256").digest(combined)
            return digest.take(20)
                .joinToString("") { "%02X".format(it) }
                .chunked(4)
                .joinToString(" ")
        }
    }

    private val keyDir: File by lazy {
        File(context.noBackupFilesDir, "online_keys").apply { mkdirs() }
    }

    private fun safeUserFileKey(userId: String): String =
        sha256Hex(userId.toByteArray(StandardCharsets.UTF_8)).take(32)

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        ks.getKey(MASTER_KEY_ALIAS, null)?.let { return it as SecretKey }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    fun wrapWithKeystore(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    fun unwrapWithKeystore(wrapped: ByteArray): ByteArray {
        val ivLen = wrapped[0].toInt() and 0xFF
        val iv = wrapped.copyOfRange(1, 1 + ivLen)
        val ciphertext = wrapped.copyOfRange(1 + ivLen, wrapped.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun getOrCreateIdentityKeyPair(userId: String): Pair<String, String> {
        val prefix = safeUserFileKey(userId)
        val pubFile = File(keyDir, "$prefix.pub")
        val privFile = File(keyDir, "$prefix.priv")
        if (pubFile.exists() && privFile.exists()) {
            return try {
                val pubB64 = pubFile.readText(StandardCharsets.UTF_8).trim()
                // Validate unwrap succeeds
                unwrapWithKeystore(privFile.readBytes())
                pubB64 to computePublicKeyFingerprint(pubB64)
            } catch (_: Exception) {
                generateAndStoreIdentityKeyPair(userId)
            }
        }
        return generateAndStoreIdentityKeyPair(userId)
    }

    fun generateKeyPairInMemory(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(EC_CURVE), SecureRandom())
        return kpg.generateKeyPair()
    }

    fun publicKeyToBase64(pair: KeyPair): String =
        Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)

    fun persistIdentityKeyPair(userId: String, pair: KeyPair): Pair<String, String> {
        val pubB64 = publicKeyToBase64(pair)
        val privWrapped = wrapWithKeystore(pair.private.encoded)
        val prefix = safeUserFileKey(userId)
        File(keyDir, "$prefix.pub").writeText(pubB64, StandardCharsets.UTF_8)
        File(keyDir, "$prefix.priv").writeBytes(privWrapped)
        return pubB64 to computePublicKeyFingerprint(pubB64)
    }

    fun generateAndStoreIdentityKeyPair(userId: String): Pair<String, String> =
        persistIdentityKeyPair(userId, generateKeyPairInMemory())

    fun deleteIdentityKeyPair(userId: String) {
        val prefix = safeUserFileKey(userId)
        File(keyDir, "$prefix.pub").delete()
        File(keyDir, "$prefix.priv").delete()
    }

    private fun loadPrivateKey(userId: String): PrivateKey {
        val prefix = safeUserFileKey(userId)
        val wrapped = File(keyDir, "$prefix.priv").readBytes()
        val pkcs8 = unwrapWithKeystore(wrapped)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
    }

    private fun decodePublicKey(publicKeyB64: String): PublicKey {
        val raw = Base64.decode(publicKeyB64, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(raw))
    }

    /**
     * Derives a symmetric 256-bit AES session key using ECDH P-256 + HKDF-SHA256.
     */
    fun deriveSessionKey(localUserId: String, peerUserId: String, peerPublicKeyB64: String): SecretKey {
        val privKey = loadPrivateKey(localUserId)
        val pubKey = decodePublicKey(peerPublicKeyB64)
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privKey)
        ka.doPhase(pubKey, true)
        val sharedSecret = ka.generateSecret()

        val sortedIds = listOf(localUserId, peerUserId).sorted().joinToString(":")
        val info = "popmsg-chat:$sortedIds".toByteArray(StandardCharsets.UTF_8)
        val derived = hkdfSha256(sharedSecret, HKDF_SALT, info, 32)
        return SecretKeySpec(derived, "AES")
    }

    fun encryptBytes(key: SecretKey, plaintext: ByteArray, aad: String): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    fun decryptBytes(key: SecretKey, ivAndCiphertext: ByteArray, aad: String): ByteArray {
        require(ivAndCiphertext.size > GCM_IV_BYTES + 16) { "Ciphertext truncated" }
        val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = ivAndCiphertext.copyOfRange(GCM_IV_BYTES, ivAndCiphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }

    fun encryptTextToBase64(key: SecretKey, text: String, aad: String): String {
        val encrypted = encryptBytes(key, text.toByteArray(StandardCharsets.UTF_8), aad)
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    fun decryptTextFromBase64(key: SecretKey, encryptedB64: String, aad: String): String {
        val raw = Base64.decode(encryptedB64, Base64.NO_WRAP)
        return String(decryptBytes(key, raw, aad), StandardCharsets.UTF_8)
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val okm = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, okm, offset, toCopy)
            offset += toCopy
            counter++
        }
        return okm
    }
}

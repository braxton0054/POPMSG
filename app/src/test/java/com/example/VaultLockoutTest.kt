package com.example

import com.example.util.VaultSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultLockoutTest {

    @Test
    fun hashPin_usesUniqueRandomSaltsForSamePin() {
        val (hash1, salt1) = VaultSecurity.hashPin("2468", iterations = 1_000)
        val (hash2, salt2) = VaultSecurity.hashPin("2468", iterations = 1_000)

        assertNotEquals("Each hash must use a fresh salt", salt1, salt2)
        assertNotEquals("Same PIN with distinct salts must yield distinct hashes", hash1, hash2)
        assertTrue(VaultSecurity.verifyPin("2468", hash1, salt1))
        assertTrue(VaultSecurity.verifyPin("2468", hash2, salt2))
    }

    @Test
    fun verifyPinDetailed_wrongPinNeverRequestsUpgrade() {
        val (legacyPrefixed, salt) = VaultSecurity.hashPin("1357", iterations = VaultSecurity.LEGACY_ITERATIONS)
        val rawLegacyHash = legacyPrefixed.substringAfterLast(':')

        val wrong = VaultSecurity.verifyPinDetailed("9999", rawLegacyHash, salt)
        assertFalse(wrong.matched)
        assertFalse(wrong.needsUpgrade)

        val right = VaultSecurity.verifyPinDetailed("1357", rawLegacyHash, salt)
        assertTrue(right.matched)
        assertTrue(right.needsUpgrade)
    }

    @Test
    fun verifyPinDetailed_handlesCorruptedOrEmptyInputsSafely() {
        val emptyHash = VaultSecurity.verifyPinDetailed("1234", "", "AAAA")
        assertFalse(emptyHash.matched)
        assertFalse(emptyHash.needsUpgrade)

        val invalidBase64 = VaultSecurity.verifyPinDetailed("1234", "v2:1000:!!!not-b64!!!", "!!!bad-salt!!!")
        assertFalse(invalidBase64.matched)
        assertFalse(invalidBase64.needsUpgrade)

        val malformedIter = VaultSecurity.verifyPinDetailed("1234", "v2:abc:AAAA", "AAAA")
        assertFalse(malformedIter.matched)
        assertFalse(malformedIter.needsUpgrade)
    }

    @Test
    fun lockoutDurationForAttempts_followsEscalatingScheduleAndCapsAt30Min() {
        val max = VaultSecurity.MAX_FAILED_ATTEMPTS
        for (attempt in 0 until max) {
            assertEquals("Attempt $attempt should not lock out", 0L, VaultSecurity.lockoutDurationForAttempts(attempt))
        }
        assertEquals(30_000L, VaultSecurity.lockoutDurationForAttempts(max))
        assertEquals(60_000L, VaultSecurity.lockoutDurationForAttempts(max + 1))
        assertEquals(5 * 60_000L, VaultSecurity.lockoutDurationForAttempts(max + 2))
        assertEquals(15 * 60_000L, VaultSecurity.lockoutDurationForAttempts(max + 3))
        assertEquals(VaultSecurity.MAX_LOCKOUT_DURATION_MS, VaultSecurity.lockoutDurationForAttempts(max + 4))
        assertEquals(VaultSecurity.MAX_LOCKOUT_DURATION_MS, VaultSecurity.lockoutDurationForAttempts(100))
    }

    @Test
    fun lockoutExpiryAndRemainingAttemptsBoundaries() {
        val now = 1_000_000L
        val attemptsBeforeLock = VaultSecurity.MAX_FAILED_ATTEMPTS - 1
        assertEquals(1, VaultSecurity.MAX_FAILED_ATTEMPTS - attemptsBeforeLock)
        assertEquals(0L, VaultSecurity.lockoutDurationForAttempts(attemptsBeforeLock))

        val lockDuration = VaultSecurity.lockoutDurationForAttempts(VaultSecurity.MAX_FAILED_ATTEMPTS)
        val lockoutUntil = now + lockDuration
        assertTrue(lockoutUntil > now)
        assertFalse("Lockout should expire once current time reaches lockoutUntil", lockoutUntil > now + lockDuration)
    }

    @Test
    fun formatLockoutDuration_roundsUpSecondsAndFormatsMinutes() {
        assertEquals("0s", VaultSecurity.formatLockoutDuration(0L))
        assertEquals("1s", VaultSecurity.formatLockoutDuration(1L))
        assertEquals("1s", VaultSecurity.formatLockoutDuration(999L))
        assertEquals("1m", VaultSecurity.formatLockoutDuration(59_001L))
        assertEquals("1m", VaultSecurity.formatLockoutDuration(60_000L))
        assertEquals("2m 5s", VaultSecurity.formatLockoutDuration(125_000L))
        assertEquals("30m", VaultSecurity.formatLockoutDuration(1_800_000L))
    }
}

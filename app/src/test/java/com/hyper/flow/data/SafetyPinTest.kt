package com.hyper.flow.data

import com.hyper.flow.ui.auth.PasswordStrength
import com.hyper.flow.ui.auth.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPinTest {
    @Test
    fun pinFormatRequiresExactlyFourDigits() {
        assertTrue(SafetyPinCrypto.isValidPin("0429"))
        assertTrue(SafetyPinCrypto.isValidPin("0000"))
        assertFalse(SafetyPinCrypto.isValidPin(""))
        assertFalse(SafetyPinCrypto.isValidPin("123"))
        assertFalse(SafetyPinCrypto.isValidPin("12345"))
        assertFalse(SafetyPinCrypto.isValidPin("12a4"))
    }

    @Test
    fun saltedSha256HashVerifiesCorrectPinAndRejectsWrongPin() {
        val salt = SafetyPinCrypto.generateSalt()
        val hash = SafetyPinCrypto.hashPin("4821", salt)

        assertNotEquals("4821", hash)
        assertTrue(SafetyPinCrypto.verifyPin("4821", hash, salt))
        assertFalse(SafetyPinCrypto.verifyPin("4822", hash, salt))
        assertFalse(SafetyPinCrypto.verifyPin("4821", hash, "wrong_salt"))
        assertFalse(SafetyPinCrypto.verifyPin("4821", null, salt))
        assertFalse(SafetyPinCrypto.verifyPin("12", hash, salt))
    }

    @Test
    fun uniqueSaltsProduceDistinctHashesForSamePin() {
        val saltA = SafetyPinCrypto.generateSalt()
        val saltB = SafetyPinCrypto.generateSalt()
        assertNotEquals(saltA, saltB)
        assertNotEquals(
            SafetyPinCrypto.hashPin("1234", saltA),
            SafetyPinCrypto.hashPin("1234", saltB),
        )
    }

    @Test
    fun passwordStrengthScoringClassifiesCorrectly() {
        assertEquals(PasswordStrength.EMPTY, Validators.passwordStrength(""))
        assertEquals(PasswordStrength.WEAK, Validators.passwordStrength("short1"))
        assertEquals(PasswordStrength.WEAK, Validators.passwordStrength("onlyletters"))
        assertEquals(PasswordStrength.FAIR, Validators.passwordStrength("water2026"))
        assertEquals(PasswordStrength.STRONG, Validators.passwordStrength("WaterFlow!2026"))
    }
}

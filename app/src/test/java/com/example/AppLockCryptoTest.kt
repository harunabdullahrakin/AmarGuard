package com.example

import com.example.data.AppLockCrypto
import com.example.data.AppLockType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockCryptoTest {

    @Test
    fun validateCredential_enforces4DigitPinAndMinLengthPassword() {
        assertNull(AppLockCrypto.validateCredential(AppLockType.PIN_4, "1234"))
        assertNotNull(AppLockCrypto.validateCredential(AppLockType.PIN_4, "123"))
        assertNotNull(AppLockCrypto.validateCredential(AppLockType.PIN_4, "12a4"))
        assertNotNull(AppLockCrypto.validateCredential(AppLockType.PIN_4, "12345"))

        assertNull(AppLockCrypto.validateCredential(AppLockType.PASSWORD, "pass"))
        assertNotNull(AppLockCrypto.validateCredential(AppLockType.PASSWORD, "abc"))
    }

    @Test
    fun hashAndVerify_usesUniqueRandomSaltAndValidatesAccurately() {
        val hash1 = AppLockCrypto.hashSecret("4829")
        val hash2 = AppLockCrypto.hashSecret("4829")

        assertNotEquals(hash1, hash2)
        assertFalse(hash1.contains("4829"))
        assertTrue(AppLockCrypto.verifySecret("4829", hash1))
        assertTrue(AppLockCrypto.verifySecret("4829", hash2))
        assertFalse(AppLockCrypto.verifySecret("4820", hash1))
        assertFalse(AppLockCrypto.verifySecret("", hash1))
        assertFalse(AppLockCrypto.verifySecret("4829", "malformed"))
    }
}

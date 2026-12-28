package fr.aleph00.amidiag

import java.security.KeyPairGenerator
import kotlin.test.*

class PairingTest {
    @Test fun canonicalFingerprintOnly() {
        val pin = fingerprint(byteArrayOf(1,2))
        assertTrue(validPin(pin))
        for (invalid in listOf("", "$pin=", "ssh-rsa $pin", pin.dropLast(1) + "B", "$pin\nother"))
            assertFalse(validPin(invalid))
    }

    @Test fun roundTripPublicData() {
        val identity = PhoneIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair())
        for (text in listOf(identity.authorizedKey(), fingerprint(identity.publicKeyBlob)))
            assertEquals(text, readQr(qrPixels(text, 900), 900, 900))
        assertNull(readQr(IntArray(10000), 100, 100))
    }
}

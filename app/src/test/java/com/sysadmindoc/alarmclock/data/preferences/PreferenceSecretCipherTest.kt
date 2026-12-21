package com.sysadmindoc.alarmclock.data.preferences

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferenceSecretCipherTest {

    private fun testKey(): SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    @Test
    fun encryptAndDecryptRoundTripsWithAesGcm() {
        val key = testKey()
        val encrypted = PreferenceSecretCipher.encrypt("super-secret-token") { key }

        assertTrue(encrypted.startsWith(PreferenceSecretCipher.PREFIX))
        assertNotEquals("super-secret-token", encrypted)
        assertEquals("super-secret-token", PreferenceSecretCipher.decrypt(encrypted) { key })
    }

    @Test
    fun legacyPlaintextReadsUnchanged() {
        val key = testKey()
        assertEquals("legacy-hue-key", PreferenceSecretCipher.decrypt("legacy-hue-key") { key })
    }

    @Test
    fun tamperedCiphertextReturnsEmptySafely() {
        val key = testKey()
        val encrypted = PreferenceSecretCipher.encrypt("api-key-123") { key }
        val tampered = encrypted.dropLast(2) + if (encrypted.endsWith("AA")) "BB" else "AA"

        assertEquals("", PreferenceSecretCipher.decrypt(tampered) { key })
    }

    @Test
    fun missingKeystoreFallsBackSafely() {
        assertEquals("plain-value", PreferenceSecretCipher.encrypt("plain-value") { null })
        assertEquals("", PreferenceSecretCipher.decrypt("${PreferenceSecretCipher.PREFIX}AAAA") { null })
        assertEquals("", PreferenceSecretCipher.encrypt("") { testKey() })
    }

    // A Keystore error on read gives an empty secret. Writing that back on
    // the next unrelated settings change used to erase the real one.
    @Test
    fun aSecretThatReadAsEmptyIsNotErasedByAnUnrelatedWrite() {
        val key = testKey()
        val stored = PreferenceSecretCipher.encrypt("hue-key") { key }

        assertEquals(stored, PreferenceSecretCipher.storedValue(stored, before = "", after = "") { key })
    }

    @Test
    fun aChangedSecretIsEncryptedAndAClearedOneIsRemoved() {
        val key = testKey()
        val stored = PreferenceSecretCipher.encrypt("old-token") { key }

        val changed = PreferenceSecretCipher.storedValue(stored, before = "old-token", after = "new-token") { key }
        assertTrue(changed.startsWith(PreferenceSecretCipher.PREFIX))
        assertEquals("new-token", PreferenceSecretCipher.decrypt(changed) { key })
        assertEquals("", PreferenceSecretCipher.storedValue(stored, before = "old-token", after = "") { key })
    }

    @Test
    fun legacyPlaintextIsStillEncryptedOnTheNextWrite() {
        val key = testKey()

        val upgraded = PreferenceSecretCipher.storedValue("legacy", before = "legacy", after = "legacy") { key }

        assertTrue(upgraded.startsWith(PreferenceSecretCipher.PREFIX))
        assertEquals("legacy", PreferenceSecretCipher.decrypt(upgraded) { key })
    }

    @Test
    fun undecryptableDetectionFlagsTransferredSecretsAndClearsAfterReSave() {
        val oldPhoneKey = testKey()
        val newPhoneKey = testKey()
        val transferred = PreferenceSecretCipher.encrypt("hue-bridge-token") { oldPhoneKey }

        assertTrue(PreferenceSecretCipher.isUndecryptable(transferred) { newPhoneKey })
        assertTrue(PreferenceSecretCipher.isUndecryptable(transferred) { null })
        assertFalse(PreferenceSecretCipher.isUndecryptable(transferred) { oldPhoneKey })
        assertFalse(PreferenceSecretCipher.isUndecryptable("") { newPhoneKey })
        assertFalse(PreferenceSecretCipher.isUndecryptable("legacy-plain") { newPhoneKey })

        val replaced = PreferenceSecretCipher.storedValue(transferred, before = "", after = "new-token") { newPhoneKey }
        assertFalse(PreferenceSecretCipher.isUndecryptable(replaced) { newPhoneKey })
        assertEquals("new-token", PreferenceSecretCipher.decrypt(replaced) { newPhoneKey })
    }
}

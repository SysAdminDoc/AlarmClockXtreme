package com.sysadmindoc.alarmclock.data.preferences

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts integration credentials (`webhookSigningSecret`, `hueApiKey`,
 * `dirigeraAccessToken`, `googleRoutesApiKey`) at rest in DataStore using an
 * Android Keystore-backed AES-256-GCM key.
 *
 * Legacy plaintext values stored before this cipher existed are read
 * transparently and upgraded to ciphertext on the next settings write.
 * In JVM/Robolectric test environments where AndroidKeyStore is absent,
 * encryption degrades cleanly to passthrough so host tests stay deterministic.
 *
 * The settings flow is cold and maps every field on every read (the alarm
 * firing path included), and a settings write stores every field again. With
 * the default Keystore key, each value's last ciphertext/plaintext pair is
 * remembered, so an unchanged secret costs no Keystore round trip on either
 * side. Passing an explicit key provider bypasses that memo.
 */
internal object PreferenceSecretCipher {

    private const val TAG = "PreferenceSecretCipher"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "acx_settings_secret_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val MEMO_LIMIT = 16
    internal const val PREFIX = "enc:v1:"

    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    private val plainByCipherText = ConcurrentHashMap<String, String>()
    private val cipherTextByPlain = ConcurrentHashMap<String, String>()

    @Volatile
    private var keystoreKey: SecretKey? = null

    fun encrypt(
        plain: String,
        keyProvider: (() -> SecretKey?)? = null
    ): String {
        if (plain.isEmpty()) return ""
        if (plain.startsWith(PREFIX)) return plain
        if (keyProvider == null) cipherTextByPlain[plain]?.let { return it }
        val key = (keyProvider ?: { defaultKey(create = true) })() ?: return plain
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            (PREFIX + encoder.encodeToString(combined)).also { stored ->
                if (keyProvider == null) remember(plain, stored)
            }
        }.onFailure { error ->
            Log.w(TAG, "Keystore encryption failed; storing value without cipher", error)
        }.getOrDefault(plain)
    }

    fun decrypt(
        stored: String,
        keyProvider: (() -> SecretKey?)? = null
    ): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(PREFIX)) return stored
        if (keyProvider == null) plainByCipherText[stored]?.let { return it }
        // Never create a key here. With no key there is nothing this value
        // could have been written with, and a key made now would only hide
        // the difference between "moved to a new phone" and a Keystore hiccup.
        val key = (keyProvider ?: { defaultKey(create = false) })() ?: return ""
        return runCatching {
            val combined = decoder.decode(stored.removePrefix(PREFIX))
            if (combined.size <= IV_BYTES) return ""
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ciphertext = combined.copyOfRange(IV_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8).also { plain ->
                if (keyProvider == null) remember(plain, stored)
            }
        }.onFailure { error ->
            Log.w(TAG, "Unable to decrypt stored secret (key unavailable or rotated)", error)
            // A bad tag means another key wrote it (a device transfer) and it
            // will never open, so later reads skip the Keystore. Anything
            // else may pass, so it is tried again next time.
            if (keyProvider == null && error is AEADBadTagException) {
                if (plainByCipherText.size >= MEMO_LIMIT) plainByCipherText.clear()
                plainByCipherText[stored] = ""
            }
        }.getOrDefault("")
    }

    /**
     * True when [stored] is a Keystore-encrypted blob (`enc:v1:...`) that
     * cannot be decrypted on this device (most commonly after an Android
     * device-to-device transfer copied DataStore without the old phone's
     * hardware-backed Keystore key).
     */
    fun isUndecryptable(
        stored: String,
        keyProvider: (() -> SecretKey?)? = null
    ): Boolean = stored.startsWith(PREFIX) && decrypt(stored, keyProvider).isEmpty()

    /**
     * What a settings write stores for one secret. [before] is what the write
     * read back and [after] what it wants to keep.
     *
     * An unchanged secret keeps the ciphertext already stored. Encrypting what
     * was read instead would turn a value that failed to decrypt this once (a
     * Keystore error) into an empty one, and the next unrelated settings change
     * would erase the real secret for good. A legacy plaintext value is still
     * encrypted on the next write.
     */
    fun storedValue(
        stored: String?,
        before: String,
        after: String,
        keyProvider: (() -> SecretKey?)? = null
    ): String =
        if (before == after && stored != null && stored.startsWith(PREFIX)) {
            stored
        } else {
            encrypt(after, keyProvider)
        }

    private fun remember(plain: String, stored: String) {
        if (plainByCipherText.size >= MEMO_LIMIT) {
            plainByCipherText.clear()
            cipherTextByPlain.clear()
        }
        plainByCipherText[stored] = plain
        cipherTextByPlain[plain] = stored
    }

    // One key per install. Synchronized so two first uses can't both find no
    // key and generate twice, which would orphan whatever the first one wrote.
    // Only encrypt creates it.
    @Synchronized
    private fun defaultKey(create: Boolean): SecretKey? =
        keystoreKey ?: loadKeystoreKey(create)?.also { keystoreKey = it }

    private fun loadKeystoreKey(create: Boolean): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: if (!create) null else run {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        }
    }.getOrNull()
}

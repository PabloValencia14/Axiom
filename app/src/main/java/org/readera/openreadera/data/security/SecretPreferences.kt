package org.readera.openreadera.data.security

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts individual preference values with an AES-GCM key held by Android Keystore. */
internal object SecretCipher {
    private const val KEY_ALIAS = "account_secrets_aes"
    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX = "enc1:"
    private const val IV_LENGTH = 12
    private const val TAG_LENGTH = 128

    /** Replaced only by JVM tests, where Android Keystore does not exist. */
    @Volatile internal var keyProvider: () -> SecretKey = ::keystoreKey

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    fun encrypt(name: String, value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        cipher.updateAAD(name.toByteArray())
        val encrypted = cipher.doFinal(value.toByteArray())
        return PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    fun decrypt(name: String, value: String): String? = runCatching {
        val bytes = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_LENGTH, bytes, 0, IV_LENGTH))
        cipher.updateAAD(name.toByteArray())
        String(cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH))
    }.getOrNull()

    @Synchronized
    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

/** Returns null when the value is missing or can no longer be decrypted; the user then signs in again. */
internal fun SharedPreferences.getSecret(key: String): String? {
    val stored = getString(key, null) ?: return null
    return if (SecretCipher.isEncrypted(stored)) SecretCipher.decrypt(key, stored) else stored
}

internal fun SharedPreferences.Editor.putSecret(key: String, value: String?): SharedPreferences.Editor =
    putString(key, value?.let { SecretCipher.encrypt(key, it) })

/** Encrypts values that earlier versions stored in plain text. */
internal fun SharedPreferences.encryptLegacySecrets(vararg keys: String) {
    val legacy = keys.mapNotNull { key ->
        getString(key, null)?.takeUnless(SecretCipher::isEncrypted)?.let { key to it }
    }
    if (legacy.isEmpty()) return
    runCatching {
        edit().apply { legacy.forEach { (key, value) -> putSecret(key, value) } }.apply()
    }
}

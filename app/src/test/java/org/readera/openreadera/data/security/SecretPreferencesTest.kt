package org.readera.openreadera.data.security

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import javax.crypto.spec.SecretKeySpec

internal fun useTestSecretKey(seed: Byte = 1) {
    val key = SecretKeySpec(ByteArray(32) { seed }, "AES")
    SecretCipher.keyProvider = { key }
}

@RunWith(RobolectricTestRunner::class)
class SecretPreferencesTest {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("secrets", Context.MODE_PRIVATE)

    @Before fun setUp() { useTestSecretKey() }

    @Test fun storesSecretsEncryptedAndReadsThemBack() {
        prefs.edit().putSecret("token", "ya29.secret").apply()
        assertFalse(prefs.getString("token", null)!!.contains("ya29"))
        assertEquals("ya29.secret", prefs.getSecret("token"))
        prefs.edit().putSecret("token", null).apply()
        assertNull(prefs.getSecret("token"))
    }

    @Test fun migratesPlainTextValues() {
        prefs.edit().putString("token", "legacy").apply()
        prefs.encryptLegacySecrets("token", "missing")
        assertTrue(SecretCipher.isEncrypted(prefs.getString("token", null)!!))
        assertEquals("legacy", prefs.getSecret("token"))
        assertFalse(prefs.contains("missing"))
    }

    @Test fun unreadableOrMovedValuesAreNotReturned() {
        prefs.edit().putSecret("token", "secret").apply()
        prefs.edit().putString("other", prefs.getString("token", null)).apply()
        assertNull(prefs.getSecret("other"))
        useTestSecretKey(seed = 2)
        assertNull(prefs.getSecret("token"))
    }
}

package com.cityofstars.uniapp.credentials

import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cityofstars.uniapp.shared.CredentialProvider.GITHUB_PAT
import com.cityofstars.uniapp.shared.CredentialProvider.OPENCODE_GO_API_KEY
import com.cityofstars.uniapp.shared.CredentialStatus
import java.io.File
import java.security.KeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(RestrictedCredentialAccess::class)
class EncryptedCredentialStoreTest {
    @Test
    fun productionFactoryReopensEncryptedTokenInTheExcludedPreferencesFile() {
        // This library's instrumentation APK owns its preferences independently of UniApp.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileName = "github_credentials"
        val fakePat = "test-factory-token-fixture"
        val fakeKey = "test-opencode-key-fixture"
        context.deleteSharedPreferences(fileName)
        try {
            val store = CredentialStore.create(context)
            assertTrue(store.configuration(GITHUB_PAT).save(fakePat))
            assertTrue(store.configuration(OPENCODE_GO_API_KEY).save(fakeKey))

            val preferencesFile = File(context.applicationInfo.dataDir, "shared_prefs/$fileName.xml")
            assertTrue("The backup-excluded preferences file must exist", preferencesFile.isFile)
            val xml = preferencesFile.readText()
            assertFalse(xml.contains(fakePat))
            assertFalse(xml.contains(fakeKey))
            assertFalse(xml.contains("name=\"pat\""))
            assertTrue(xml.contains("__androidx_security_crypto_encrypted_prefs_key_keyset__"))
            assertTrue(xml.contains("__androidx_security_crypto_encrypted_prefs_value_keyset__"))
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            assertTrue(keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS))

            val reopened = CredentialStore.create(context)
            assertTrue(reopened.asReader(GITHUB_PAT).read() == fakePat)
            assertTrue(reopened.asReader(OPENCODE_GO_API_KEY).read() == fakeKey)
            assertEquals(
                CredentialStatus.Configured("test" + "*".repeat(fakePat.length - 8) + "ture"),
                reopened.configuration(GITHUB_PAT).status(),
            )
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }
}

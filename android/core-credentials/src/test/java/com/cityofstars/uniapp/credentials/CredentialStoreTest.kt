package com.cityofstars.uniapp.credentials

import android.content.Context
import com.cityofstars.uniapp.shared.CredentialProvider.GITHUB_PAT
import com.cityofstars.uniapp.shared.CredentialProvider.OPENCODE_GO_API_KEY
import com.cityofstars.uniapp.shared.CredentialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import java.io.IOException
import java.security.GeneralSecurityException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(RestrictedCredentialAccess::class)
class CredentialStoreTest {
    // Ordinary preferences exercise store behavior. They do not exercise Android Keystore.
    private val store = CredentialStore {
        RuntimeEnvironment.getApplication().getSharedPreferences("credential_test", Context.MODE_PRIVATE)
    }

    @Test
    fun masksShortAndLongTokensAtTheBoundary() {
        assertEquals(CredentialStatus.NotConfigured, store.configuration(GITHUB_PAT).status())
        for ((input, masked) in listOf("a" to "*", "12345678" to "********", "123456789" to "1234*6789")) {
            assertTrue(store.configuration(GITHUB_PAT).save(input))
            val state = store.configuration(GITHUB_PAT).status()
            assertEquals(CredentialStatus.Configured(masked), state)
            assertTrue(store.asReader(GITHUB_PAT).read() == input)
        }
    }

    @Test
    fun blankWritesPreserveTheTokenAndDeletionIsIdempotent() {
        val input = "fake-token-for-test"
        assertTrue(store.configuration(GITHUB_PAT).save(input))
        assertFalse(store.configuration(GITHUB_PAT).status().toString().contains(input))
        assertFalse(store.configuration(GITHUB_PAT).save(""))
        assertFalse(store.configuration(GITHUB_PAT).save(" \n\t"))
        assertTrue(store.asReader(GITHUB_PAT).read() == input)

        repeat(2) {
            store.configuration(GITHUB_PAT).delete()
            assertEquals(CredentialStatus.NotConfigured, store.configuration(GITHUB_PAT).status())
            assertTrue(store.asReader(GITHUB_PAT).read() == null)
        }
    }

    @Test
    fun legacyPatAndOpenCodeKeyRemainIndependent() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("legacy_test", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("pat", "legacy-fixture").commit())
        val reopened = CredentialStore { prefs }
        val llm = reopened.configuration(OPENCODE_GO_API_KEY)
        assertEquals("legacy-fixture", reopened.asReader(GITHUB_PAT).read())
        assertEquals(CredentialStatus.NotConfigured, llm.status())
        assertTrue(llm.save("fake-key"))
        assertEquals(CredentialStatus.Configured("********"), llm.status())
        assertFalse(llm.save(" "))
        assertEquals("fake-key", reopened.asReader(OPENCODE_GO_API_KEY).read())
        reopened.configuration(GITHUB_PAT).delete()
        assertEquals("fake-key", reopened.asReader(OPENCODE_GO_API_KEY).read())
        llm.delete()
        assertEquals(CredentialStatus.NotConfigured, llm.status())
    }

    @Test
    fun storageFailureIsSanitizedForBothProviders() {
        val unavailable = CredentialStore { throw GeneralSecurityException("private implementation details") }
        for (provider in listOf(GITHUB_PAT, OPENCODE_GO_API_KEY)) {
            val config = unavailable.configuration(provider)
            val unavailableStatus = assertThrows(IOException::class.java) { config.status() }
            assertEquals("Credential storage is unavailable", unavailableStatus.message)
            assertEquals(null, unavailableStatus.cause)
            assertThrows(IOException::class.java) { config.save("fake-key") }
            assertThrows(IOException::class.java) { config.delete() }
        }
    }
}

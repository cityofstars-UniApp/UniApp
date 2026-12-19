package com.cityofstars.uniapp.credentials

import android.content.Context
import com.cityofstars.uniapp.shared.CredentialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals(CredentialStatus.NotConfigured, store.patStatus())
        for ((input, masked) in listOf("a" to "*", "12345678" to "********", "123456789" to "1234*6789")) {
            assertTrue(store.savePat(input))
            val state = store.patStatus()
            assertEquals(CredentialStatus.Configured(masked), state)
            assertTrue(store.asReader().readPat() == input)
        }
    }

    @Test
    fun blankWritesPreserveTheTokenAndDeletionIsIdempotent() {
        val input = "fake-token-for-test"
        assertTrue(store.savePat(input))
        assertFalse(store.patStatus().toString().contains(input))
        assertFalse(store.savePat(""))
        assertFalse(store.savePat(" \n\t"))
        assertTrue(store.asReader().readPat() == input)

        repeat(2) {
            store.deletePat()
            assertEquals(CredentialStatus.NotConfigured, store.patStatus())
            assertTrue(store.asReader().readPat() == null)
        }
    }
}

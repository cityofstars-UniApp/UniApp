package com.cityofstars.uniapp.credentials

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import java.io.IOException
import java.security.GeneralSecurityException

/** Plaintext access is reserved for the host composition root and native GitHub adapter. */
@RequiresOptIn(message = "Plaintext credential access is restricted to native service assembly and integration")
@Retention(AnnotationRetention.BINARY)
annotation class RestrictedCredentialAccess

@RestrictedCredentialAccess
fun interface CredentialReader {
    @Throws(IOException::class)
    fun readPat(): String?
}

class CredentialStore internal constructor(prefs: () -> SharedPreferences) : CredentialConfigService {
    private val preferences by lazy(prefs)

    override fun savePat(pat: String): Boolean {
        if (pat.isBlank()) return false
        credentialAccess {
            if (!preferences.edit().putString(PAT_KEY, pat).commit()) {
                throw IOException()
            }
        }
        return true
    }

    override fun deletePat() {
        credentialAccess {
            if (preferences.contains(PAT_KEY) && !preferences.edit().remove(PAT_KEY).commit()) {
                throw IOException()
            }
        }
    }

    override fun patStatus(): CredentialStatus = readPat()?.let { pat ->
        val masked = if (pat.length <= 8) {
            "*".repeat(pat.length)
        } else {
            pat.take(4) + "*".repeat(pat.length - 8) + pat.takeLast(4)
        }
        CredentialStatus.Configured(masked)
    } ?: CredentialStatus.NotConfigured

    @RestrictedCredentialAccess
    fun asReader(): CredentialReader = CredentialReader(::readPat)

    private fun readPat(): String? = credentialAccess {
        preferences.getString(PAT_KEY, null)?.takeUnless(String::isBlank)
    }

    companion object {
        private const val PAT_KEY = "pat"
        private const val PREFS_NAME = "github_credentials"

        @RestrictedCredentialAccess
        fun create(context: Context): CredentialStore {
            val appContext = context.applicationContext
            return CredentialStore {
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            }
        }
    }
}

private inline fun <T> credentialAccess(block: () -> T): T {
    try {
        return block()
    } catch (_: IOException) {
        throw IOException("GitHub credential storage is unavailable")
    } catch (_: GeneralSecurityException) {
        throw IOException("GitHub credential storage is unavailable")
    } catch (_: SecurityException) {
        throw IOException("GitHub credential storage is unavailable")
    }
}

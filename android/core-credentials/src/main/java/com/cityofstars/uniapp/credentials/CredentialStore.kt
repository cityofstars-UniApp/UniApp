package com.cityofstars.uniapp.credentials

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialProvider
import com.cityofstars.uniapp.shared.CredentialStatus
import java.io.IOException
import java.security.GeneralSecurityException

/** Plaintext access is reserved for the host composition root and native provider adapters. */
@RequiresOptIn(message = "Plaintext credential access is restricted to native service assembly and integration")
@Retention(AnnotationRetention.BINARY)
annotation class RestrictedCredentialAccess

@RestrictedCredentialAccess
fun interface CredentialReader {
    @Throws(IOException::class)
    fun read(): String?
}

class CredentialStore internal constructor(prefs: () -> SharedPreferences) {
    private val preferences by lazy(prefs)

    fun configuration(provider: CredentialProvider): CredentialConfigService = object : CredentialConfigService {
        override fun save(value: String): Boolean = this@CredentialStore.save(provider, value)
        override fun delete() = this@CredentialStore.delete(provider)
        override fun status(): CredentialStatus = this@CredentialStore.status(provider)
    }

    private fun save(provider: CredentialProvider, value: String): Boolean {
        if (value.isBlank()) return false
        credentialAccess {
            if (!preferences.edit().putString(provider.entry, value).commit()) {
                throw IOException()
            }
        }
        return true
    }

    private fun delete(provider: CredentialProvider) {
        credentialAccess {
            if (preferences.contains(provider.entry) && !preferences.edit().remove(provider.entry).commit()) {
                throw IOException()
            }
        }
    }

    private fun status(provider: CredentialProvider): CredentialStatus = read(provider)?.let { value ->
        val masked = if (value.length <= 8) {
            "*".repeat(value.length)
        } else {
            value.take(4) + "*".repeat(value.length - 8) + value.takeLast(4)
        }
        CredentialStatus.Configured(masked)
    } ?: CredentialStatus.NotConfigured

    @RestrictedCredentialAccess
    fun asReader(provider: CredentialProvider): CredentialReader = CredentialReader { read(provider) }

    private fun read(provider: CredentialProvider): String? = credentialAccess {
        preferences.getString(provider.entry, null)?.takeUnless(String::isBlank)
    }

    companion object {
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

private val CredentialProvider.entry: String
    get() = when (this) {
        CredentialProvider.GITHUB_PAT -> "pat"
        CredentialProvider.OPENCODE_GO_API_KEY -> "opencode_go_api_key"
    }

private inline fun <T> credentialAccess(block: () -> T): T {
    try {
        return block()
    } catch (_: IOException) {
        throw IOException("Credential storage is unavailable")
    } catch (_: GeneralSecurityException) {
        throw IOException("Credential storage is unavailable")
    } catch (_: SecurityException) {
        throw IOException("Credential storage is unavailable")
    }
}

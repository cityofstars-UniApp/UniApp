package com.cityofstars.uniapp.shared

import java.io.IOException

sealed interface CredentialStatus {
    data object NotConfigured : CredentialStatus
    data class Configured(val masked: String) : CredentialStatus
}

interface CredentialConfigService {
    /** Returns false for blank input, without changing the stored credential. */
    @Throws(IOException::class)
    fun savePat(pat: String): Boolean

    @Throws(IOException::class)
    fun deletePat()

    @Throws(IOException::class)
    fun patStatus(): CredentialStatus
}

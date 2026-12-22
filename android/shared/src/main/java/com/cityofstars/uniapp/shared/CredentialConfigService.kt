package com.cityofstars.uniapp.shared

import java.io.IOException

enum class CredentialProvider { GITHUB_PAT, OPENCODE_GO_API_KEY }

sealed interface CredentialStatus {
    data object NotConfigured : CredentialStatus
    data class Configured(val masked: String) : CredentialStatus
}

interface CredentialConfigService {
    /** Returns false for blank input, without changing the stored credential. */
    @Throws(IOException::class)
    fun save(value: String): Boolean

    @Throws(IOException::class)
    fun delete()

    @Throws(IOException::class)
    fun status(): CredentialStatus
}

package com.cityofstars.uniapp.shared

data class GistCreateRequest(
    val files: Map<String, String>,
    val description: String,
    val public: Boolean = false,
)

sealed interface GistCreateResult {
    data object Created : GistCreateResult
    data class Failed(val error: GistCreateError) : GistCreateResult
}

enum class GistCreateError { NO_CREDENTIALS, AUTH, RATE_LIMIT, NETWORK, UNKNOWN }

fun interface GistCreateService {
    suspend fun create(request: GistCreateRequest): GistCreateResult
}

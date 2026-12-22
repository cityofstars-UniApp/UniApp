package com.cityofstars.uniapp.llm

fun interface LlmService {
    fun openSession(): LlmSession
}

fun interface LlmSession {
    suspend fun ask(message: String): LlmResult
}

sealed interface LlmResult {
    data class Answer(val content: String, val model: String) : LlmResult
    data class Failed(val error: LlmError) : LlmResult
}

enum class LlmError {
    NOT_CONFIGURED, INVALID_INPUT, AUTHENTICATION, ACCESS_DENIED, RATE_LIMIT,
    NETWORK, TIMEOUT, HTTP, INVALID_RESPONSE,
}

enum class LlmKeyStatus { VALID, INVALID, NOT_ENTITLED, INDETERMINATE }

fun interface LlmKeyValidator {
    suspend fun validateSaved(): LlmKeyStatus
}

data class LlmModel(val id: String, val name: String)

sealed interface LlmCatalogResult {
    data class Models(val models: List<LlmModel>) : LlmCatalogResult
    data class Failed(val error: LlmError) : LlmCatalogResult
}

fun interface LlmCatalog {
    suspend fun load(): LlmCatalogResult
}

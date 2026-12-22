package com.cityofstars.uniapp

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal class HostSettings(context: Context, scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val preferences = PreferenceDataStoreFactory.create(scope = scope) {
        appContext.preferencesDataStoreFile("host-settings")
    }
    private val data = preferences.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    val retentionDays = data.map { it[RETENTION_DAYS]?.takeIf(VALID_DAYS::contains) ?: DEFAULT_DAYS }

    suspend fun saveRetentionDays(text: String): Boolean {
        val days = text.toIntOrNull()?.takeIf(VALID_DAYS::contains) ?: return false
        preferences.edit { it[RETENTION_DAYS] = days }
        return true
    }

    val llmModel = data.map { it[LLM_MODEL]?.takeIf(String::isNotBlank) ?: DEFAULT_LLM_MODEL }
    val llmSystemPrompt = data.map { it[LLM_PROMPT] ?: DEFAULT_LLM_PROMPT }

    suspend fun currentLlmModel(): String = llmModel.first()
    suspend fun currentLlmPrompt(): String = llmSystemPrompt.first()

    suspend fun saveLlmModel(model: String) {
        require(model.isNotBlank())
        preferences.edit { it[LLM_MODEL] = model }
    }

    suspend fun saveLlmPrompt(prompt: String) {
        preferences.edit { it[LLM_PROMPT] = prompt }
    }

    suspend fun restoreLlmPrompt() {
        preferences.edit { it.remove(LLM_PROMPT) }
    }

    companion object {
        const val DEFAULT_LLM_MODEL = "deepseek-v4.1-flash"
        const val DEFAULT_LLM_PROMPT = "You are a concise English-learning assistant. " +
            "Reply in Simplified Chinese unless the user explicitly asks for another language. " +
            "For translation requests, return only the translation. For explanation requests, explain the meaning " +
            "and key grammar points clearly. Do not invent context that is not provided."
        private val LLM_MODEL = stringPreferencesKey("llm_model")
        private val LLM_PROMPT = stringPreferencesKey("llm_system_prompt")
        private val RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        private val VALID_DAYS = 1..365
        private const val DEFAULT_DAYS = 7
    }
}

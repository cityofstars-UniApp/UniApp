package com.cityofstars.uniapp

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal class HostSettings(context: Context, scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val preferences = PreferenceDataStoreFactory.create(scope = scope) {
        appContext.preferencesDataStoreFile("host-settings")
    }
    val retentionDays = preferences.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[RETENTION_DAYS]?.takeIf(VALID_DAYS::contains) ?: DEFAULT_DAYS }

    suspend fun saveRetentionDays(text: String): Boolean {
        val days = text.toIntOrNull()?.takeIf(VALID_DAYS::contains) ?: return false
        preferences.edit { it[RETENTION_DAYS] = days }
        return true
    }

    private companion object {
        val RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val VALID_DAYS = 1..365
        const val DEFAULT_DAYS = 7
    }
}

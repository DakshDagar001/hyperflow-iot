package com.hyper.flow.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("hyperflow_prefs")

class AppPrefs(private val context: Context) {
    private val onboardedKey = booleanPreferencesKey("onboarded")
    private val sessionKey = stringPreferencesKey("session_user_id")
    private val themeKey = stringPreferencesKey("theme_mode")

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[onboardedKey] ?: false }
    val sessionUserId: Flow<String?> = context.dataStore.data.map { it[sessionKey] }
    val themeMode: Flow<String> = context.dataStore.data.map { it[themeKey] ?: "SYSTEM" }

    suspend fun setOnboarded() { context.dataStore.edit { it[onboardedKey] = true } }
    suspend fun setSession(userId: String) { context.dataStore.edit { it[sessionKey] = userId } }
    suspend fun clearSession() { context.dataStore.edit { it.remove(sessionKey) } }
    suspend fun setThemeMode(value: String) { context.dataStore.edit { it[themeKey] = value } }
}

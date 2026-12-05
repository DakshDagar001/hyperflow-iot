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
    private val themeKey = stringPreferencesKey("theme_mode")
    private val reducedMotionKey = booleanPreferencesKey("reduced_motion")

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[onboardedKey] ?: false }
    val themeMode: Flow<String> = context.dataStore.data.map { it[themeKey] ?: "SYSTEM" }
    val reducedMotion: Flow<Boolean> = context.dataStore.data.map { it[reducedMotionKey] ?: false }

    suspend fun setOnboarded() { context.dataStore.edit { it[onboardedKey] = true } }
    suspend fun setThemeMode(value: String) { context.dataStore.edit { it[themeKey] = value } }
    suspend fun setReducedMotion(value: Boolean) { context.dataStore.edit { it[reducedMotionKey] = value } }
}

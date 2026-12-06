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
    private val lastEmailKey = stringPreferencesKey("last_email")
    private val safetyPinHashKey = stringPreferencesKey("safety_pin_hash")
    private val safetyPinSaltKey = stringPreferencesKey("safety_pin_salt")
    private val safetyPinEnabledKey = booleanPreferencesKey("safety_pin_enabled")

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[onboardedKey] ?: false }
    val themeMode: Flow<String> = context.dataStore.data.map { it[themeKey] ?: "SYSTEM" }
    val reducedMotion: Flow<Boolean> = context.dataStore.data.map { it[reducedMotionKey] ?: false }
    val lastEmail: Flow<String> = context.dataStore.data.map { it[lastEmailKey] ?: "" }
    val safetyPinHash: Flow<String?> = context.dataStore.data.map { it[safetyPinHashKey] }
    val safetyPinSalt: Flow<String?> = context.dataStore.data.map { it[safetyPinSaltKey] }
    val safetyPinEnabled: Flow<Boolean> = context.dataStore.data.map { it[safetyPinEnabledKey] ?: true }

    suspend fun setOnboarded() {
        context.dataStore.edit { it[onboardedKey] = true }
    }

    suspend fun setThemeMode(value: String) {
        context.dataStore.edit { it[themeKey] = value }
    }

    suspend fun setReducedMotion(value: Boolean) {
        context.dataStore.edit { it[reducedMotionKey] = value }
    }

    suspend fun setLastEmail(email: String) {
        context.dataStore.edit { it[lastEmailKey] = email.trim() }
    }

    suspend fun saveSafetyPin(hash: String, salt: String) {
        context.dataStore.edit {
            it[safetyPinHashKey] = hash
            it[safetyPinSaltKey] = salt
            it[safetyPinEnabledKey] = true
        }
    }

    suspend fun setSafetyPinEnabled(enabled: Boolean) {
        context.dataStore.edit { it[safetyPinEnabledKey] = enabled }
    }

    suspend fun clearSafetyPin() {
        context.dataStore.edit {
            it.remove(safetyPinHashKey)
            it.remove(safetyPinSaltKey)
        }
    }
}

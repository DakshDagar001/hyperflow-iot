package com.hyper.flow.data

import android.content.Context

/** Deletes only the pre-Phase-5 Room database once; deleteDatabase also removes SQLite sidecars. */
object LegacyDatabaseCleanup {
    private const val MARKER_FILE = "hyperflow_migrations"
    private const val CLEANUP_KEY = "legacy_room_hyperflow_db_deleted_v1"
    private const val LEGACY_DATABASE = "hyperflow.db"

    fun runOnce(context: Context): Boolean {
        val app = context.applicationContext
        val marker = app.getSharedPreferences(MARKER_FILE, Context.MODE_PRIVATE)
        if (marker.getBoolean(CLEANUP_KEY, false)) return false
        app.deleteDatabase(LEGACY_DATABASE)
        marker.edit().putBoolean(CLEANUP_KEY, true).apply()
        return true
    }
}

package com.hyper.flow.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyDatabaseCleanupTest {
    @Test fun cleanupDeletesOnlyTheNamedLegacyDatabaseOnce() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val marker = context.getSharedPreferences("hyperflow_migrations", android.content.Context.MODE_PRIVATE)
        marker.edit().remove("legacy_room_hyperflow_db_deleted_v1").commit()
        context.deleteDatabase("hyperflow.db")
        context.openOrCreateDatabase("hyperflow.db", 0, null).close()
        assertTrue(LegacyDatabaseCleanup.runOnce(context))
        assertFalse(context.getDatabasePath("hyperflow.db").exists())
        assertFalse(LegacyDatabaseCleanup.runOnce(context))
    }
}

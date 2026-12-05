package com.hyper.flow.data

import android.content.ContentValues
import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        HyperFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun versionTwoToThreeAddsAlertsWithoutTouchingUsers() {
        val dbName = "migration-v2-v3-test"
        helper.createDatabase(dbName, 2).apply {
            execSQL("INSERT INTO users (id, name, email, passwordHash, salt, createdAt, updatedAt, syncStatus) VALUES ('user-1', 'Test', 'test@example.com', 'hash', 'salt', 1, 1, 0)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 3, true, HyperFlowDatabase.MIGRATION_2_3).use { migrated ->
            migrated.query("SELECT id FROM users WHERE id = 'user-1'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("user-1", cursor.getString(0))
            }
            migrated.query("SELECT COUNT(*) FROM alerts").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test fun versionOneUserSurvivesBothMigrations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v1-v3-test"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL("CREATE TABLE users (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, email TEXT NOT NULL, passwordHash TEXT NOT NULL, salt TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, syncStatus INTEGER NOT NULL)")
            legacy.execSQL("CREATE UNIQUE INDEX index_users_email ON users(email)")
            legacy.execSQL("PRAGMA user_version = 1")
            legacy.insertOrThrow("users", null, ContentValues().apply {
                put("id", "legacy-user"); put("name", "Legacy"); put("email", "legacy@example.com")
                put("passwordHash", "hash"); put("salt", "salt"); put("createdAt", 1L); put("updatedAt", 1L); put("syncStatus", 0)
            })
        }
        val migrated = Room.databaseBuilder(context, HyperFlowDatabase::class.java, name).addMigrations(HyperFlowDatabase.MIGRATION_1_2, HyperFlowDatabase.MIGRATION_2_3).build()
        try { assertEquals("legacy@example.com", migrated.userDao().findById("legacy-user")?.email) }
        finally { migrated.close(); context.deleteDatabase(name) }
    }
}

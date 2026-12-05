package com.hyper.flow.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hyper.flow.device.TankConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalPersistenceTest {
    @Test fun settingsRoundTripThroughDataStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        val before = repo.config.first()
        val expected = before.copy(name = "Persistence Check", pumpOnPct = 27, demoMode = false)
        try { repo.save(expected); assertEquals(expected, repo.config.first()) }
        finally { repo.save(before) }
    }

    @Test fun alertAndReadStateSurviveDatabaseReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "alert-persistence-${UUID.randomUUID()}"
        val db = Room.databaseBuilder(context, HyperFlowDatabase::class.java, name).build()
        db.alertDao().insert(AlertEntity(eventType = "sensor_failure", title = "Sensor failed", description = "Demo sensor fault", timestamp = 10, severity = "CRITICAL"))
        val id = db.alertDao().allSince(0).first().single().id
        db.alertDao().markRead(id)
        db.close()
        val reopened = Room.databaseBuilder(context, HyperFlowDatabase::class.java, name).build()
        try { assertEquals(true, reopened.alertDao().allSince(0).first().single().isRead) }
        finally { reopened.close(); context.deleteDatabase(name) }
    }
}

package com.hyper.flow.data

import com.hyper.flow.device.demoModeEnabled
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5AuthAndDemoPolicyTest {
    @Test fun demoDefaultsOffWhenNoPreferenceWasSaved() {
        assertFalse(demoModeEnabled(isDebugBuild = true, storedPreference = false))
    }

    @Test fun releaseBuildIgnoresPreviouslySavedDemoPreference() {
        assertFalse(demoModeEnabled(isDebugBuild = false, storedPreference = true))
    }

    @Test fun explicitDebugPreferenceEnablesDemoOnlyForDebug() {
        assertTrue(demoModeEnabled(isDebugBuild = true, storedPreference = true))
    }
}

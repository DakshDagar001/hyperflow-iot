package com.hyper.flow.cloud

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.runBlocking

class CloudStateTest {
    @Test fun missingFirebaseConfigurationStaysLocalOnly() {
        assertEquals(CloudState.NOT_CONFIGURED, resolveCloudState(false, true, false, null))
    }

    @Test fun cloudAuthAndConnectionStatesAreDistinct() {
        assertEquals(CloudState.SIGNED_OUT, resolveCloudState(true, true, false, null))
        assertEquals(CloudState.CONNECTING, resolveCloudState(true, true, true, null))
        assertEquals(CloudState.CONNECTED, resolveCloudState(true, true, true, true))
        assertEquals(CloudState.OFFLINE, resolveCloudState(true, false, true, true))
        assertEquals(CloudState.SYNC_FAILED, resolveCloudState(true, true, true, false))
    }

    @Test fun backendOperationsRequireAConfiguredBaseUrl() = runBlocking {
        val client = BackendApiClient(baseUrl = "") { error("No token should be requested without a backend URL") }
        try {
            client.deviceStatus("tank-1")
            throw AssertionError("Expected missing backend URL to fail")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backend URL is not configured", expected.message)
        }
    }
}

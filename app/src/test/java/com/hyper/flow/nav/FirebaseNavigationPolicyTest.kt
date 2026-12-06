package com.hyper.flow.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class FirebaseNavigationPolicyTest {
    @Test fun noOnboardingStillLeadsToOnboarding() {
        assertEquals(Route.Onboarding, initialRoute(false, true, true))
    }

    @Test fun missingFirebaseConfigurationNeverAuthenticatesLocally() {
        assertEquals(Route.Login, initialRoute(true, false, false))
        assertEquals(Route.Login, initialRoute(true, false, true))
    }

    @Test fun onlyFirebaseSignedInStateAdvancesDirectlyToHome() {
        assertEquals(Route.Home, initialRoute(true, true, true))
        assertEquals(Route.Login, initialRoute(true, true, false))
    }
}

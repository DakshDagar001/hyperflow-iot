package com.hyper.flow.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.hyper.flow.BuildConfig
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.SetupMode
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.UsbActionMode
import com.hyper.flow.ui.auth.LoginScreen
import com.hyper.flow.ui.auth.SignupScreen
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.device.DeviceSetupScreen
import com.hyper.flow.ui.main.MainShell
import com.hyper.flow.ui.onboarding.OnboardingScreen
import com.hyper.flow.ui.splash.SplashScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Route {
    const val Splash = "splash"
    const val Onboarding = "onboarding"
    const val Login = "login"
    const val Signup = "signup"
    const val DeviceSetup = "device_setup"
    const val UpdateWifi = "device_update_wifi"
    const val Home = "home"
}

internal fun initialRoute(
    onboarded: Boolean,
    firebaseConfigured: Boolean,
    firebaseUserSignedIn: Boolean,
): String = when {
    !onboarded -> Route.Onboarding
    !firebaseConfigured -> Route.Login
    firebaseUserSignedIn -> Route.Home
    else -> Route.Login
}

private fun NavHostController.goClearing(dest: String, clear: String) =
    navigate(dest) {
        popUpTo(clear) { inclusive = true }
        launchSingleTop = true
    }

@Composable
fun AppNav(prefs: AppPrefs) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val cloudVm: CloudViewModel = viewModel()
    val settingsRepo = remember(context) { SettingsRepository(context.applicationContext) }
    val animationsEnabled = rememberAnimationsEnabled()

    fun enterFullDemoMode(fromRoute: String) {
        if (!BuildConfig.DEBUG) return
        scope.launch {
            val current = settingsRepo.config.first()
            val updated = current.copy(demoMode = true)
            settingsRepo.save(updated)
            SimulatedDevice.updateConfig(updated)
            SimulatedDevice.setDemoMode(true)
            SimulatedDevice.start()
            nav.goClearing(Route.Home, fromRoute)
        }
    }

    fun signOutCleanly(fromRoute: String) {
        scope.launch {
            if (BuildConfig.DEBUG) {
                val current = settingsRepo.config.first()
                if (current.demoMode) {
                    val updated = current.copy(demoMode = false)
                    settingsRepo.save(updated)
                }
                SimulatedDevice.setDemoMode(false)
            }
            cloudVm.signOut()
            nav.goClearing(Route.Login, fromRoute)
        }
    }

    NavHost(
        navController = nav,
        startDestination = Route.Splash,
        enterTransition = {
            if (animationsEnabled) {
                fadeIn(tween(240)) + slideInHorizontally(tween(240)) { it / 16 }
            } else {
                EnterTransition.None
            }
        },
        exitTransition = {
            if (animationsEnabled) {
                fadeOut(tween(180))
            } else {
                ExitTransition.None
            }
        },
        popEnterTransition = {
            if (animationsEnabled) {
                fadeIn(tween(220)) + slideInHorizontally(tween(220)) { -it / 16 }
            } else {
                EnterTransition.None
            }
        },
        popExitTransition = {
            if (animationsEnabled) {
                fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { it / 16 }
            } else {
                ExitTransition.None
            }
        },
    ) {
        composable(Route.Splash) {
            SplashScreen(
                onFinished = {
                    scope.launch {
                        val configured = FirebaseApp.getApps(context).isNotEmpty()
                        val signedIn = configured && FirebaseAuth.getInstance().currentUser != null
                        val destination = initialRoute(prefs.onboarded.first(), configured, signedIn)
                        nav.goClearing(destination, Route.Splash)
                    }
                },
            )
        }
        composable(Route.Onboarding) {
            OnboardingScreen(
                onDone = {
                    scope.launch {
                        prefs.setOnboarded()
                        nav.goClearing(Route.Login, Route.Onboarding)
                    }
                },
            )
        }
        composable(Route.Login) {
            LoginScreen(
                onLoggedIn = { nav.goClearing(Route.Home, Route.Login) },
                onSignUp = { nav.navigate(Route.Signup) },
                onEnterDemoMode = if (BuildConfig.DEBUG) {
                    { enterFullDemoMode(Route.Login) }
                } else {
                    null
                },
            )
        }
        composable(Route.Signup) {
            SignupScreen(
                onSignedUp = { nav.goClearing(Route.Home, Route.Signup) },
                onBackToLogin = { nav.popBackStack() },
            )
        }
        composable(Route.DeviceSetup) {
            DeviceSetupScreen(
                cloudVm = cloudVm,
                initialMode = SetupMode.USB,
                initialUsbAction = UsbActionMode.INITIAL_SETUP,
                onContinue = {
                    if (!nav.popBackStack()) {
                        nav.goClearing(Route.Home, Route.DeviceSetup)
                    }
                },
                onLogout = { signOutCleanly(Route.DeviceSetup) },
            )
        }
        composable(Route.UpdateWifi) {
            DeviceSetupScreen(
                cloudVm = cloudVm,
                initialMode = SetupMode.USB,
                initialUsbAction = UsbActionMode.UPDATE_WIFI,
                onContinue = {
                    if (!nav.popBackStack()) {
                        nav.goClearing(Route.Home, Route.UpdateWifi)
                    }
                },
                onLogout = { signOutCleanly(Route.UpdateWifi) },
            )
        }
        composable(Route.Home) {
            MainShell(
                onLogout = { signOutCleanly(Route.Home) },
                onPairDevice = { nav.navigate(Route.DeviceSetup) },
                onUpdateWifi = { nav.navigate(Route.UpdateWifi) },
            )
        }
    }
}

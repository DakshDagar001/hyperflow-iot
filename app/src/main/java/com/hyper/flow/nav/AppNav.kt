package com.hyper.flow.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.ui.auth.LoginScreen
import com.hyper.flow.ui.auth.SignupScreen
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
    const val Home = "home"
}

internal fun initialRoute(onboarded: Boolean, firebaseConfigured: Boolean, firebaseUserSignedIn: Boolean): String = when {
    !onboarded -> Route.Onboarding
    !firebaseConfigured -> Route.Login
    firebaseUserSignedIn -> Route.DeviceSetup
    else -> Route.Login
}

private fun NavHostController.goClearing(dest: String, clear: String) =
    navigate(dest) { popUpTo(clear) { inclusive = true }; launchSingleTop = true }

@Composable
fun AppNav(prefs: AppPrefs) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val cloudVm: CloudViewModel = viewModel()

    NavHost(nav, startDestination = Route.Splash) {
        composable(Route.Splash) {
            SplashScreen(onFinished = {
                scope.launch {
                    val configured = FirebaseApp.getApps(context).isNotEmpty()
                    val signedIn = configured && FirebaseAuth.getInstance().currentUser != null
                    val destination = initialRoute(prefs.onboarded.first(), configured, signedIn)
                    nav.goClearing(destination, Route.Splash)
                }
            })
        }
        composable(Route.Onboarding) {
            OnboardingScreen(onDone = {
                scope.launch { prefs.setOnboarded(); nav.goClearing(Route.Login, Route.Onboarding) }
            })
        }
        composable(Route.Login) {
            LoginScreen(onLoggedIn = { nav.goClearing(Route.DeviceSetup, Route.Login) }, onSignUp = { nav.navigate(Route.Signup) })
        }
        composable(Route.Signup) {
            SignupScreen(onSignedUp = { nav.goClearing(Route.DeviceSetup, Route.Signup) }, onBackToLogin = { nav.popBackStack() })
        }
        composable(Route.DeviceSetup) {
            DeviceSetupScreen(cloudVm, onContinue = { nav.goClearing(Route.Home, Route.DeviceSetup) }, onLogout = {
                cloudVm.signOut(); nav.goClearing(Route.Login, Route.DeviceSetup)
            })
        }
        composable(Route.Home) {
            MainShell(onLogout = {
                cloudVm.signOut()
                nav.goClearing(Route.Login, Route.Home)
            })
        }
    }
}

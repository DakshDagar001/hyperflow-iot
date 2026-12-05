package com.hyper.flow.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.ui.auth.AuthViewModel
import com.hyper.flow.ui.auth.LoginScreen
import com.hyper.flow.ui.auth.SignupScreen
import com.hyper.flow.ui.onboarding.OnboardingScreen
import com.hyper.flow.ui.splash.SplashScreen
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.main.MainShell
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Route {
    const val Splash = "splash"
    const val Onboarding = "onboarding"
    const val Login = "login"
    const val Signup = "signup"
    const val Home = "home"
}

private fun NavHostController.goClearing(dest: String, clear: String) =
    navigate(dest) { popUpTo(clear) { inclusive = true } }

@Composable
fun AppNav(prefs: AppPrefs) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()

    NavHost(nav, startDestination = Route.Splash) {
        composable(Route.Splash) {
            SplashScreen(onFinished = {
                scope.launch {
                    val dest = when {
                        !prefs.onboarded.first() -> Route.Onboarding
                        prefs.sessionUserId.first() != null -> Route.Home
                        else -> Route.Login
                    }
                    nav.goClearing(dest, Route.Splash)
                }
            })
        }
        composable(Route.Onboarding) {
            OnboardingScreen(onDone = {
                scope.launch {
                    prefs.setOnboarded()
                    nav.goClearing(Route.Login, Route.Onboarding)
                }
            })
        }
        composable(Route.Login) {
            LoginScreen(
                onLoggedIn = { nav.goClearing(Route.Home, Route.Login) },
                onSignUp = { nav.navigate(Route.Signup) }
            )
        }
        composable(Route.Signup) {
            SignupScreen(
                onSignedUp = { nav.navigate(Route.Home) { popUpTo(Route.Login) { inclusive = true } } },
                onBackToLogin = { nav.popBackStack() }
            )
        }
        composable(Route.Home) {
            val vm: AuthViewModel = viewModel()
            MainShell(onLogout = { vm.logout { nav.goClearing(Route.Login, Route.Home) } })
        }
    }
}
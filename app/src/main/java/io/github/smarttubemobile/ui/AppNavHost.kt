package io.github.smarttubemobile.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.smarttubemobile.ui.account.AccountScreen
import io.github.smarttubemobile.ui.account.SignInScreen
import io.github.smarttubemobile.ui.home.HomeScreen
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object AccountRoute

@Serializable
data object SignInRoute

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(onAccountClick = dropUnlessResumed { navController.navigate(AccountRoute) })
        }
        composable<AccountRoute> {
            AccountScreen(
                onBack = dropUnlessResumed { navController.popBackStack() },
                onSignIn = dropUnlessResumed { navController.navigate(SignInRoute) },
            )
        }
        composable<SignInRoute> {
            SignInScreen(
                onBack = dropUnlessResumed { navController.popBackStack() },
                onSignedIn = { navController.popBackStack(HomeRoute, inclusive = false) },
            )
        }
    }
}

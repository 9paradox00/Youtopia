package io.github.smarttubemobile.ui

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.account.AccountScreen
import io.github.smarttubemobile.ui.account.SignInScreen
import io.github.smarttubemobile.ui.main.MainScreen
import io.github.smarttubemobile.ui.search.SearchScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data object SearchRoute

@Serializable
data object AccountRoute

@Serializable
data object SignInRoute

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    // Until there's a player.
    val snackbar = remember { SnackbarHostState() }
    val snackbarHost = @Composable { SnackbarHost(snackbar) }
    val scope = rememberCoroutineScope()
    val noPlayer = stringResource(R.string.no_player_yet)
    val onVideoClick: (Video) -> Unit = {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(noPlayer) }
    }

    NavHost(navController, startDestination = MainRoute) {
        composable<MainRoute> {
            MainScreen(
                onVideoClick = onVideoClick,
                onSearchClick = dropUnlessResumed { navController.navigate(SearchRoute) },
                onAccountClick = dropUnlessResumed { navController.navigate(AccountRoute) },
                onSignInClick = dropUnlessResumed { navController.navigate(SignInRoute) },
                snackbarHost = snackbarHost,
            )
        }
        composable<SearchRoute> {
            SearchScreen(
                onBack = dropUnlessResumed { navController.popBackStack() },
                onVideoClick = onVideoClick,
                snackbarHost = snackbarHost,
            )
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
                onSignedIn = { navController.popBackStack(MainRoute, inclusive = false) },
            )
        }
    }
}

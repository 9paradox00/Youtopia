package io.github.smarttubemobile.ui

import androidx.compose.runtime.Composable
import io.github.smarttubemobile.player.VideoInfo
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.account.AccountScreen
import io.github.smarttubemobile.ui.account.SignInScreen
import io.github.smarttubemobile.ui.main.MainScreen
import io.github.smarttubemobile.ui.search.SearchScreen
import io.github.smarttubemobile.ui.video.VideoScreen
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data object SearchRoute

/** @property title known already, so there's no need to wait for it, same as [subtitle] */
@Serializable
data class VideoRoute(
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val author: String? = null,
    val thumbnailUrl: String? = null,
)

@Serializable
data object AccountRoute

@Serializable
data object SignInRoute

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    fun openVideo(video: Video) = navController.navigate(VideoRoute(video.id, video.title, video.subtitle.orEmpty(), video.author, video.thumbnailUrl))

    NavHost(navController, startDestination = MainRoute) {
        composable<MainRoute> {
            MainScreen(
                onVideoClick = ::openVideo,
                onSearchClick = dropUnlessResumed { navController.navigate(SearchRoute) },
                onAccountClick = dropUnlessResumed { navController.navigate(AccountRoute) },
                onSignInClick = dropUnlessResumed { navController.navigate(SignInRoute) },
            )
        }
        composable<SearchRoute> {
            SearchScreen(
                onBack = dropUnlessResumed { navController.popBackStack() },
                onVideoClick = ::openVideo,
            )
        }
        composable<VideoRoute> {
            val route = it.toRoute<VideoRoute>()
            VideoScreen(
                video = VideoInfo(route.id, route.title, route.author ?: route.subtitle, route.thumbnailUrl),
                subtitle = route.subtitle,
                onBack = dropUnlessResumed { navController.popBackStack() },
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

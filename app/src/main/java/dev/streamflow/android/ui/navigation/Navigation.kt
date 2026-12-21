package dev.streamflow.android.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.*
import androidx.navigation.compose.*
import dev.streamflow.android.ui.screens.*

sealed class Screen(val route: String) {
    object Home        : Screen("home")
    object Search      : Screen("search?query={query}") {
        fun createRoute(query: String = "") = "search?query=${Uri.encode(query)}"
    }
    object Trending    : Screen("trending")
    object Subscriptions : Screen("subscriptions")
    object Library     : Screen("library")
    object Settings    : Screen("settings")
    object Player      : Screen("player/{videoId}") {
        fun createRoute(videoId: String) = "player/$videoId"
    }
    object Channel     : Screen("channel/{channelId}") {
        fun createRoute(channelId: String) = "channel/$channelId"
    }
    object Playlist    : Screen("playlist/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist/$playlistId"
    }
    object Downloads   : Screen("downloads")
    object History     : Screen("history")
    object Login       : Screen("login")
}

@Composable
fun StreamFlowNavGraph(
    incomingVideoId: String? = null,
    onIncomingVideoConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()

    // Open shared / deep-link videos even when the app was already running.
    LaunchedEffect(incomingVideoId) {
        val id = incomingVideoId ?: return@LaunchedEffect
        if (id.isNotBlank()) {
            navController.navigate(Screen.Player.createRoute(id)) {
                launchSingleTop = true
            }
            onIncomingVideoConsumed()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Home.route,
        enterTransition = {
            fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 14 }
        },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(200)) },
        popExitTransition = {
            fadeOut(tween(200)) + slideOutHorizontally(tween(200)) { it / 14 }
        }
    ) {

        composable(Screen.Home.route) {
            HomeScreen(navController = navController)
        }

        composable(
            route = Screen.Search.route,
            arguments = listOf(navArgument("query") {
                type = NavType.StringType
                defaultValue = ""
            })
        ) { backStackEntry ->
            SearchScreen(
                navController = navController,
                initialQuery = backStackEntry.arguments?.getString("query") ?: ""
            )
        }

        composable(Screen.Trending.route) {
            TrendingScreen(navController = navController)
        }

        composable(Screen.Subscriptions.route) {
            SubscriptionsScreen(navController = navController)
        }

        composable(Screen.Library.route) {
            LibraryScreen(navController = navController)
        }

        composable(Screen.Settings.route) {
            SettingsScreen(navController = navController)
        }

        composable(
            route = Screen.Player.route,
            arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
            deepLinks = listOf(navDeepLink { uriPattern = "streamflow://video?id={videoId}" })
        ) { backStackEntry ->
            PlayerScreen(
                navController = navController,
                videoId = backStackEntry.arguments?.getString("videoId") ?: ""
            )
        }

        composable(
            route = Screen.Channel.route,
            arguments = listOf(navArgument("channelId") { type = NavType.StringType })
        ) { backStackEntry ->
            ChannelScreen(
                navController = navController,
                channelId = backStackEntry.arguments?.getString("channelId") ?: ""
            )
        }

        composable(
            route = Screen.Playlist.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
        ) { backStackEntry ->
            PlaylistScreen(
                navController = navController,
                playlistId = backStackEntry.arguments?.getString("playlistId") ?: ""
            )
        }

        composable(Screen.Downloads.route) {
            DownloadsScreen(navController = navController)
        }

        composable(Screen.History.route) {
            HistoryScreen(navController = navController)
        }

        composable(Screen.Login.route) {
            LoginScreen(navController = navController)
        }
    }
}

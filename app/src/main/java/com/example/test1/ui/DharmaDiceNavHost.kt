package com.example.test1.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.test1.ui.library.GenerationProgressScreen
import com.example.test1.ui.library.LibraryScreen
import com.example.test1.ui.play.PlayTableScreen
import com.example.test1.ui.setup.SessionSetupScreen

/**
 * D6 navigation graph. Four stops, each owning its ViewModel:
 *
 *  library            — the story shelf (create / remix / rate / open)
 *  progress/{storyId} — generation watch for one story
 *  setup/{storyId}    — session setup table for one story
 *  play/{sessionId}   — the three-zone Play Table
 */
@Composable
fun DharmaDiceNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            LibraryScreen(
                onOpenProgress = { storyId ->
                    navController.navigate(Routes.progress(storyId))
                },
                onPlay = { storyId -> navController.navigate(Routes.setup(storyId)) },
            )
        }

        composable(
            route = Routes.PROGRESS,
            arguments = listOf(navArgument("storyId") { type = NavType.LongType }),
        ) { entry ->
            val storyId = entry.arguments?.getLong("storyId") ?: 0L
            GenerationProgressScreen(
                onReady = {
                    navController.navigate(Routes.setup(storyId)) {
                        // Drop the (now ready) progress screen so Back from
                        // setup lands on the library, not here.
                        popUpTo(Routes.PROGRESS) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.SETUP,
            arguments = listOf(navArgument("storyId") { type = NavType.LongType }),
        ) {
            SessionSetupScreen(
                onBegin = { sessionId ->
                    navController.navigate(Routes.play(sessionId))
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.PLAY,
            arguments = listOf(navArgument("sessionId") { type = NavType.LongType }),
        ) {
            PlayTableScreen()
        }
    }
}

/** Route constants with their `{arg}` placeholders spelled once. */
object Routes {
    const val LIBRARY = "library"
    const val PROGRESS = "progress/{storyId}"
    const val SETUP = "setup/{storyId}"
    const val PLAY = "play/{sessionId}"

    fun progress(storyId: Long) = "progress/$storyId"
    fun setup(storyId: Long) = "setup/$storyId"
    fun play(sessionId: Long) = "play/$sessionId"
}
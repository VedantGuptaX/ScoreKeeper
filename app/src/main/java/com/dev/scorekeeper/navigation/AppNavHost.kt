package com.dev.scorekeeper.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.NavType
import androidx.navigation.navArgument

// Active Imports for implemented screens
import com.dev.scorekeeper.ui.auth.AuthScreen
import com.dev.scorekeeper.ui.referee.RefereeDashboardScreen
import com.dev.scorekeeper.ui.referee.match_setup.MatchSetupScreen // NOW ACTIVE
import com.dev.scorekeeper.ui.viewer.HomeScreen
import com.dev.scorekeeper.ui.viewer.match_details.MatchDetailScreen

// Imports for screens that are not yet created (still commented out)
// import com.dev.scorekeeper.ui.referee.live_match.LiveMatchControlScreen
// import com.dev.scorekeeper.ui.referee.penalty_shootout.PenaltyShootoutScreen

/**
 * AppNavHost defines the navigation graph for the entire application.
 * It maps each route from AppRoutes to its corresponding Composable screen.
 *
 * This version activates AuthScreen, RefereeDashboardScreen, MatchDetailScreen, and MatchSetupScreen.
 *
 * @param navController The NavHostController that manages the navigation state.
 */
@Composable
fun AppNavHost(
    navController: NavHostController
) {
    NavHost(
        navController = navController,
        startDestination = AppRoutes.Auth.route // Currently set to AuthScreen for referee testing
        // REMEMBER TO CHANGE THIS BACK TO AppRoutes.Home.route FOR VIEWER DEFAULT LATER
    ) {
        // --- Viewer Flow ---
        composable(AppRoutes.Home.route) {
            HomeScreen(navController = navController)
        }

        composable(
            route = AppRoutes.MatchDetails.route,
            arguments = listOf(
                navArgument(AppRoutes.MatchDetails.MATCH_ID_ARG) {
                    type = NavType.StringType
                    nullable = false
                }
            )
        ) { backStackEntry ->
            val matchId = backStackEntry.arguments?.getString(AppRoutes.MatchDetails.MATCH_ID_ARG)
            if (matchId != null) {
                MatchDetailScreen(navController = navController, matchId = matchId)
            } else {
                navController.popBackStack()
            }
        }


        // --- Referee Flow ---
        composable(AppRoutes.Auth.route) {
            AuthScreen(navController = navController)
        }
        composable(AppRoutes.RefereeDashboard.route) {
            RefereeDashboardScreen(navController = navController)
        }
        composable(AppRoutes.MatchSetup.route) { // NOW ACTIVE
            MatchSetupScreen(navController = navController)
        }


        // --- IMPORTANT: Other screens are still commented out ---
        // Uncomment these 'composable' blocks AND their corresponding imports
        // as you implement each screen.

        /*
        composable(
            route = AppRoutes.LiveMatchControl.route,
            arguments = listOf(
                navArgument(AppRoutes.LiveMatchControl.MATCH_ID_ARG) {
                    type = NavType.StringType
                    nullable = false
                }
            )
        ) { backStackEntry ->
            val matchId = backStackEntry.arguments?.getString(AppRoutes.LiveMatchControl.MATCH_ID_ARG)
            if (matchId != null) {
                // LiveMatchControlScreen(navController = navController, matchId = matchId)
            } else {
                navController.popBackStack()
            }
        }
        composable(
            route = AppRoutes.PenaltyShootout.route,
            arguments = listOf(
                navArgument(AppRoutes.PenaltyShootout.MATCH_ID_ARG) {
                    type = NavType.StringType
                    nullable = false
                }
            )
        ) { backStackEntry ->
            val matchId = backStackEntry.arguments?.getString(AppRoutes.PenaltyShootout.MATCH_ID_ARG)
            if (matchId != null) {
                // PenaltyShootoutScreen(navController = navController, matchId = matchId)
            } else {
                navController.popBackStack()
            }
        }
        */
    }
}

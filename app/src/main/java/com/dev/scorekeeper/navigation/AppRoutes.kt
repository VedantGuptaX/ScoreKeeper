package com.dev.scorekeeper.navigation

/**
 * Defines all the navigation routes (destinations) in the ScoreKeeper application.
 * Using a sealed class ensures that all possible routes are known and provides
 * a clear structure for navigation.
 *
 * Each object represents a screen or a logical navigation destination.
 * Arguments can be passed via the route string, e.g., "match_details/{matchId}"
 */
sealed class AppRoutes(val route: String) {
    // Authentication (Referee)
    object Auth : AppRoutes("auth_screen")

    // Referee Flow
    object RefereeDashboard : AppRoutes("referee_dashboard_screen")
    object MatchSetup : AppRoutes("match_setup_screen")
    object LiveMatchControl : AppRoutes("live_match_control_screen/{matchId}") {
        // Define argument keys for navigation
        const val MATCH_ID_ARG = "matchId"

        // Helper function to create the route with arguments
        fun createRoute(matchId: String) = "live_match_control_screen/$matchId"
    }
    object PenaltyShootout : AppRoutes("penalty_shootout_screen/{matchId}") {
        // Define argument keys for navigation
        const val MATCH_ID_ARG = "matchId"

        // Helper function to create the route with arguments
        fun createRoute(matchId: String) = "penalty_shootout_screen/$matchId"
    }

    // Viewer Flow
    object Home : AppRoutes("home_screen") // Home screen for viewers
    object MatchDetails : AppRoutes("match_details_screen/{matchId}") {
        // Define argument keys for navigation
        const val MATCH_ID_ARG = "matchId"

        // Helper function to create the route with arguments
        fun createRoute(matchId: String) = "match_details_screen/$matchId"
    }
}

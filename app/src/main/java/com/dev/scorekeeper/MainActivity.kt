package com.dev.scorekeeper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.navigation.AppNavHost
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme
import dagger.hilt.android.AndroidEntryPoint // Import this!

/**
 * The main entry point Activity for the ScoreKeeper application.
 * Annotated with @AndroidEntryPoint to enable Hilt for dependency injection
 * into this Activity and its Composables.
 */
@AndroidEntryPoint // ADD THIS LINE
class MainActivity : ComponentActivity() {
    // Injected before setContent, so the saved theme is applied from the very first frame
    @javax.inject.Inject lateinit var settings: com.dev.scorekeeper.data.AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(if (settings.darkTheme.value) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        )
        setContent {
            ScoreKeeperTheme {
                // A surface container using the 'background' color from the theme
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    // Links opened while the app is already running (singleTop)
                    androidx.compose.runtime.DisposableEffect(navController) {
                        val listener = androidx.core.util.Consumer<android.content.Intent> { navController.handleDeepLink(it) }
                        addOnNewIntentListener(listener)
                        onDispose { removeOnNewIntentListener(listener) }
                    }
                    AppNavHost(navController = navController)
                }
            }
        }
    }
}
    
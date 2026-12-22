package de.autosugar.ui

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import de.autosugar.car.MonitorStarter
import kotlinx.coroutines.launch
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.autosugar.ui.settings.ProfileEditScreen
import de.autosugar.ui.settings.SettingsScreen
import de.autosugar.ui.theme.AutoSugarTheme
import dagger.hilt.android.AndroidEntryPoint

private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_EDIT = "edit"
private const val ROUTE_ADD = "add"

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is in the foreground here, so a refused background start (after a reboot or an
        // update) is caught up as soon as the user opens AutoSugar.
        lifecycleScope.launch { MonitorStarter.startIfWanted(this@MainActivity) }
        // Android 15 and later always draw edge to edge. Older versions are asked to here; the bar
        // colours come from the theme. Not enableEdgeToEdge(): it calls window APIs deprecated in
        // Android 15, which Google Play flags.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        setContent {
            AutoSugarTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = ROUTE_SETTINGS) {
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            onAddProfile = { navController.navigate(ROUTE_ADD) },
                            onEditProfile = { id -> navController.navigate("$ROUTE_EDIT/$id") },
                        )
                    }
                    composable(ROUTE_ADD) {
                        ProfileEditScreen(
                            profileId = null,
                            onNavigateUp = { navController.navigateUp() },
                        )
                    }
                    composable("$ROUTE_EDIT/{profileId}") { backStack ->
                        ProfileEditScreen(
                            profileId = backStack.arguments?.getString("profileId"),
                            onNavigateUp = { navController.navigateUp() },
                        )
                    }
                }
            }
        }
    }
}

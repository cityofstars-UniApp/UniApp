package com.cityofstars.uniapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cityofstars.uniapp.shared.SubAppEntry
import com.cityofstars.uniapp.shared.SubAppRegistry

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { UniApp(installedApps) }
    }
}

internal class SubApp(
    val entry: SubAppEntry,
    val install: (NavGraphBuilder, String, () -> Unit) -> Unit,
)

private const val HOME = "home"

@Composable
internal fun UniApp(apps: List<SubApp>) {
    val registry = remember(apps) { SubAppRegistry(apps.map { it.entry }, HOME) }
    val nav = rememberNavController()
    UniAppTheme {
        NavHost(navController = nav, startDestination = HOME) {
            composable(HOME) {
                HomeScreen(registry.entries) { entry ->
                    nav.navigate(entry.entryRoute) { launchSingleTop = true }
                }
            }
            for (app in apps) {
                app.install(this, app.entry.entryRoute) { nav.popBackStack() }
            }
        }
    }
}

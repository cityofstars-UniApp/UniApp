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
        val assembly = (application as UniAppApplication).assembly
        setContent { UniApp(assembly.apps, assembly.installHostRoutes) }
    }
}

internal class SubApp(
    val entry: SubAppEntry,
    val supportingText: @Composable () -> String? = { null },
    val install: (NavGraphBuilder, String, (String) -> Unit, () -> Unit) -> Unit,
)

private const val HOME = "home"

@Composable
internal fun UniApp(
    apps: List<SubApp>,
    installHostRoutes: ((NavGraphBuilder, (String) -> Unit, () -> Unit) -> Unit)? = null,
) {
    val registry = remember(apps) { SubAppRegistry(apps.map { it.entry }, HOME) }
    val presentation = remember(apps) { apps.associateBy { it.entry.id } }
    val nav = rememberNavController()
    val navigate: (String) -> Unit = { route -> nav.navigate(route) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }
    UniAppTheme {
        NavHost(navController = nav, startDestination = HOME) {
            composable(HOME) {
                HomeScreen(
                    registry.entries,
                    { entry -> presentation.getValue(entry.id).supportingText() },
                    onSettings = installHostRoutes?.let { { navigate(SETTINGS) } },
                ) { entry ->
                    navigate(entry.entryRoute)
                }
            }
            for (app in apps) {
                app.install(this, app.entry.entryRoute, navigate, back)
            }
            installHostRoutes?.invoke(this, navigate, back)
        }
    }
}

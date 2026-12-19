package com.cityofstars.uniapp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cityofstars.uniapp.capture.Capture
import com.cityofstars.uniapp.credentials.CredentialStore
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.github.GitHubServices
import com.cityofstars.uniapp.sample.Sample
import com.cityofstars.uniapp.shared.GistCreateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

internal class AppAssembly(
    val apps: List<SubApp>,
    val installHostRoutes: (NavGraphBuilder, () -> Unit) -> Unit,
    val gistCreateService: GistCreateService,
)

private const val SETTINGS = "settings"

@OptIn(RestrictedCredentialAccess::class)
internal fun initializeAssembly(context: Context): AppAssembly {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val settings = HostSettings(context, scope)
    val credentials = CredentialStore.create(context)
    val github = GitHubServices.create(credentials.asReader(), OkHttpClient())
    val patSaveFlow = PatSaveFlow(credentials, github.patValidator)
    val capture = Capture(context, settings.retentionDays)
    capture.bindServices()
    capture.startMaintenance(scope)
    return AppAssembly(
        apps = listOf(
            SubApp(Sample.entry) { graph, route, _, back -> Sample.install(graph, route, back) },
            SubApp(capture.entry, supportingText = {
                val count by capture.pendingCount.collectAsStateWithLifecycle(initialValue = null)
                count?.let { stringResource(R.string.pending_count, it) }
            }) { graph, route, navigate, back ->
                capture.install(graph, route, navigate, back, onSettings = { navigate(SETTINGS) })
            },
        ),
        installHostRoutes = { graph, back ->
            graph.composable(SETTINGS) { SettingsScreen(settings, credentials, patSaveFlow, back) }
        },
        gistCreateService = github.gistCreateService,
    )
}

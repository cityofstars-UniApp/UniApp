package com.cityofstars.uniapp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cityofstars.uniapp.capture.Capture
import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.CredentialStore
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.github.GitHubServices
import com.cityofstars.uniapp.sample.Sample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

internal class AppAssembly(
    val apps: List<SubApp>,
    val installHostRoutes: (NavGraphBuilder, () -> Unit) -> Unit,
)

private const val SETTINGS = "settings"

@OptIn(RestrictedCredentialAccess::class)
internal fun initializeAssembly(context: Context): AppAssembly =
    initializeAssembly(context, credentialReader = null, httpClient = OkHttpClient())

@OptIn(RestrictedCredentialAccess::class)
internal fun initializeAssembly(
    context: Context,
    credentialReader: CredentialReader?,
    httpClient: OkHttpClient,
): AppAssembly {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val settings = HostSettings(context, scope)
    val credentials = CredentialStore.create(context)
    val github = GitHubServices.create(credentialReader ?: credentials.asReader(), httpClient)
    val patSaveFlow = PatSaveFlow(credentials, github.patValidator)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val capture = Capture(context, settings.retentionDays, github.gistCreateService) {
        connectivity.activeNetwork?.let { network ->
            connectivity.getNetworkCapabilities(network)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } == true
    }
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
    )
}

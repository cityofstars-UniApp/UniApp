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
import com.cityofstars.uniapp.llm.LlmCatalog
import com.cityofstars.uniapp.llm.OpenCodeGo
import com.cityofstars.uniapp.sample.Sample
import com.cityofstars.uniapp.shared.CredentialProvider.GITHUB_PAT
import com.cityofstars.uniapp.shared.CredentialProvider.OPENCODE_GO_API_KEY
import com.cityofstars.uniapp.shared.SubAppEntry
import com.cityofstars.uniapp.webview.WebViewScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

internal class AppAssembly(
    val apps: List<SubApp>,
    val installHostRoutes: (NavGraphBuilder, (String) -> Unit, () -> Unit) -> Unit,
)

internal const val SETTINGS = "settings"
private const val GITHUB_SETTINGS = "settings/github"
private const val LLM_SETTINGS = "settings/llm"
private const val SENTENCE_VOCAB_URL = "https://cityofstarso-o.github.io/SentenceVocab/"
private val sentenceVocab = SubAppEntry(
    id = "sentence-vocab",
    displayName = "SentenceVocab",
    entryRoute = "sentence-vocab",
)

@OptIn(RestrictedCredentialAccess::class)
internal fun initializeAssembly(context: Context): AppAssembly =
    initializeAssembly(context, credentialReader = null, httpClient = OkHttpClient())

@OptIn(RestrictedCredentialAccess::class)
internal fun initializeAssembly(
    context: Context,
    credentialReader: CredentialReader?,
    httpClient: OkHttpClient,
    modelCatalog: LlmCatalog? = null,
): AppAssembly {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val settings = HostSettings(context, scope)
    val credentials = CredentialStore.create(context)
    val github = GitHubServices.create(credentialReader ?: credentials.asReader(GITHUB_PAT), httpClient)
    val githubConfig = credentials.configuration(GITHUB_PAT)
    val patSaveFlow = PatSaveFlow(githubConfig, github.patValidator)
    val llmConfig = credentials.configuration(OPENCODE_GO_API_KEY)
    val openCode = OpenCodeGo.create(
        credentials.asReader(OPENCODE_GO_API_KEY),
        settings::currentLlmModel,
        settings::currentLlmPrompt,
        httpClient,
    )
    val llmKeyFlow = LlmKeySaveFlow(llmConfig, openCode)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val hasNetwork: () -> Boolean = {
        connectivity.activeNetwork?.let { network ->
            connectivity.getNetworkCapabilities(network)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } == true
    }
    val capture = Capture(context, settings.retentionDays, github.gistCreateService, hasNetwork, openCode)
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
            SubApp(sentenceVocab) { graph, route, _, back ->
                graph.composable(route) { WebViewScreen(sentenceVocab, SENTENCE_VOCAB_URL, hasNetwork, back) }
            },
        ),
        installHostRoutes = { graph, navigate, back ->
            graph.composable(SETTINGS) {
                SettingsScreen(settings, { navigate(GITHUB_SETTINGS) }, { navigate(LLM_SETTINGS) }, back)
            }
            graph.composable(GITHUB_SETTINGS) {
                SettingsPage(R.string.github_settings_title, back) { GitHubPatSettings(githubConfig, patSaveFlow) }
            }
            graph.composable(LLM_SETTINGS) {
                SettingsPage(R.string.llm_settings_title, back) {
                    LlmSettings(settings, llmConfig, llmKeyFlow, modelCatalog ?: openCode)
                }
            }
        },
    )
}

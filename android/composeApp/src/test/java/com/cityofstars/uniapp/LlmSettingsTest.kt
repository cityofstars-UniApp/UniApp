package com.cityofstars.uniapp

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.llm.LlmCatalog
import com.cityofstars.uniapp.llm.LlmCatalogResult
import com.cityofstars.uniapp.llm.LlmError
import com.cityofstars.uniapp.llm.LlmKeyStatus
import com.cityofstars.uniapp.llm.LlmKeyValidator
import com.cityofstars.uniapp.llm.LlmModel
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@OptIn(RestrictedCredentialAccess::class)
class LlmSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun homeAndCaptureOpenTheSharedHubAndBackReturnsToTheOrigin() {
        val assembly = initializeAssembly(
            RuntimeEnvironment.getApplication(), null, OkHttpClient(),
            modelCatalog = LlmCatalog { LlmCatalogResult.Failed(LlmError.NETWORK) },
        )
        show { UniApp(assembly.apps, assembly.installHostRoutes) }
        for (origin in listOf("My apps", "Floating mode")) {
            if (origin == "Floating mode") click("Capture")
            click("Settings")
            click("LLM")
            await("Could not load OpenCode Go models")
            compose.onNodeWithText("Model: DeepSeek Flash (deepseek-v4.1-flash)").assertExists()
            click("Back")
            compose.onNodeWithText("Integrations").assertExists()
            click("Back")
            compose.onNodeWithText(origin).assertIsDisplayed()
        }
    }

    @Test fun settingsSaveValidateRemoveAndPersistModelAndBlankOrRestoredPrompt() = runBlocking {
        val job = SupervisorJob()
        val context = RuntimeEnvironment.getApplication()
        val settings = HostSettings(context, CoroutineScope(job + Dispatchers.IO))
        val credential = FakeCredential()
        val flow = LlmKeySaveFlow(credential, LlmKeyValidator {
            assertEquals("fake-key", credential.key)
            LlmKeyStatus.NOT_ENTITLED
        })
        val models = listOf(LlmModel("test-chat", "Test Chat"))
        try {
            show {
                UniAppTheme {
                    SettingsPage(R.string.llm_settings_title, {}) {
                        LlmSettings(settings, credential, flow, LlmCatalog { LlmCatalogResult.Models(models) })
                    }
                }
            }
            await("OpenCode Go API key is not configured")
            textField("OpenCode Go API key", "fake-key")
            compose.onNodeWithText("Save and validate key").performScrollTo().performClick()
            await("Key saved. It does not have OpenCode Go access.")
            compose.onNodeWithText("OpenCode Go API key configured (********)").assertExists()
            compose.onNodeWithText("Remove API key").performScrollTo().performClick()
            await("OpenCode Go API key is not configured")

            compose.onNodeWithText("Choose model").performScrollTo().performClick()
            await("Test Chat")
            compose.onNodeWithText("Test Chat").performClick()
            await("Model saved")
            textField("System prompt", "A different instruction")
            compose.onNodeWithText("Save system prompt").performScrollTo().performClick()
            await("System prompt saved")
            assertEquals("A different instruction", settings.currentLlmPrompt())
            textField("System prompt", "")
            compose.onNodeWithText("Save system prompt").performScrollTo().performClick()
            await("System prompt saved")
            assertEquals("", settings.currentLlmPrompt())
        } finally {
            job.cancelAndJoin()
        }

        val reopenJob = SupervisorJob()
        val reopened = HostSettings(context, CoroutineScope(reopenJob + Dispatchers.IO))
        try {
            assertEquals("test-chat", reopened.currentLlmModel())
            assertEquals("", reopened.currentLlmPrompt())
            reopened.restoreLlmPrompt()
            assertEquals(HostSettings.DEFAULT_LLM_PROMPT, reopened.currentLlmPrompt())
        } finally {
            reopenJob.cancelAndJoin()
        }
    }

    @Test fun removingAKeyMakesOutstandingValidationStaleAndStorageFailureSkipsValidation() = runBlocking {
        val credential = FakeCredential()
        val started = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<LlmKeyStatus>()
        val flow = LlmKeySaveFlow(credential, LlmKeyValidator {
            started.complete(Unit)
            complete.await()
        })
        val old = async { flow.saveAndValidate("fake-old") {} }
        withTimeout(5_000) { started.await() }
        assertEquals(true, flow.remove())
        complete.complete(LlmKeyStatus.VALID)
        assertEquals(null, old.await())
        assertEquals(null, credential.key)
        credential.fail = true
        val badStore = LlmKeySaveFlow(credential, LlmKeyValidator { error("Unexpected validation") })
        val failure = runCatching { badStore.saveAndValidate("fake-new") {} }.exceptionOrNull()
        assertEquals(IOException::class.java, failure?.javaClass)
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.runOnUiThread {
            Robolectric.buildActivity(ComponentActivity::class.java).setup().get().setContent(content = content)
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    private fun textField(label: String, value: String) {
        compose.onNode(hasSetTextAction() and hasText(label)).performScrollTo().performTextReplacement(value)
    }

    private fun await(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private class FakeCredential : CredentialConfigService {
        var key: String? = null
        var fail = false
        override fun save(value: String): Boolean {
            if (fail) throw IOException()
            if (value.isBlank()) return false
            key = value
            return true
        }

        override fun delete() { key = null }
        override fun status(): CredentialStatus =
            if (key == null) CredentialStatus.NotConfigured else CredentialStatus.Configured("********")
    }
}

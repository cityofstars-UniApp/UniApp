package com.cityofstars.uniapp

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import com.cityofstars.uniapp.shared.PatValidationOutcome
import com.cityofstars.uniapp.shared.PatValidator
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GitHubPatSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun savedCredentialIsMaskedAndNeverBackfilledAndBlankCannotBeSubmitted() {
        val credentials = FakePatCredentials("abcd-1234-wxyz")
        var validations = 0
        showSettings(credentials) {
            validations++
            PatValidationOutcome.VALID
        }

        awaitText("GitHub token configured (abcd***wxyz)")
        assertTrue(editableText().isEmpty())
        saveButton().assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("  ")
        saveButton().assertIsNotEnabled()
        assertEquals(0, validations)
        assertEquals(0, credentials.writes)
    }

    @Test
    fun savedDraftClearsAndValidationFeedbackCoversAllRemoteOutcomes() {
        val credentials = FakePatCredentials()
        val results = ArrayDeque(listOf(
            PatValidationOutcome.VALID,
            PatValidationOutcome.INVALID,
            PatValidationOutcome.INDETERMINATE,
        ))
        showSettings(credentials) { results.removeFirst() }
        awaitText("GitHub token is not configured")

        for ((index, message) in listOf(
            "Token saved and validated",
            "Token saved. GitHub rejected it.",
            "Token saved. GitHub could not confirm whether it is valid.",
        ).withIndex()) {
            submit("abcd-test-${index}xyz")
            awaitText(message)
            awaitText("GitHub token configured (abcd***${index}xyz)")
            assertTrue(editableText().isEmpty())
        }
        assertEquals(3, credentials.writes)
        assertEquals(0, credentials.deletions)
    }

    @Test
    fun staleValidationLeavesLatestFeedbackAndNewDraftAlone() {
        val credentials = FakePatCredentials()
        val first = CompletableDeferred<PatValidationOutcome>()
        val second = CompletableDeferred<PatValidationOutcome>()
        showSettings(credentials) {
            if (credentials.savedPat == "old-test-token") first.await() else second.await()
        }

        submit("old-test-token")
        awaitText("GitHub token configured (old-***oken)")
        assertTrue(editableText().isEmpty())
        submit("abcd-test-wxyz")
        awaitText("GitHub token configured (abcd***wxyz)")
        compose.onNode(hasSetTextAction()).performTextReplacement("new unsaved draft")
        second.complete(PatValidationOutcome.VALID)
        awaitText("Token saved and validated")
        first.complete(PatValidationOutcome.INVALID)
        compose.waitForIdle()

        compose.onNodeWithText("Token saved. GitHub rejected it.").assertDoesNotExist()
        awaitText("Token saved and validated")
        assertTrue(editableText().isNotEmpty())
        assertEquals(2, credentials.writes)
    }

    @Test
    fun initialStatusFailureShowsUnavailableWithoutInventingAStoredState() {
        val credentials = withStatus(FakePatCredentials()) { throw IOException() }
        showSettings(credentials) { error("Unexpected validation") }

        awaitText("GitHub token status is unavailable")
        compose.onNodeWithText("GitHub token is not configured").assertDoesNotExist()
        compose.onNodeWithText("GitHub token configured", substring = true).assertDoesNotExist()
    }

    @Test
    fun postSaveStatusFailureShowsUnavailableAndStillValidatesTheSavedToken() {
        val storage = FakePatCredentials()
        val credentials = withStatus(storage) {
            if (storage.writes == 0) CredentialStatus.NotConfigured else throw IOException()
        }
        showSettings(credentials) { PatValidationOutcome.VALID }
        awaitText("GitHub token is not configured")

        submit("saved-status-test")
        awaitText("GitHub token status is unavailable")
        awaitText("Token saved and validated")
        compose.onNodeWithText("GitHub token is not configured").assertDoesNotExist()
        compose.onNodeWithText("GitHub token configured", substring = true).assertDoesNotExist()
        assertTrue(editableText().isEmpty())
        assertTrue(storage.savedPat == "saved-status-test")
    }

    @Test
    fun failedEarlySaveKeepsThePendingInitialStatusAndDraft() {
        val storage = FakePatCredentials("abcd-1234-wxyz", beforeWrite = { throw IOException() })
        val dispatcher = QueuedStatusDispatcher()
        showSettings(storage, dispatcher) { error("Unexpected validation") }
        val initial = takeStatusRead(dispatcher)

        submit("unsaved-test-token")
        awaitText("GitHub token storage is unavailable")
        initial.run()
        awaitText("GitHub token configured (abcd***wxyz)")
        compose.onNodeWithText("Token saved", substring = true).assertDoesNotExist()
        assertTrue(editableText().isNotEmpty())
        assertTrue(storage.savedPat == "abcd-1234-wxyz")
        assertEquals(0, storage.writes)
    }

    @Test
    fun lateInitialAndOlderSaveReadsCannotReplaceTheNewestMaskedStatus() {
        val reads = QueuedStatusDispatcher()
        val statuses = ArrayDeque(listOf("new-***oken", "old-***oken", "init***oken"))
        val credentials = withStatus(FakePatCredentials()) { CredentialStatus.Configured(statuses.removeFirst()) }
        showSettings(credentials, reads) { PatValidationOutcome.VALID }
        val initialRead = takeStatusRead(reads)

        submit("old-test-token")
        val olderSaveRead = takeStatusRead(reads)
        submit("new-test-token")
        val newerSaveRead = takeStatusRead(reads)
        newerSaveRead.run()
        val newestStatus = compose.onNodeWithText("GitHub token configured (new-***oken)")
        awaitText("Token saved and validated")
        newestStatus.assertIsDisplayed()

        olderSaveRead.run()
        newestStatus.assertIsDisplayed()
        compose.onNodeWithText("GitHub token configured (old-***oken)").assertDoesNotExist()
        initialRead.run()
        newestStatus.assertIsDisplayed()
        compose.onNodeWithText("GitHub token configured (init***oken)").assertDoesNotExist()
        assertTrue(statuses.isEmpty())
    }

    private fun showSettings(
        credentials: CredentialConfigService,
        statusDispatcher: CoroutineDispatcher = Dispatchers.IO,
        validator: PatValidator,
    ) {
        val flow = PatSaveFlow(credentials, validator)
        compose.runOnUiThread {
            compose.activity.setContent {
                UniAppTheme { Column { GitHubPatSettings(credentials, flow, statusDispatcher) } }
            }
        }
    }

    private fun withStatus(
        credentials: CredentialConfigService,
        readStatus: () -> CredentialStatus,
    ): CredentialConfigService = object : CredentialConfigService by credentials {
        override fun status(): CredentialStatus = readStatus()
    }

    private fun takeStatusRead(dispatcher: QueuedStatusDispatcher): Runnable {
        compose.waitUntil(5_000) { dispatcher.reads.isNotEmpty() }
        return checkNotNull(dispatcher.reads.poll())
    }

    private class QueuedStatusDispatcher : CoroutineDispatcher() {
        val reads = ConcurrentLinkedQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            reads.add(block)
        }
    }

    private fun submit(input: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(input)
        saveButton().performClick()
    }

    private fun editableText(): String = compose.onNode(hasSetTextAction())
        .fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun saveButton() = compose.onNodeWithText("Save and validate token")

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}

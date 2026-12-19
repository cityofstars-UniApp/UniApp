package com.cityofstars.uniapp

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.cityofstars.uniapp.shared.PatValidationOutcome
import com.cityofstars.uniapp.shared.PatValidator
import kotlinx.coroutines.CompletableDeferred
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

    private fun showSettings(credentials: FakePatCredentials, validator: PatValidator) {
        val flow = PatSaveFlow(credentials, validator)
        compose.runOnUiThread {
            compose.activity.setContent { UniAppTheme { GitHubPatSettings(credentials, flow) } }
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

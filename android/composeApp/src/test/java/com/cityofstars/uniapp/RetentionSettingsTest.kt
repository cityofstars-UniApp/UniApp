package com.cityofstars.uniapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RetentionSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun captureLinksToHostSettingsAndSavedDaysReachTrash() {
        awaitText("Pending: 0")
        compose.onNodeWithText("Capture").performClick()
        compose.onNodeWithText("Floating mode").assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        awaitText("7")
        compose.onNodeWithText("GitHub").performClick()
        compose.onNodeWithText("GitHub personal access token").assertExists()
        compose.onNodeWithText("Back").performClick()
        val retentionLabel = compose.activity.getString(R.string.retention_days)
        val field = compose.onNode(hasSetTextAction() and hasText(retentionLabel))
        field.performTextReplacement("30")
        compose.onNodeWithText("Save").performClick()
        awaitText("Retention days saved.")

        for (invalid in listOf("", "0", "366", "1.5")) {
            field.performTextReplacement(invalid)
            compose.onNodeWithText("Save").performClick()
            awaitText("Enter a whole number from 1 to 365.")
        }

        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Settings").performClick()
        awaitText("30")
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Records").performClick()
        awaitText("No pending sentences")
        compose.onNodeWithText("Select all").assertDoesNotExist()
        compose.onNodeWithText("Trash").performClick()
        awaitText("Items are permanently deleted after 30 days.")
        awaitText("Trash is empty")
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}

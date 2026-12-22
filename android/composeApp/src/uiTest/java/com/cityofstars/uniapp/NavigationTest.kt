package com.cityofstars.uniapp

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun sampleOpensFromHomeAndReturnsWithButton() {
        openSample()
        compose.onNodeWithText("Back").performClick()
        assertHome()
    }

    @Test
    fun captureOpensItsControlPageAndReturnsHome() {
        assertHome()
        compose.onNodeWithText("Capture").performClick()
        compose.onNodeWithText("Floating mode").assertIsDisplayed()
        compose.onNodeWithText("Accessibility service:", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Overlay permission:", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        assertHome()
    }

    @Test
    fun sampleReturnsWithSystemBack() {
        openSample()
        pressBack()
        assertHome()
    }

    @Test
    fun noAvailableEntriesShowsGuidanceWithoutActions() {
        compose.runOnUiThread {
            compose.activity.setContent { UniApp(emptyList()) }
        }
        compose.onNodeWithText("No apps available").assertIsDisplayed()
        compose.onNodeWithText("Register a sub-app to see it here.").assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    private fun openSample() {
        assertHome()
        compose.onNodeWithText("Sample").performClick()
        compose.onNodeWithText("Sample loaded").assertIsDisplayed()
    }

    private fun assertHome() {
        compose.onNodeWithText("My apps").assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Settings")).assertIsDisplayed()
        val cards = compose.onAllNodes(hasClickAction() and hasText("Available"))
        cards.assertCountEquals(3)
        cards[0].assertTextContains("Sample")
        cards[1].assertTextContains("Capture")
        cards[2].assertTextContains("SentenceVocab")
        compose.onAllNodesWithText("Sample").assertCountEquals(1)
        compose.onAllNodesWithText("Available").assertCountEquals(3)
    }
}

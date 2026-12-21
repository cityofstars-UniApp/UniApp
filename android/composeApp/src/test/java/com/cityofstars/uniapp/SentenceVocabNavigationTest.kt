package com.cityofstars.uniapp

import android.net.ConnectivityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class SentenceVocabNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensOfflineRetriesAndReturnsWithBothBackActions() {
        compose.runOnUiThread {
            val manager = compose.activity.getSystemService(ConnectivityManager::class.java)
            shadowOf(manager).setActiveNetworkInfo(null)
        }

        openOffline()
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("No network connection.").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("My apps").assertIsDisplayed()

        openOffline()
        pressBack()
        compose.onNodeWithText("My apps").assertIsDisplayed()
    }

    private fun openOffline() {
        compose.onNodeWithText("SentenceVocab").performClick()
        compose.onNodeWithText("No network connection.").assertIsDisplayed()
    }
}

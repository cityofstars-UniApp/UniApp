package com.cityofstars.uniapp.capture.records

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import com.cityofstars.uniapp.capture.push.PushService
import com.cityofstars.uniapp.shared.GistCreateError
import com.cityofstars.uniapp.shared.GistCreateResult
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecordScreensTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var database: RecordDatabase
    private lateinit var records: RecordRepository
    private val screenshots = TestScreenshots()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(app, RecordDatabase::class.java).build()
        records = RecordRepository(database, screenshots)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun pendingListMarksRecordsAndDismissesTheFullImageByTappingIt() {
        screenshots.preview = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        runBlocking { records.create(input("A pending sentence", 1)) }
        val push = PushService(records, { error("Unexpected create") }, { true })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, {}) }

        awaitText("A pending sentence")
        compose.onNodeWithText("Push").assertIsNotEnabled()
        compose.onNodeWithText("com.example.reader · ", substring = true).assertIsDisplayed()
        compose.onNodeWithText("View image").performClick()
        val imageDescription = "Full screenshot. Tap to close."
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription(imageDescription))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(imageDescription).performClick()
        compose.onNodeWithContentDescription(imageDescription).assertDoesNotExist()
        compose.onNodeWithText("Select all").performClick()
        awaitText("Marked: 1")
        compose.onNodeWithText("Push").assertIsEnabled()
        compose.onNodeWithText("Clear all").performClick()
        awaitText("Marked: 0")
        compose.onNodeWithText("Push").assertIsNotEnabled()
    }

    @Test
    fun rowCheckboxPersistsOnlyThatRecordAndRowTapPassesItsId() {
        val record = runBlocking {
            records.create(input("Another pending sentence", 1))
            records.create(input("Selected sentence", 2))
        }
        var openedId: String? = null
        val push = PushService(records, { error("Unexpected create") }, { true })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, { openedId = it }) }
        awaitText("Selected sentence")

        val checkbox = compose.onNodeWithContentDescription("Mark Selected sentence for push")
        checkbox.performClick()
        awaitText("Marked: 1")
        assertEquals(listOf(record.id), runBlocking { records.listMarkedForPush().map { it.id } })
        checkbox.performClick()
        awaitText("Marked: 0")
        assertEquals(emptyList<Record>(), runBlocking { records.listMarkedForPush() })

        compose.onNodeWithText("Selected sentence").performClick()
        compose.runOnIdle { assertEquals(record.id, openedId) }
    }

    @Test
    fun pushStaysEnabledOfflineAndWithoutCredentialsAndShowsActionableFeedback() {
        runBlocking {
            val record = records.create(input("Ready to push", 1))
            records.markForPush(record.id, true)
        }
        var online = false
        var error = GistCreateError.NO_CREDENTIALS
        var requests = 0
        val push = PushService(records, {
            requests++
            GistCreateResult.Failed(error)
        }, { online })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, {}) }
        awaitText("Marked: 1")
        val button = compose.onNodeWithText("Push")
        button.assertIsEnabled().performClick()
        awaitText("Could not reach GitHub. Check your connection and try again.")
        compose.runOnIdle {
            assertEquals(0, requests)
            online = true
        }
        val messages = mapOf(
            GistCreateError.NO_CREDENTIALS to "Add or update a GitHub token with Gist permission in Settings, then try again.",
            GistCreateError.RATE_LIMIT to "GitHub rate limit reached. Wait a while and try again.",
            GistCreateError.UNKNOWN to "Could not create a Gist. Try again.",
        )
        messages.entries.forEachIndexed { index, (failure, message) ->
            compose.runOnIdle { error = failure }
            button.assertIsEnabled().performClick()
            awaitText(message)
            compose.runOnIdle { assertEquals(index + 1, requests) }
        }
        assertEquals(1, runBlocking { records.listMarkedForPush().size })
    }

    @Test
    fun pushDisablesActionsThroughFlowUpdatesAndShowsTheFirstCleanupFailure() {
        val second = runBlocking {
            records.create(input("First sentence", 1))
            records.create(input("Second sentence", 2)).also { records.setAllMarked(true) }
        }
        val createResult = CompletableDeferred<GistCreateResult>()
        val finishDelete = CompletableDeferred<Unit>()
        val store = object : RecordStore by records {
            override suspend fun deleteAfterPush(id: String) {
                if (id == second.id) {
                    finishDelete.await()
                    throw RecordException(RecordErrorCode.E1004)
                }
                records.deleteAfterPush(id)
            }
        }
        val push = PushService(store, { createResult.await() }, { true })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, {}) }
        awaitText("Marked: 2")
        compose.onNodeWithText("Push").performClick()
        compose.onNodeWithText("Trash").assertIsNotEnabled()
        createResult.complete(GistCreateResult.Created)
        awaitText("Marked: 1")
        compose.onNodeWithText("First sentence").assertDoesNotExist()
        val buttons = listOf("Second sentence", "View image", "Clear all", "Trash", "Push")
        val checkbox = compose.onNodeWithContentDescription("Mark Second sentence for push")
        buttons.forEach { compose.onNodeWithText(it).assertIsNotEnabled() }
        checkbox.assertIsNotEnabled()
        finishDelete.complete(Unit)
        awaitText("Gist created, but some local records could not be removed. Retrying can send them again.")
        buttons.forEach { compose.onNodeWithText(it).assertIsEnabled() }
        checkbox.assertIsEnabled()
    }

    @Test
    fun successfulPushReportsCountAndRemovesRecords() {
        runBlocking {
            records.create(input("First sentence", 1))
            records.create(input("Second sentence", 2))
            records.setAllMarked(true)
        }
        val push = PushService(records, { GistCreateResult.Created }, { true })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, {}) }
        awaitText("Marked: 2")
        compose.onNodeWithText("Push").performClick()
        awaitText("Pushed 2 sentences.")
        awaitText("No pending sentences")
        compose.onNodeWithText("Push").assertDoesNotExist()
    }

    @Test
    fun emptySnapshotAfterTheDisplayedListChangesDoesNotShowFeedback() {
        runBlocking {
            records.create(input("Displayed sentence", 1))
            records.setAllMarked(true)
        }
        val store = object : RecordStore by records {
            override suspend fun listMarkedForPush(): List<Record> = emptyList()
        }
        val push = PushService(store, { error("Unexpected create") }, { true })
        compose.setContent { RecordsScreen(records, screenshots, push, {}, {}, {}) }
        awaitText("Marked: 1")
        compose.onNodeWithText("Push").performClick().assertIsEnabled()
        compose.onNodeWithText("Displayed sentence").assertIsDisplayed()
        compose.onNodeWithText("Pushed", substring = true).assertDoesNotExist()
        compose.onNodeWithText("try again", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun detailCopiesPersistedTextDiscardsDraftOnBackAndTrashesWithoutConfirmation() {
        val record = runBlocking { records.create(input("Persisted sentence", 1)) }
        var open by mutableStateOf(true)
        compose.setContent {
            if (open) RecordDetailScreen(record.id, records, screenshots) { open = false }
            else Text("Returned to list")
        }
        awaitText("Copy")
        compose.onNode(hasSetTextAction()).performTextReplacement("Unsaved sentence")
        compose.onNodeWithText("Copy").performClick()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        assertEquals("Persisted sentence", clipboard.primaryClip?.getItemAt(0)?.text)
        awaitText("Sentence copied")
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Record details").assertDoesNotExist()
        assertEquals("Persisted sentence", runBlocking { records.listPending().single().sentence })

        compose.runOnIdle { open = true }
        awaitText("Delete")
        compose.onNodeWithText("Mark for push").performClick()
        compose.waitUntil(5_000) { runBlocking { records.listMarkedForPush().isNotEmpty() } }
        compose.onNodeWithText("Delete").performClick()
        awaitText("Returned to list")
        assertEquals(record.id, runBlocking { records.listTrash().single().id })
        assertEquals(false, runBlocking { records.listTrash().single().markedForPush })
    }

    @Test
    fun detailKeepsBlankEditOpenAndReturnsAfterSuccessfulSave() {
        val record = runBlocking { records.create(input("Original sentence", 1)) }
        var open by mutableStateOf(true)
        compose.setContent {
            if (open) RecordDetailScreen(record.id, records, screenshots) { open = false }
            else Text("Returned to list")
        }
        awaitText("Save")
        compose.onNode(hasSetTextAction()).performTextReplacement(" ")
        compose.onNodeWithText("Save").performClick()
        awaitText("The sentence cannot be blank.")
        compose.onNodeWithText("Record details").assertIsDisplayed()
        assertEquals("Original sentence", runBlocking { records.listPending().single().sentence })
        compose.onNode(hasSetTextAction()).performTextReplacement("Updated sentence")
        compose.onNodeWithText("Save").performClick()
        awaitText("Returned to list")
        assertEquals("Updated sentence", runBlocking { records.listPending().single().sentence })
    }

    @Test
    fun detailRejectsTrashedIds() {
        val record = runBlocking {
            records.create(input("Trashed sentence", 1)).also { records.trash(it.id) }
        }
        assertCannotOpen(record.id)
    }

    @Test
    fun detailRejectsMissingIds() {
        assertCannotOpen("missing")
    }

    private fun assertCannotOpen(id: String) {
        var open by mutableStateOf(true)
        compose.setContent {
            if (open) RecordDetailScreen(id, records, screenshots) { open = false }
            else Text("Returned to list")
        }
        awaitText("Returned to list")
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun detailRetainsTheDraftWhenSavingFails() {
        val record = runBlocking { records.create(input("Persisted sentence", 1)) }
        val failing = object : RecordDao by database.dao() {
            override suspend fun updateSentence(id: String, text: String): Int =
                throw IOException("injected update failure")
        }
        val repository = RecordRepository(database, screenshots, dao = failing)
        compose.setContent { RecordDetailScreen(record.id, repository, screenshots) { error("Left detail") } }
        awaitText("Save")
        compose.onNode(hasSetTextAction()).performTextReplacement("Edited sentence")
        compose.onNodeWithText("Save").performClick()
        awaitText("Could not access records. Try again.")
        compose.onNodeWithText("Edited sentence").assertIsDisplayed()
        assertEquals("Persisted sentence", runBlocking { records.listPending().single().sentence })
    }

    @Test
    fun trashRestoresDirectlyAndConfirmsPermanentDeletionAndClear() {
        runBlocking {
            for (sentence in listOf("Restore me", "Delete me")) {
                records.trash(records.create(input(sentence, 1)).id)
            }
        }
        val retention = flowOf(12)
        compose.setContent { TrashScreen(records, retention, {}) }

        awaitText("Items are permanently deleted after 12 days.")
        awaitText("Restore me")
        compose.onAllNodesWithText("Previous state: Pending · Deleted ", substring = true)
            .assertCountEquals(2)
        compose.onAllNodesWithText("Restore").onFirst().performClick()
        compose.waitUntil(5_000) { runBlocking { records.listPending().size == 1 } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Delete permanently").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Delete permanently").performClick()
        awaitText("Permanently delete this record and its screenshot?")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, runBlocking { records.listTrash().size })
        compose.onNodeWithText("Delete permanently").performClick()
        compose.onNodeWithText("Delete").performClick()
        awaitText("Trash is empty")
        compose.onNodeWithText("Clear Trash").assertIsNotEnabled()

        runBlocking { records.trash(records.listPending().single().id) }
        awaitText("Restore")
        compose.onNodeWithText("Clear Trash").performClick()
        awaitText("Permanently delete all items and screenshots in Trash?")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, runBlocking { records.listTrash().size })
        compose.onNodeWithText("Clear Trash").performClick()
        compose.onNodeWithText("Clear").performClick()
        awaitText("Trash is empty")
        compose.onNodeWithText("Clear Trash").assertIsNotEnabled()
    }

    @Test
    fun enteringTrashPurgesRecordsAtTheConfiguredBoundary() {
        var now = 86_400_000L
        val repository = RecordRepository(database, screenshots, clock = { now })
        val expired = runBlocking {
            repository.create(input("Expired sentence", 1)).also { repository.trash(it.id) }
        }
        now += 86_400_000L
        val retention = flowOf(1)
        compose.setContent { TrashScreen(repository, retention, {}) }

        awaitText("Items are permanently deleted after 1 day.")
        awaitText("Trash is empty")
        assertEquals(emptyList<Record>(), runBlocking { repository.listTrash() })
        assertEquals(false, expired.screenshotPath in screenshots.paths)
        compose.onNodeWithText("Expired sentence").assertDoesNotExist()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}

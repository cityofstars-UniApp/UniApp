package com.cityofstars.uniapp

import android.app.Application
import android.app.Instrumentation
import android.database.sqlite.SQLiteDatabase
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CaptureStartupTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val database get() = app.getDatabasePath("capture-records.db")

    @Test
    fun startupPurgesExpiredTrashUsingSavedRetentionAndRemovesOrphans() {
        val seedJob = SupervisorJob()
        val seedScope = CoroutineScope(seedJob + Dispatchers.IO)
        runBlocking {
            try {
                assertTrue(HostSettings(app, seedScope).saveRetentionDays("2"))
            } finally {
                seedJob.cancelAndJoin()
            }
        }
        val now = System.currentTimeMillis()
        seedRecords(
            Row("expired", "Trashed three days ago", trashedAt = now - 3 * DAY),
            Row("retained", "Trashed yesterday", trashedAt = now - DAY),
            Row("pending", "Still pending"),
        )
        val orphan = screenshot("orphan").apply { writeText("orphan without a row") }
        val expired = screenshot("expired")
        assertTrue(expired.isFile)
        assertTrue(orphan.isFile)

        startUniApp()

        compose.waitUntil(5_000) { !expired.exists() && !orphan.exists() }
        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val ids = db.rawQuery("SELECT id FROM records ORDER BY id", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            assertEquals(listOf("pending", "retained"), ids)
        }
        assertTrue(screenshot("pending").isFile)
        assertTrue(screenshot("retained").isFile)
    }

    @Test
    fun homeShowsPositivePendingCountAndCaptureRecordsOpensTheTappedDetail() {
        seedRecords(
            Row("first", "First pending sentence"),
            Row("second", "Second pending sentence"),
            Row("trashed", "Trashed sentence", trashedAt = System.currentTimeMillis()),
        )
        val orphan = screenshot("startup-orphan").apply { writeText("startup marker") }
        val assembly = startUniApp().assembly
        val activity = compose.runOnUiThread { Robolectric.buildActivity(ComponentActivity::class.java).setup() }
        try {
            compose.runOnUiThread {
                activity.get().setContent { UniApp(assembly.apps, assembly.installHostRoutes) }
            }
            awaitText("Pending: 2")
            compose.onNodeWithText("Capture").performClick()
            compose.onNodeWithText("Floating mode").assertIsDisplayed()
            awaitText("Pending: 2")
            compose.onNodeWithText("Records").performClick()
            awaitText("Second pending sentence")
            compose.onNodeWithText("Trashed sentence").assertDoesNotExist()
            compose.onNodeWithText("Second pending sentence").performClick()
            awaitText("Record details")
            awaitText("Second pending sentence")
            compose.onNodeWithText("Source: Example Reader (com.example.reader)").assertIsDisplayed()
            compose.onNodeWithText("First pending sentence").assertDoesNotExist()
            compose.onNodeWithText("Back").performClick()
            awaitText("First pending sentence")
            compose.waitUntil(5_000) { !orphan.exists() }
        } finally {
            compose.runOnUiThread { activity.pause().stop().destroy() }
        }
    }

    private fun startUniApp(): UniAppApplication = compose.runOnUiThread {
        (Instrumentation.newApplication(UniAppApplication::class.java, app.baseContext) as UniAppApplication)
            .also(UniAppApplication::onCreate)
    }

    private fun seedRecords(vararg rows: Row) {
        check(database.parentFile?.mkdirs() == true || database.parentFile?.isDirectory == true)
        val screenshotDirectory = File(app.filesDir, "screenshots")
        check(screenshotDirectory.mkdirs() || screenshotDirectory.isDirectory)
        // Seed the on-disk format before the production Application creates its Room instance.
        SQLiteDatabase.openOrCreateDatabase(database, null).use { db ->
            db.execSQL(
                """
                CREATE TABLE records (
                    id TEXT NOT NULL PRIMARY KEY,
                    sentence TEXT NOT NULL,
                    sourcePackage TEXT NOT NULL,
                    sourceLabel TEXT NOT NULL,
                    contextText TEXT,
                    screenshotPath TEXT NOT NULL,
                    capturedAt INTEGER NOT NULL,
                    markedForPush INTEGER NOT NULL,
                    trashedAt INTEGER
                )
                """.trimIndent(),
            )
            db.version = 1
            rows.forEachIndexed { index, row ->
                db.execSQL(
                    """
                    INSERT INTO records
                    (id, sentence, sourcePackage, sourceLabel, contextText, screenshotPath, capturedAt, markedForPush, trashedAt)
                    VALUES (?, ?, ?, ?, NULL, ?, ?, 0, ?)
                    """.trimIndent(),
                    arrayOf<Any?>(row.id, row.sentence, "com.example.reader", "Example Reader",
                        "screenshots/${row.id}.png", index.toLong(), row.trashedAt),
                )
                screenshot(row.id).writeText("fixture crop")
            }
        }
    }

    private fun screenshot(id: String) = File(app.filesDir, "screenshots/$id.png")

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private data class Row(val id: String, val sentence: String, val trashedAt: Long? = null)

    private companion object { const val DAY = 86_400_000L }
}

package com.cityofstars.uniapp.capture.records

import android.graphics.Bitmap
import androidx.room.Room
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecordRepositoryTest {
    private lateinit var database: RecordDatabase
    private val screenshots = TestScreenshots()
    private var now = 10 * DAY
    private lateinit var records: RecordRepository

    @Before
    fun openDatabase() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RecordDatabase::class.java).build()
        records = RecordRepository(database, screenshots, { now })
    }

    @After
    fun closeDatabase() = database.close()

    @Test
    fun createPersistsMetadataAndPendingDefaults() = runBlocking {
        val record = records.create(input("A sentence", 42))
        assertEquals("A sentence", record.sentence)
        assertEquals("com.example.reader", record.sourcePackage)
        assertEquals("", record.sourceLabel)
        assertEquals("Context supplied by capture", record.contextText)
        assertEquals(42L, record.capturedAt)
        assertFalse(record.markedForPush)
        assertNull(record.trashedAt)
        assertEquals("screenshots/${record.id}.png", record.screenshotPath)
        assertEquals(listOf(record), records.listPending())
        assertEquals(setOf(record.screenshotPath), screenshots.paths)
    }

    @Test
    fun pendingCountExcludesTrashAndIncludesRestoredRecords() = runBlocking {
        assertEquals(0, records.pendingCount.first())
        val record = records.create(input("First sentence", 1))
        records.create(input("Second sentence", 2))
        assertEquals(2, records.pendingCount.first())
        records.trash(record.id)
        assertEquals(1, records.pendingCount.first())
        records.restore(record.id)
        assertEquals(2, records.pendingCount.first())
    }

    @Test
    fun blankSentenceAndStorageFailureLeaveNoRows() = runBlocking {
        assertCode(RecordErrorCode.E1006) { records.create(input("  ", 1)) }
        assertTrue(screenshots.paths.isEmpty())
        screenshots.failSave = true
        assertCode(RecordErrorCode.E1004) { records.create(input("A sentence", 1)) }
        assertTrue(screenshots.paths.isEmpty())
        assertTrue(records.listPending().isEmpty())
    }

    @Test
    fun insertFailureRollsBackTheRowAndRemovesItsScreenshot() = runBlocking {
        val realDao = database.dao()
        val failing = object : RecordDao by realDao {
            override suspend fun insert(record: RecordEntity) {
                realDao.insert(record)
                throw IOException("injected after insert")
            }
        }
        val repository = RecordRepository(database, screenshots, { now }, failing)
        assertCode(RecordErrorCode.E1004) { repository.create(input("A sentence", 1)) }
        assertTrue(records.listPending().isEmpty())
        assertTrue(screenshots.paths.isEmpty())
    }

    @Test
    fun ordersPendingTrashAndMarkedQueriesAndBulkMarksOnlyPending() = runBlocking {
        val oldest = records.create(input("oldest", 1))
        val middle = records.create(input("middle", 2))
        val newest = records.create(input("newest", 3))
        assertEquals(listOf(newest.id, middle.id, oldest.id), records.listPending().map { it.id })

        records.setAllMarked(true)
        assertEquals(listOf(oldest.id, middle.id, newest.id), records.listMarkedForPush().map { it.id })
        records.trash(middle.id)
        now++
        records.trash(oldest.id)
        records.setAllMarked(true)
        val trash = records.listTrash()
        assertEquals(listOf(oldest.id, middle.id), trash.map { it.id })
        assertTrue(trash.none { it.markedForPush })
        assertEquals(newest.id, records.listMarkedForPush().single().id)
        records.setAllMarked(false)
        assertTrue(records.listMarkedForPush().isEmpty())
    }

    @Test
    fun updateTrashAndRestoreRespectPendingStateAndIdempotence() = runBlocking {
        val record = records.create(input("original", 2))
        val id = record.id
        assertCode(RecordErrorCode.E1006) { records.updateSentence(id, " ") }
        records.updateSentence(id, "edited")
        records.markForPush(id, true)
        records.restore(id)
        assertTrue(records.listPending().single().markedForPush)
        records.trash(id)
        val deletionTime = now
        now++
        records.trash(id)

        assertEquals(record.copy(sentence = "edited", trashedAt = deletionTime), records.listTrash().single())
        assertCode(RecordErrorCode.E1006) { records.updateSentence(id, "illegal") }
        assertCode(RecordErrorCode.E1006) { records.markForPush(id, true) }
        assertCode(RecordErrorCode.E1006) { records.trash("missing") }
        assertCode(RecordErrorCode.E1006) { records.restore("missing") }
        assertCode(RecordErrorCode.E1006) { records.updateSentence("missing", "missing") }
        assertCode(RecordErrorCode.E1006) { records.markForPush("missing", true) }

        records.restore(id)
        records.restore(id)
        assertEquals(record.copy(sentence = "edited"), records.listPending().single())
        assertEquals(setOf(record.screenshotPath), screenshots.paths)
    }

    @Test
    fun expiryIsInclusiveAndClearTrashIsIdempotent() = runBlocking {
        val expired = records.create(input("at boundary", 1))
        records.trash(expired.id)
        now++
        val retained = records.create(input("inside boundary", 2))
        records.trash(retained.id)
        val pending = records.create(input("pending", 3))
        now += 7 * DAY - 1

        records.purgeExpired(7)
        assertEquals(listOf(retained.id), records.listTrash().map { it.id })
        assertEquals(setOf(retained.screenshotPath, pending.screenshotPath), screenshots.paths)
        records.clearTrash()
        records.clearTrash()
        assertTrue(records.listTrash().isEmpty())
        assertEquals(listOf(pending), records.listPending())
        assertEquals(setOf(pending.screenshotPath), screenshots.paths)
    }

    @Test
    fun deleteAfterPushIgnoresMarkAndRetriesFileFailureThroughOrphanCleanup() = runBlocking {
        val unmarked = records.create(input("unmarked", 1))
        val trashed = records.create(input("trashed", 2))
        val pending = records.create(input("retain", 3))
        records.trash(trashed.id)

        screenshots.failDelete = true
        records.deleteAfterPush(unmarked.id)
        records.deleteAfterPush(unmarked.id)
        assertEquals(listOf(pending), records.listPending())
        assertTrue(unmarked.screenshotPath in screenshots.paths)

        screenshots.failDelete = false
        screenshots.paths += "screenshots/orphan.png"
        records.cleanupOrphanScreenshots()
        assertEquals(setOf(trashed.screenshotPath, pending.screenshotPath), screenshots.paths)
        records.deleteAfterPush(trashed.id)
        assertTrue(records.listTrash().isEmpty())
        assertEquals(setOf(pending.screenshotPath), screenshots.paths)
    }

    @Test
    fun databaseDeleteFailureReturnsE1004AndRetainsTheScreenshot() = runBlocking {
        val record = records.create(input("keep on failure", 1))
        val realDao = database.dao()
        val failing = object : RecordDao by realDao {
            override suspend fun delete(id: String) {
                realDao.delete(id)
                throw IOException("injected after delete")
            }
        }
        val repository = RecordRepository(database, screenshots, { now }, failing)
        assertCode(RecordErrorCode.E1004) { repository.deleteAfterPush(record.id) }
        assertEquals(listOf(record), records.listPending())
        assertEquals(setOf(record.screenshotPath), screenshots.paths)
    }

    @Test
    fun permanentDeleteRejectsPendingRecordsAndRemovesTrashedFiles() = runBlocking {
        val pending = records.create(input("pending", 1))
        assertCode(RecordErrorCode.E1006) { records.deletePermanently(pending.id) }
        records.trash(pending.id)
        records.deletePermanently(pending.id)
        assertTrue(records.listTrash().isEmpty())
        assertTrue(screenshots.paths.isEmpty())
    }

    private suspend fun assertCode(code: RecordErrorCode, block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected $code, got $failure", failure is RecordException)
        assertEquals(code, (failure as RecordException).code)
    }

    private companion object { const val DAY = 86_400_000L }
}

internal fun input(sentence: String, time: Long) = NewRecord(
    sentence, "com.example.reader", "", "Context supplied by capture",
    FrameImage("full.png", 100, 80), CropBounds(3, 4, 20, 30), time,
)

internal class TestScreenshots : ScreenshotStore {
    val paths = mutableSetOf<String>()
    var failSave = false
    var failDelete = false
    var preview: Bitmap? = null

    override fun save(id: String, frame: FrameImage, bounds: CropBounds): String {
        if (failSave) throw IOException("injected screenshot save failure")
        return "screenshots/$id.png".also { paths.add(it) }
    }

    override fun delete(path: String) {
        if (failDelete) throw IOException("injected screenshot delete failure")
        paths.remove(path)
    }

    override fun listPaths() = paths.toList()
    override fun load(path: String) = preview
}

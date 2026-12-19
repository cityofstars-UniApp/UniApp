package com.cityofstars.uniapp.capture.push

import com.cityofstars.uniapp.capture.records.NewRecord
import com.cityofstars.uniapp.capture.records.Record
import com.cityofstars.uniapp.capture.records.RecordErrorCode
import com.cityofstars.uniapp.capture.records.RecordException
import com.cityofstars.uniapp.capture.records.RecordStore
import com.cityofstars.uniapp.shared.GistCreateError
import com.cityofstars.uniapp.shared.GistCreateResult
import com.cityofstars.uniapp.shared.GistCreateService
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PushServiceTest {
    @Test
    fun payloadUsesLocalTimeAndOnlySchemaFields() {
        val oldZone = TimeZone.getDefault()
        val oldLocale = Locale.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val time = Instant.parse("2026-01-02T03:04:05.678Z").toEpochMilli()
            val rows = listOf(row("a", 1, "Reader"), row("b", 1, "  "), row("c", 20, ""))
            val request = buildGistRequest(rows, time, 7)
            val (filename, content) = request.files.entries.single()
            assertEquals("svcap-20260101-190405-0007.json", filename)
            assertTrue(buildGistRequest(rows, time, 0).files.keys.single().endsWith("-0000.json"))
            assertTrue(buildGistRequest(rows, time, 9999).files.keys.single().endsWith("-9999.json"))
            val json = JSONObject(content)
            assertEquals(setOf("schema", "pushedAt", "items"), json.keySet())
            assertEquals(1, json.getInt("schema"))
            assertEquals(time, json.getLong("pushedAt"))
            val items = json.getJSONArray("items")
            rows.forEachIndexed { index, record ->
                val item = items.getJSONObject(index)
                val required = setOf("sentence", "sourcePackage", "capturedAt")
                assertEquals(if (index == 0) required + "sourceLabel" else required, item.keySet())
                assertEquals(record.sentence, item.getString("sentence"))
                assertEquals(record.sourcePackage, item.getString("sourcePackage"))
                assertEquals(record.capturedAt, item.getLong("capturedAt"))
            }
            assertEquals("Reader", items.getJSONObject(0).getString("sourceLabel"))
        } finally {
            Locale.setDefault(oldLocale)
            TimeZone.setDefault(oldZone)
        }
    }

    @Test
    fun emptyBatchSkipsNetworkCheckAndCreate() = runTest {
        val store = PushTestStore(mutableListOf(row("unmarked").copy(markedForPush = false)))
        val service = PushService(store, { error("Unexpected create") }, { error("Unexpected preflight") })
        assertTrue(service.pushAll().isEmpty())
        assertEquals(1, store.snapshotReads)
        assertFalse(service.pushing.value)
    }

    @Test
    fun snapshotReadFailurePropagatesAndAllowsRetry() = runTest {
        val record = row("a")
        val store = PushTestStore(mutableListOf(record))
        val failure = RecordException(RecordErrorCode.E1004)
        var reads = 0
        var creates = 0
        val failingStore = object : RecordStore by store {
            override suspend fun listMarkedForPush(): List<Record> {
                if (++reads == 1) throw failure
                return store.listMarkedForPush()
            }
        }
        val service = PushService(failingStore, {
            creates++
            GistCreateResult.Created
        }, { true })

        assertSame(failure, runCatching { service.pushAll() }.exceptionOrNull())
        assertFalse(service.pushing.value)
        assertEquals(0, creates)
        assertTrue(store.deleteAttempts.isEmpty())
        assertEquals(listOf(record), store.rows)

        assertEquals(listOf(PushResult(record.id)), service.pushAll())
        assertEquals(2, reads)
        assertEquals(1, creates)
        assertEquals(listOf(record.id), store.deleteAttempts)
        assertFalse(service.pushing.value)
    }

    @Test
    fun snapshotStaysFixedThroughConcurrentChangesAndReentry() = runTest {
        val a = row("a", 1)
        val b = row("b", 1)
        val c = row("c", 3)
        val store = PushTestStore(mutableListOf(c, row("trash").copy(trashedAt = 1), b, a))
        val entered = CompletableDeferred<Unit>()
        val created = CompletableDeferred<GistCreateResult>()
        var calls = 0
        val service = PushService(store, { request ->
            calls++
            assertFalse(request.public)
            assertEquals("SentenceVocab capture batch", request.description)
            val items = JSONObject(request.files.values.single()).getJSONArray("items")
            assertEquals(listOf(a, b, c).map { it.sentence }, (0 until items.length()).map {
                items.getJSONObject(it).getString("sentence")
            })
            entered.complete(Unit)
            created.await()
        }, { true })
        val first = async { service.pushAll() }
        entered.await()
        assertTrue(service.pushing.value)
        assertTrue(store.deleteAttempts.isEmpty())
        store.markForPush(a.id, false)
        store.trash(b.id)
        store.rows.add(row("late", 0))
        assertTrue(service.pushAll().isEmpty())
        created.complete(GistCreateResult.Created)
        assertEquals(listOf(PushResult("a"), PushResult("b"), PushResult("c")), first.await())
        assertEquals(listOf("a", "b", "c"), store.deleteAttempts)
        assertEquals(listOf("trash", "late"), store.rows.map { it.id })
        assertEquals(1, store.snapshotReads)
        assertEquals(1, calls)
    }

    @Test
    fun deleteFailureRetainsMarkedRowAndCleanupContinues() = runTest {
        val failed = row("b", 2)
        val store = PushTestStore(mutableListOf(row("a"), failed, row("c", 3)), failDelete = "b")
        var calls = 0
        val service = PushService(store, { calls++; GistCreateResult.Created }, { true })
        assertEquals(listOf(PushResult("a"), PushResult("b", PushError.E1004), PushResult("c")), service.pushAll())
        assertEquals(listOf("a", "b", "c"), store.deleteAttempts)
        assertEquals(listOf(failed), store.rows)
        assertEquals(1, calls)
    }

    @Test
    fun cancellationAfterCreatedStillFinishesSnapshotCleanup() = runTest {
        val store = PushTestStore(mutableListOf(row("a"), row("b")))
        val firstDelete = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val gatedStore = object : RecordStore by store {
            override suspend fun deleteAfterPush(id: String) {
                if (id == "a") {
                    firstDelete.complete(Unit)
                    finish.await()
                }
                store.deleteAfterPush(id)
            }
        }
        val service = PushService(gatedStore, { GistCreateResult.Created }, { true })
        val caller = launch { service.pushAll() }
        firstDelete.await()
        caller.cancel()
        assertTrue(service.pushing.value)
        assertTrue(service.pushAll().isEmpty())
        finish.complete(Unit)
        caller.cancelAndJoin()
        assertTrue(store.rows.isEmpty())
        assertFalse(service.pushing.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancellationBeforeCreatedPropagatesWithoutDeletingRecords() = runTest {
        val records = listOf(row("a"), row("b"))
        val store = PushTestStore(records.toMutableList())
        val creating = CompletableDeferred<Unit>()
        val confirmation = CompletableDeferred<GistCreateResult>()
        val cancellation = CompletableDeferred<CancellationException>()
        val service = PushService(store, {
            creating.complete(Unit)
            confirmation.await()
        }, { true })
        val caller = launch {
            try {
                service.pushAll()
            } catch (failure: CancellationException) {
                cancellation.complete(failure)
                throw failure
            }
        }

        creating.await()
        assertTrue(service.pushing.value)
        caller.cancel(CancellationException("Caller left before confirmation"))
        runCurrent()
        val completedBeforeConfirmation = caller.isCompleted
        confirmation.complete(GistCreateResult.Created)
        caller.join()

        assertTrue(completedBeforeConfirmation)
        assertTrue(cancellation.isCompleted)
        assertEquals("Caller left before confirmation", cancellation.await().message)
        assertTrue(store.deleteAttempts.isEmpty())
        assertEquals(records, store.rows)
        assertFalse(service.pushing.value)
    }

    @Test
    fun allCreateFailuresPreserveRowsAndOnlyRetryByExplicitInvocation() = runTest {
        val errors = mapOf(
            GistCreateError.NETWORK to PushError.E2001,
            GistCreateError.RATE_LIMIT to PushError.E2002,
            GistCreateError.NO_CREDENTIALS to PushError.E2003,
            GistCreateError.AUTH to PushError.E2003,
            GistCreateError.UNKNOWN to PushError.E2004,
        )
        val record = row("a")
        for ((transportError, pushError) in errors) {
            val store = PushTestStore(mutableListOf(record))
            var calls = 0
            val gist = GistCreateService {
                calls++
                if (calls == 1) GistCreateResult.Failed(transportError) else GistCreateResult.Created
            }
            val service = PushService(store, gist, { true })
            assertEquals(listOf(PushResult("a", pushError)), service.pushAll())
            assertEquals(1, calls)
            assertTrue(store.deleteAttempts.isEmpty())
            assertEquals(listOf(record), store.rows)
            assertEquals(listOf(PushResult("a")), service.pushAll())
            assertEquals(2, calls)
        }
    }

    @Test
    fun offlineBatchRetainsRecordsWithoutCallingCreate() = runTest {
        val record = row("a")
        val store = PushTestStore(mutableListOf(record))
        val service = PushService(store, { error("Unexpected create") }, { false })
        assertEquals(listOf(PushResult("a", PushError.E2001)), service.pushAll())
        assertEquals(listOf(record), store.rows)
        assertTrue(store.deleteAttempts.isEmpty())
    }

    @Test
    fun repeatedSentencesWithinAndAcrossBatchesAreAllSent() = runTest {
        val store = PushTestStore(mutableListOf(row("a"), row("b").copy(sentence = "a")))
        val sentences = mutableListOf<List<String>>()
        val service = PushService(store, { request ->
            val items = JSONObject(request.files.values.single()).getJSONArray("items")
            sentences.add((0 until items.length()).map { items.getJSONObject(it).getString("sentence") })
            GistCreateResult.Created
        }, { true })
        assertEquals(2, service.pushAll().count { it.success })
        store.rows.add(row("c").copy(sentence = "a"))
        assertEquals(listOf(PushResult("c")), service.pushAll())
        assertEquals(listOf(listOf("a", "a"), listOf("a")), sentences)
    }
}

internal fun row(id: String, time: Long = 1, label: String = "Reader") = Record(
    id, id, "com.example.reader", label, "private context", "screenshots/$id.png", time, markedForPush = true,
)

internal class PushTestStore(val rows: MutableList<Record>, private val failDelete: String? = null) : RecordStore {
    var snapshotReads = 0
        private set
    val deleteAttempts = mutableListOf<String>()

    override suspend fun listMarkedForPush(): List<Record> {
        snapshotReads++
        return rows.filter { it.markedForPush && it.trashedAt == null }
            .sortedWith(compareBy(Record::capturedAt, Record::id))
    }

    override suspend fun deleteAfterPush(id: String) {
        deleteAttempts.add(id)
        if (id == failDelete) throw RecordException(RecordErrorCode.E1004)
        rows.removeAll { it.id == id }
    }

    override suspend fun trash(id: String) {
        val index = rows.indexOfFirst { it.id == id }
        rows[index] = rows[index].copy(trashedAt = 5)
    }

    override suspend fun markForPush(id: String, marked: Boolean) {
        val index = rows.indexOfFirst { it.id == id }
        rows[index] = rows[index].copy(markedForPush = marked)
    }

    override suspend fun create(input: NewRecord): Record = error("Unexpected create")
    override suspend fun updateSentence(id: String, newText: String): Unit = error("Unexpected update")
    override suspend fun setAllMarked(marked: Boolean): Unit = error("Unexpected setAllMarked")
    override suspend fun restore(id: String): Unit = error("Unexpected restore")
    override suspend fun purgeExpired(retentionDays: Int): Unit = error("Unexpected purge")
    override suspend fun clearTrash(): Unit = error("Unexpected clear")
    override suspend fun listPending(): List<Record> = error("Unexpected pending query")
    override suspend fun listTrash(): List<Record> = error("Unexpected trash query")
    override suspend fun cleanupOrphanScreenshots(): Unit = error("Unexpected orphan cleanup")
}

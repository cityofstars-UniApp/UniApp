package com.cityofstars.uniapp.capture.records

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class RecordRepository(
    private val database: RecordDatabase,
    private val screenshots: ScreenshotStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val dao: RecordDao = database.dao(),
) : RecordStore {
    private val writes = Mutex()

    val pending = dao.observePending().map { rows -> rows.map(RecordEntity::toRecord) }
    val trash = dao.observeTrash().map { rows -> rows.map(RecordEntity::toRecord) }
    val pendingCount = dao.observePendingCount()

    fun pendingRecord(id: String) = dao.observePendingById(id).map { it?.toRecord() }

    override suspend fun create(input: NewRecord): Record = mutate {
        if (input.sentence.isBlank()) invalid()
        val id = UUID.randomUUID().toString()
        val path = screenshots.save(id, input.frameImage, input.cropBounds)
        val row = RecordEntity(
            id, input.sentence, input.sourcePackage, input.sourceLabel, input.contextText,
            path, input.capturedAt, markedForPush = false, trashedAt = null,
        )
        try {
            database.withTransaction { dao.insert(row) }
        } catch (failure: Exception) {
            deleteScreenshot(path)
            throw failure
        }
        row.toRecord()
    }

    override suspend fun updateSentence(id: String, newText: String) = mutate {
        if (newText.isBlank() || dao.updateSentence(id, newText) == 0) invalid()
    }

    override suspend fun markForPush(id: String, marked: Boolean) = mutate {
        if (dao.markForPush(id, marked) == 0) invalid()
    }

    override suspend fun setAllMarked(marked: Boolean) = mutate {
        database.withTransaction { dao.setAllMarked(marked) }
    }

    override suspend fun trash(id: String) = mutate {
        val row = dao.find(id) ?: invalid()
        if (row.trashedAt == null) dao.trash(id, clock())
    }

    override suspend fun restore(id: String) = mutate {
        val row = dao.find(id) ?: invalid()
        if (row.trashedAt != null) dao.restore(id)
    }

    override suspend fun purgeExpired(retentionDays: Int) = mutate {
        if (retentionDays !in 1..365) invalid()
        val cutoff = clock() - retentionDays * 86_400_000L
        val paths = database.withTransaction {
            dao.expiredPaths(cutoff).also { if (it.isNotEmpty()) dao.deleteExpired(cutoff) }
        }
        paths.forEach(::deleteScreenshot)
    }

    override suspend fun clearTrash() = mutate {
        val paths = database.withTransaction {
            dao.trashPaths().also { if (it.isNotEmpty()) dao.deleteTrash() }
        }
        paths.forEach(::deleteScreenshot)
    }

    override suspend fun listPending() = storage { dao.listPending().map(RecordEntity::toRecord) }

    override suspend fun listTrash() = storage { dao.listTrash().map(RecordEntity::toRecord) }

    override suspend fun listMarkedForPush() = storage { dao.listMarkedForPush().map(RecordEntity::toRecord) }

    override suspend fun deleteAfterPush(id: String) = deleteRecord(id, trashOnly = false)

    suspend fun deletePermanently(id: String) = deleteRecord(id, trashOnly = true)

    private suspend fun deleteRecord(id: String, trashOnly: Boolean) = mutate {
        val path = database.withTransaction {
            val row = dao.find(id) ?: return@withTransaction null
            if (trashOnly && row.trashedAt == null) invalid()
            dao.delete(id)
            row.screenshotPath
        }
        path?.let(::deleteScreenshot)
        Unit
    }

    override suspend fun cleanupOrphanScreenshots() = mutate {
        val referenced = dao.allScreenshotPaths().toSet()
        screenshots.listPaths().filterNot { it in referenced }.forEach(::deleteScreenshot)
    }

    private fun deleteScreenshot(path: String) {
        try {
            screenshots.delete(path)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            // Retry unreferenced files during startup cleanup.
        }
    }

    private suspend fun <T> mutate(operation: suspend () -> T): T = withContext(Dispatchers.IO) {
        writes.withLock {
            // Finish the file and database steps together even if the calling screen closes.
            withContext(NonCancellable) { storage(operation) }
        }
    }

    private suspend fun <T> storage(operation: suspend () -> T): T = try {
        operation()
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: RecordException) {
        throw failure
    } catch (failure: Exception) {
        throw RecordException(RecordErrorCode.E1004, failure)
    }

    private fun invalid(): Nothing = throw RecordException(RecordErrorCode.E1006)
}

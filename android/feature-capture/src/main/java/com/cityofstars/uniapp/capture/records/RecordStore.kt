package com.cityofstars.uniapp.capture.records

internal data class FrameImage(val path: String, val width: Int, val height: Int)

/** Half-open bounds in full-frame pixels. */
internal data class CropBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

internal data class NewRecord(
    val sentence: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val contextText: String?,
    val frameImage: FrameImage,
    val cropBounds: CropBounds,
    val capturedAt: Long,
)

internal data class Record(
    val id: String,
    val sentence: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val contextText: String?,
    val screenshotPath: String,
    val capturedAt: Long,
    val markedForPush: Boolean = false,
    val trashedAt: Long? = null,
)

internal enum class RecordErrorCode { E1004, E1006 }

internal class RecordException(val code: RecordErrorCode, cause: Exception? = null) :
    Exception(code.name, cause)

internal interface RecordStore {
    suspend fun create(input: NewRecord): Record
    suspend fun updateSentence(id: String, newText: String)
    suspend fun markForPush(id: String, marked: Boolean)
    suspend fun setAllMarked(marked: Boolean)
    suspend fun trash(id: String)
    suspend fun restore(id: String)
    suspend fun purgeExpired(retentionDays: Int)
    suspend fun clearTrash()
    suspend fun listPending(): List<Record>
    suspend fun listTrash(): List<Record>
    suspend fun listMarkedForPush(): List<Record>
    suspend fun deleteAfterPush(id: String)
    suspend fun cleanupOrphanScreenshots()
}

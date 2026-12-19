package com.cityofstars.uniapp.capture.records

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "records")
internal data class RecordEntity(
    @PrimaryKey val id: String,
    val sentence: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val contextText: String?,
    val screenshotPath: String,
    val capturedAt: Long,
    val markedForPush: Boolean,
    val trashedAt: Long?,
) {
    fun toRecord() = Record(
        id, sentence, sourcePackage, sourceLabel, contextText, screenshotPath,
        capturedAt, markedForPush, trashedAt,
    )
}

@Dao
internal interface RecordDao {
    @Insert
    suspend fun insert(record: RecordEntity)

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun find(id: String): RecordEntity?

    @Query("SELECT * FROM records WHERE id = :id AND trashedAt IS NULL")
    fun observePendingById(id: String): Flow<RecordEntity?>

    @Query("UPDATE records SET sentence = :text WHERE id = :id AND trashedAt IS NULL")
    suspend fun updateSentence(id: String, text: String): Int

    @Query("UPDATE records SET markedForPush = :marked WHERE id = :id AND trashedAt IS NULL")
    suspend fun markForPush(id: String, marked: Boolean): Int

    @Query("UPDATE records SET markedForPush = :marked WHERE trashedAt IS NULL")
    suspend fun setAllMarked(marked: Boolean)

    @Query("UPDATE records SET trashedAt = :now, markedForPush = 0 WHERE id = :id AND trashedAt IS NULL")
    suspend fun trash(id: String, now: Long)

    @Query("UPDATE records SET trashedAt = NULL WHERE id = :id AND trashedAt IS NOT NULL")
    suspend fun restore(id: String)

    @Query(PENDING)
    suspend fun listPending(): List<RecordEntity>

    @Query(PENDING)
    fun observePending(): Flow<List<RecordEntity>>

    @Query("SELECT COUNT(*) FROM records WHERE trashedAt IS NULL")
    fun observePendingCount(): Flow<Int>

    @Query(TRASH)
    suspend fun listTrash(): List<RecordEntity>

    @Query(TRASH)
    fun observeTrash(): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE trashedAt IS NULL AND markedForPush = 1 ORDER BY capturedAt ASC, id")
    suspend fun listMarkedForPush(): List<RecordEntity>

    @Query("SELECT screenshotPath FROM records WHERE trashedAt <= :cutoff")
    suspend fun expiredPaths(cutoff: Long): List<String>

    @Query("DELETE FROM records WHERE trashedAt <= :cutoff")
    suspend fun deleteExpired(cutoff: Long)

    @Query("SELECT screenshotPath FROM records WHERE trashedAt IS NOT NULL")
    suspend fun trashPaths(): List<String>

    @Query("DELETE FROM records WHERE trashedAt IS NOT NULL")
    suspend fun deleteTrash()

    @Query("DELETE FROM records WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT screenshotPath FROM records")
    suspend fun allScreenshotPaths(): List<String>
}

private const val PENDING = "SELECT * FROM records WHERE trashedAt IS NULL ORDER BY capturedAt DESC, id"
private const val TRASH = "SELECT * FROM records WHERE trashedAt IS NOT NULL ORDER BY trashedAt DESC, id"

@Database(entities = [RecordEntity::class], version = 1, exportSchema = false)
internal abstract class RecordDatabase : RoomDatabase() {
    abstract fun dao(): RecordDao
}

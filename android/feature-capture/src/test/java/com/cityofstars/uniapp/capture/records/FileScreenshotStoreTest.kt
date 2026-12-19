package com.cityofstars.uniapp.capture.records

import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FileScreenshotStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun privateCropUsesEightDpAndLeavesInputUntouched() = runBlocking {
        val directory = temporary.newFolder()
        val frame = File(directory, "full.png")
        val source = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(Color.RED)
            frame.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            source.recycle()
        }
        val original = frame.readBytes()
        val store = FileScreenshotStore(directory, density = 2f)
        val path = store.save("record", FrameImage(frame.path, 100, 80), CropBounds(3, 20, 20, 75))
        assertEquals("screenshots/record.png", path)
        val crop = checkNotNull(store.load(path))
        try {
            assertEquals(36, crop.width)
            assertEquals(76, crop.height)
            assertEquals(Color.RED, crop.getPixel(0, 0))
        } finally {
            crop.recycle()
        }
        val orphan = File(directory, "screenshots/orphan.png").apply { writeText("unused") }
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RecordDatabase::class.java).build()
        try {
            val records = RecordRepository(database, store)
            records.cleanupOrphanScreenshots()
            assertFalse(orphan.exists())
            assertTrue(store.listPaths().isEmpty())
            assertTrue(original.contentEquals(frame.readBytes()))
        } finally {
            database.close()
        }
    }

    @Test
    fun invalidDecodedFrameMapsToStorageErrorWithoutDeletingInput() = runBlocking {
        val directory = temporary.newFolder()
        val frame = File(directory, "full.png").apply { writeText("not a bitmap") }
        val store = FileScreenshotStore(directory, density = 1f)
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RecordDatabase::class.java).build()
        try {
            val records = RecordRepository(database, store)
            val input = input("sentence", 1).copy(frameImage = FrameImage(frame.path, 100, 80))
            val failure = runCatching { records.create(input) }.exceptionOrNull() as RecordException
            assertEquals(RecordErrorCode.E1004, failure.code)
            assertTrue(records.listPending().isEmpty())
            assertTrue(store.listPaths().isEmpty())
            assertTrue(frame.exists())
        } finally {
            database.close()
        }
    }
}

class CropBoundsTest {
    @Test
    fun rejectsEmptyInvertedAndOutOfFrameBounds() {
        assertNull(paddedCrop(CropBounds(20, 20, 20, 45), 100, 80, 8))
        assertNull(paddedCrop(CropBounds(21, 20, 20, 45), 100, 80, 8))
        assertNull(paddedCrop(CropBounds(1000, 0, 1001, 45), 100, 80, 8))
        assertEquals(CropBounds(0, 0, 100, 80), paddedCrop(CropBounds(2, 3, 98, 76), 100, 80, 8))
    }
}

package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TemporaryCaptureImagesTest {
    @get:Rule val cache = TemporaryFolder()

    @Test fun startupSweepsOldFramesAndLeavesNewFramesUntilTheOwnerRemovesThem() = runBlocking {
        val directory = cache.newFolder("capture-frames")
        val leftover = File(directory, "old.png").apply { writeText("old process") }
        val unrelated = cache.newFile("unrelated.txt")
        val images = TemporaryCaptureImages(cache.root, this)
        images.cleanAtStartup()
        val bitmap = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888)
        val frame = images.save(bitmap)
        coroutineContext[Job]?.children?.toList()?.joinAll()
        assertTrue(bitmap.isRecycled)
        assertFalse(leftover.exists())
        assertTrue(unrelated.exists())
        val file = File(frame.path)
        assertEquals(directory, file.parentFile)
        val decoded = file.readBytes().let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(20, decoded.width)
        assertEquals(12, decoded.height)
        decoded.recycle()
        images.remove(frame)
        coroutineContext[Job]?.children?.toList()?.joinAll()
        assertFalse(file.exists())
    }
}

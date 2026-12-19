package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    @Test fun cancellationAfterEncodingStartsDeletesPartialFileAndRecyclesBitmap() = runBlocking {
        val started = CompletableDeferred<File>()
        val finishEncoding = CountDownLatch(1)
        val directory = File(cache.root, "capture-frames")
        val images = TemporaryCaptureImages(cache.root, this) { _, output ->
            output.write(byteArrayOf(1, 2, 3))
            output.flush()
            started.complete(checkNotNull(directory.listFiles()).single())
            check(finishEncoding.await(5, TimeUnit.SECONDS))
            true
        }
        val bitmap = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888)
        val save = launch { images.save(bitmap) }
        try {
            val file = withTimeout(5_000) { started.await() }
            assertEquals(3L, file.length())
            save.cancelAndJoin()
            finishEncoding.countDown()
            coroutineContext[Job]?.children?.toList()?.joinAll()
            assertFalse(file.exists())
            assertTrue(bitmap.isRecycled)
        } finally {
            finishEncoding.countDown()
        }
    }

    @Test fun encodingFailureDeletesPartialFileAndRecyclesBitmap() = runBlocking {
        val directory = File(cache.root, "capture-frames")
        val images = TemporaryCaptureImages(cache.root, this) { _, output ->
            output.write(byteArrayOf(1, 2, 3))
            output.flush()
            assertEquals(3L, checkNotNull(directory.listFiles()).single().length())
            false
        }
        val bitmap = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888)
        val failure = runCatching { images.save(bitmap) }.exceptionOrNull()
        coroutineContext[Job]?.children?.toList()?.joinAll()
        assertTrue(failure is IOException)
        assertTrue(checkNotNull(directory.listFiles()).isEmpty())
        assertTrue(bitmap.isRecycled)
    }
}

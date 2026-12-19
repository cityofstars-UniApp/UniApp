package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.graphics.Color
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RegionOcrTest {
    @get:Rule val storage = TemporaryFolder()

    @Test fun recognizesOnlyTheRequestedCropAndMapsLocalBoxesToScreenPixels() = runBlocking {
        val image = frame()
        val ocr = RegionOcr { crop ->
            assertEquals(19, crop.width)
            assertEquals(17, crop.height)
            assertEquals(Color.RED, crop.getPixel(0, 0))
            assertEquals(Color.BLUE, crop.getPixel(18, 16))
            listOf(TextBlock("hello", CropBounds(2, 4, 11, 12)))
        }

        val result = ocr.recognize(image, CropBounds(7, 11, 26, 28))
        assertEquals(listOf(TextBlock("hello", CropBounds(9, 15, 18, 23))), result)
    }

    @Test fun invalidRegionsNeverReachRecognitionEvenWhenFrameMetadataDisagreesWithTheImage() = runBlocking {
        val image = frame()
        val ocr = RegionOcr { error("Invalid region reached recognition") }
        assertTrue(ocr.recognize(image, CropBounds(7, 11, 15, 28)).isEmpty())
        assertTrue(ocr.recognize(image, CropBounds(-1, 11, 26, 28)).isEmpty())
        assertTrue(ocr.recognize(image, CropBounds(7, 11, 41, 28)).isEmpty())
        assertTrue(ocr.recognize(image.copy(width = 50), CropBounds(7, 11, 41, 28)).isEmpty())
    }

    private fun frame(): FrameImage {
        val file = storage.newFile("frame.png")
        val bitmap = Bitmap.createBitmap(40, 32, Bitmap.Config.ARGB_8888)
        try {
            bitmap.setPixel(7, 11, Color.RED)
            bitmap.setPixel(25, 27, Color.BLUE)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        return FrameImage(file.path, 40, 32)
    }
}

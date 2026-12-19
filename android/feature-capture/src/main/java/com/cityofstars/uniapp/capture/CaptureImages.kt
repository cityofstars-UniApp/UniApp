package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resumeWithException

internal interface CaptureImages {
    // The store takes ownership of the bitmap, including when the request is cancelled.
    suspend fun save(bitmap: Bitmap): FrameImage
    fun remove(image: FrameImage)
}

internal class TemporaryCaptureImages(
    cacheDir: File,
    private val scope: CoroutineScope,
    private val encode: (Bitmap, OutputStream) -> Boolean = { bitmap, output ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
    },
) : CaptureImages {
    private val directory = File(cacheDir, "capture-frames")
    private val lock = Any()
    private var swept = false

    fun cleanAtStartup() {
        scope.launch(Dispatchers.IO) { sweepOnce() }
    }

    private fun sweepOnce() = synchronized(lock) {
        if (!swept) {
            directory.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
            swept = true
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun save(bitmap: Bitmap): FrameImage = suspendCancellableCoroutine { continuation ->
        scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            var file: File? = null
            try {
                sweepOnce()
                if (!continuation.isActive) return@launch
                if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                    throw IOException("Could not create the Capture frame directory")
                }
                val target = File.createTempFile("frame-", ".png", directory)
                file = target
                val software = if (bitmap.config == Bitmap.Config.HARDWARE) {
                    bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: throw IOException("Could not copy the Capture frame")
                } else {
                    bitmap
                }
                try {
                    if (!continuation.isActive) return@launch
                    target.outputStream().buffered().use { output ->
                        if (!encode(software, output)) {
                            throw IOException("Could not encode the Capture frame")
                        }
                    }
                } finally {
                    if (software !== bitmap) software.recycle()
                }
                continuation.resume(FrameImage(target.path, bitmap.width, bitmap.height)) { target.delete() }
                file = null
            } catch (failure: Exception) {
                if (continuation.isActive) continuation.resumeWithException(failure)
            } finally {
                file?.delete()
                bitmap.recycle()
            }
        }
    }

    override fun remove(image: FrameImage) {
        scope.launch(Dispatchers.IO) { File(image.path).delete() }
    }
}

internal class RegionOcr(private val recognizeCrop: (Bitmap) -> List<TextBlock> = ::recognizeLatinCrop) {
    suspend fun recognize(image: FrameImage, region: CropBounds): List<TextBlock> = withContext(Dispatchers.IO) {
        if (!region.validOcrRegion(image.width, image.height)) return@withContext emptyList()
        val bitmap = BitmapFactory.decodeFile(image.path) ?: return@withContext emptyList()
        try {
            if (!region.validOcrRegion(bitmap.width, bitmap.height)) return@withContext emptyList()
            val crop = Bitmap.createBitmap(
                bitmap, region.left, region.top, region.right - region.left, region.bottom - region.top,
            )
            try {
                recognizeCrop(crop).map { it.offset(region.left, region.top) }
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }
}

private fun recognizeLatinCrop(crop: Bitmap): List<TextBlock> {
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    return try {
        val recognized = Tasks.await(recognizer.process(InputImage.fromBitmap(crop, 0)))
        recognized.textBlocks.flatMap { block ->
            block.lines.flatMap { line ->
                line.elements.mapNotNull { element ->
                    element.boundingBox?.let { box ->
                        TextBlock(element.text, CropBounds(box.left, box.top, box.right, box.bottom))
                    }
                }
            }
        }
    } finally {
        recognizer.close()
    }
}

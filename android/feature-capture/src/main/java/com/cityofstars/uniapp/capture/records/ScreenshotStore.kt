package com.cityofstars.uniapp.capture.records

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException

internal interface ScreenshotStore {
    fun save(id: String, frame: FrameImage, bounds: CropBounds): String
    fun delete(path: String)
    fun listPaths(): List<String>
    fun load(path: String): Bitmap?
}

internal class FileScreenshotStore(filesDir: File, private val density: Float) : ScreenshotStore {
    private val directory = File(filesDir, "screenshots")

    override fun save(id: String, frame: FrameImage, bounds: CropBounds): String {
        if (frame.width <= 0 || frame.height <= 0) throw IOException("Invalid frame dimensions")
        val source = File(frame.path).inputStream().use { BitmapFactory.decodeStream(it) }
            ?: throw IOException("Unreadable frame")
        try {
            val crop = paddedCrop(bounds, source.width, source.height, (8 * density).toInt())
                ?: throw IOException("Invalid crop")
            val bitmap = Bitmap.createBitmap(
                source, crop.left, crop.top, crop.right - crop.left, crop.bottom - crop.top,
            )
            try {
                if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create screenshot directory")
                val path = "screenshots/$id.png"
                val target = file(path)
                val staging = File(directory, "$id.tmp")
                try {
                    staging.outputStream().use {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                            throw IOException("Cannot encode screenshot")
                        }
                    }
                    if (!staging.renameTo(target)) throw IOException("Cannot publish screenshot")
                    return path
                } finally {
                    if (staging.exists()) staging.delete()
                }
            } finally {
                if (bitmap !== source) bitmap.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    override fun delete(path: String) {
        val target = file(path)
        if (target.exists() && !target.delete()) throw IOException("Cannot remove screenshot")
    }

    override fun listPaths(): List<String> {
        if (!directory.exists()) return emptyList()
        val files = directory.listFiles() ?: throw IOException("Cannot list screenshots")
        return files.filter { it.isFile }.map { "screenshots/${it.name}" }
    }

    override fun load(path: String): Bitmap? =
        file(path).takeIf { it.isFile }?.inputStream()?.use { BitmapFactory.decodeStream(it) }

    private fun file(path: String): File {
        val name = path.removePrefix("screenshots/")
        require(path != name && name.isNotEmpty() && name != "." && name != "..")
        require('/' !in name && '\\' !in name)
        return File(directory, name)
    }
}

internal fun paddedCrop(bounds: CropBounds, width: Int, height: Int, padding: Int): CropBounds? {
    if (bounds.left >= bounds.right || bounds.top >= bounds.bottom || width <= 0 || height <= 0) {
        return null
    }
    val crop = CropBounds(
        (bounds.left.toLong() - padding).coerceIn(0, width.toLong()).toInt(),
        (bounds.top.toLong() - padding).coerceIn(0, height.toLong()).toInt(),
        (bounds.right.toLong() + padding).coerceIn(0, width.toLong()).toInt(),
        (bounds.bottom.toLong() + padding).coerceIn(0, height.toLong()).toInt(),
    )
    return crop.takeIf { it.left < it.right && it.top < it.bottom }
}

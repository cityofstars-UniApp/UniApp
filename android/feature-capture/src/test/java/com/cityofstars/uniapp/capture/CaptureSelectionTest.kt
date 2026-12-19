package com.cityofstars.uniapp.capture

import com.cityofstars.uniapp.capture.records.CropBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSelectionTest {
    @Test fun saidCommentsTakePriorityAndSortByTop() {
        val nodes = listOf(node("plain"), node("second said Second line", 40), node("first said First\nline", 5))
        assertEquals(listOf("First\nline", "Second line"), extractNative(nodes, 100).map { it.text })
    }

    @Test fun fallbackFiltersClassesNoiseAndStrictHorizontalLimits() {
        val nodes = listOf(
            node("1/23"), node("2h"), node("Sep 12"), node("3 weeks ago"), node("1.4K"), node("reply"),
            node("button", className = "android.widget.Button"), node("input", className = "EditText"),
            node("image", className = "ImageView"), node("container", className = "a.LinearLayout"),
            node("left edge", left = 20), node("right edge", right = 60), node(" "),
            node("  Later  ", 40), node("Earlier", 2, className = "a.obfuscated"),
        )
        assertEquals(listOf("Earlier", "Later"), extractNative(nodes, 100).map { it.text })
    }

    @Test fun ocrGapsFillInReadingOrderAcrossLinesAndResetOnNewDown() {
        val one = TextBlock("One", CropBounds(0, 4, 10, 14))
        val two = TextBlock("two", CropBounds(12, 2, 22, 12))
        val three = TextBlock("three", CropBounds(0, 20, 10, 30))
        val gesture = SelectionGesture(listOf(three, two, one), ocr = true)
        gesture.down(7, 1f, 25f)
        gesture.down(9, 15f, 6f)
        assertNull(gesture.up(9))
        gesture.move(7, 1f, 6f)
        gesture.move(7, 40f, 40f)
        assertEquals(listOf(one, two, three), gesture.up(7))
        gesture.down(9, 15f, 6f)
        assertEquals(listOf(two), gesture.up(9))
    }

    @Test fun nativeChoosesOneWholeBlockAndClearsOnMiss() {
        val blocks = extractNative(listOf(node("One whole sentence", 0), node("Next whole sentence", 20)), 100)
        val gesture = SelectionGesture(blocks, ocr = false)
        gesture.down(1, 15f, 5f)
        assertEquals(listOf(blocks[0]), gesture.selection)
        gesture.move(1, 15f, 23f)
        assertEquals(listOf(blocks[1]), gesture.selection)
        gesture.move(1, 90f, 40f)
        assertEquals(emptyList<TextBlock>(), gesture.up(1))
    }

    @Test fun cropOffsetsAndRegionBoundsUsePhysicalPixels() {
        val local = TextBlock("word", CropBounds(2, 3, 7, 9))
        assertEquals(CropBounds(22, 33, 27, 39), local.offset(20, 30).bounds)
        assertTrue(CropBounds(0, 0, 9, 9).validOcrRegion(9, 9))
        assertFalse(CropBounds(0, 0, 8, 9).validOcrRegion(9, 9))
        assertFalse(CropBounds(-1, 0, 9, 9).validOcrRegion(9, 9))
        assertFalse(CropBounds(0, 0, 10, 9).validOcrRegion(9, 9))
        assertEquals(CropBounds(2, 3, 27, 39), unionBounds(listOf(local, local.offset(20, 30))))
    }

    private fun node(text: String, top: Int = 0, left: Int = 10, right: Int = 80, className: String = "TextView") =
        NativeNode(className, text, CropBounds(left, top, right, top + 10))
}

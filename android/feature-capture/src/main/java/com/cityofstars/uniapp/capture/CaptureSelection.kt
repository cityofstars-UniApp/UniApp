package com.cityofstars.uniapp.capture

import com.cityofstars.uniapp.capture.records.CropBounds
import kotlin.math.abs

internal data class TextBlock(val text: String, val bounds: CropBounds)
internal data class NativeNode(val className: String, val text: String, val bounds: CropBounds)
internal data class NativeText(val sourcePackage: String, val nodes: List<NativeNode>)

private val said = Regex("""^\S+ said (.+)$""", RegexOption.DOT_MATCHES_ALL)
private val excludedClass = Regex("""(Button|EditText|ImageView|FrameLayout|LinearLayout|ViewGroup)$""")
private val noise = Regex(
    """^(\d{1,2}[-/]\d{1,2}|\d+[hms]|Reply|[\d,.]+[KMB]?|[A-Z][a-z]+ \d{1,2}|\d+\s+(seconds?|minutes?|hours?|days?|weeks?)\s+ago)$""",
    RegexOption.IGNORE_CASE,
)

internal fun extractNative(nodes: List<NativeNode>, width: Int): List<TextBlock> {
    val comments = nodes.mapNotNull { node ->
        said.matchEntire(node.text.trim())?.let { TextBlock(it.groupValues[1].trim(), node.bounds) }
    }
    if (comments.isNotEmpty()) return comments.sortedBy { it.bounds.top }
    return nodes.mapNotNull { node ->
        val text = node.text.trim()
        if (excludedClass.containsMatchIn(node.className) || text.isEmpty() || noise.matches(text) ||
            node.bounds.left >= width * .2f || node.bounds.right <= width * .6f
        ) {
            null
        } else {
            TextBlock(text, node.bounds)
        }
    }.sortedBy { it.bounds.top }
}

internal class SelectionGesture(blocks: List<TextBlock>, private val ocr: Boolean) {
    private val ordered = if (ocr) readingOrder(blocks) else blocks
    private var pointer: Int? = null
    private var first = -1
    private var last = -1
    val selection: List<TextBlock>
        get() = if (first < 0) emptyList() else ordered.subList(first, last + 1)

    fun down(id: Int, x: Float, y: Float) {
        if (pointer != null) return
        first = -1
        last = -1
        pointer = id
        move(id, x, y)
    }

    fun move(id: Int, x: Float, y: Float) {
        if (pointer != id) return
        if (!ocr) {
            first = ordered.indexOfFirst { it.bounds.contains(x, y) }
            last = first
            return
        }
        ordered.forEachIndexed { index, block ->
            if (block.bounds.contains(x, y)) {
                first = if (first < 0) index else minOf(first, index)
                last = maxOf(last, index)
            }
        }
    }

    fun up(id: Int): List<TextBlock>? {
        if (pointer != id) return null
        pointer = null
        return selection
    }

    private fun CropBounds.contains(x: Float, y: Float) =
        x >= left && x < right && y >= top && y < bottom

    private fun readingOrder(blocks: List<TextBlock>): List<TextBlock> {
        val lines = mutableListOf<MutableList<TextBlock>>()
        for (block in blocks.sortedBy { it.bounds.top }) {
            val line = lines.lastOrNull()
            if (line != null && sameLine(line.first().bounds, block.bounds)) {
                line.add(block)
            } else {
                lines.add(mutableListOf(block))
            }
        }
        return lines.flatMap { line -> line.sortedBy { it.bounds.left } }
    }

    private fun sameLine(a: CropBounds, b: CropBounds): Boolean {
        val centerDistance = abs((a.top + a.bottom) / 2.0 - (b.top + b.bottom) / 2.0)
        return centerDistance <= (a.bottom - a.top + b.bottom - b.top) / 4.0
    }
}

internal fun CropBounds.validOcrRegion(width: Int, height: Int): Boolean =
    left >= 0 && top >= 0 && right <= width && bottom <= height && right - left > 8 && bottom - top > 8

internal fun TextBlock.offset(dx: Int, dy: Int) = copy(
    bounds = CropBounds(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy),
)

internal fun unionBounds(blocks: List<TextBlock>) = CropBounds(
    blocks.minOf { it.bounds.left },
    blocks.minOf { it.bounds.top },
    blocks.maxOf { it.bounds.right },
    blocks.maxOf { it.bounds.bottom },
)

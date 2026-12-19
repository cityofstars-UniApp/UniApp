package com.cityofstars.uniapp

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

class CaptureFixtureActivity : Activity() {
    private lateinit var nativeLine: View
    private lateinit var printedWord: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        nativeLine = TextView(this).apply {
            text = NATIVE_SENTENCE
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setBackgroundColor(0xFFDFF6EE.toInt())
        }
        printedWord = PrintedWord(this)
        page.addView(nativeLine, row(96, 90))
        page.addView(printedWord, row(300, 110))
        setContentView(page)
    }

    fun nativeBounds(): Rect = nativeLine.screenBounds()
    fun printedBounds(): Rect = printedWord.screenBounds()

    private fun row(top: Int, height: Int) = FrameLayout.LayoutParams(-1, dp(height)).apply {
        topMargin = dp(top)
        leftMargin = dp(20)
        rightMargin = dp(20)
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    private fun View.screenBounds(): Rect {
        val location = IntArray(2)
        getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + width, location[1] + height)
    }

    private class PrintedWord(context: Context) : View(context) {
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 38 * resources.displayMetrics.density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawText(PRINTED_WORD, width / 2f, (height - ink.ascent() - ink.descent()) / 2f, ink)
        }
    }

    companion object {
        const val NATIVE_SENTENCE = "The garden is quiet."
        const val PRINTED_WORD = "ORCHARD"
    }
}

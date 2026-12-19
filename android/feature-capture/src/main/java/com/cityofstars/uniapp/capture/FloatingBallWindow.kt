package com.cityofstars.uniapp.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.roundToInt

internal class FloatingBallWindow(context: Context, onClick: () -> Unit) {
    private val display = checkNotNull(
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
    )
    private val windowContext = context.createDisplayContext(display)
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val windowManager = windowContext.getSystemService(WindowManager::class.java)
    private val size = dp(52)
    @SuppressLint("RtlHardcoded") // Drag coordinates and edge snapping are measured from the physical left edge.
    private val params = WindowManager.LayoutParams(
        size,
        size,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        y = dp(200)
    }
    private val touchSlop = ViewConfiguration.get(windowContext).scaledTouchSlop
    private val ballBackground = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(BallState.READY.color)
    }
    private val view = ImageView(windowContext).apply {
        setImageResource(R.drawable.ic_capture)
        scaleType = ImageView.ScaleType.CENTER
        background = ballBackground
        contentDescription = context.getString(R.string.capture_title)
        setOnClickListener { onClick() }
        setOnApplyWindowInsetsListener { _, insets ->
            constrainToDisplay()
            insets
        }
    }
    private var attached = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    fun renderState(state: BallState) {
        val color = state.color
        if (ballBackground.color?.defaultColor != color) ballBackground.setColor(color)
    }

    @SuppressLint("ClickableViewAccessibility") // Taps call performClick; the same action is exposed to accessibility.
    fun attach(visible: Boolean) {
        view.setOnTouchListener { _, event -> onTouch(event) }
        params.y = params.y.coerceAtMost(dragBounds().second)
        show(visible)
        windowManager.addView(view, params)
        attached = true
    }

    fun show(visible: Boolean) {
        if (visible) constrainToDisplay()
        view.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun raise() {
        detach()
        attach(visible = true)
    }

    fun constrainToDisplay() {
        if (!attached) return
        val (maxX, maxY) = dragBounds()
        update(params.x.coerceAtMost(maxX), params.y.coerceAtMost(maxY))
    }

    fun detach() {
        if (attached) {
            windowManager.removeViewImmediate(view)
            attached = false
        }
    }

    private fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                dragging = dragging || abs(dx) > touchSlop || abs(dy) > touchSlop
                if (dragging) {
                    val (maxX, maxY) = dragBounds()
                    update((startX + dx.roundToInt()).coerceIn(0, maxX), (startY + dy.roundToInt()).coerceIn(0, maxY))
                }
            }
            MotionEvent.ACTION_UP -> if (dragging) snapToEdge() else view.performClick()
            MotionEvent.ACTION_CANCEL -> if (dragging) snapToEdge()
        }
        return true
    }

    private fun snapToEdge() {
        val (maxX, maxY) = dragBounds()
        update(if (params.x < maxX / 2) 0 else maxX, params.y.coerceAtMost(maxY))
    }

    private fun update(x: Int, y: Int) {
        if (params.x == x && params.y == y) return
        params.x = x
        params.y = y
        windowManager.updateViewLayout(view, params)
    }

    private fun dragBounds(): Pair<Int, Int> {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return (metrics.bounds.width() - insets.left - insets.right - size).coerceAtLeast(0) to
            (metrics.bounds.height() - insets.top - insets.bottom - size).coerceAtLeast(0)
    }

    private fun dp(value: Int): Int = (value * windowContext.resources.displayMetrics.density).roundToInt()
}

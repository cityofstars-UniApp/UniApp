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
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("RtlHardcoded") // Drag coordinates and edge snapping use the physical left edge.
internal class FloatingBallWindow(context: Context, onClick: () -> Unit) {
    private val display = checkNotNull(
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
    )
    private val windowContext = context.createDisplayContext(display)
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val windowManager = windowContext.getSystemService(WindowManager::class.java)
    private val size = dp(52)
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
    @SuppressLint("ClickableViewAccessibility") // Taps call performClick.
    private val view = ImageView(windowContext).apply {
        setImageResource(R.drawable.ic_capture)
        scaleType = ImageView.ScaleType.CENTER
        background = ballBackground
        contentDescription = context.getString(R.string.capture_title)
        setOnClickListener { onClick() }
        setOnTouchListener { _, event -> onTouch(event) }
        setOnApplyWindowInsetsListener { _, insets ->
            constrainToDisplay()
            insets
        }
    }
    private var standalone = false
    private val host get() = view.parent as? FrameLayout
    private val hostLocation = IntArray(2)
    private val hostLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        positionInHost()
    }
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    fun renderState(state: BallState) {
        val color = state.color
        if (ballBackground.color?.defaultColor != color) ballBackground.setColor(color)
    }

    fun showStandalone(visible: Boolean) {
        if (!standalone) {
            detach()
            view.translationX = 0f
            view.translationY = 0f
            view.translationZ = 0f
            constrainToDisplay()
            show(visible)
            windowManager.addView(view, params)
            standalone = true
        } else {
            constrainToDisplay()
            show(visible)
        }
    }

    fun show(visible: Boolean) {
        view.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun showIn(container: FrameLayout) {
        if (host !== container) {
            detach()
            // Material buttons raise their Z when pressed. Keep the ball above them.
            view.translationZ = dp(16).toFloat()
            container.addView(view, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
            container.addOnLayoutChangeListener(hostLayout)
        }
        constrainToDisplay()
        show(true)
    }

    private fun constrainToDisplay() {
        val (maxX, maxY) = dragBounds()
        update(params.x.coerceAtMost(maxX), params.y.coerceAtMost(maxY))
        positionInHost()
    }

    fun detach() {
        host?.let {
            it.removeOnLayoutChangeListener(hostLayout)
            it.removeView(view)
        }
        if (standalone) {
            windowManager.removeViewImmediate(view)
            standalone = false
        }
    }

    private fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                // Start from the displayed position if the keyboard shortened the overlay.
                startY = minOf(params.y, visibleMaxY(dragBounds().second))
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                dragging = dragging || abs(dx) > touchSlop || abs(dy) > touchSlop
                if (dragging) {
                    val (maxX, maxY) = dragBounds()
                    update(
                        (startX + dx.roundToInt()).coerceIn(0, maxX),
                        (startY + dy.roundToInt()).coerceIn(0, visibleMaxY(maxY)),
                    )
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
        if (standalone) windowManager.updateViewLayout(view, params) else positionInHost()
    }

    private fun positionInHost() {
        val container = host ?: return
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(safeInsets)
        container.getLocationOnScreen(hostLocation)
        view.translationX = (metrics.bounds.left + insets.left + params.x - hostLocation[0]).toFloat()
        view.translationY = (metrics.bounds.top + insets.top + minOf(params.y, visibleMaxY(dragBounds().second)) -
            hostLocation[1]).toFloat()
    }

    private fun visibleMaxY(maxY: Int): Int {
        val container = host ?: return maxY
        if (container.height == 0) return maxY
        container.getLocationOnScreen(hostLocation)
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(safeInsets)
        val top = metrics.bounds.top + insets.top
        return (hostLocation[1] + container.height - size - top).coerceIn(0, maxY)
    }

    private fun dragBounds(): Pair<Int, Int> {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(safeInsets)
        return (metrics.bounds.width() - insets.left - insets.right - size).coerceAtLeast(0) to
            (metrics.bounds.height() - insets.top - insets.bottom - size).coerceAtLeast(0)
    }

    private fun dp(value: Int): Int = (value * windowContext.resources.displayMetrics.density).roundToInt()

    private companion object {
        val safeInsets = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    }
}

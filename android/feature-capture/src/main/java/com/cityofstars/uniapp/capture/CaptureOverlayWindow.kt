package com.cityofstars.uniapp.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.text.method.ScrollingMovementMethod
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.llm.LlmError

internal class CaptureOverlayWindow(context: Context, private val runtime: () -> CaptureRuntime) : CaptureOverlay {
    private val windowContext by lazy {
        val display = checkNotNull(context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
        context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }
    private val manager get() = windowContext.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var controls: Controls? = null
    override val ballHost: FrameLayout? get() = root

    override fun render(session: CaptureSession) {
        val existing = controls ?: attach()
        existing.render(session)
        root?.visibility = View.VISIBLE
    }

    override fun hide() {
        dismissKeyboard()
        root?.visibility = View.GONE
    }

    override fun close() {
        dismissKeyboard()
        root?.let(manager::removeViewImmediate)
        root = null
        controls = null
    }

    private fun dismissKeyboard() {
        (root?.findFocus() as? EditText)?.let { editor ->
            if (editor.hasFocus()) {
                windowContext.getSystemService(InputMethodManager::class.java)
                    .hideSoftInputFromWindow(editor.windowToken, 0)
                editor.clearFocus()
            }
        }
    }

    @Suppress("DEPRECATION") // Resize keeps the confirmation controls reachable while the IME is shown.
    private fun attach(): Controls {
        val window = FrameLayout(windowContext).apply {
            setBackgroundColor(0x30000000)
            isClickable = true
            isFocusableInTouchMode = true
        }
        val content = Controls(window)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        manager.addView(window, params)
        root = window
        controls = content
        return content
    }

    private inner class Controls(window: FrameLayout) {
        private val surface = SelectionView(windowContext, runtime)
        private val close = button(R.string.capture_overlay_close) { runtime().close() }.apply {
            translationZ = 4f * resources.displayMetrics.density
        }
        private val save = button(R.string.capture_record_save) { runtime().save() }
        private val cancel = button(R.string.capture_cancel) { runtime().cancelDraft() }
        private val recapture = button(R.string.capture_overlay_recapture) { runtime().recapture() }
        val editor = EditText(windowContext).apply {
            setHint(R.string.capture_record_sentence)
            minLines = 2
            maxLines = 4
        }
        private val expandAi = button(R.string.capture_ai_open) { runtime().expandAi() }
        private val translate = button(R.string.capture_ai_translate) { runtime().askAi(AskAction.TRANSLATE) }
        private val explain = button(R.string.capture_ai_explain) { runtime().askAi(AskAction.EXPLAIN) }
        private val question = EditText(windowContext).apply {
            setHint(R.string.capture_ai_question)
            maxLines = 2
        }
        private val ask = button(R.string.capture_ai_ask) { runtime().askAi(AskAction.QUESTION, question.text.toString()) }
        private val retryAi = button(R.string.capture_ai_retry) { runtime().retryAi() }
        private val cancelAi = button(R.string.capture_ai_cancel) { runtime().cancelAi() }
        private val answer = TextView(windowContext).apply {
            setTextColor(Color.BLACK)
            maxLines = 6
            movementMethod = ScrollingMovementMethod()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        private val aiPanel = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(actionRow(translate, explain))
            addView(question)
            addView(actionRow(ask, cancelAi))
            addView(answer)
            addView(retryAi)
        }
        private val panel = ScrollView(windowContext).apply {
            isClickable = true
            setBackgroundColor(Color.WHITE)
            addView(LinearLayout(windowContext).apply {
                orientation = LinearLayout.VERTICAL
                addView(editor)
                addView(actionRow(save, cancel, recapture))
                addView(expandAi)
                addView(aiPanel)
            })
        }
        private var updating = false

        private fun actionRow(vararg buttons: Button) = LinearLayout(windowContext).apply {
            for (button in buttons) {
                addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }

        init {
            window.addView(surface, FrameLayout.LayoutParams(-1, -1))
            val closeParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
            val panelParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
            window.addView(close, closeParams)
            window.addView(panel, panelParams)
            window.setOnApplyWindowInsetsListener { _, insets ->
                // Keep only the controls within the insets. The touch surface spans the full display.
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                closeParams.topMargin = safe.top
                closeParams.leftMargin = safe.left
                closeParams.rightMargin = safe.right
                panelParams.leftMargin = safe.left
                panelParams.rightMargin = safe.right
                panelParams.topMargin = safe.top + close.measuredHeight
                panelParams.bottomMargin = maxOf(safe.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
                close.layoutParams = closeParams
                panel.layoutParams = panelParams
                insets
            }
            editor.doAfterTextChanged { if (!updating) runtime().edit(it.toString()) }
            question.doAfterTextChanged { ask.isEnabled = question.isEnabled && !it.isNullOrBlank() }
            window.requestFocus()
        }

        fun render(session: CaptureSession) {
            surface.render(session)
            val draft = session.draft
            panel.visibility = if (draft == null) View.GONE else View.VISIBLE
            if (draft != null && editor.text.toString() != draft.text) {
                updating = true
                editor.setText(draft.text)
                editor.setSelection(draft.text.length)
                updating = false
            }
            val enabled = !session.actionsLocked
            editor.isEnabled = enabled
            close.isEnabled = !session.saving
            cancel.isEnabled = enabled
            recapture.isEnabled = enabled
            save.isEnabled = session.canSave
            renderAi(session, enabled)
            if (draft == null || !enabled) dismissKeyboard()
        }

        private fun renderAi(session: CaptureSession, enabled: Boolean) {
            expandAi.visibility = if (session.canAsk && !session.aiExpanded) View.VISIBLE else View.GONE
            expandAi.isEnabled = enabled
            aiPanel.visibility = if (session.aiExpanded) View.VISIBLE else View.GONE
            if (!session.aiExpanded && question.text.isNotEmpty()) question.text.clear()
            translate.isEnabled = enabled
            explain.isEnabled = enabled
            question.isEnabled = enabled
            ask.isEnabled = enabled && question.text.isNotBlank()
            retryAi.isEnabled = enabled
            val state = session.ai
            cancelAi.visibility = if (state == CaptureAiState.Idle) View.GONE else View.VISIBLE
            retryAi.visibility = if (state is CaptureAiState.Error && state.error.isRetryable) View.VISIBLE else View.GONE
            val status = when (state) {
                CaptureAiState.Idle -> ""
                CaptureAiState.Sending -> windowContext.getString(R.string.capture_ai_sending)
                is CaptureAiState.Answer -> windowContext.getString(R.string.capture_ai_answer, state.model, state.text)
                is CaptureAiState.Error -> windowContext.getString(state.error.messageResource())
            }
            if (answer.text.toString() != status) {
                answer.text = status
                answer.scrollTo(0, 0)
            }
            answer.visibility = if (status.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun button(label: Int, action: () -> Unit) = Button(windowContext).apply {
        setText(label)
        setOnClickListener { action() }
    }
}

@SuppressLint("ClickableViewAccessibility") // This layer interprets spatial selection gestures over the captured screen.
internal class SelectionView(context: Context, private val runtime: () -> CaptureRuntime) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val origin = IntArray(2)
    private var session: CaptureSession? = null
    private var gesture = SelectionGesture(emptyList(), false)
    private var pointer: Int? = null
    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f

    private val region: CropBounds
        get() = CropBounds(
            minOf(startX, endX).toInt(), minOf(startY, endY).toInt(),
            maxOf(startX, endX).toInt(), maxOf(startY, endY).toInt(),
        )

    fun render(next: CaptureSession) {
        val previous = session
        if (next.frame !== previous?.frame || next.mode != previous.mode || next.blocks !== previous.blocks ||
            (next.actionsLocked && !previous.actionsLocked) ||
            (pointer == null && previous.draft != null && next.draft == null)
        ) {
            gesture = SelectionGesture(next.blocks, next.mode == BallState.RESULT)
            pointer = null
        }
        session = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = session ?: return
        getLocationOnScreen(origin)
        canvas.save()
        canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
        if (current.mode == BallState.RUBBER) {
            if (pointer != null) drawBounds(canvas, region, 0x5530DBC0, 0xFF30DBC0.toInt())
        } else {
            val highlighted = if (pointer != null) gesture.selection else current.draft?.blocks.orEmpty()
            for (block in current.blocks) drawBounds(canvas, block.bounds, 0x1850DFFF, 0xAA50DFFF.toInt())
            for (block in highlighted) drawBounds(canvas, block.bounds, 0x7730DBC0, 0xFF30DBC0.toInt())
        }
        canvas.restore()
    }

    private fun drawBounds(canvas: Canvas, bounds: CropBounds, fill: Int, stroke: Int) {
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRect(left, top, right, bottom, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = stroke
        canvas.drawRect(left, top, right, bottom, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val current = session ?: return true
        if (current.actionsLocked) return true
        val rubber = current.mode == BallState.RUBBER
        getLocationOnScreen(origin)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val id = event.getPointerId(0)
                pointer = id
                endX = event.x + origin[0]
                endY = event.y + origin[1]
                startX = endX
                startY = endY
                if (!rubber) {
                    gesture.down(id, endX, endY)
                    runtime().select(emptyList())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val id = pointer ?: return true
                val index = event.findPointerIndex(id)
                if (index >= 0) {
                    endX = event.getX(index) + origin[0]
                    endY = event.getY(index) + origin[1]
                    if (!rubber) gesture.move(id, endX, endY)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val id = event.getPointerId(index)
                if (id == pointer) {
                    endX = event.getX(index) + origin[0]
                    endY = event.getY(index) + origin[1]
                    pointer = null
                    if (rubber) {
                        runtime().region(region)
                    } else {
                        gesture.move(id, endX, endY)
                        gesture.up(id)?.let { runtime().select(it) }
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pointer?.let(gesture::up)
                pointer = null
            }
        }
        invalidate()
        return true
    }
}

private fun LlmError.messageResource() = when (this) {
    LlmError.NOT_CONFIGURED -> R.string.capture_ai_not_configured
    LlmError.INVALID_INPUT -> R.string.capture_ai_invalid_input
    LlmError.AUTHENTICATION -> R.string.capture_ai_authentication
    LlmError.ACCESS_DENIED -> R.string.capture_ai_access_denied
    LlmError.RATE_LIMIT -> R.string.capture_ai_rate_limit
    LlmError.NETWORK -> R.string.capture_ai_network
    LlmError.TIMEOUT -> R.string.capture_ai_timeout
    LlmError.HTTP -> R.string.capture_ai_http
    LlmError.INVALID_RESPONSE -> R.string.capture_ai_invalid_response
}

package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.util.Log
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import com.cityofstars.uniapp.capture.records.NewRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal interface CaptureSource {
    suspend fun screenshot(): Bitmap
    suspend fun nativeText(): NativeText
}

internal interface CaptureBall {
    fun renderState(state: BallState)
    suspend fun hideForCapture()
    fun restore(aboveOverlay: Boolean)
}

internal data class CaptureFrame(
    val image: FrameImage,
    val nativeBlocks: List<TextBlock>,
    val sourcePackage: String,
    val capturedAt: Long,
)

internal data class CaptureDraft(val blocks: List<TextBlock>, val text: String)
internal data class CaptureSession(
    val frame: CaptureFrame,
    val blocks: List<TextBlock> = frame.nativeBlocks,
    val mode: BallState = BallState.SELECTING,
    val draft: CaptureDraft? = null,
    val busy: Boolean = false,
    val saving: Boolean = false,
) {
    val canSave: Boolean get() = !busy && !saving && draft?.text?.isNotBlank() == true
}

internal enum class CaptureNotice {
    CAPTURE_FAILED, NEED_OCR, DRAW_REGION, EMPTY_REGION, SAVE_FAILED, SAVED,
}

internal interface CaptureOverlay {
    fun render(session: CaptureSession)
    fun hide()
    fun close()
}

// Services and the window call this controller on the main thread.
internal class CaptureRuntime(
    private val scope: CoroutineScope,
    private val images: CaptureImages,
    private val overlay: CaptureOverlay,
    private val recognize: suspend (FrameImage, CropBounds) -> List<TextBlock>,
    private val create: suspend (NewRecord) -> Unit,
    private val notice: (CaptureNotice) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Connection<T>(val port: T, val token: Any = Any())

    private var source: Connection<CaptureSource>? = null
    private var ball: Connection<CaptureBall>? = null
    private var session: CaptureSession? = null
    private var operation: Job? = null
    private var generation = 0L
    private var savingFrame: CaptureFrame? = null
    private var failedSave: CaptureSession? = null

    fun connectSource(port: CaptureSource): Any {
        val replaced = source != null
        val connection = Connection(port)
        source = connection
        if (replaced) endSession()
        return connection.token
    }

    fun disconnectSource(token: Any) {
        if (source?.token !== token) return
        source = null
        endSession()
    }

    fun connectBall(port: CaptureBall): Any {
        val previous = ball
        previous?.port?.renderState(BallState.READY)
        val connection = Connection(port)
        ball = connection
        if (previous != null) endSession() else port.renderState(BallState.READY)
        return connection.token
    }

    fun disconnectBall(token: Any) {
        val floating = ball ?: return
        if (floating.token !== token) return
        ball = null
        floating.port.renderState(BallState.READY)
        endSession()
    }

    fun suspendBall(token: Any) {
        if (ball?.token === token) endSession(restoreBall = false)
    }

    fun ballClick(token: Any) {
        val floating = ball ?: return
        if (floating.token !== token || operation != null || savingFrame != null) return
        val current = session
        val retry = failedSave
        if (current == null && retry != null) {
            publish(retry)
            if (ball === floating) floating.port.restore(aboveOverlay = true)
            return
        }
        val transition = (current?.mode ?: BallState.READY).transition(BallEvent.CLICK)
        when (transition.action) {
            BallAction.START_CAPTURE -> recapture()
            BallAction.ENTER_RUBBER -> if (current != null) {
                publish(current.copy(mode = transition.state, draft = null))
                notice(CaptureNotice.DRAW_REGION)
            }
            BallAction.CANCEL_RUBBER, BallAction.CLEAR_RESULT -> if (current != null) {
                publish(current.copy(mode = transition.state, blocks = current.frame.nativeBlocks, draft = null))
            }
            BallAction.IGNORE -> Unit
        }
    }

    fun recapture() {
        if (operation != null || savingFrame != null) return
        val old = session
        val from = source
        val floating = ball
        if (from == null || floating == null) {
            notice(CaptureNotice.CAPTURE_FAILED)
            return
        }
        val id = ++generation
        startOperation {
            var candidate: FrameImage? = null
            try {
                val replacement = withTimeout(10_000) {
                    overlay.hide()
                    verify(id, from, floating)
                    floating.port.hideForCapture()
                    verify(id, from, floating)
                    val bitmap = from.port.screenshot()
                    val timestamp = clock()
                    var handedOff = false
                    val frame = try {
                        verify(id, from, floating)
                        val native = from.port.nativeText()
                        verify(id, from, floating)
                        val blocks = extractNative(native.nodes, bitmap.width)
                        handedOff = true
                        CaptureFrame(
                            images.save(bitmap).also { candidate = it },
                            blocks,
                            native.sourcePackage,
                            timestamp,
                        )
                    } finally {
                        // A successful handoff transfers ownership to CaptureImages.
                        if (!handedOff) bitmap.recycle()
                    }
                    verify(id, from, floating)
                    CaptureSession(frame)
                }
                overlay.render(replacement)
                if (ball === floating) {
                    floating.port.renderState(replacement.mode)
                    floating.port.restore(aboveOverlay = true)
                }
                session = replacement
                candidate = null
                if (old != null && old.frame === failedSave?.frame) failedSave = null
                old?.let { images.remove(it.frame.image) }
                if (replacement.blocks.isEmpty()) notice(CaptureNotice.NEED_OCR)
            } catch (_: TimeoutCancellationException) {
                if (generation == id) restoreFailedCapture(old, floating)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Capture", "Screen capture failed", failure)
                if (generation == id) restoreFailedCapture(old, floating)
            } finally {
                candidate?.let(images::remove)
                if (generation == id) operation = null
            }
        }
    }

    fun region(bounds: CropBounds) {
        val current = session ?: return
        if (current.mode != BallState.RUBBER || operation != null || savingFrame != null) return
        val id = ++generation
        startOperation {
            try {
                publish(current.copy(busy = true))
                val image = current.frame.image
                val blocks = if (bounds.validOcrRegion(image.width, image.height)) recognize(image, bounds) else emptyList()
                if (generation == id) finishRegion(current, blocks)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Capture", "Region recognition failed", failure)
                if (generation == id) finishRegion(current, emptyList())
            } finally {
                if (generation == id) operation = null
            }
        }
    }

    private fun finishRegion(current: CaptureSession, blocks: List<TextBlock>) {
        if (blocks.isEmpty()) {
            publish(current.copy(busy = false))
            notice(CaptureNotice.EMPTY_REGION)
        } else {
            publish(current.copy(mode = BallState.RESULT, blocks = blocks, draft = null, busy = false))
        }
    }

    fun select(blocks: List<TextBlock>) {
        val current = session ?: return
        if (operation != null || savingFrame != null || current.mode == BallState.RUBBER) return
        publish(current.copy(draft = blocks.takeIf { it.isNotEmpty() }?.let {
            CaptureDraft(it, it.joinToString(" ") { block -> block.text })
        }))
    }

    fun edit(text: String) {
        val current = session ?: return
        val draft = current.draft ?: return
        if (operation == null && savingFrame == null) publish(current.copy(draft = draft.copy(text = text)))
    }

    fun cancelDraft() {
        if (operation == null && savingFrame == null) session?.let { publish(it.copy(draft = null)) }
    }

    fun save() {
        val current = session ?: return
        val draft = current.draft ?: return
        if (!current.canSave || operation != null || savingFrame != null) return
        val frame = current.frame
        savingFrame = frame
        publish(current.copy(saving = true))
        scope.launch {
            var saved = false
            try {
                create(
                    NewRecord(
                        sentence = draft.text,
                        sourcePackage = frame.sourcePackage,
                        sourceLabel = "",
                        contextText = null,
                        frameImage = frame.image,
                        cropBounds = unionBounds(draft.blocks),
                        capturedAt = frame.capturedAt,
                    ),
                )
                saved = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Capture", "Could not save captured sentence", failure)
            } finally {
                savingFrame = null
                if (saved) {
                    failedSave = null
                    if (session?.frame === frame) endSession() else images.remove(frame.image)
                    notice(CaptureNotice.SAVED)
                } else {
                    // The window may have closed while the repository still owned the input frame.
                    failedSave = current
                    if (session?.frame === frame) publish(current)
                    notice(CaptureNotice.SAVE_FAILED)
                }
            }
        }
    }

    fun close() {
        if (savingFrame != null) return
        val detached = failedSave?.frame?.takeIf { it !== session?.frame }
        failedSave = null
        endSession()
        detached?.let { images.remove(it.image) }
    }

    private fun endSession(restoreBall: Boolean = true) {
        generation++
        val restore = restoreBall && operation != null
        operation?.cancel()
        operation = null
        val frame = session?.frame
        session = null
        ball?.port?.renderState(BallState.READY)
        overlay.close()
        if (frame != null && frame !== savingFrame && frame !== failedSave?.frame) images.remove(frame.image)
        if (restore) ball?.port?.restore(aboveOverlay = false)
    }

    private fun verify(id: Long, from: Connection<CaptureSource>, floating: Connection<CaptureBall>) {
        if (generation != id || source !== from || ball !== floating) throw CancellationException()
    }

    private fun restoreFailedCapture(old: CaptureSession?, floating: Connection<CaptureBall>) {
        try {
            if (old == null) overlay.close() else overlay.render(old)
        } finally {
            if (ball === floating) {
                floating.port.renderState(old?.mode ?: BallState.READY)
                floating.port.restore(aboveOverlay = old != null)
            }
        }
        notice(CaptureNotice.CAPTURE_FAILED)
    }

    private fun startOperation(block: suspend () -> Unit) {
        operation = scope.launch(start = CoroutineStart.LAZY) { block() }
        operation?.start()
    }

    private fun publish(value: CaptureSession) {
        val previousMode = session?.mode
        session = value
        if (previousMode != value.mode) ball?.port?.renderState(value.mode)
        if (!value.saving && failedSave?.frame === value.frame) {
            failedSave = value.takeIf { it.draft != null }
        }
        overlay.render(value)
    }
}

package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.widget.FrameLayout
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import com.cityofstars.uniapp.capture.records.NewRecord
import com.cityofstars.uniapp.llm.LlmError
import com.cityofstars.uniapp.llm.LlmResult
import com.cityofstars.uniapp.llm.LlmService
import com.cityofstars.uniapp.llm.LlmSession
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureRuntimeTest {
    @Test fun captureRunsInOrderRejectsReentryAndSupportsEmptyNativeText() = runTest {
        val fixture = Fixture(this)
        fixture.nodes = emptyList()
        assertEquals(listOf(BallState.READY), fixture.floating.states)
        fixture.runtime.ballClick(fixture.ballToken)
        fixture.runtime.ballClick(fixture.ballToken)
        runCurrent()
        assertEquals(
            listOf("overlay hide", "ball hide", "screenshot", "native text", "write", "render", "ball show"),
            fixture.events,
        )
        assertEquals(emptyList<TextBlock>(), fixture.visible?.blocks)
        assertEquals(listOf(BallState.READY, BallState.SELECTING), fixture.floating.states)
        assertEquals(
            listOf(listOf(BallState.READY, BallState.SELECTING)),
            fixture.floating.statesAtRestore,
        )
        assertEquals(listOf(CaptureNotice.NEED_OCR), fixture.notices)
    }

    @Test fun deadlineSpansHideAndScreenshotAndRejectsLateDelivery() = runTest {
        val fixture = Fixture(this)
        fixture.hideDelay = 4_000
        var callback: CancellableContinuation<Bitmap>? = null
        fixture.takeScreenshot = { suspendCancellableCoroutine { callback = it } }
        fixture.runtime.ballClick(fixture.ballToken)
        advanceTimeBy(9_999)
        assertTrue(fixture.events.contains("screenshot"))
        assertFalse(fixture.events.contains("ball show"))
        advanceTimeBy(1)
        runCurrent()
        assertEquals("ball show", fixture.events.last())
        val expectedStates = listOf(BallState.READY, BallState.READY)
        assertEquals(expectedStates, fixture.floating.states)
        assertEquals(listOf(expectedStates), fixture.floating.statesAtRestore)
        assertEquals(listOf(CaptureNotice.CAPTURE_FAILED), fixture.notices)
        val late = bitmap()
        checkNotNull(callback).resume(late) { late.recycle() }
        runCurrent()
        assertTrue(late.isRecycled)
        assertFalse(fixture.events.contains("write"))
    }

    @Test fun deadlineDuringNativeReadRecyclesTheAcquiredScreenshot() = runTest {
        val fixture = Fixture(this)
        val screenshot = bitmap()
        fixture.takeScreenshot = { screenshot }
        fixture.nativeDelay = 10_100
        fixture.runtime.ballClick(fixture.ballToken)
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue(screenshot.isRecycled)
        assertFalse(fixture.events.contains("write"))
        assertEquals("ball show", fixture.events.last())
    }

    @Test fun sourceReplacementRejectsOldCallbackAndIgnoresOldDisconnect() = runTest {
        val fixture = Fixture(this)
        var callback: CancellableContinuation<Bitmap>? = null
        fixture.takeScreenshot = { suspendCancellableCoroutine { callback = it } }
        fixture.runtime.ballClick(fixture.ballToken)
        runCurrent()
        fixture.runtime.connectSource(fixture.source())
        fixture.runtime.disconnectSource(fixture.sourceToken)
        val late = bitmap()
        checkNotNull(callback).resume(late) { late.recycle() }
        runCurrent()
        assertTrue(late.isRecycled)
        assertFalse(fixture.events.contains("write"))
        fixture.takeScreenshot = ::bitmap
        fixture.runtime.ballClick(fixture.ballToken)
        runCurrent()
        assertEquals("source.app", fixture.visible?.frame?.sourcePackage)
    }

    @Test fun ballReplacementRejectsOldClicksAndOldDisconnect() = runTest {
        val fixture = Fixture(this)
        val newToken = fixture.runtime.connectBall(fixture.ball())
        fixture.runtime.disconnectBall(fixture.ballToken)
        fixture.runtime.ballClick(fixture.ballToken)
        runCurrent()
        assertFalse(fixture.events.contains("screenshot"))
        fixture.runtime.ballClick(newToken)
        runCurrent()
        assertEquals("source.app", fixture.visible?.frame?.sourcePackage)
    }

    @Test fun activeSourceDisconnectClosesOverlayRemovesFrameAndPreventsAnotherScreenshot() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        val frame = checkNotNull(fixture.visible).frame
        fixture.runtime.disconnectSource(fixture.sourceToken)
        assertNull(fixture.visible)
        assertEquals(BallState.READY, fixture.floating.states.last())
        assertEquals(listOf("overlay close", "ball show"), fixture.events.takeLast(2))
        assertEquals(listOf(frame.image), fixture.removed)

        fixture.capture()
        runCurrent()
        assertEquals(listOf(CaptureNotice.CAPTURE_FAILED), fixture.notices)
        assertEquals(1, fixture.events.count { it == "screenshot" })
    }

    @Test fun failedRecaptureRestoresDraftAndSuccessReplacesAndDeletesFrame() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.select()
        fixture.runtime.edit("Edited draft")
        val old = checkNotNull(fixture.visible)
        fixture.takeScreenshot = { throw IOException("test failure") }
        fixture.runtime.recapture()
        runCurrent()
        assertSame(old, fixture.visible)
        assertSame(checkNotNull(fixture.ballHost), fixture.floating.lastRestoredHost)
        assertTrue(fixture.removed.isEmpty())
        fixture.takeScreenshot = ::bitmap
        fixture.runtime.recapture()
        runCurrent()
        assertNull(fixture.visible?.draft)
        assertEquals(listOf(old.frame.image), fixture.removed)
        val newImage = checkNotNull(fixture.visible).frame.image
        fixture.runtime.close()
        assertEquals(listOf(old.frame.image, newImage), fixture.removed)
        assertEquals(BallState.READY, fixture.floating.states.last())
    }

    @Test fun failedRecaptureRestoresRubberBeforeRaisingBall() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.capture()
        val old = fixture.visible
        fixture.takeScreenshot = { throw IOException("test failure") }
        fixture.runtime.recapture()
        runCurrent()
        assertSame(old, fixture.visible)
        val initialStates = listOf(BallState.READY, BallState.SELECTING)
        val expectedStates = initialStates + listOf(BallState.RUBBER, BallState.RUBBER)
        assertEquals(expectedStates, fixture.floating.states)
        assertEquals(listOf(initialStates, expectedStates), fixture.floating.statesAtRestore)
    }

    @Test fun replacingConnectionsResetsActiveBallAndIgnoresStaleClicks() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.runtime.connectSource(fixture.source())
        assertEquals(BallState.READY, fixture.floating.states.last())
        fixture.capture()
        runCurrent()
        val replacement = fixture.ball()
        val replacementToken = fixture.runtime.connectBall(replacement)
        fixture.capture()
        assertEquals(BallState.READY, fixture.floating.states.last())
        assertEquals(listOf(BallState.READY), replacement.states)
        fixture.runtime.ballClick(replacementToken)
        runCurrent()
        assertEquals(BallState.SELECTING, replacement.states.last())
        fixture.runtime.disconnectBall(replacementToken)
        assertEquals(BallState.READY, replacement.states.last())
    }

    @Test fun invalidRegionAndRecognizerFailureClearBusyStateAndAllowRetry() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.runtime.ballClick(fixture.ballToken)
        val frame = checkNotNull(fixture.visible).frame
        fixture.runtime.region(CropBounds(0, 0, 8, 20))
        runCurrent()
        assertFalse(fixture.events.contains("ocr"))
        assertSame(frame, fixture.visible?.frame)
        assertEquals(BallState.RUBBER, fixture.visible?.mode)
        assertEquals(BallState.RUBBER, fixture.floating.states.last())
        assertFalse(checkNotNull(fixture.visible).busy)
        assertEquals(CaptureNotice.EMPTY_REGION, fixture.notices.last())
        val region = CropBounds(0, 0, 20, 20)
        fixture.runtime.region(region)
        runCurrent()
        assertEquals(BallState.RESULT, fixture.visible?.mode)

        fixture.runtime.ballClick(fixture.ballToken)
        fixture.runtime.ballClick(fixture.ballToken)
        fixture.ocrResult = CompletableDeferred()
        fixture.runtime.region(region)
        runCurrent()
        assertTrue(checkNotNull(fixture.visible).busy)
        val renderedStates = fixture.floating.states.toList()
        fixture.capture()
        assertEquals(renderedStates, fixture.floating.states)
        fixture.ocrResult.completeExceptionally(IOException("Recognizer failure"))
        runCurrent()
        assertSame(frame, fixture.visible?.frame)
        assertEquals(BallState.RUBBER, fixture.visible?.mode)
        assertEquals(renderedStates, fixture.floating.states)
        assertFalse(checkNotNull(fixture.visible).busy)
        assertEquals(2, fixture.notices.count { it == CaptureNotice.EMPTY_REGION })
        val words = listOf(TextBlock("Retry result", CropBounds(1, 2, 10, 20)))
        fixture.ocrResult = CompletableDeferred(words)
        fixture.runtime.region(region)
        runCurrent()
        assertEquals(BallState.RESULT, fixture.visible?.mode)
        assertEquals(words, fixture.visible?.blocks)
    }

    @Test fun closeDiscardsLateRecognizedWords() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.capture()
        fixture.ocrResult = CompletableDeferred()
        fixture.runtime.region(CropBounds(0, 0, 20, 20))
        runCurrent()
        assertTrue(checkNotNull(fixture.visible).busy)
        fixture.runtime.close()
        fixture.ocrResult.complete(listOf(TextBlock("Late", CropBounds(1, 2, 10, 20))))
        runCurrent()
        assertNull(fixture.visible)
        assertEquals(1, fixture.removed.size)
    }

    @Test fun ocrResultsReplaceNativeBlocksAndBallRestoresNativeSelection() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.runtime.ballClick(fixture.ballToken)
        fixture.runtime.region(CropBounds(0, 0, 20, 20))
        runCurrent()
        assertEquals(BallState.RESULT, fixture.visible?.mode)
        assertEquals(listOf("OCR word"), fixture.visible?.blocks?.map { it.text })
        fixture.runtime.ballClick(fixture.ballToken)
        assertEquals(BallState.SELECTING, fixture.visible?.mode)
        assertEquals(listOf("Whole comment"), fixture.visible?.blocks?.map { it.text })
        fixture.capture()
        fixture.capture()
        fixture.select()
        fixture.runtime.edit("Same color")
        fixture.runtime.cancelDraft()
        assertEquals(
            listOf(
                BallState.READY, BallState.SELECTING, BallState.RUBBER, BallState.RESULT,
                BallState.SELECTING, BallState.RUBBER, BallState.SELECTING,
            ),
            fixture.floating.states,
        )
    }

    @Test fun savingGuardsAllActionsAndFailureRetainsDraftUntilSuccessfulRetry() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.select()
        fixture.runtime.edit("  ")
        fixture.runtime.save()
        runCurrent()
        assertFalse(checkNotNull(fixture.visible).canSave)
        assertTrue(fixture.writes.isEmpty())
        fixture.runtime.edit("Edited")
        fixture.saveResult = CompletableDeferred()
        fixture.runtime.save()
        runCurrent()
        assertTrue(checkNotNull(fixture.visible).saving)
        fixture.runtime.save()
        fixture.runtime.cancelDraft()
        fixture.runtime.close()
        fixture.runtime.recapture()
        fixture.runtime.ballClick(fixture.ballToken)
        fixture.runtime.select(emptyList())
        assertEquals("Edited", fixture.visible?.draft?.text)
        assertEquals(BallState.SELECTING, fixture.visible?.mode)
        assertEquals(listOf(BallState.READY, BallState.SELECTING), fixture.floating.states)
        val input = fixture.writes.single()
        assertEquals("Edited", input.sentence)
        assertEquals("source.app", input.sourcePackage)
        assertEquals("", input.sourceLabel)
        assertNull(input.contextText)
        assertEquals(321L, input.capturedAt)
        assertEquals(CropBounds(5, 10, 70, 20), input.cropBounds)
        fixture.saveResult.completeExceptionally(IOException("test failure"))
        runCurrent()
        assertEquals("Edited", fixture.visible?.draft?.text)
        assertTrue(checkNotNull(fixture.visible).canSave)
        assertTrue(fixture.removed.isEmpty())
        fixture.saveResult = CompletableDeferred(Unit)
        fixture.runtime.save()
        runCurrent()
        assertNull(fixture.visible)
        assertEquals(listOf(input.frameImage), fixture.removed)
        assertEquals(listOf(input, input), fixture.writes)
        assertEquals(BallState.READY, fixture.floating.states.last())
    }

    @Test fun cancelDraftKeepsFrameAndForcedDisconnectDefersCleanupUntilSaveEnds() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.select()
        val frame = checkNotNull(fixture.visible).frame
        fixture.runtime.cancelDraft()
        assertNull(fixture.visible?.draft)
        assertSame(frame, fixture.visible?.frame)
        assertTrue(fixture.removed.isEmpty())
        fixture.select()
        fixture.saveResult = CompletableDeferred()
        fixture.runtime.save()
        runCurrent()
        fixture.runtime.disconnectBall(fixture.ballToken)
        assertNull(fixture.visible)
        assertTrue(fixture.removed.isEmpty())
        fixture.saveResult.complete(Unit)
        runCurrent()
        assertEquals(listOf(frame.image), fixture.removed)
    }

    @Test fun failedSaveAfterScreenSuspensionReopensSameDraftAndFrameOnTheNextTap() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.select()
        fixture.runtime.edit("Retain my edit")
        val original = checkNotNull(fixture.visible)
        val originalHost = checkNotNull(fixture.ballHost)
        fixture.saveResult = CompletableDeferred()
        fixture.runtime.save()
        runCurrent()
        fixture.runtime.suspendBall(fixture.ballToken)
        assertEquals(BallState.READY, fixture.floating.states.last())
        fixture.saveResult.completeExceptionally(IOException("Storage failure"))
        runCurrent()
        assertNull(fixture.visible)
        assertEquals(CaptureNotice.SAVE_FAILED, fixture.notices.last())
        assertTrue(fixture.removed.isEmpty())

        fixture.capture()
        assertEquals(original, fixture.visible)
        val reopenedHost = checkNotNull(fixture.ballHost)
        assertTrue(reopenedHost !== originalHost)
        assertSame(reopenedHost, fixture.floating.lastRestoredHost)
        assertEquals(BallState.SELECTING, fixture.floating.statesAtRestore.last().last())
        assertEquals(1, fixture.events.count { it == "screenshot" })
        fixture.runtime.edit("Edited after reopening")
        fixture.runtime.suspendBall(fixture.ballToken)
        fixture.capture()
        assertEquals("Edited after reopening", fixture.visible?.draft?.text)
        fixture.saveResult = CompletableDeferred(Unit)
        fixture.runtime.save()
        runCurrent()
        assertEquals("Edited after reopening", fixture.writes.last().sentence)
        assertEquals(listOf(original.frame.image), fixture.removed)
        assertNull(fixture.visible)
    }

    @Test fun failedSaveAfterConnectionReplacementCanBeReopenedAndDiscarded() = runTest {
        val fixture = Fixture(this)
        fixture.capture()
        runCurrent()
        fixture.select()
        val original = checkNotNull(fixture.visible)
        fixture.saveResult = CompletableDeferred()
        fixture.runtime.save()
        runCurrent()
        fixture.runtime.connectSource(fixture.source())
        val newBall = fixture.runtime.connectBall(fixture.ball())
        fixture.saveResult.completeExceptionally(IOException("Storage failure"))
        runCurrent()
        assertTrue(fixture.removed.isEmpty())
        assertNull(fixture.visible)

        fixture.runtime.ballClick(newBall)
        assertEquals(original, fixture.visible)
        fixture.runtime.close()
        assertEquals(listOf(original.frame.image), fixture.removed)
        assertNull(fixture.visible)
        fixture.runtime.ballClick(newBall)
        runCurrent()
        assertEquals(2, fixture.events.count { it == "screenshot" })
    }

    @Test fun askAiSendsOnlyTheExactMessageAndLocksCaptureUntilAnswer() = runTest {
        val messages = mutableListOf<String>()
        val answers = ArrayDeque<CompletableDeferred<LlmResult>>()
        val fixture = Fixture(this, LlmService { LlmSession { message ->
            messages += message
            CompletableDeferred<LlmResult>().also(answers::addLast).await()
        } })
        fixture.capture()
        runCurrent()
        fixture.select()
        val runtime = fixture.runtime
        runtime.expandAi()
        runtime.askAi(AskAction.TRANSLATE)
        runtime.askAi(AskAction.EXPLAIN)
        runtime.askAi(AskAction.QUESTION, "Why?")
        runtime.edit("modified")
        runtime.select(emptyList())
        runtime.cancelDraft()
        runtime.recapture()
        runtime.save()
        runCurrent()
        assertEquals(listOf("Sentence:\nWhole comment\n\nTask:\nTranslate this sentence."), messages)
        assertEquals(BallState.SELECTING, fixture.visible?.mode)
        assertEquals(CaptureAiState.Sending, fixture.visible?.ai)
        assertEquals("Whole comment", fixture.visible?.draft?.text)
        assertTrue(fixture.writes.isEmpty())

        answers.removeFirst().complete(LlmResult.Answer("translated", "model"))
        runCurrent()
        assertEquals(CaptureAiState.Answer("translated", "model"), fixture.visible?.ai)
        runtime.askAi(AskAction.EXPLAIN)
        runCurrent()
        assertEquals("Sentence:\nWhole comment\n\nTask:\nExplain this sentence.", messages.last())
        answers.removeFirst().complete(LlmResult.Failed(LlmError.RATE_LIMIT))
        runCurrent()
        assertEquals(CaptureAiState.Error(LlmError.RATE_LIMIT), fixture.visible?.ai)
        runtime.retryAi()
        runCurrent()
        assertEquals(messages[messages.lastIndex - 1], messages.last())
        answers.removeFirst().complete(LlmResult.Answer("explained", "model"))
        runCurrent()
        runtime.askAi(AskAction.QUESTION, "Why?")
        runCurrent()
        assertEquals("Sentence:\nWhole comment\n\nQuestion:\nWhy?", messages.last())
        answers.removeFirst().complete(LlmResult.Failed(LlmError.INVALID_INPUT))
        runCurrent()
        runtime.retryAi()
        runCurrent()
        assertEquals(4, messages.size)
        runtime.save()
        runCurrent()
        assertEquals("Whole comment", fixture.writes.single().sentence)
        assertNull(fixture.visible)
    }

    @Test fun cancelAllowsAnImmediateAskAndDiscardsThePreviousRequestLateAnswer() = runTest {
        lateinit var late: Continuation<LlmResult>
        var callCount = 0
        var sessions = 0
        val fixture = Fixture(this, LlmService {
            sessions++
            LlmSession {
                callCount++
                if (callCount == 1) suspendCoroutine { late = it }
                else LlmResult.Answer("new", "model")
            }
        })
        fixture.capture()
        runCurrent()
        fixture.select()
        val runtime = fixture.runtime
        runtime.expandAi()
        runtime.askAi(AskAction.EXPLAIN)
        runCurrent()
        runtime.cancelAi()
        assertTrue(fixture.visible?.aiExpanded == true)
        assertEquals(CaptureAiState.Idle, fixture.visible?.ai)
        val expected = CaptureAiState.Answer("new", "model")
        try {
            runtime.askAi(AskAction.QUESTION, "Next?")
            assertEquals(CaptureAiState.Sending, fixture.visible?.ai)
            runCurrent()
            assertEquals(2, callCount)
            assertEquals(1, sessions)
            assertEquals(expected, fixture.visible?.ai)
        } finally {
            late.resume(LlmResult.Answer("old", "model"))
            runCurrent()
        }
        assertEquals(expected, fixture.visible?.ai)
        runtime.close()
        assertNull(fixture.visible)
    }

    @Test fun lifecycleInvalidationsCancelTheActiveAsk() = runTest {
        val invalidations: List<Fixture.() -> Unit> = listOf(
            { runtime.close() },
            { runtime.disconnectSource(sourceToken) },
            { runtime.disconnectBall(ballToken) },
            { runtime.suspendBall(ballToken) },
            { runtime.connectSource(source()) },
            { runtime.connectBall(ball()) },
            { runtime.ballClick(ballToken) },
        )
        for (invalidate in invalidations) {
            var cancelled = false
            val fixture = Fixture(this, LlmService { LlmSession {
                try {
                    CompletableDeferred<LlmResult>().await()
                } finally {
                    cancelled = true
                }
            } })
            fixture.capture()
            runCurrent()
            fixture.runtime.ballClick(fixture.ballToken)
            fixture.runtime.region(CropBounds(1, 2, 60, 60))
            runCurrent()
            fixture.select()
            assertEquals(BallState.RESULT, fixture.visible?.mode)
            fixture.runtime.expandAi()
            fixture.runtime.askAi(AskAction.EXPLAIN)
            runCurrent()
            assertEquals(CaptureAiState.Sending, fixture.visible?.ai)
            fixture.invalidate()
            runCurrent()
            assertTrue(cancelled)
            assertFalse(fixture.visible?.aiExpanded == true)
        }
    }

    private class Fixture(scope: TestScope, llm: LlmService? = null) : CaptureOverlay {
        private var root: FrameLayout? = null
        override val ballHost: FrameLayout? get() = root.takeIf { visible != null }
        val events = mutableListOf<String>()
        val notices = mutableListOf<CaptureNotice>()
        val removed = mutableListOf<FrameImage>()
        val writes = mutableListOf<NewRecord>()
        var visible: CaptureSession? = null
        var nodes = listOf(NativeNode("TextView", "Whole comment", CropBounds(5, 10, 70, 20)))
        var hideDelay = 0L
        var nativeDelay = 0L
        var takeScreenshot: suspend () -> Bitmap = { bitmap() }
        var saveResult = CompletableDeferred(Unit)
        var ocrResult = CompletableDeferred(listOf(TextBlock("OCR word", CropBounds(1, 2, 10, 20))))
        private var sequence = 0
        private val images = object : CaptureImages {
            override suspend fun save(bitmap: Bitmap): FrameImage {
                events.add("write")
                return FrameImage("frame-${sequence++}", bitmap.width, bitmap.height).also { bitmap.recycle() }
            }

            override fun remove(image: FrameImage) {
                removed.add(image)
            }
        }
        val runtime = CaptureRuntime(
            scope, images, this,
            { _, _ ->
                events.add("ocr")
                ocrResult.await()
            },
            { input ->
                writes.add(input)
                saveResult.await()
            },
            notices::add,
            { 321 },
            llm ?: LlmService { LlmSession { LlmResult.Failed(LlmError.NOT_CONFIGURED) } },
        )
        val sourceToken = runtime.connectSource(source())
        val floating = ball()
        val ballToken = runtime.connectBall(floating)

        fun source() = object : CaptureSource {
            override suspend fun screenshot(): Bitmap {
                events.add("screenshot")
                return takeScreenshot()
            }

            override suspend fun nativeText(): NativeText {
                events.add("native text")
                delay(nativeDelay)
                return NativeText("source.app", nodes)
            }
        }

        fun ball() = TestBall()

        inner class TestBall : CaptureBall {
            val states = mutableListOf<BallState>()
            val statesAtRestore = mutableListOf<List<BallState>>()
            var lastRestoredHost: FrameLayout? = null
                private set

            override fun renderState(state: BallState) {
                states += state
            }

            override suspend fun hideForCapture() {
                events.add("ball hide")
                delay(hideDelay)
            }

            override fun restore(host: FrameLayout?) {
                events.add("ball show")
                statesAtRestore += states.toList()
                lastRestoredHost = host
            }
        }

        fun capture() = runtime.ballClick(ballToken)
        fun select() = runtime.select(checkNotNull(visible).blocks)

        override fun render(session: CaptureSession) {
            events.add("render")
            if (root == null) root = FrameLayout(RuntimeEnvironment.getApplication())
            visible = session
        }

        override fun hide() {
            events.add("overlay hide")
            visible = null
        }

        override fun close() {
            events.add("overlay close")
            root = null
            visible = null
        }
    }

    companion object {
        private fun bitmap() = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
    }
}

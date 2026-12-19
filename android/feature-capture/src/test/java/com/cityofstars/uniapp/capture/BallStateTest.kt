package com.cityofstars.uniapp.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class BallStateTest {
    @Test
    fun everyStateMapsToOneOfExactlyThreeArgbColors() {
        val colors = BallState.entries.associateWith { it.color }
        assertEquals(
            mapOf(
                BallState.READY to 0xC4194D5D.toInt(),
                BallState.CAPTURING to 0xC4194D5D.toInt(),
                BallState.SELECTING to 0xC41E88E5.toInt(),
                BallState.RUBBER to 0xC4E65100.toInt(),
                BallState.RESULT to 0xC41E88E5.toInt(),
            ),
            colors,
        )
        assertEquals(3, colors.values.toSet().size)
    }

    @Test
    fun clickActionsDriveOnlyTheExpectedCaptureAndOverlayCalls() {
        var state = BallState.READY
        val calls = mutableListOf<BallAction>()

        fun dispatch(event: BallEvent) {
            val transition = state.transition(event)
            state = transition.state
            if (transition.action != BallAction.IGNORE) calls += transition.action
        }

        dispatch(BallEvent.CLICK)
        assertEquals(BallState.CAPTURING, state)
        dispatch(BallEvent.CLICK)
        assertEquals(BallState.CAPTURING, state)
        dispatch(BallEvent.CAPTURE_SUCCEEDED)
        assertEquals(BallState.SELECTING, state)
        dispatch(BallEvent.CLICK)
        assertEquals(BallState.RUBBER, state)
        dispatch(BallEvent.CLICK)
        assertEquals(BallState.SELECTING, state)
        dispatch(BallEvent.CLICK)
        dispatch(BallEvent.MANUAL_OCR_DISPLAYED)
        assertEquals(BallState.RESULT, state)
        dispatch(BallEvent.CLICK)
        assertEquals(BallState.SELECTING, state)
        assertEquals(
            listOf(
                BallAction.START_CAPTURE, BallAction.ENTER_RUBBER, BallAction.CANCEL_RUBBER,
                BallAction.ENTER_RUBBER, BallAction.CLEAR_RESULT,
            ),
            calls,
        )
    }

    @Test
    fun callbacksOnlyAffectTheirActiveStateAndOverlayCloseAlwaysResets() {
        for (state in BallState.entries) {
            val capturing = state == BallState.CAPTURING
            assertEquals(
                BallTransition(if (capturing) BallState.READY else state),
                state.transition(BallEvent.CAPTURE_FAILED),
            )
            assertEquals(
                BallTransition(if (capturing) BallState.SELECTING else state),
                state.transition(BallEvent.CAPTURE_SUCCEEDED),
            )
            assertEquals(
                BallTransition(if (state == BallState.RUBBER) BallState.RESULT else state),
                state.transition(BallEvent.MANUAL_OCR_DISPLAYED),
            )
            assertEquals(BallTransition(BallState.READY), state.transition(BallEvent.OVERLAY_CLOSED))
        }
    }
}

package com.cityofstars.uniapp.capture

internal enum class BallState { READY, CAPTURING, SELECTING, RUBBER, RESULT }

internal val BallState.color: Int
    get() = when (this) {
        BallState.READY, BallState.CAPTURING -> 0xC4194D5D.toInt()
        BallState.SELECTING, BallState.RESULT -> 0xC41E88E5.toInt()
        BallState.RUBBER -> 0xC4E65100.toInt()
    }

internal enum class BallEvent { CLICK, CAPTURE_SUCCEEDED, CAPTURE_FAILED, MANUAL_OCR_DISPLAYED, OVERLAY_CLOSED }

internal enum class BallAction { IGNORE, START_CAPTURE, ENTER_RUBBER, CANCEL_RUBBER, CLEAR_RESULT }

internal data class BallTransition(val state: BallState, val action: BallAction = BallAction.IGNORE)

internal fun BallState.transition(event: BallEvent): BallTransition = when (event) {
    BallEvent.CLICK -> when (this) {
        BallState.READY -> BallTransition(BallState.CAPTURING, BallAction.START_CAPTURE)
        BallState.CAPTURING -> BallTransition(this)
        BallState.SELECTING -> BallTransition(BallState.RUBBER, BallAction.ENTER_RUBBER)
        BallState.RUBBER -> BallTransition(BallState.SELECTING, BallAction.CANCEL_RUBBER)
        BallState.RESULT -> BallTransition(BallState.SELECTING, BallAction.CLEAR_RESULT)
    }
    BallEvent.CAPTURE_SUCCEEDED -> BallTransition(if (this == BallState.CAPTURING) BallState.SELECTING else this)
    BallEvent.CAPTURE_FAILED -> BallTransition(if (this == BallState.CAPTURING) BallState.READY else this)
    BallEvent.MANUAL_OCR_DISPLAYED -> BallTransition(if (this == BallState.RUBBER) BallState.RESULT else this)
    BallEvent.OVERLAY_CLOSED -> BallTransition(BallState.READY)
}

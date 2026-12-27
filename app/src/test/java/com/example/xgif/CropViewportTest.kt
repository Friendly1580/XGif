package com.example.xgif

import org.junit.Assert.assertEquals
import org.junit.Test

class CropViewportTest {
    private val view = CropViewport()
    private fun checkPx(expected: Float, actual: Float) = assertEquals(expected, actual, .001f)

    @Test fun fitsBothRotationsWithoutStretching() {
        view.layout(320, 180, 16f / 9)
        checkPx(320f, view.videoWidth)
        checkPx(180f, view.videoHeight)
        view.layout(320, 180, 9f / 16)
        checkPx(101.25f, view.videoWidth)
        checkPx(180f, view.videoHeight)
    }

    @Test fun zoomWithMovingFocusHoldsTheSameVideoPoint() {
        view.layout(400, 300, 4f / 3)
        // Point (60%, 40%) moves from (240,120) to (210,160).
        view.pinch(240f, 120f, 210f, 160f, 2f)
        checkPx(210f, 200f + view.panX + .1f * view.videoWidth)
        checkPx(160f, 150f + view.panY - .1f * view.videoHeight)
    }

    @Test fun panStopsAtEdgesAndKeepsLetterboxCentred() {
        view.layout(300, 300, 2f)
        view.pinch(150f, 150f, 150f, 150f, 1.5f)
        view.pinch(150f, 150f, 290f, 280f, 1f)
        checkPx(75f, view.panX)
        checkPx(0f, view.panY)
        view.pinch(290f, 280f, 10f, 10f, 1f)
        checkPx(-75f, view.panX)
        checkPx(0f, view.panY)
    }

    @Test fun clampedZoomDoesNotDriftAndZoomOutRecentres() {
        view.layout(200, 200, 1f)
        view.pinch(125f, 75f, 125f, 75f, 6f)
        view.pinch(125f, 75f, 125f, 75f, 2f)
        checkPx(5f, view.zoom)
        checkPx(-100f, view.panX)
        checkPx(100f, view.panY)
        view.pinch(100f, 100f, 100f, 100f, .01f)
        checkPx(1f, view.zoom)
        checkPx(0f, view.panX)
        checkPx(0f, view.panY)
    }

    @Test fun enteringFullScreenKeepsCentreAndResetFitsAgain() {
        view.layout(400, 300, 4f / 3)
        view.pinch(200f, 150f, 160f, 180f, 2f)
        view.layout(800, 600, 4f / 3)
        checkPx(-80f, view.panX)
        checkPx(60f, view.panY)
        view.reset()
        checkPx(800f, view.videoWidth)
        checkPx(600f, view.videoHeight)
        checkPx(0f, view.panX)
        checkPx(0f, view.panY)
    }

    @Test fun transientInvalidInputCannotCorruptTheViewport() {
        view.layout(400, 300, 4f / 3)
        view.pinch(200f, 150f, 200f, 150f, 2f)
        view.layout(0, 0, Float.NaN)
        view.pinch(150f, 150f, 100f, 100f, Float.POSITIVE_INFINITY)
        view.pinch(150f, 150f, Float.NaN, 30f, 1f)
        checkPx(800f, view.videoWidth)
        checkPx(600f, view.videoHeight)
        checkPx(0f, view.panX)
        checkPx(0f, view.panY)
    }
}

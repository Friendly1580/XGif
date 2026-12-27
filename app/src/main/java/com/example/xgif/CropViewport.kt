package com.example.xgif

import kotlin.math.max

/** The editor's magnifier never changes the crop or the exported pixels. */
class CropViewport {
    private var stageW = 0f
    private var stageH = 0f
    private var fitW = 0f
    private var fitH = 0f

    var zoom = 1f
        private set
    var panX = 0f
        private set
    var panY = 0f
        private set
    val videoWidth get() = fitW * zoom
    val videoHeight get() = fitH * zoom

    fun reset() {
        zoom = 1f
        panX = 0f
        panY = 0f
    }

    /** Aspect is width / height after rotation. Retain the source point at the
     * stage centre across layout changes, e.g. entering full-screen mode. */
    fun layout(stageWidth: Int, stageHeight: Int, aspect: Float) {
        if (stageWidth <= 0 || stageHeight <= 0 || !aspect.isFinite() || aspect <= 0f) return
        val oldW = videoWidth
        val oldH = videoHeight
        stageW = stageWidth.toFloat()
        stageH = stageHeight.toFloat()
        if (aspect >= stageW / stageH) {
            fitW = stageW
            fitH = stageW / aspect
        } else {
            fitW = stageH * aspect
            fitH = stageH
        }
        if (oldW > 0f && oldH > 0f) {
            pan(panX * (videoWidth / oldW), panY * (videoHeight / oldH))
        }
    }

    /** Both touch midpoints are stage coordinates. Factor 1 means pure pan. */
    fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
        if (stageW == 0f || !factor.isFinite() || factor <= 0f ||
            !fromX.isFinite() || !fromY.isFinite() || !toX.isFinite() || !toY.isFinite()) return
        val old = zoom
        zoom = (zoom * factor).coerceIn(1f, 5f)
        val scale = zoom / old
        // Keep the pixel under the fingers anchored even at a zoom limit.
        pan(toX - stageW / 2 - (fromX - stageW / 2 - panX) * scale,
            toY - stageH / 2 - (fromY - stageH / 2 - panY) * scale)
    }

    private fun pan(x: Float, y: Float) {
        val limitX = max(0f, (videoWidth - stageW) / 2)
        val limitY = max(0f, (videoHeight - stageH) / 2)
        panX = x.coerceIn(-limitX, limitX)
        panY = y.coerceIn(-limitY, limitY)
    }
}

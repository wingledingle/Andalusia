package com.silpa.feature.studio

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.SurfaceView
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer

/**
 * Low-latency "wet ink" overlay. While a solid ink stroke is being drawn, each new segment is drawn
 * straight into a front buffer (single-buffered, shown on the next scan-out) instead of waiting for the
 * normal triple-buffered frame. When the pen lifts, the real stroke has been drawn underneath by the
 * canvas, so the overlay is simply cleared.
 */
class InkLayer(context: Context) : SurfaceView(context) {
    /** One segment in view pixels: from (x0, y0, w0) to (x1, y1, w1), plus colour and the input event time. */
    class Seg(val x0: Float, val y0: Float, val w0: Float, val x1: Float, val y1: Float, val w1: Float, val color: Int, val eventTime: Long)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Average time from the input event to the front-buffer draw being done, in ms (rolling). */
    var latencyMs = 0f; private set

    private val renderer: CanvasFrontBufferedRenderer<Seg>? =
        if (Build.FINGERPRINT == "robolectric") null else runCatching {
            CanvasFrontBufferedRenderer(this, object : CanvasFrontBufferedRenderer.Callback<Seg> {
                override fun onDrawFrontBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, param: Seg) {
                    drawSeg(canvas, param)
                    val l = (SystemClock.uptimeMillis() - param.eventTime).toFloat()
                    latencyMs = if (latencyMs == 0f) l else latencyMs * 0.9f + l * 0.1f
                }
                override fun onDrawMultiBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, params: Collection<Seg>) {
                    // The canvas view below shows the finished stroke; this layer stays empty.
                    canvas.drawColor(0, BlendMode.CLEAR)
                }
            })
        }.getOrNull()

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        isClickable = false; isFocusable = false
    }

    val available get() = renderer != null

    private fun drawSeg(c: Canvas, s: Seg) {
        // Width varies along the segment with pressure: split it into a few round-capped pieces.
        val n = maxOf(1, (kotlin.math.hypot(s.x1 - s.x0, s.y1 - s.y0) / 3f).toInt().coerceAtMost(12))
        paint.color = s.color; dot.color = s.color
        for (i in 0 until n) {
            val a = i / n.toFloat(); val b = (i + 1) / n.toFloat()
            paint.strokeWidth = s.w0 + (s.w1 - s.w0) * (a + b) / 2
            c.drawLine(s.x0 + (s.x1 - s.x0) * a, s.y0 + (s.y1 - s.y0) * a, s.x0 + (s.x1 - s.x0) * b, s.y0 + (s.y1 - s.y0) * b, paint)
        }
        if (n == 1 && s.x0 == s.x1 && s.y0 == s.y1) c.drawCircle(s.x0, s.y0, s.w0 / 2, dot)
    }

    fun draw(seg: Seg) { renderer?.renderFrontBufferedLayer(seg) }

    /** Wipe the overlay (after the canvas has drawn the real stroke). */
    fun clear() { renderer?.commit() }

    fun cancel() { renderer?.cancel(); renderer?.clear() }

    fun release() { renderer?.release(true) }
}

package com.silpa.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class LiquifyKind(val label: String) { Push("Push"), Pinch("Pinch"), Bloat("Bloat"), TwirlRight("Twirl ↻"), TwirlLeft("Twirl ↺"), Restore("Restore") }

/**
 * A deformable grid laid over a lifted image. Vertex (i, j) carries the bitmap texel at
 * (i * w / cols, j * h / rows) to the doc position stored in [verts]. Drawn with Canvas.drawBitmapMesh,
 * so the preview and the committed result are the same operation.
 */
class WarpMesh(val cols: Int, val rows: Int, val verts: FloatArray, val rest: FloatArray = verts.copyOf()) {
    fun copy() = WarpMesh(cols, rows, verts.copyOf(), rest)
    fun transform(m: Matrix) { m.mapPoints(verts); m.mapPoints(rest) }

    fun draw(c: Canvas, bitmap: Bitmap, paint: Paint) = c.drawBitmapMesh(bitmap, cols, rows, verts, 0, null, 0, paint)

    /** Apply one liquify dab centred at (cx, cy) with drag (dx, dy). Strength is 0..1. */
    fun liquify(kind: LiquifyKind, cx: Float, cy: Float, radius: Float, strength: Float, dx: Float, dy: Float) {
        val r2 = radius * radius
        val k = strength.coerceIn(0f, 1f)
        var i = 0
        while (i < verts.size) {
            val x = verts[i]; val y = verts[i + 1]
            val ex = x - cx; val ey = y - cy; val d2 = ex * ex + ey * ey
            if (d2 < r2) {
                val f = 1f - d2 / r2; val w = f * f
                when (kind) {
                    LiquifyKind.Push -> { verts[i] = x + dx * w * k; verts[i + 1] = y + dy * w * k }
                    LiquifyKind.Pinch -> { verts[i] = x - ex * w * k * 0.08f; verts[i + 1] = y - ey * w * k * 0.08f }
                    LiquifyKind.Bloat -> { verts[i] = x + ex * w * k * 0.08f; verts[i + 1] = y + ey * w * k * 0.08f }
                    LiquifyKind.TwirlRight, LiquifyKind.TwirlLeft -> {
                        val a = w * k * 0.12f * (if (kind == LiquifyKind.TwirlRight) 1 else -1)
                        val ca = cos(a); val sa = sin(a)
                        verts[i] = cx + ex * ca - ey * sa; verts[i + 1] = cy + ex * sa + ey * ca
                    }
                    LiquifyKind.Restore -> { verts[i] = x + (rest[i] - x) * w * k * 0.3f; verts[i + 1] = y + (rest[i + 1] - y) * w * k * 0.3f }
                }
            }
            i += 2
        }
    }

    companion object {
        /** A grid fine enough for liquify (about 128 cells across the long side), mapped through [m]. */
        fun fromMatrix(bitmap: Bitmap, m: Matrix, maxCells: Int = 128): WarpMesh {
            val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
            val step = max(4f, max(w, h) / maxCells)
            val cols = max(1, ceil(w / step).toInt()); val rows = max(1, ceil(h / step).toInt())
            val v = FloatArray((cols + 1) * (rows + 1) * 2)
            var i = 0
            for (j in 0..rows) for (c in 0..cols) { v[i++] = w * c / cols; v[i++] = h * j / rows }
            m.mapPoints(v)
            return WarpMesh(cols, rows, v)
        }

        /** Smooth surface through the 4×4 [handles] (Catmull–Rom, so the image passes under every handle). */
        fun fromHandles(handles: FloatArray, cols: Int, rows: Int): WarpMesh {
            val v = FloatArray((cols + 1) * (rows + 1) * 2)
            val row = FloatArray(8)
            var i = 0
            for (j in 0..rows) {
                val t = j / rows.toFloat()
                for (c in 0..cols) {
                    val s = c / cols.toFloat()
                    for (r in 0..3) {
                        val o = r * 8
                        row[r * 2] = cr(handles[o], handles[o + 2], handles[o + 4], handles[o + 6], s)
                        row[r * 2 + 1] = cr(handles[o + 1], handles[o + 3], handles[o + 5], handles[o + 7], s)
                    }
                    v[i++] = cr(row[0], row[2], row[4], row[6], t)
                    v[i++] = cr(row[1], row[3], row[5], row[7], t)
                }
            }
            return WarpMesh(cols, rows, v)
        }

        /** Catmull–Rom through 4 evenly spaced samples at u = 0, 1/3, 2/3, 1, with mirrored end points. */
        private fun cr(p0: Float, p1: Float, p2: Float, p3: Float, u: Float): Float {
            val seg = (u * 3).toInt().coerceIn(0, 2)
            val t = u * 3 - seg
            val pts = floatArrayOf(2 * p0 - p1, p0, p1, p2, p3, 2 * p3 - p2)
            val a = pts[seg]; val b = pts[seg + 1]; val c = pts[seg + 2]; val d = pts[seg + 3]
            val t2 = t * t; val t3 = t2 * t
            return 0.5f * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
        }

        /** Grid lines to draw over the image while warping: every [every]th row and column. */
        fun gridLines(m: WarpMesh, every: Int): List<FloatArray> {
            val out = ArrayList<FloatArray>()
            val w = m.cols + 1
            for (j in 0..m.rows step every) out += FloatArray(w * 2) { m.verts[(j * w) * 2 + it] }
            for (c in 0..m.cols step every) out += FloatArray((m.rows + 1) * 2) { val j = it / 2; m.verts[(j * w + c) * 2 + it % 2] }
            return out
        }
    }
}

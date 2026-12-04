package com.silpa.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Curved (4-point curvilinear / fisheye) perspective. Two vanishing points sit on the horizon; two
 * more are derived above and below its midpoint at the same distance. Every guide line is a circle
 * through one pair, so a stroke snaps to the circle through its start point and the pair it follows.
 */
object Curvilinear {
    /** Circle as (cx, cy, r); r = +inf means the three points are collinear (a straight line). */
    data class Circle(val cx: Float, val cy: Float, val r: Float) { val isLine get() = !r.isFinite() }

    /** The four vanishing points: left/right on the horizon, then top/bottom. */
    fun points(a: FloatArray, b: FloatArray): List<FloatArray> {
        val mx = (a[0] + b[0]) / 2; val my = (a[1] + b[1]) / 2
        val dx = (b[0] - a[0]) / 2; val dy = (b[1] - a[1]) / 2
        return listOf(a, b, floatArrayOf(mx + dy, my - dx), floatArrayOf(mx - dy, my + dx))
    }

    fun circleThrough(ax: Float, ay: Float, bx: Float, by: Float, sx: Float, sy: Float): Circle {
        val d = 2 * (ax * (by - sy) + bx * (sy - ay) + sx * (ay - by))
        if (abs(d) < 1e-3f * hypot(bx - ax, by - ay).coerceAtLeast(1f)) return Circle(0f, 0f, Float.POSITIVE_INFINITY)
        val a2 = ax * ax + ay * ay; val b2 = bx * bx + by * by; val s2 = sx * sx + sy * sy
        val cx = (a2 * (by - sy) + b2 * (sy - ay) + s2 * (ay - by)) / d
        val cy = (a2 * (sx - bx) + b2 * (ax - sx) + s2 * (bx - ax)) / d
        return Circle(cx, cy, hypot(ax - cx, ay - cy))
    }

    /** Unit tangent at (sx, sy) of the guide through that point for the pair (a, b). */
    fun tangent(a: FloatArray, b: FloatArray, sx: Float, sy: Float): FloatArray {
        val c = circleThrough(a[0], a[1], b[0], b[1], sx, sy)
        val tx: Float; val ty: Float
        if (c.isLine) { tx = b[0] - a[0]; ty = b[1] - a[1] } else { tx = -(sy - c.cy); ty = sx - c.cx }
        val l = hypot(tx, ty).coerceAtLeast(1e-6f)
        return floatArrayOf(tx / l, ty / l)
    }

    /** Closest point to (px, py) on circle [c], or on the line through (sx, sy) along [dir] when it is a line. */
    fun project(c: Circle, sx: Float, sy: Float, dir: FloatArray, px: Float, py: Float): FloatArray {
        if (c.isLine) { val t = (px - sx) * dir[0] + (py - sy) * dir[1]; return floatArrayOf(sx + dir[0] * t, sy + dir[1] * t) }
        val dx = px - c.cx; val dy = py - c.cy; val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-6f)
        return floatArrayOf(c.cx + dx / l * c.r, c.cy + dy / l * c.r)
    }

    /**
     * Guide arcs for the pair (a, b): the minor arcs of circles through both points, from a straight
     * line (the chord) out to a half-circle on each side. Returns (cx, cy, r, startDeg, sweepDeg) per arc,
     * with r = +inf for the straight chord.
     */
    fun family(a: FloatArray, b: FloatArray, count: Int = 8): List<FloatArray> {
        val mx = (a[0] + b[0]) / 2; val my = (a[1] + b[1]) / 2
        val hx = (b[0] - a[0]) / 2; val hy = (b[1] - a[1]) / 2
        val half = hypot(hx, hy).coerceAtLeast(1f)
        val nx = -hy / half; val ny = hx / half
        val out = ArrayList<FloatArray>()
        out += floatArrayOf(0f, 0f, Float.POSITIVE_INFINITY, 0f, 0f)
        for (k in 1..count) {
            // Offsets of the circle centre from the chord: large = nearly straight, 0 = half circle.
            val off = half / kotlin.math.tan(Math.PI / 2 * k / (count + 1)).toFloat()
            for (side in intArrayOf(-1, 1)) {
                val cx = mx + nx * off * side; val cy = my + ny * off * side
                val r = hypot(a[0] - cx, a[1] - cy)
                val sa = Math.toDegrees(atan2((a[1] - cy).toDouble(), (a[0] - cx).toDouble())).toFloat()
                val sb = Math.toDegrees(atan2((b[1] - cy).toDouble(), (b[0] - cx).toDouble())).toFloat()
                var sweep = sb - sa
                while (sweep > 180f) sweep -= 360f
                while (sweep < -180f) sweep += 360f
                out += floatArrayOf(cx, cy, r, sa, sweep)
            }
        }
        return out
    }
}

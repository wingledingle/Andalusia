package com.silpa.app

import android.graphics.Color
import com.silpa.engine.BrushLibrary
import com.silpa.engine.Compositor
import com.silpa.engine.CurveFit
import com.silpa.engine.Document
import com.silpa.engine.QuickShape
import com.silpa.engine.Selection
import com.silpa.engine.SnapMode
import com.silpa.engine.StrokeEngine
import com.silpa.engine.StrokePoint
import com.silpa.engine.Symmetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StrokeAssistTest {
    private val rnd = java.util.Random(7)
    private fun jitter() = (rnd.nextFloat() - 0.5f) * 3f

    private fun arcPts(cx: Float, cy: Float, r: Float, a0: Double, a1: Double, n: Int = 60) =
        (0..n).map { i -> val a = a0 + (a1 - a0) * i / n; StrokePoint(cx + (cos(a) * r).toFloat() + jitter(), cy + (sin(a) * r).toFloat() + jitter(), 0.5f, 0f, i * 10L) }

    @Test fun arcFit_findsCircle_rejectsWiggle() {
        val a = QuickShape.fitArc(arcPts(200f, 200f, 120f, 0.2, 2.4))
        assertNotNull(a); a!!
        assertEquals(200f, a.cx, 4f); assertEquals(200f, a.cy, 4f); assertEquals(120f, a.r, 4f)
        assertEquals(2.2f, a.sweep, 0.1f)
        // Clockwise drawing gives a negative sweep.
        assertTrue(QuickShape.fitArc(arcPts(200f, 200f, 120f, 2.4, 0.2))!!.sweep < 0)
        // An S-curve is not an arc.
        val s = (0..60).map { i -> StrokePoint(40f + i * 5f, 200f + sin(i / 60.0 * 2 * PI).toFloat() * 60f, 0.5f, 0f, i * 10L) }
        assertNull(QuickShape.fitArc(s))
    }

    @Test fun curveFit_followsPathClosely() {
        val s = (0..120).map { i -> StrokePoint(40f + i * 3f, 200f + sin(i / 120.0 * 3 * PI).toFloat() * 80f + jitter(), 0.5f, 0f, i * 10L) }
        val c = QuickShape.fitCurve(s)!!
        assertTrue("few segments: ${c.segments}", c.segments in 1..12)
        val out = c.outline()
        // Every stroke point is near the fitted curve, and the ends are kept.
        val worst = s.maxOf { p -> out.minOf { q -> hypot(q[0] - p.x, q[1] - p.y) } }
        assertTrue("max deviation $worst", worst < 10f)
        assertEquals(s.first().x, out.first()[0], 0.01f); assertEquals(s.last().x, out.last()[0], 3f)
        // Adjust drags the end.
        val moved = c.adjust(500f, 300f).outline().last()
        assertEquals(500f, moved[0], 0.01f); assertEquals(300f, moved[1], 0.01f)
    }

    @Test fun rdp_dropsColinearPoints() {
        val p = (0..50).map { floatArrayOf(it * 2f, 10f) } + (1..50).map { floatArrayOf(100f, 10f + it * 2f) }
        val r = CurveFit.rdp(p, 1f)
        assertEquals(3, r.size)
    }

    @Test fun smart_picksTheRightThing() {
        val line = (0..40).map { StrokePoint(10f + it * 8f, 50f + jitter() * 0.3f, 0.5f, 0f, it * 10L) }
        assertTrue(QuickShape.smart(line) is QuickShape.Line)
        assertTrue(QuickShape.smart(arcPts(200f, 200f, 120f, 0.2, 2.4)) is QuickShape.Arc)
        val circle = arcPts(200f, 200f, 100f, 0.0, 2 * PI - 0.05)
        assertTrue(QuickShape.smart(circle) is QuickShape.Ellipse)
        val wave = (0..120).map { i -> StrokePoint(40f + i * 3f, 200f + sin(i / 120.0 * 3 * PI).toFloat() * 80f, 0.5f, 0f, i * 10L) }
        assertTrue(QuickShape.smart(wave) is QuickShape.Curve)
    }

    private fun engine(): Pair<StrokeEngine, com.silpa.engine.Layer> {
        val d = Document(400, 300)
        val l = d.newLayer("a").also { d.layers += it }; d.activeIndex = 0
        val sel = Selection(400, 300)
        return StrokeEngine(d, sel, Compositor(d, sel)) to l
    }

    @Test fun lazyBrush_hidesJitter_andTrailsByRadius() {
        val (eng, l) = engine()
        val pen = BrushLibrary.byId("Inking/Studio Pen")!!
        eng.begin(l, pen, Color.BLACK, Symmetry(), 0f, StrokePoint(50f, 150f, 0.5f, 0f, 0), lazy = 20f)
        // Jitter inside the radius: the brush doesn't move.
        for (i in 1..20) eng.add(StrokePoint(50f + jitter() * 4, 150f + jitter() * 4, 0.5f, 0f, i * 5L))
        assertEquals(1, eng.points.size)
        // A fast straight pull: the brush follows, staying R behind.
        for (i in 1..30) eng.add(StrokePoint(50f + i * 10f, 150f, 0.5f, 0f, 100 + i * 5L))
        val h = eng.inkHead()
        assertEquals(330f, h[0], 0.5f); assertEquals(150f, h[1], 0.5f)
        // The line ends at the brush, not at the pen.
        eng.end()
        val bmp = l.toBitmap()
        assertTrue(Color.alpha(bmp.getPixel(320, 150)) > 0)
        assertEquals(0, Color.alpha(bmp.getPixel(348, 150)))
    }

    @Test fun snapModes_redrawThroughEngine() {
        for (mode in listOf(SnapMode.Curve, SnapMode.Arc, SnapMode.Smart)) {
            val (eng, l) = engine()
            val pen = BrushLibrary.byId("Inking/Studio Pen")!!
            val pts = arcPts(200f, 160f, 100f, 0.3, 2.6)
            eng.begin(l, pen, Color.BLACK, Symmetry(), 0f, pts[0])
            pts.drop(1).forEach(eng::add)
            assertTrue("$mode snapped", eng.snapToShape(mode))
            if (mode != SnapMode.Curve) assertTrue(eng.shape is QuickShape.Arc) else assertTrue(eng.shape is QuickShape.Curve)
            eng.end()
            assertTrue(abs(0) == 0 && l.tiles.isNotEmpty())
        }
    }
}

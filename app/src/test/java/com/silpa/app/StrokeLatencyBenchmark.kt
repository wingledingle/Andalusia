package com.silpa.app

import android.graphics.Color
import com.silpa.engine.BrushLibrary
import com.silpa.engine.Compositor
import com.silpa.engine.Document
import com.silpa.engine.Selection
import com.silpa.engine.StrokeEngine
import com.silpa.engine.StrokePoint
import com.silpa.engine.Symmetry
import com.silpa.engine.TILE
import com.silpa.engine.tileKey
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stroke latency benchmark: the work done for one pen event, i.e. laying the new dabs and
 * recompositing the tiles under the pen, as a frame would. Runs typical brushes over a 4K
 * canvas with three layers, reports p50/p95/max per brush to build/reports/stroke-latency.txt,
 * and fails if p95 goes over the budget. Host-JVM timings are a regression guard; real-device
 * numbers come from the in-app "Show ink latency" overlay.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StrokeLatencyBenchmark {
    private val budgetP95Ms = 16.0 // one 60 Hz frame

    private fun measure(brushName: String, events: Int = 400): DoubleArray {
        val d = Document(3840, 2160)
        repeat(3) { d.layers += d.newLayer("L$it") }
        d.activeIndex = 1
        val sel = Selection(d.width, d.height)
        val comp = Compositor(d, sel)
        val eng = StrokeEngine(d, sel, comp)
        val brush = BrushLibrary.all.first { it.name == brushName }
        val times = DoubleArray(events)
        repeat(3) { warm -> // warm up JIT, then keep the last run
            val pts = (0 until events).map { i ->
                val t = i / events.toFloat() * 6f
                StrokePoint(1900f + cos(t) * (300f + i), 1080f + sin(t * 1.3f) * 400f, 0.4f + 0.5f * sin(t * 3).coerceAtLeast(0f), 0.3f, i * 4L)
            }
            eng.begin(d.active, brush, Color.rgb(30, 60, 200), Symmetry(), brush.smoothing, pts[0])
            for ((i, p) in pts.withIndex()) {
                val t0 = System.nanoTime()
                eng.add(p)
                val tx = (p.x / TILE).toInt(); val ty = (p.y / TILE).toInt()
                for (dx in -1..1) for (dy in -1..1) if (tx + dx in 0 until d.tilesX && ty + dy in 0 until d.tilesY) comp.tile(tileKey(tx + dx, ty + dy))
                times[i] = (System.nanoTime() - t0) / 1e6
            }
            eng.end()
            if (warm < 2) d.active.tiles.clear()
        }
        return times.sortedArray()
    }

    @Test fun strokeLatencyWithinBudget() {
        val brushes = listOf("Technical Pen", "HB Pencil", "Soft Airbrush", "Oil Paint", "Watercolor")
            .filter { n -> BrushLibrary.all.any { it.name == n } }
            .ifEmpty { BrushLibrary.all.take(5).map { it.name } }
        val report = StringBuilder("Stroke latency per pen event (ms): dabs + recomposite of the 3×3 tiles under the pen, 4K canvas, 3 layers\n")
        val fails = mutableListOf<String>()
        for (b in brushes) {
            val t = measure(b)
            val p50 = t[t.size / 2]; val p95 = t[(t.size * 0.95).toInt()]; val max = t.last()
            report.append("%-16s p50 %6.2f   p95 %6.2f   max %7.2f\n".format(b, p50, p95, max))
            if (p95 > budgetP95Ms) fails += "$b p95 ${"%.2f".format(p95)} ms"
        }
        File("build/reports").mkdirs(); File("build/reports/stroke-latency.txt").writeText(report.toString())
        println(report)
        assertTrue("Over the ${budgetP95Ms}ms budget: $fails", fails.isEmpty())
    }
}

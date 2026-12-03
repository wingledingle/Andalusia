package com.silpa.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.silpa.engine.Document
import com.silpa.engine.LiquifyKind
import com.silpa.engine.Ops
import com.silpa.engine.Selection
import com.silpa.engine.WarpMesh
import com.silpa.engine.splitIntoTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WarpTest {
    private fun doc(): Document {
        val d = Document(400, 400)
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        // Vertical black bar 190..210 on a white square 50..350.
        Canvas(bmp).apply { drawRect(50f, 50f, 350f, 350f, Paint().apply { color = Color.WHITE }); drawRect(190f, 50f, 210f, 350f, Paint().apply { color = Color.BLACK }) }
        d.newLayer("a").also { it.tiles.putAll(splitIntoTiles(bmp, 400, 400)); d.layers += it }
        d.activeIndex = 0
        return d
    }

    @Test fun meshIdentityKeepsPixels_liquifyAndWarpMoveThem() {
        val d = doc(); val l = d.active
        val f = Ops.lift(l, Selection(400, 400), d)!!
        val m = Matrix().apply { setTranslate(f.origin.left, f.origin.top) }
        val mesh = WarpMesh.fromMatrix(f.bitmap, m)
        // Zero handle displacement adds nothing.
        val zero = WarpMesh.fromHandles(FloatArray(32), mesh.cols, mesh.rows)
        assertTrue(zero.verts.all { kotlin.math.abs(it) < 1e-3f })
        // Liquify push to the right at the bar's centre bends it.
        val liq = mesh.copy()
        repeat(10) { liq.liquify(LiquifyKind.Push, 200f, 200f, 60f, 1f, 6f, 0f) }
        val e = Ops.commitWarp(l, f, liq, d, "Liquify")
        val out = l.toBitmap()
        assertEquals(Color.BLACK, out.getPixel(200, 60) or 0xFF000000.toInt()) // far from the dab: unchanged
        val barAt = (50 until 350).minByOrNull { Color.red(out.getPixel(it, 200)) }!!
        assertTrue("bar centre moved right to $barAt", barAt in 215..280)
        e.undo()
        // Warp: drag the middle-top handle (index 1) 40px right; the top of the image follows.
        val f2 = Ops.lift(l, Selection(400, 400), d)!!
        val base = WarpMesh.fromMatrix(f2.bitmap, Matrix().apply { setTranslate(f2.origin.left, f2.origin.top) })
        val disp = FloatArray(32); disp[2] = 40f
        val field = WarpMesh.fromHandles(disp, base.cols, base.rows)
        val warped = WarpMesh(base.cols, base.rows, FloatArray(base.verts.size) { base.verts[it] + field.verts[it] })
        Ops.commitWarp(l, f2, warped, d, "Warp")
        val w = l.toBitmap()
        assertTrue("top of bar shifted", Color.red(w.getPixel(200, 56)) > 200)
        assertTrue("bottom of bar stays", Color.red(w.getPixel(200, 345)) < 60)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BrushLibraryTest {
    @Test fun threeHundredUniqueBrushesThatAllPaint() {
        val all = com.silpa.engine.BrushLibrary.all
        println("brushes=${all.size} sets=${com.silpa.engine.BrushLibrary.sets.size}")
        assertEquals(300, all.size)
        assertEquals(all.size, all.map { it.id }.distinct().size)
        for (b in all) {
            val d = Document(160, 160); d.layers += d.newLayer("l"); d.activeIndex = 0
            val sel = Selection(160, 160); val eng = com.silpa.engine.StrokeEngine(d, sel, com.silpa.engine.Compositor(d, sel))
            if (b.mode == com.silpa.engine.BrushMode.Erase || b.mode == com.silpa.engine.BrushMode.Smudge || b.mode == com.silpa.engine.BrushMode.Clone) continue
            eng.begin(d.active, b.copy(size = minOf(b.size, 40f)), Color.BLACK, com.silpa.engine.Symmetry(), 0f, com.silpa.engine.StrokePoint(20f, 80f, 0.8f, 0f, 0L))
            for (i in 1..20) eng.add(com.silpa.engine.StrokePoint(20f + i * 6f, 80f + (i % 3), 0.8f, 0f, i * 16L))
            eng.end()
            assertTrue("${b.id} left marks", d.active.tiles.isNotEmpty())
        }
    }
}

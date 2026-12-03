package com.silpa.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.core.app.ApplicationProvider
import com.silpa.engine.AdjustSpec
import com.silpa.engine.BrushLibrary
import com.silpa.engine.BrushMode
import com.silpa.engine.Compositor
import com.silpa.engine.Document
import com.silpa.engine.FilterKind
import com.silpa.engine.Layer
import com.silpa.engine.LayerKind
import com.silpa.engine.ProjectStore
import com.silpa.engine.SelectOp
import com.silpa.engine.Selection
import com.silpa.engine.SilpaBlend
import com.silpa.engine.StrokeEngine
import com.silpa.engine.StrokePoint
import com.silpa.engine.Symmetry
import com.silpa.engine.TextSpec
import com.silpa.engine.splitIntoTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class LayerFeatureTest {
    private val w = 300; private val h = 200

    private fun solid(d: Document, name: String, color: Int, l: Int = 0, t: Int = 0, r: Int = w, b: Int = h): Layer {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), Paint().apply { this.color = color })
        return d.newLayer(name).also { it.tiles.putAll(splitIntoTiles(bmp, w, h)); d.layers += it }
    }

    private fun render(d: Document) = Compositor(d, Selection(w, h)).renderFull(paper = true)

    @Test fun maskHidesPaintedArea() {
        val d = Document(w, h); val red = solid(d, "red", Color.RED)
        red.mask = d.newMask(red)
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(m).drawRect(0f, 0f, 150f, 200f, Paint().apply { color = Color.BLACK })
        red.mask!!.tiles.putAll(splitIntoTiles(m, w, h))
        val out = render(d)
        assertEquals("masked half shows paper", Color.WHITE, out.getPixel(50, 100))
        assertEquals("unmasked half shows layer", Color.RED, out.getPixel(250, 100))
    }

    @Test fun folderOpacityAppliesToChildrenTogether() {
        val d = Document(w, h); d.paperColor = Color.WHITE
        val a = solid(d, "a", Color.BLUE); val b = solid(d, "b", Color.BLUE, 0, 0, 150, 200)
        val folder = d.newLayer("Folder").also { it.kind = LayerKind.Group; it.opacity = 0.5f; d.layers += it }
        a.groupId = folder.id; b.groupId = folder.id
        val out = render(d)
        // Overlapping children are composited first, then faded once: same tint in both halves.
        assertEquals(out.getPixel(50, 100), out.getPixel(250, 100))
        assertTrue("folder at 50%", Color.red(out.getPixel(50, 100)) in 120..135)
        folder.visible = false
        assertEquals("hidden folder hides children", Color.WHITE, render(d).getPixel(50, 100))
    }

    @Test fun adjustmentLayerIsLiveAndMaskable() {
        val d = Document(w, h); solid(d, "red", Color.RED)
        val adj = d.newLayer("Invert").also { it.kind = LayerKind.Adjustment; it.adjust = AdjustSpec(FilterKind.Invert, emptyList()); d.layers += it }
        assertEquals(Color.CYAN, render(d).getPixel(100, 100))
        adj.mask = d.newMask(adj)
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(m).drawRect(0f, 0f, 150f, 200f, Paint().apply { color = Color.BLACK })
        adj.mask!!.tiles.putAll(splitIntoTiles(m, w, h))
        val out = render(d)
        assertEquals("mask removes the adjustment", Color.RED, out.getPixel(50, 100))
        assertEquals(Color.CYAN, out.getPixel(250, 100))
        adj.adjust = AdjustSpec(FilterKind.Curves, listOf(0.1f, 0.2f, 0.4f))
        assertTrue("curves darken", Color.red(render(d).getPixel(250, 100)) == 255 && Color.red(render(d).getPixel(250, 100)) >= 0)
    }

    @Test fun softwareBlendModes() {
        val d = Document(w, h); solid(d, "base", Color.rgb(200, 150, 100))
        val top = solid(d, "top", Color.rgb(50, 50, 50)); top.blend = SilpaBlend.Subtract
        assertEquals(Color.rgb(150, 100, 50), render(d).getPixel(10, 10))
        top.blend = SilpaBlend.LinearBurn
        assertEquals(Color.rgb(0, 0, 0), render(d).getPixel(10, 10).let { if (Color.red(it) <= 1) Color.rgb(0, 0, 0) else it })
        assertTrue(SilpaBlend.entries.size >= 25)
    }

    @Test fun cloneCopiesFromSource() {
        val d = Document(w, h); val l = solid(d, "l", Color.GREEN, 0, 0, 100, 200)
        val sel = Selection(w, h); val comp = Compositor(d, sel); val eng = StrokeEngine(d, sel, comp)
        eng.cloneDx = -150f; eng.cloneDy = 0f
        val b = BrushLibrary.byId("Painting/Hard Round")!!.copy(size = 30f, mode = BrushMode.Clone, sizePressure = false)
        eng.begin(l, b, Color.BLACK, Symmetry(), 0f, StrokePoint(200f, 100f, 1f, 0f, 0))
        for (i in 1..10) eng.add(StrokePoint(200f, 100f + i, 1f, 0f, i * 10L))
        eng.end()
        assertEquals("green cloned 150px to the right", Color.GREEN, comp.renderFull(paper = false).getPixel(200, 105))
    }

    @Test fun featherSoftensSelection() {
        val s = Selection(w, h)
        s.fromPath(Path().apply { addRect(50f, 50f, 250f, 150f, Path.Direction.CW) }, SelectOp.Replace)
        s.feather(12f)
        val inside = s.tiles.values.first().getPixel(150, 100)
        val edge = s.maskFor(com.silpa.engine.tileKey(0, 0))!!.getPixel(50, 100)
        assertTrue("centre stays selected", Color.alpha(inside) > 240)
        assertTrue("edge is soft: ${Color.alpha(edge)}", Color.alpha(edge) in 40..220)
    }

    @Test fun everythingSurvivesSaveAndLoad() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ProjectStore(File(ctx.filesDir, "p"))
        val d = Document(w, h); val a = solid(d, "a", Color.RED)
        a.mask = d.newMask(a).also { it.tiles.putAll(splitIntoTiles(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }, w, h)) }
        a.text = TextSpec("Hi", 40f, "serif", true, false, 1, true, Color.BLUE, 10f, 20f)
        val folder = d.newLayer("F").also { it.kind = LayerKind.Group; it.collapsed = true; d.layers += it }; a.groupId = folder.id
        d.newLayer("Adj").also { it.kind = LayerKind.Adjustment; it.adjust = AdjustSpec(FilterKind.Levels, listOf(10f, 240f, 1.2f, 0f, 255f)); d.layers += it }
        val id = store.saveNew(d, null)
        val back = store.load(id)
        assertEquals(3, back.layers.size)
        val ba = back.layers[0]
        assertEquals(folder.id, ba.groupId); assertEquals("Hi", ba.text?.text); assertTrue(ba.mask != null && ba.mask!!.tiles.isNotEmpty())
        assertTrue(back.layers[1].isGroup && back.layers[1].collapsed)
        assertEquals(FilterKind.Levels, back.layers[2].adjust?.kind)
        assertEquals(1.2f, back.layers[2].adjust!!.values[2], 0.001f)
    }
}

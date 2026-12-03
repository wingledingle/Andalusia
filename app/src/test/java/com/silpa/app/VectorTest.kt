package com.silpa.app

import android.graphics.Color
import android.graphics.Matrix
import androidx.test.core.app.ApplicationProvider
import com.silpa.engine.BrushLibrary
import com.silpa.engine.Compositor
import com.silpa.engine.Document
import com.silpa.engine.ProjectStore
import com.silpa.engine.Selection
import com.silpa.engine.StrokeEngine
import com.silpa.engine.StrokePoint
import com.silpa.engine.Symmetry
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
class VectorTest {
    @Test fun strokesReplayExactly_moveAndPersist() {
        val d = Document(400, 300)
        val l = d.newLayer("v").also { it.vector = emptyList(); d.layers += it }; d.activeIndex = 0
        val sel = Selection(400, 300); val eng = StrokeEngine(d, sel, Compositor(d, sel))
        val pen = BrushLibrary.byId("Inking/Studio Pen")!!
        eng.begin(l, pen, Color.BLUE, Symmetry(), pen.smoothing, StrokePoint(40f, 150f, 0.3f, 0f, 0))
        for (i in 1..40) eng.add(StrokePoint(40f + i * 8f, 150f + kotlin.math.sin(i / 5.0).toFloat() * 60f, 0.3f + i / 80f, 0f, i * 14L))
        val v = eng.toVector()!!
        eng.end()
        l.vector = listOf(v)
        val drawn = l.toBitmap()
        // Clear and replay: identical pixels.
        for (k in l.tiles.keys.toList()) l.set(k, null)
        eng.replay(l, v)
        val again = l.toBitmap()
        var diff = 0
        for (y in 0 until 300) for (x in 0 until 400) if (drawn.getPixel(x, y) != again.getPixel(x, y)) diff++
        assertEquals("replayed pixels differ", 0, diff)
        // Hit-testing: on the line vs far away.
        val mid = v.points.let { floatArrayOf(it[(v.count / 2) * 5], it[(v.count / 2) * 5 + 1]) }
        assertTrue(v.distanceTo(mid[0], mid[1]) < 0f)
        assertTrue(v.distanceTo(10f, 10f) > 50f)
        // Moving the line 50px down moves its pixels.
        val moved = v.map(Matrix().apply { setTranslate(0f, 50f) })
        for (k in l.tiles.keys.toList()) l.set(k, null)
        eng.replay(l, moved)
        val m = l.toBitmap()
        assertEquals(drawn.getPixel(mid[0].toInt(), mid[1].toInt()), m.getPixel(mid[0].toInt(), mid[1].toInt() + 50))
        // Save and load keep the strokes.
        l.vector = listOf(v, moved)
        val store = ProjectStore(File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "p"))
        val back = store.load(store.saveNew(d, null))
        val bv = back.layers[0].vector!!
        assertEquals(2, bv.size)
        assertTrue(bv[1].points.contentEquals(moved.points))
        assertEquals(Color.BLUE, bv[0].color)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ComicBookTest {
    @Test fun pagesAddMoveDeleteAndExport() {
        val store = ProjectStore(File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "books"))
        val first = store.createBook("My comic", 300, 420, 3)
        val book = store.list().first { it.id == first }.book!!
        assertEquals(3, store.bookPages(book).size)
        val added = store.addPage(first)
        var pages = store.bookPages(book).map { it.id }
        assertEquals(listOf(0, 1, 2, 3), store.bookPages(book).map { it.page })
        assertEquals(added, pages[1])
        store.movePage(added, 2); pages = store.bookPages(book).map { it.id }
        assertEquals(added, pages[3])
        val neighbour = store.removePage(pages[0])
        assertEquals(3, store.bookPages(book).size)
        assertTrue(neighbour != null)
        // Pages keep the book when loaded and saved.
        val d = store.load(pages[1]); assertEquals(book, d.book); assertEquals("My comic", d.bookName)
        // A duplicate is a standalone artwork.
        val dup = store.duplicate(pages[1]); assertEquals(null, store.list().first { it.id == dup }.book)
        val remaining = store.bookPages(book)
        // (PDF export uses android.graphics.pdf.PdfDocument, which Robolectric doesn't implement; checked on device.)
        val cbz = java.io.ByteArrayOutputStream(); com.silpa.engine.Export.cbz(remaining.size, cbz) { store.renderPage(remaining[it].id) }
        val names = java.util.zip.ZipInputStream(cbz.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals(listOf("001.jpg", "002.jpg", "003.jpg"), names)
    }
}

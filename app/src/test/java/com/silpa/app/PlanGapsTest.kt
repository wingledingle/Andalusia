package com.silpa.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.silpa.engine.BrushPack
import com.silpa.engine.BrushSettings
import com.silpa.engine.BrushMode
import com.silpa.engine.Curvilinear
import com.silpa.engine.Filters
import com.silpa.engine.FilterKind
import com.silpa.engine.ProjectStore
import com.silpa.engine.TipShape
import com.silpa.engine.TonePattern
import com.silpa.ml.BankItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PlanGapsTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun brushPack_roundTripsSettingsAndImageTips() {
        val dir = File(ctx.filesDir, "tips_src").apply { mkdirs() }
        val tipFile = File(dir, "t.png")
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }.compress(Bitmap.CompressFormat.PNG, 100, tipFile.outputStream())
        val a = BrushSettings("Custom/1", "Inky", "My Brushes", tip = TipShape.Flat, size = 33f, spacing = 0.2f, mode = BrushMode.Paint, pattern = TonePattern.Cross,
            dualTip = TipShape.Chalk, wetMix = 0.4f, penOrientation = true, count = 3, custom = true)
        val b = BrushSettings("Custom/2", "Stamp", "My Brushes", tip = TipShape.Image, tipImagePath = tipFile.path, size = 90f, custom = true)
        val out = ByteArrayOutputStream(); BrushPack.write(listOf(a, b), out)
        val back = BrushPack.read(ByteArrayInputStream(out.toByteArray()), File(ctx.filesDir, "tips_in"))
        assertEquals(2, back.size)
        val a2 = back[0]
        assertEquals("Inky", a2.name); assertEquals(TipShape.Flat, a2.tip); assertEquals(33f, a2.size, 0f); assertEquals(0.2f, a2.spacing, 1e-6f)
        assertEquals(TonePattern.Cross, a2.pattern); assertEquals(TipShape.Chalk, a2.dualTip); assertEquals(0.4f, a2.wetMix, 1e-6f)
        assertTrue(a2.penOrientation); assertEquals(3, a2.count); assertTrue(a2.custom); assertEquals("My Brushes", a2.set)
        val b2 = back[1]
        assertEquals(TipShape.Image, b2.tip); assertNotNull(b2.tipImagePath); assertTrue(File(b2.tipImagePath!!).isFile)
        assertTrue(b2.tipImagePath != tipFile.path)
        // A non-pack ZIP is refused.
        val junk = ByteArrayOutputStream(); java.util.zip.ZipOutputStream(junk).use { it.putNextEntry(java.util.zip.ZipEntry("x.txt")); it.write(1); it.closeEntry() }
        assertTrue(runCatching { BrushPack.read(ByteArrayInputStream(junk.toByteArray()), File(ctx.filesDir, "tips_in")) }.isFailure)
    }

    @Test fun radialBlur_blursEdgesMoreThanCentre() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(Color.WHITE); val p = Paint().apply { color = Color.BLACK }; for (x in 0 until 200 step 10) drawRect(x.toFloat(), 0f, x + 5f, 200f, p) }
        val out = Filters.apply(FilterKind.RadialBlur, listOf(0.3f, 0.5f, 0.5f, 0f), bmp)
        fun contrast(b: Bitmap, y: Int, x0: Int) = (x0 until x0 + 10).map { Color.red(b.getPixel(it, y)) }.let { it.max() - it.min() }
        // Near the centre stripes stay crisp; far out along the zoom direction they don't change much either,
        // but across it (top edge, horizontal stripes of vertical bars) they smear.
        assertTrue(contrast(out, 100, 100) > 200)
        assertTrue("edge smeared: ${contrast(out, 2, 10)}", contrast(out, 2, 10) < contrast(bmp, 2, 10))
        val spin = Filters.apply(FilterKind.RadialBlur, listOf(0.3f, 0.5f, 0.5f, 1f), bmp)
        assertTrue(contrast(spin, 2, 100) < contrast(bmp, 2, 100))
    }

    @Test fun curvilinear_guidesPassThroughVanishingPoints() {
        val a = floatArrayOf(0f, 500f); val b = floatArrayOf(1000f, 500f)
        val pts = Curvilinear.points(a, b)
        assertEquals(500f, pts[2][0], 0.01f); assertEquals(0f, pts[2][1], 0.01f)
        assertEquals(500f, pts[3][0], 0.01f); assertEquals(1000f, pts[3][1], 0.01f)
        val c = Curvilinear.circleThrough(a[0], a[1], b[0], b[1], 500f, 300f)
        for (p in listOf(a, b, floatArrayOf(500f, 300f))) assertEquals(c.r, hypot(p[0] - c.cx, p[1] - c.cy), 0.5f)
        // On the horizon the guide is the straight horizon itself.
        assertTrue(Curvilinear.circleThrough(a[0], a[1], b[0], b[1], 300f, 500f).isLine)
        // Projecting snaps a nearby point onto the circle.
        val q = Curvilinear.project(c, 500f, 300f, floatArrayOf(1f, 0f), 620f, 340f)
        assertEquals(c.r, hypot(q[0] - c.cx, q[1] - c.cy), 0.5f)
        // Every arc in a family really ends at both points.
        for (arc in Curvilinear.family(a, b)) if (arc[2].isFinite()) {
            val e = Math.toRadians((arc[3] + arc[4]).toDouble())
            assertEquals(b[0], arc[0] + arc[2] * kotlin.math.cos(e).toFloat(), 1f); assertEquals(b[1], arc[1] + arc[2] * kotlin.math.sin(e).toFloat(), 1f)
            assertTrue(kotlin.math.abs(arc[4]) <= 180.01f)
        }
    }

    @Test fun trash_movesRestoresAndPurges() {
        val store = ProjectStore(File(ctx.filesDir, "trash_projects"))
        val id = store.create("Keep me", 300, 200)
        assertTrue(store.moveToTrash(id))
        assertTrue(store.list().none { it.id == id })
        assertEquals(listOf("Keep me"), store.trash().map { it.name })
        assertTrue(store.restore(id))
        assertTrue(store.list().any { it.id == id }); assertTrue(store.trash().isEmpty())
        // Book pages come back at the end of their book.
        val first = store.createBook("Comic", 300, 400, 3)
        val book = store.list().first { it.id == first }.book!!
        val pages = store.bookPages(book).map { it.id }
        store.removePage(pages[0])
        assertEquals(2, store.bookPages(book).size); assertEquals(1, store.trash().size)
        store.restore(pages[0])
        assertEquals(listOf(pages[1], pages[2], pages[0]), store.bookPages(book).map { it.id })
        assertEquals(listOf(0, 1, 2), store.bookPages(book).map { it.page })
        // Expired items are purged; empty clears the rest.
        store.moveToTrash(id)
        File(File(ctx.filesDir, "trash_projects_trash"), "$id/.trashed").writeText((System.currentTimeMillis() - 31L * 86_400_000).toString())
        assertTrue(store.trash().none { it.id == id })
        store.moveToTrash(first); store.emptyTrash(); assertTrue(store.trash().isEmpty())
    }

    @Test fun bankTags_orientationAndCutout() {
        assertEquals("Landscape", BankItem.orientationOf(1600, 900)); assertEquals("Portrait", BankItem.orientationOf(900, 1600)); assertEquals("Square", BankItem.orientationOf(1000, 1050))
        val cut = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawCircle(50f, 50f, 30f, Paint().apply { color = Color.RED }) }
        assertTrue(BankItem.isCutout(cut))
        val photo = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        assertFalse(BankItem.isCutout(photo))
        // A frame with a transparent hole in the middle is not a cutout.
        val hole = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE); Canvas(this).drawRect(30f, 30f, 70f, 70f, Paint().apply { blendMode = android.graphics.BlendMode.CLEAR }) }
        assertFalse(BankItem.isCutout(hole))
        val item = BankItem("x", File("x"), "Props", emptyList(), listOf("red"), emptyList(), "Flat color", 0, null, 0, false, "", 1600, 900, null, true)
        assertTrue("Landscape" in item.tags && "Cutout" in item.tags)
    }

    @Test fun skinShare_spotsSkinTones() {
        val skin = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(224, 172, 140)) }
        val sky = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 150, 230)) }
        assertTrue(com.silpa.ml.Analyzer.skinShare(skin) > 0.9f)
        assertTrue(com.silpa.ml.Analyzer.skinShare(sky) < 0.05f)
    }
}

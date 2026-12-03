package com.silpa.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.silpa.engine.BrushLibrary
import com.silpa.feature.studio.renderBrushPreview
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders every bundled brush into labelled sheets for visual review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BrushSheet {
    @Test fun sheet() {
        val all = BrushLibrary.all
        val cols = 5; val cw = 420; val ch = 120
        all.chunked(75).forEachIndexed { n, chunk ->
            val rows = (chunk.size + cols - 1) / cols
            val out = Bitmap.createBitmap(cols * cw, rows * ch, Bitmap.Config.ARGB_8888)
            val c = Canvas(out); c.drawColor(Color.WHITE)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16f; color = Color.DKGRAY }
            chunk.forEachIndexed { i, b ->
                val x = (i % cols) * cw.toFloat(); val y = (i / cols) * ch.toFloat()
                c.drawText("${b.set} / ${b.name}", x + 8, y + 18, tp)
                c.drawBitmap(renderBrushPreview(b, cw, 96, 0xFF1A1B1F.toInt()), x, y + 22, null)
            }
            File("build/brush-sheet").mkdirs()
            File("build/brush-sheet/brushes_$n.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

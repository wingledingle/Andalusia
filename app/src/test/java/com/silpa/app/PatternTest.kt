package com.silpa.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.silpa.ml.Analyzer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PatternTest {
    @Test fun repeatingPatternScoresHigh_noiseAndScenesLow() {
        val dots = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(dots).apply { drawColor(Color.WHITE); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 40, 60) }
            for (y in 0 until 8) for (x in 0 until 8) drawCircle(x * 64f + 32, y * 64f + 32, 18f, p) }
        val noise = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val r = Random(3); for (y in 0 until 512) for (x in 0 until 512) noise.setPixel(x, y, Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256)))
        val scene = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(scene).apply { drawColor(Color.rgb(120, 180, 230)); drawRect(0f, 340f, 512f, 512f, Paint().apply { color = Color.rgb(60, 140, 60) })
            drawCircle(400f, 100f, 50f, Paint().apply { color = Color.YELLOW }); drawRect(100f, 220f, 260f, 360f, Paint().apply { color = Color.rgb(150, 80, 40) }) }
        val flat = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        val sd = Analyzer.patternScore(dots); val sn = Analyzer.patternScore(noise); val ss = Analyzer.patternScore(scene); val sf = Analyzer.patternScore(flat)
        println("pattern dots=$sd noise=$sn scene=$ss flat=$sf")
        assertTrue("dots $sd", sd > 0.55f); assertTrue("noise $sn", sn < 0.55f); assertTrue("scene $ss", ss < 0.55f); assertTrue(sf == 0f)
    }
}

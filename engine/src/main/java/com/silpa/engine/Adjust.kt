package com.silpa.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Per-pixel colour adjustments that work tile by tile (so they can be live adjustment layers). */
object Adjust {
    /** Filters that only look at each pixel on its own, so they can run per tile without seams. */
    val layerKinds = listOf(
        FilterKind.Curves, FilterKind.Levels, FilterKind.ColorBalance, FilterKind.HueSaturation, FilterKind.BrightnessContrast,
        FilterKind.Invert, FilterKind.Desaturate, FilterKind.Sepia, FilterKind.Threshold, FilterKind.Posterize, FilterKind.GradientMap,
    )

    fun lut(kind: FilterKind, v: List<Float>): IntArray? = when (kind) {
        FilterKind.Curves -> {
            // Smooth curve through (0,0) (¼,s) (½,m) (¾,h) (1,1), monotone so it never folds back.
            val xs = floatArrayOf(0f, .25f, .5f, .75f, 1f); val ys = floatArrayOf(0f, v[0], v[1], v[2], 1f)
            for (i in 1 until 5) ys[i] = max(ys[i], ys[i - 1])
            IntArray(256) { i -> (monotone(xs, ys, i / 255f) * 255f).roundToInt().coerceIn(0, 255) }
        }
        FilterKind.Levels -> {
            val inB = v[0]; val inW = max(v[1], inB + 1f); val g = v[2]; val outB = v[3]; val outW = v[4]
            IntArray(256) { i -> val t = ((i - inB) / (inW - inB)).coerceIn(0f, 1f).pow(1f / g); (outB + (outW - outB) * t).roundToInt().coerceIn(0, 255) }
        }
        else -> null
    }

    private fun monotone(xs: FloatArray, ys: FloatArray, x: Float): Float {
        val n = xs.size; var i = 0
        while (i < n - 2 && x > xs[i + 1]) i++
        val h = xs[i + 1] - xs[i]; val t = (x - xs[i]) / h
        val d = FloatArray(n) { k -> when (k) { 0 -> (ys[1] - ys[0]) / (xs[1] - xs[0]); n - 1 -> (ys[n - 1] - ys[n - 2]) / (xs[n - 1] - xs[n - 2])
            else -> { val a = (ys[k] - ys[k - 1]) / (xs[k] - xs[k - 1]); val b = (ys[k + 1] - ys[k]) / (xs[k + 1] - xs[k]); if (a * b <= 0) 0f else 2f / (1f / a + 1f / b) } } }
        val t2 = t * t; val t3 = t2 * t
        return ((2 * t3 - 3 * t2 + 1) * ys[i] + (t3 - 2 * t2 + t) * h * d[i] + (-2 * t3 + 3 * t2) * ys[i + 1] + (t3 - t2) * h * d[i + 1]).coerceIn(0f, 1f)
    }

    /** Adjusts unpremultiplied ARGB pixels in place. */
    fun pixels(px: IntArray, spec: AdjustSpec) {
        val v = spec.values
        val table = lut(spec.kind, v)
        when {
            table != null -> for (i in px.indices) { val c = px[i]; px[i] = (c and 0xFF000000.toInt()) or (table[(c shr 16) and 255] shl 16) or (table[(c shr 8) and 255] shl 8) or table[c and 255] }
            spec.kind == FilterKind.ColorBalance -> {
                // Shifts towards red/green/blue, strongest in the midtones (Photoshop-style colour balance).
                for (i in px.indices) {
                    val c = px[i]; var r = ((c shr 16) and 255) / 255f; var g = ((c shr 8) and 255) / 255f; var b = (c and 255) / 255f
                    val l = (max(r, max(g, b)) + min(r, min(g, b))) / 2f
                    val w = (1f - abs(2f * l - 1f)) * 0.5f
                    r = (r + v[0] * w).coerceIn(0f, 1f); g = (g + v[1] * w).coerceIn(0f, 1f); b = (b + v[2] * w).coerceIn(0f, 1f)
                    px[i] = (c and 0xFF000000.toInt()) or ((r * 255).roundToInt() shl 16) or ((g * 255).roundToInt() shl 8) or (b * 255).roundToInt()
                }
            }
            else -> {
                val w = 256; val h = (px.size + w - 1) / w
                val bmp = Bitmap.createBitmap(px.copyOf(w * h), w, h, Bitmap.Config.ARGB_8888)
                val out = Filters.apply(spec.kind, v, bmp, spec.c1, spec.c2)
                val o = IntArray(w * h); out.getPixels(o, 0, w, 0, 0, w, h)
                System.arraycopy(o, 0, px, 0, px.size)
            }
        }
    }

    /** Applies [spec] to [target] (a tile), blended by [opacity] and hidden where [mask] is painted. */
    fun applyToTile(target: Bitmap, spec: AdjustSpec, opacity: Float, mask: Bitmap?) {
        val n = TILE * TILE
        val px = IntArray(n); target.getPixels(px, 0, TILE, 0, 0, TILE, TILE)
        val orig = px.copyOf()
        pixels(px, spec)
        val m = mask?.let { IntArray(n).also { a -> it.getPixels(a, 0, TILE, 0, 0, TILE, TILE) } }
        if (opacity < 1f || m != null) for (i in 0 until n) {
            val t = opacity * (1f - (m?.let { (it[i] ushr 24) / 255f } ?: 0f))
            if (t >= 0.999f) continue
            val a = orig[i]; val b = px[i]
            px[i] = Color.argb(Color.alpha(a), lerp(Color.red(a), Color.red(b), t), lerp(Color.green(a), Color.green(b), t), lerp(Color.blue(a), Color.blue(b), t))
        }
        target.setPixels(px, 0, TILE, 0, 0, TILE, TILE)
    }

    private fun lerp(a: Int, b: Int, t: Float) = (a + (b - a) * t).roundToInt()
}

/** Software blend modes Android lacks (Linear Burn, Vivid Light, Divide, ...). */
object Blends {
    private fun sep(m: SilpaBlend, cb: Float, cs: Float): Float = when (m) {
        SilpaBlend.LinearBurn -> max(0f, cb + cs - 1f)
        SilpaBlend.VividLight -> if (cs <= 0.5f) (if (cs <= 0f) 0f else max(0f, 1f - (1f - cb) / (2f * cs))) else (if (cs >= 1f) 1f else min(1f, cb / (2f * (1f - cs))))
        SilpaBlend.LinearLight -> (cb + 2f * cs - 1f).coerceIn(0f, 1f)
        SilpaBlend.PinLight -> if (cs <= 0.5f) min(cb, 2f * cs) else max(cb, 2f * cs - 1f)
        SilpaBlend.HardMix -> if (cb + cs >= 1f) 1f else 0f
        SilpaBlend.Subtract -> max(0f, cb - cs)
        SilpaBlend.Divide -> if (cs <= 0f) 1f else min(1f, cb / cs)
        else -> cs
    }

    /** Draws [src] over [dst] (both tile-sized) using a software blend mode. */
    fun draw(dst: Bitmap, src: Bitmap, mode: SilpaBlend, opacity: Float) {
        val n = dst.width * dst.height
        val d = IntArray(n); dst.getPixels(d, 0, dst.width, 0, 0, dst.width, dst.height)
        val s = IntArray(n); src.getPixels(s, 0, src.width, 0, 0, src.width, src.height)
        for (i in 0 until n) {
            val sc = s[i]; val asrc = ((sc ushr 24) / 255f) * opacity
            if (asrc <= 0f) continue
            val dc = d[i]; val ab = (dc ushr 24) / 255f
            val sr = ((sc shr 16) and 255) / 255f; val sg = ((sc shr 8) and 255) / 255f; val sb = (sc and 255) / 255f
            val br = ((dc shr 16) and 255) / 255f; val bg = ((dc shr 8) and 255) / 255f; val bb = (dc and 255) / 255f
            val rr: Float; val rg: Float; val rb: Float
            if (mode == SilpaBlend.DarkerColor || mode == SilpaBlend.LighterColor) {
                val ls = .3f * sr + .59f * sg + .11f * sb; val lb = .3f * br + .59f * bg + .11f * bb
                val pickSrc = if (mode == SilpaBlend.DarkerColor) ls < lb else ls > lb
                if (pickSrc) { rr = sr; rg = sg; rb = sb } else { rr = br; rg = bg; rb = bb }
            } else { rr = sep(mode, br, sr); rg = sep(mode, bg, sg); rb = sep(mode, bb, sb) }
            val ao = asrc + ab * (1 - asrc)
            fun ch(cs: Float, cb: Float, b: Float) = ((cs * asrc * (1 - ab) + cb * ab * (1 - asrc) + asrc * ab * b) / ao * 255f).roundToInt().coerceIn(0, 255)
            d[i] = ((ao * 255f).roundToInt().coerceIn(0, 255) shl 24) or (ch(sr, br, rr) shl 16) or (ch(sg, bg, rg) shl 8) or ch(sb, bb, rb)
        }
        dst.setPixels(d, 0, dst.width, 0, 0, dst.width, dst.height)
    }
}

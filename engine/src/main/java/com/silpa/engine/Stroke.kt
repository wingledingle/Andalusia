package com.silpa.engine

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/** [orientation]: the pen's barrel direction in canvas degrees (0 = pointing up), NaN when unknown (fingers, mice). */
data class StrokePoint(val x: Float, val y: Float, val pressure: Float = 1f, val tilt: Float = 0f, val time: Long = 0L, val orientation: Float = Float.NaN)

enum class SymmetryKind { None, Vertical, Horizontal, Quadrant, Radial, Kaleidoscope }

data class Symmetry(val kind: SymmetryKind = SymmetryKind.None, val count: Int = 6, val cx: Float = 0f, val cy: Float = 0f) {
    /** Transforms each dab position/angle is mirrored or rotated through. */
    fun transforms(): List<Matrix> {
        val out = mutableListOf(Matrix())
        fun m(f: Matrix.() -> Unit) = Matrix().apply(f)
        when (kind) {
            SymmetryKind.None -> Unit
            SymmetryKind.Vertical -> out += m { setScale(-1f, 1f, cx, cy) }
            SymmetryKind.Horizontal -> out += m { setScale(1f, -1f, cx, cy) }
            SymmetryKind.Quadrant -> { out += m { setScale(-1f, 1f, cx, cy) }; out += m { setScale(1f, -1f, cx, cy) }; out += m { setScale(-1f, -1f, cx, cy) } }
            SymmetryKind.Radial, SymmetryKind.Kaleidoscope -> {
                val n = count.coerceIn(2, 32)
                for (i in 1 until n) out += m { setRotate(360f * i / n, cx, cy) }
                if (kind == SymmetryKind.Kaleidoscope) {
                    for (i in 0 until n) out += m { setScale(-1f, 1f, cx, cy); postRotate(360f * i / n, cx, cy) }
                }
            }
        }
        return out
    }
}

/**
 * Turns pointer samples into brush dabs. Paint and erase strokes render into a [StrokeBuffer]
 * that the compositor shows live; smudge edits copies of layer tiles directly.
 */
class StrokeEngine(private val doc: Document, private val selection: Selection, private val compositor: Compositor) {
    private lateinit var brush: BrushSettings
    private var color = Color.BLACK
    private var layer: Layer? = null
    private var buffer: StrokeBuffer? = null
    private var transforms: List<Matrix> = listOf(Matrix())
    private var mirror: List<Boolean> = listOf(false)

    private var fx = 0f; private var fy = 0f
    private var lastDabX = 0f; private var lastDabY = 0f; private var lastP = 1f
    private var lastRaw: StrokePoint? = null
    private var velocity = 0f
    private var direction = 0f
    private var residual = 0f
    private var started = false
    private var smoothing = 0.25f
    /** Lazy-brush radius in doc pixels: the brush only follows once the pen is farther than this from it. 0 = off. */
    private var lazyRadius = 0f
    private var lx = 0f; private var ly = 0f
    private val rnd = Random(System.nanoTime())


    /** Every filtered point of this stroke, for QuickShape. */
    val points = ArrayList<StrokePoint>()
    var shape: QuickShape? = null
        private set

    // Smudge state
    private val smudgeBefore = HashMap<Long, Bitmap?>()
    private val smudgeOwned = HashSet<Long>()

    private val dabPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dabMatrix = Matrix()
    private val inv = Matrix()
    private val grainShaders = HashMap<Int, BitmapShader>()
    private var filterColor = 0
    private var dabFilter: PorterDuffColorFilter? = null
    private val localM = Matrix()

    val isActive get() = layer != null

    /** Every point the stroke was laid along (x, y, pressure, tilt, velocity per point), for vector layers. */
    val recorded = ArrayList<Float>()
    var recordedFill = false; private set
    private var ignoreSelection = false

    /** The finished stroke as vector data (call before [end]). */
    fun toVector(): VStroke? {
        if (recorded.size < 5) return null
        val pts = ArrayList(recorded)
        // end() finishes the line at the last raw pen point; include that segment.
        val lr = lastRaw
        if (lr != null && shape == null && started && lazyRadius == 0f) { pts.add(lr.x); pts.add(lr.y); pts.add(lr.pressure); pts.add(lr.tilt); pts.add(velocity) }
        return VStroke(pts.toFloatArray(), brush, color, transforms.map { m -> FloatArray(9).also(m::getValues) }, recordedFill)
    }

    /** Re-draw a stored vector stroke onto [target] exactly as it was first drawn. */
    fun replay(target: Layer, v: VStroke): Edit? {
        brush = v.brush; color = v.color; layer = target; smoothing = 0f; lazyRadius = 0f
        transforms = v.transforms.map { Matrix().apply { setValues(it) } }.ifEmpty { listOf(Matrix()) }
        mirror = transforms.map { val q = FloatArray(9); it.getValues(q); q[0] * q[4] - q[1] * q[3] < 0 }
        symmetryOn = transforms.size > 1
        points.clear(); shape = null; started = false; residual = 0f; velocity = 0f; lastRaw = null; direction = 0f
        buffer = StrokeBuffer(target, BrushMode.Paint, v.brush.opacity, v.brush.glow).also { compositor.stroke = it }
        val pts = v.points
        ignoreSelection = true
        try {
            if (v.filled) renderPath((0 until pts.size / 5).map { floatArrayOf(pts[it * 5], pts[it * 5 + 1]) }, false, true)
            else {
                var i = 0
                while (i + 4 < pts.size) { velocity = pts[i + 4]; emitTo(pts[i], pts[i + 1], pts[i + 2], pts[i + 3]); i += 5 }
            }
            return end()
        } finally { ignoreSelection = false; recorded.clear() }
    }

    private var lastTilt = 0f
    private var lastOrient = Float.NaN
    private var symmetryOn = false

    /**
     * True when this stroke is a plain solid ink line (hard round tip, full opacity, no texture or jitter),
     * so a fast front-buffer preview drawn as round-capped segments matches the real result.
     */
    val solidInk: Boolean get() {
        val b = if (::brush.isInitialized) brush else return false
        return layer != null && shape == null && !symmetryOn && b.mode == BrushMode.Paint && b.tip == TipShape.Round &&
            b.hardness >= 0.85f && b.opacity >= 0.95f && b.flow >= 0.95f && !b.opacityPressure && b.sizeJitter == 0f &&
            b.scatter == 0f && b.opacityJitter == 0f && b.hueJitter == 0f && b.grain == 0f && b.pattern == null &&
            b.dualTip == null && !b.glow && b.wetMix == 0f && b.count <= 1 && (Color.alpha(color) == 255)
    }

    /** Current smoothed pen position and line width, in doc pixels: (x, y, diameter). */
    fun inkHead(): FloatArray = floatArrayOf(fx, fy, diameter(lastP, lastTilt))
    val inkColor get() = color

    fun begin(target: Layer, settings: BrushSettings, argb: Int, symmetry: Symmetry, streamline: Float, p: StrokePoint, lazy: Float = 0f) {
        brush = settings; color = argb; layer = target
        smoothing = streamline; lazyRadius = max(0f, lazy); lx = p.x; ly = p.y
        transforms = symmetry.transforms()
        symmetryOn = transforms.size > 1
        mirror = transforms.map { val v = FloatArray(9); it.getValues(v); v[0] * v[4] - v[1] * v[3] < 0 }
        points.clear(); shape = null; recorded.clear(); recordedFill = false
        started = false; residual = 0f; velocity = 0f; lastRaw = p
        fx = p.x; fy = p.y
        carries.clear(); carryD = 0; smudgeBefore.clear(); smudgeOwned.clear()
        if (settings.mode == BrushMode.Clone) cloneSource = HashMap(target.tiles)
        if (settings.mode != BrushMode.Smudge && settings.mode != BrushMode.Clone) {
            buffer = StrokeBuffer(target, settings.mode, settings.opacity, settings.glow).also { compositor.stroke = it }
        }
        add(p)
    }

    fun add(p: StrokePoint) {
        if (layer == null) return
        if (shape != null) { shape = shape!!.adjust(p.x, p.y); renderShape(); return }
        val lr = lastRaw
        if (lr != null && p.time > lr.time) {
            val v = hypot(p.x - lr.x, p.y - lr.y) / (p.time - lr.time)
            velocity = velocity * 0.7f + v * 0.3f
        }
        lastRaw = p
        var tx = p.x; var ty = p.y
        if (lazyRadius > 0f) {
            // Lazy brush: the pen drags the brush on a string of length R; inside that circle nothing moves.
            val dx = p.x - lx; val dy = p.y - ly; val d = hypot(dx, dy)
            if (d > lazyRadius) { val m = (d - lazyRadius) / d; lx += dx * m; ly += dy * m }
            tx = lx; ty = ly
        }
        val k = 1f - smoothing.coerceIn(0f, 0.95f) * 0.9f
        val nx = fx + (tx - fx) * k; val ny = fy + (ty - fy) * k
        lastTilt = p.tilt; lastOrient = p.orientation
        if (lazyRadius > 0f && started && hypot(nx - fx, ny - fy) < 0.05f) return
        fx = nx; fy = ny
        points += StrokePoint(fx, fy, p.pressure, p.tilt, p.time)
        emitTo(fx, fy, p.pressure, p.tilt)
    }

    private fun emitTo(x: Float, y: Float, pressure: Float, tilt: Float) {
        recorded.add(x); recorded.add(y); recorded.add(pressure); recorded.add(tilt); recorded.add(velocity)
        if (!started) {
            started = true; lastDabX = x; lastDabY = y; lastP = pressure
            dab(x, y, pressure, tilt); return
        }
        val dx = x - lastDabX; val dy = y - lastDabY
        val dist = hypot(dx, dy)
        if (dist < 0.01f) return
        direction = atan2(dy, dx)
        var t = residual
        val sp0 = max(0.5f, brush.spacing * diameter(pressure, tilt))
        var traveled = 0f
        while (true) {
            val step = max(0.5f, brush.spacing * diameter(lastP + (pressure - lastP) * (traveled / dist), tilt))
            val next = traveled + (step - t)
            if (next > dist) { residual = t + (dist - traveled); break }
            traveled = next; t = 0f
            val f = traveled / dist
            dab(lastDabX + dx * f, lastDabY + dy * f, lastP + (pressure - lastP) * f, tilt)
        }
        if (sp0 <= 0f) residual = 0f
        lastDabX = x; lastDabY = y; lastP = pressure
    }

    private fun curve(p: Float) = p.coerceIn(0f, 1f).pow(brush.pressureGamma)

    private fun diameter(pressure: Float, tilt: Float): Float {
        var s = brush.size
        if (brush.sizePressure) s *= brush.minSize + (1f - brush.minSize) * curve(pressure)
        if (brush.tiltSize > 0f) s *= 1f + brush.tiltSize * (tilt / (PI.toFloat() / 2)).coerceIn(0f, 1f) * 2.5f
        if (brush.velocityThin > 0f) s *= 1f - brush.velocityThin * (velocity / 3f).coerceIn(0f, 0.85f)
        return max(0.5f, s)
    }

    private fun dab(x: Float, y: Float, pressure: Float, tilt: Float) {
        val b = brush
        repeat(max(1, b.count)) {
            var d = diameter(pressure, tilt)
            if (b.sizeJitter > 0) d *= 1f - b.sizeJitter * rnd.nextFloat()
            var a = b.flow * (if (b.opacityPressure) curve(pressure) else 1f)
            if (b.opacityJitter > 0) a *= 1f - b.opacityJitter * rnd.nextFloat()
            if (b.mode == BrushMode.Smudge) a = b.flow * (0.3f + 0.7f * curve(pressure))
            var ang = b.angle + when {
                b.penOrientation && lastOrient.isFinite() -> lastOrient + (if (b.tip == TipShape.Flat || b.tip == TipShape.Rake) 90f else 0f)
                b.followDirection -> Math.toDegrees(direction.toDouble()).toFloat() + (if (b.tip == TipShape.Flat || b.tip == TipShape.Rake) 90f else 0f)
                else -> 0f
            }
            if (b.angleJitter > 0) ang += (rnd.nextFloat() - 0.5f) * 360f * b.angleJitter
            var px = x; var py = y
            if (b.scatter > 0) {
                val r = d * b.scatter * rnd.nextFloat(); val t = rnd.nextFloat() * 2 * PI.toFloat()
                px += cos(t) * r; py += sin(t) * r
            }
            var c = color
            if (b.hueJitter > 0) {
                val hsv = FloatArray(3); Color.colorToHSV(c, hsv)
                hsv[0] = (hsv[0] + (rnd.nextFloat() - 0.5f) * 360f * b.hueJitter + 360f) % 360f
                c = Color.HSVToColor(Color.alpha(c), hsv)
            }
            if (b.wetMix > 0 && b.mode == BrushMode.Paint) c = mixWithCanvas(c, px, py, b.wetMix)
            val pt = FloatArray(2)
            for ((i, m) in transforms.withIndex()) {
                pt[0] = px; pt[1] = py; m.mapPoints(pt)
                val angle = if (mirror[i]) -ang + mirrorAngle(m) else ang + rotationOf(m)
                when (b.mode) {
                    BrushMode.Smudge -> smudgeDab(pt[0], pt[1], b.size, a, i)
                    BrushMode.Clone -> cloneDab(pt[0], pt[1], d, a * b.opacity)
                    else -> paintDab(pt[0], pt[1], d, a, angle, c)
                }
            }
        }
    }

    private fun rotationOf(m: Matrix): Float { val v = FloatArray(9); m.getValues(v); return Math.toDegrees(atan2(v[3], v[0]).toDouble()).toFloat() }
    private fun mirrorAngle(m: Matrix): Float { val v = FloatArray(9); m.getValues(v); return Math.toDegrees(atan2(v[3], v[0]).toDouble()).toFloat() + 180f }

    private fun mixWithCanvas(c: Int, x: Float, y: Float, amount: Float): Int {
        val l = layer ?: return c
        val ix = x.toInt(); val iy = y.toInt()
        if (ix !in 0 until doc.width || iy !in 0 until doc.height) return c
        val t = l.tiles[tileKey(ix / TILE, iy / TILE)] ?: return c
        val s = t.getPixel(ix % TILE, iy % TILE)
        if (Color.alpha(s) < 16) return c
        val f = amount * Color.alpha(s) / 255f
        fun mix(a: Int, b: Int) = (a + (b - a) * f).toInt()
        return Color.argb(Color.alpha(c), mix(Color.red(c), Color.red(s)), mix(Color.green(c), Color.green(s)), mix(Color.blue(c), Color.blue(s)))
    }

    private val patternShaders = HashMap<TonePattern, BitmapShader>()

    private fun grainShader(): BitmapShader? {
        dualShader()?.let { return it }
        brush.pattern?.let { t -> return patternShaders.getOrPut(t) { BitmapShader(TipFactory.pattern(t), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) } }
        if (brush.grain <= 0f) return null
        val bucket = (brush.grain * 10).toInt().coerceIn(1, 10)
        return grainShaders.getOrPut(bucket) {
            val g = TipFactory.grain(); val n = g.width
            val px = IntArray(n * n); g.getPixels(px, 0, n, 0, 0, n, n)
            val amt = bucket / 10f
            for (i in px.indices) {
                val v = Color.alpha(px[i]) / 255f
                px[i] = Color.argb(((1f - amt * (1f - v)) * 255).toInt().coerceIn(0, 255), 0, 0, 0)
            }
            BitmapShader(Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    private fun forTiles(x: Float, y: Float, r: Float, f: (Long, Int, Int) -> Unit) {
        val x0 = floor((x - r) / TILE).toInt().coerceAtLeast(0); val x1 = floor((x + r) / TILE).toInt().coerceAtMost(doc.tilesX - 1)
        val y0 = floor((y - r) / TILE).toInt().coerceAtLeast(0); val y1 = floor((y + r) / TILE).toInt().coerceAtMost(doc.tilesY - 1)
        for (ty in y0..y1) for (tx in x0..x1) f(tileKey(tx, ty), tx * TILE, ty * TILE)
    }

    private val dualShaders = HashMap<String, BitmapShader>()

    /**
     * Dual brush: the second shape is scattered into a tileable texture anchored to the canvas, and
     * every dab is cut by it, so the whole stroke breaks up consistently (dabs overlap too much for
     * per-dab cutting to show).
     */
    private fun dualShader(): BitmapShader? {
        val dual = brush.dualTip ?: return null
        val key = "$dual:${(brush.dualScale * 20).toInt()}:${(brush.dualScatter * 20).toInt()}:${(brush.size / 4).toInt()}"
        return dualShaders.getOrPut(key) {
            val n = 256
            val tex = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val c = Canvas(tex)
            val second = TipFactory.tip(brush.copy(tip = dual, hardness = 0.9f, tipImagePath = null))
            val stamp = (brush.size * brush.dualScale.coerceIn(0.1f, 3f)).coerceIn(4f, n / 2f)
            val count = (n * n / (stamp * stamp) * (1.6f - brush.dualScatter.coerceIn(0f, 1.5f)) * 1.2f).toInt().coerceIn(6, 600)
            val r = Random(dual.ordinal * 31 + 7)
            val m = Matrix(); val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.BLACK }
            repeat(count) {
                val x = r.nextFloat() * n; val y = r.nextFloat() * n; val rot = r.nextFloat() * 360f
                // Draw with wrap-around so the texture tiles seamlessly.
                for (ox in listOf(-n, 0, n)) for (oy in listOf(-n, 0, n)) {
                    m.reset(); m.postTranslate(-TipFactory.RES / 2f, -TipFactory.RES / 2f); m.postScale(stamp / TipFactory.RES, stamp / TipFactory.RES); m.postRotate(rot); m.postTranslate(x + ox, y + oy)
                    c.drawBitmap(second, m, p)
                }
            }
            BitmapShader(tex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    private fun paintDab(x: Float, y: Float, d: Float, alpha: Float, angle: Float, c: Int) {
        val buf = buffer ?: return
        val tip = TipFactory.tip(brush)
        val res = TipFactory.RES.toFloat()
        val sx = d / res; val sy = d * brush.roundness.coerceIn(0.05f, 1f) / res
        val shader = grainShader()
        dabPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt().coerceAtLeast(1)
        if (shader != null) {
            dabPaint.shader = shader
            if (c != filterColor) { filterColor = c; dabFilter = PorterDuffColorFilter(c or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN) }
            dabPaint.colorFilter = dabFilter
        } else {
            dabPaint.shader = null; dabPaint.colorFilter = null
            dabPaint.color = c or 0xFF000000.toInt()
            dabPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt().coerceAtLeast(1)
        }
        forTiles(x, y, d * 0.75f) { k, ox, oy ->
            val canvas = buf.canvas(k)
            dabMatrix.reset()
            dabMatrix.postTranslate(-res / 2, -res / 2)
            dabMatrix.postScale(sx, sy)
            dabMatrix.postRotate(angle)
            dabMatrix.postTranslate(x - ox, y - oy)
            if (shader != null) {
                dabMatrix.invert(inv)
                val gs = if (brush.pattern != null || brush.dualTip != null) 1f else brush.grainScale * 2f
                localM.setScale(gs, gs); localM.postTranslate(-ox.toFloat(), -oy.toFloat()); localM.postConcat(inv)
                shader.setLocalMatrix(localM)
            }
            canvas.drawBitmap(tip, dabMatrix, dabPaint)
            compositor.invalidate(k)
        }
    }

    private val scaledTips = HashMap<Int, Bitmap>()
    /** Paint picked up by the finger (premultiplied RGBA floats), one per symmetry copy. */
    private val carries = HashMap<Int, FloatArray>()
    private var carryD = 0
    private var tipAlpha = FloatArray(0)
    private var region = IntArray(0)

    private fun editable(k: Long): Bitmap {
        val l = layer!!
        if (k !in smudgeOwned) {
            val orig = l.tiles[k]
            smudgeBefore[k] = orig
            val copy = orig?.copy(Bitmap.Config.ARGB_8888, true) ?: newTile()
            l.tiles[k] = copy; smudgeOwned += k
        }
        return l.tiles[k]!!
    }

    /**
     * Real smudge, computed per pixel in floating point (no rounding drift, so paint never fades):
     * canvas = canvas + (carried − canvas)·tip·strength, then the carried paint picks up the canvas.
     * Works in premultiplied space so colour drags cleanly into empty areas.
     */
    private fun smudgeDab(x: Float, y: Float, diameter: Float, alpha: Float, idx: Int) {
        val d = ceil(diameter).toInt().coerceIn(2, 320)
        if (d != carryD) {
            carries.clear(); carryD = d
            val tip = Bitmap.createScaledBitmap(TipFactory.tip(brush), d, d, true)
            val px = IntArray(d * d); tip.getPixels(px, 0, d, 0, 0, d, d)
            tipAlpha = FloatArray(d * d) { (px[it] ushr 24) / 255f }
            region = IntArray(d * d)
        }
        val left = kotlin.math.round(x - d / 2f).toInt(); val top = kotlin.math.round(y - d / 2f).toInt()
        // Gather the canvas under the dab (unpremultiplied ARGB from tiles).
        val reg = region
        java.util.Arrays.fill(reg, 0)
        val l = layer!!
        forTiles(x, y, d / 2f + 1) { k, ox, oy ->
            val t = l.tiles[k] ?: return@forTiles
            val x0 = maxOf(left, ox); val y0 = maxOf(top, oy); val x1 = minOf(left + d, ox + TILE); val y1 = minOf(top + d, oy + TILE)
            if (x1 > x0 && y1 > y0) t.getPixels(reg, (y0 - top) * d + (x0 - left), d, x0 - ox, y0 - oy, x1 - x0, y1 - y0)
        }
        val carry = carries[idx]
        if (carry == null) {
            carries[idx] = FloatArray(d * d * 4).also { c -> for (i in 0 until d * d) premul(reg[i], c, i * 4) }
            return
        }
        val a = (brush.smudgeStrength * alpha).coerceIn(0.02f, 1f)
        val keep = brush.smudgeStrength.coerceIn(0f, 0.98f)
        val out = IntArray(d * d)
        val cur = FloatArray(4)
        for (i in 0 until d * d) {
            premul(reg[i], cur, 0)
            val t = tipAlpha[i] * a
            val ci = i * 4
            val na = cur[0] + (carry[ci] - cur[0]) * t
            val nr = cur[1] + (carry[ci + 1] - cur[1]) * t
            val ng = cur[2] + (carry[ci + 2] - cur[2]) * t
            val nb = cur[3] + (carry[ci + 3] - cur[3]) * t
            out[i] = unpremul(na, nr, ng, nb)
            // Pick up what was under the finger.
            carry[ci] = carry[ci] * keep + cur[0] * (1 - keep)
            carry[ci + 1] = carry[ci + 1] * keep + cur[1] * (1 - keep)
            carry[ci + 2] = carry[ci + 2] * keep + cur[2] * (1 - keep)
            carry[ci + 3] = carry[ci + 3] * keep + cur[3] * (1 - keep)
        }
        // Write back, respecting the selection mask.
        forTiles(x, y, d / 2f + 1) { k, ox, oy ->
            val mask = if (ignoreSelection) null else selection.maskFor(k)
            if (mask === Selection.EMPTY) return@forTiles
            val x0 = maxOf(left, ox, 0); val y0 = maxOf(top, oy, 0); val x1 = minOf(left + d, ox + TILE, doc.width); val y1 = minOf(top + d, oy + TILE, doc.height)
            if (x1 <= x0 || y1 <= y0) return@forTiles
            val t = editable(k)
            val w = x1 - x0; val h = y1 - y0
            val patch = IntArray(w * h)
            val old = if (mask != null) IntArray(w * h).also { t.getPixels(it, 0, w, x0 - ox, y0 - oy, w, h) } else null
            val m = if (mask != null) IntArray(w * h).also { mask.getPixels(it, 0, w, x0 - ox, y0 - oy, w, h) } else null
            for (yy in 0 until h) for (xx in 0 until w) {
                val v = out[(y0 - top + yy) * d + (x0 - left + xx)]
                patch[yy * w + xx] = if (m == null) v else lerpColor(old!![yy * w + xx], v, (m[yy * w + xx] ushr 24) / 255f)
            }
            t.setPixels(patch, 0, w, x0 - ox, y0 - oy, w, h)
            l.touched(k); compositor.invalidate(k)
        }
    }

    // ---- Clone stamp ----
    private var cloneSource: Map<Long, Bitmap> = emptyMap()
    var cloneDx = 0f; var cloneDy = 0f
    private val cloneTips = HashMap<Int, FloatArray>()

    /** Paints pixels copied from (x + dx, y + dy) of the layer as it was when the stroke began. */
    private fun cloneDab(x: Float, y: Float, diameter: Float, alpha: Float) {
        val d = ceil(diameter).toInt().coerceIn(2, 320)
        val tip = cloneTips.getOrPut(d) {
            val t = Bitmap.createScaledBitmap(TipFactory.tip(brush), d, d, true)
            val px = IntArray(d * d); t.getPixels(px, 0, d, 0, 0, d, d); FloatArray(d * d) { (px[it] ushr 24) / 255f }
        }
        val left = kotlin.math.round(x - d / 2f).toInt(); val top = kotlin.math.round(y - d / 2f).toInt()
        val sl = kotlin.math.round(left + cloneDx).toInt(); val st = kotlin.math.round(top + cloneDy).toInt()
        val src = IntArray(d * d); gather(cloneSource, sl, st, d, src)
        val cur = IntArray(d * d); gather(layer!!.tiles, left, top, d, cur)
        val a = FloatArray(4); val b = FloatArray(4)
        val out = IntArray(d * d) { i ->
            val t = tip[i] * alpha.coerceIn(0f, 1f)
            if (t <= 0f) cur[i] else { premul(cur[i], a, 0); premul(src[i], b, 0)
                unpremul(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t, a[3] + (b[3] - a[3]) * t) }
        }
        writeRegion(left, top, d, out)
    }

    private fun gather(tiles: Map<Long, Bitmap>, left: Int, top: Int, d: Int, into: IntArray) {
        java.util.Arrays.fill(into, 0)
        val tx0 = floor(left.toFloat() / TILE).toInt(); val tx1 = floor((left + d - 1).toFloat() / TILE).toInt()
        val ty0 = floor(top.toFloat() / TILE).toInt(); val ty1 = floor((top + d - 1).toFloat() / TILE).toInt()
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val t = tiles[tileKey(tx, ty)] ?: continue
            val ox = tx * TILE; val oy = ty * TILE
            val x0 = maxOf(left, ox); val y0 = maxOf(top, oy); val x1 = minOf(left + d, ox + TILE); val y1 = minOf(top + d, oy + TILE)
            if (x1 > x0 && y1 > y0) t.getPixels(into, (y0 - top) * d + (x0 - left), d, x0 - ox, y0 - oy, x1 - x0, y1 - y0)
        }
    }

    /** Writes a d×d block of unpremultiplied pixels back into the layer (copy-on-write, selection-aware). */
    private fun writeRegion(left: Int, top: Int, d: Int, out: IntArray) {
        val l = layer!!
        val tx0 = floor(left.toFloat() / TILE).toInt().coerceAtLeast(0); val tx1 = floor((left + d - 1).toFloat() / TILE).toInt().coerceAtMost(doc.tilesX - 1)
        val ty0 = floor(top.toFloat() / TILE).toInt().coerceAtLeast(0); val ty1 = floor((top + d - 1).toFloat() / TILE).toInt().coerceAtMost(doc.tilesY - 1)
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val k = tileKey(tx, ty); val ox = tx * TILE; val oy = ty * TILE
            val mask = selection.maskFor(k)
            if (mask === Selection.EMPTY) continue
            val x0 = maxOf(left, ox, 0); val y0 = maxOf(top, oy, 0); val x1 = minOf(left + d, ox + TILE, doc.width); val y1 = minOf(top + d, oy + TILE, doc.height)
            if (x1 <= x0 || y1 <= y0) continue
            val t = editable(k)
            val w = x1 - x0; val h = y1 - y0
            val patch = IntArray(w * h)
            val old = if (mask != null) IntArray(w * h).also { t.getPixels(it, 0, w, x0 - ox, y0 - oy, w, h) } else null
            val m = if (mask != null) IntArray(w * h).also { mask.getPixels(it, 0, w, x0 - ox, y0 - oy, w, h) } else null
            for (yy in 0 until h) for (xx in 0 until w) {
                val v = out[(y0 - top + yy) * d + (x0 - left + xx)]
                patch[yy * w + xx] = if (m == null) v else lerpColor(old!![yy * w + xx], v, (m[yy * w + xx] ushr 24) / 255f)
            }
            t.setPixels(patch, 0, w, x0 - ox, y0 - oy, w, h)
            l.touched(k); compositor.invalidate(k)
        }
    }

    private fun premul(c: Int, o: FloatArray, at: Int) {
        val a = (c ushr 24).toFloat(); val f = a / 255f
        o[at] = a; o[at + 1] = ((c shr 16) and 255) * f; o[at + 2] = ((c shr 8) and 255) * f; o[at + 3] = (c and 255) * f
    }

    private fun unpremul(a: Float, r: Float, g: Float, b: Float): Int {
        val ai = kotlin.math.round(a).toInt().coerceIn(0, 255)
        if (ai == 0) return 0
        val inv = 255f / a
        return (ai shl 24) or (kotlin.math.round(r * inv).toInt().coerceIn(0, 255) shl 16) or
            (kotlin.math.round(g * inv).toInt().coerceIn(0, 255) shl 8) or kotlin.math.round(b * inv).toInt().coerceIn(0, 255)
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val pa = FloatArray(4); val pb = FloatArray(4); premul(a, pa, 0); premul(b, pb, 0)
        return unpremul(pa[0] + (pb[0] - pa[0]) * t, pa[1] + (pb[1] - pa[1]) * t, pa[2] + (pb[2] - pa[2]) * t, pa[3] + (pb[3] - pa[3]) * t)
    }

    // ---- Shapes: line, curve, polygon, rectangle, ellipse drawn with the current brush ----

    fun beginShape(target: Layer, settings: BrushSettings, argb: Int, symmetry: Symmetry) {
        brush = if (settings.mode == BrushMode.Smudge) settings.copy(mode = BrushMode.Paint) else settings
        color = argb; layer = target
        transforms = symmetry.transforms()
        mirror = transforms.map { val v = FloatArray(9); it.getValues(v); v[0] * v[4] - v[1] * v[3] < 0 }
        points.clear(); shape = null; started = false; residual = 0f; lastRaw = null
        buffer = StrokeBuffer(target, brush.mode, brush.opacity, brush.glow).also { compositor.stroke = it }
    }

    /** Re-renders the pending shape from scratch (called live while the user adjusts it). */
    fun renderPath(pts: List<FloatArray>, closed: Boolean, fill: Boolean) {
        val buf = buffer ?: return
        for (k in buf.tiles.keys) compositor.invalidate(k)
        buf.clear()
        recorded.clear(); recordedFill = fill && pts.size >= 3
        if (pts.isEmpty()) return
        if (fill && pts.size >= 3) {
            val path = android.graphics.Path().apply { moveTo(pts[0][0], pts[0][1]); for (i in 1 until pts.size) lineTo(pts[i][0], pts[i][1]); close() }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@StrokeEngine.color or 0xFF000000.toInt() }
            for (m in transforms) {
                val tp = android.graphics.Path(path); tp.transform(m)
                val b = android.graphics.RectF(); tp.computeBounds(b, true)
                val x0 = floor(b.left / TILE).toInt().coerceAtLeast(0); val x1 = floor(b.right / TILE).toInt().coerceAtMost(doc.tilesX - 1)
                val y0 = floor(b.top / TILE).toInt().coerceAtLeast(0); val y1 = floor(b.bottom / TILE).toInt().coerceAtMost(doc.tilesY - 1)
                for (ty in y0..y1) for (tx in x0..x1) {
                    val k = tileKey(tx, ty); val c = buf.canvas(k)
                    c.save(); c.translate(-(tx * TILE).toFloat(), -(ty * TILE).toFloat()); c.drawPath(tp, p); c.restore()
                    compositor.invalidate(k)
                }
            }
        }
        started = false; residual = 0f; direction = 0f
        val seq = if (closed && pts.size > 2) pts + listOf(pts[0]) else pts
        for (pt in seq) emitTo(pt[0], pt[1], 0.85f, 0f)
    }

    /** Finishes the stroke and returns the undoable edit. */
    fun end(): Edit? {
        val l = layer ?: return null
        val lr = lastRaw
        if (lr != null && shape == null && started && lazyRadius == 0f) emitTo(lr.x, lr.y, lr.pressure, lr.tilt)
        layer = null
        if (brush.mode == BrushMode.Smudge || brush.mode == BrushMode.Clone) {
            carries.clear(); carryD = 0; cloneSource = emptyMap()
            if (smudgeBefore.isEmpty()) return null
            val after = smudgeOwned.associateWith { l.tiles[it] }
            return TileEdit(brush.name, l, HashMap(smudgeBefore), after)
        }
        val buf = buffer ?: return null
        buffer = null
        compositor.stroke = null
        if (buf.tiles.isEmpty()) return null
        val before = HashMap<Long, Bitmap?>(); val after = HashMap<Long, Bitmap?>()
        val p = Paint().apply {
            alpha = (buf.opacity * 255).toInt()
            blendMode = when {
                buf.mode == BrushMode.Erase -> BlendMode.DST_OUT
                l.alphaLock -> BlendMode.SRC_ATOP
                buf.glow -> BlendMode.PLUS
                else -> BlendMode.SRC_OVER
            }
        }
        for ((k, st) in buf.tiles) {
            val old = l.tiles[k]
            if (old == null && (buf.mode == BrushMode.Erase || l.alphaLock)) { st.recycle(); continue }
            val n = old?.copy(Bitmap.Config.ARGB_8888, true) ?: newTile()
            val mask = selection.maskFor(k)
            if (mask != null) Canvas(st).drawBitmap(mask, 0f, 0f, Paint().apply { blendMode = BlendMode.DST_IN })
            Canvas(n).drawBitmap(st, 0f, 0f, p)
            st.recycle()
            before[k] = old; after[k] = n
            l.set(k, n)
        }
        return if (after.isEmpty()) null else TileEdit(brush.name, l, before, after)
    }

    fun cancel() {
        val l = layer ?: return
        layer = null
        buffer?.tiles?.keys?.forEach { compositor.invalidate(it) }
        buffer = null; compositor.stroke = null
        for ((k, b) in smudgeBefore) l.set(k, b)
        smudgeBefore.clear(); smudgeOwned.clear()
    }

    // ---- QuickShape: hold at the end of a stroke to snap it to a clean shape ----

    /** Lazy-brush anchor (where the brush is being pulled to), in doc pixels, or null when lazy brush is off. */
    fun lazyAnchor(): FloatArray? = if (lazyRadius > 0f && layer != null) floatArrayOf(lx, ly, lazyRadius) else null

    fun snapToShape(mode: SnapMode = SnapMode.Shapes): Boolean {
        if (buffer == null || points.size < 4) return false
        val s = when (mode) {
            SnapMode.Shapes -> QuickShape.detect(points)
            SnapMode.Arc -> QuickShape.fitArc(points)
            SnapMode.Curve -> QuickShape.fitCurve(points)
            SnapMode.Smart -> QuickShape.smart(points)
        } ?: return false
        shape = s; renderShape(); return true
    }

    private fun renderShape() {
        val buf = buffer ?: return
        val s = shape ?: return
        for (k in buf.tiles.keys) compositor.invalidate(k)
        buf.clear()
        recorded.clear()
        val pts = s.outline()
        started = false; residual = 0f
        val pr = points.map { it.pressure }.average().toFloat().coerceIn(0.3f, 1f)
        for (pt in pts) emitTo(pt[0], pt[1], pr, 0f)
    }
}

/** Which clean-up a hold at the end of a stroke performs. */
enum class SnapMode { Shapes, Curve, Arc, Smart }

/** Recognized shapes for QuickShape. */
sealed class QuickShape {
    abstract fun outline(): List<FloatArray>
    abstract fun adjust(x: Float, y: Float): QuickShape

    data class Line(val x0: Float, val y0: Float, val x1: Float, val y1: Float) : QuickShape() {
        override fun outline() = listOf(floatArrayOf(x0, y0), floatArrayOf(x1, y1))
        override fun adjust(x: Float, y: Float) = copy(x1 = x, y1 = y)
    }

    data class Ellipse(val cx: Float, val cy: Float, val rx: Float, val ry: Float) : QuickShape() {
        override fun outline() = (0..96).map { i ->
            val t = 2 * PI * i / 96
            floatArrayOf(cx + (cos(t) * rx).toFloat(), cy + (sin(t) * ry).toFloat())
        }
        override fun adjust(x: Float, y: Float) = copy(rx = max(2f, abs(x - cx)), ry = max(2f, abs(y - cy)))
    }

    data class Rect(val l: Float, val t: Float, val r: Float, val b: Float) : QuickShape() {
        override fun outline() = listOf(floatArrayOf(l, t), floatArrayOf(r, t), floatArrayOf(r, b), floatArrayOf(l, b), floatArrayOf(l, t))
        override fun adjust(x: Float, y: Float) = copy(r = x, b = y)
    }

    /** Circular arc: centre, radius, start angle and signed sweep (radians). */
    data class Arc(val cx: Float, val cy: Float, val r: Float, val start: Float, val sweep: Float) : QuickShape() {
        override fun outline(): List<FloatArray> {
            val n = (abs(sweep) * r / 3f).toInt().coerceIn(8, 360)
            return (0..n).map { i -> val a = start + sweep * i / n; floatArrayOf(cx + r * cos(a), cy + r * sin(a)) }
        }
        override fun adjust(x: Float, y: Float): QuickShape {
            // Swing the end around the circle toward the pen, continuing in the same direction.
            var d = atan2(y - cy, x - cx) - (start + sweep)
            while (d > PI) d -= (2 * PI).toFloat()
            while (d < -PI) d += (2 * PI).toFloat()
            val s = (sweep + d).coerceIn((-2 * PI).toFloat(), (2 * PI).toFloat())
            return copy(sweep = if (abs(s) < 0.02f) 0.02f * sign(sweep) else s)
        }
    }

    /** Smooth curve made of cubic Béziers: [x0, y0, then c1x, c1y, c2x, c2y, x, y per segment]. */
    class Curve(val c: FloatArray) : QuickShape() {
        val segments get() = (c.size - 2) / 6
        override fun outline(): List<FloatArray> {
            val out = ArrayList<FloatArray>(); out += floatArrayOf(c[0], c[1])
            for (s in 0 until segments) {
                val o = s * 6
                val x0 = c[o]; val y0 = c[o + 1]; val x1 = c[o + 2]; val y1 = c[o + 3]
                val x2 = c[o + 4]; val y2 = c[o + 5]; val x3 = c[o + 6]; val y3 = c[o + 7]
                val len = hypot(x1 - x0, y1 - y0) + hypot(x2 - x1, y2 - y1) + hypot(x3 - x2, y3 - y2)
                val n = (len / 3f).toInt().coerceIn(4, 120)
                for (i in 1..n) {
                    val t = i / n.toFloat(); val u = 1 - t
                    val a = u * u * u; val b = 3 * u * u * t; val cc = 3 * u * t * t; val d = t * t * t
                    out += floatArrayOf(a * x0 + b * x1 + cc * x2 + d * x3, a * y0 + b * y1 + cc * y2 + d * y3)
                }
            }
            return out
        }
        override fun adjust(x: Float, y: Float): QuickShape {
            val n = c.copyOf(); val e = n.size - 2
            val dx = x - n[e]; val dy = y - n[e + 1]
            n[e] = x; n[e + 1] = y; n[e - 2] += dx; n[e - 1] += dy
            return Curve(n)
        }
    }

    companion object {
        private fun length(pts: List<StrokePoint>): Float {
            var len = 0f
            for (i in 1 until pts.size) len += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            return len
        }

        /**
         * Circle through the start, the middle (by length) and the end of the stroke. Returns an arc when
         * every point lies close to that circle, or null when the stroke isn't arc-like.
         */
        fun fitArc(pts: List<StrokePoint>): Arc? {
            if (pts.size < 3) return null
            val len = length(pts); if (len < 12f) return null
            var acc = 0f; var mid = pts[pts.size / 2]
            for (i in 1 until pts.size) { acc += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y); if (acc >= len / 2) { mid = pts[i]; break } }
            val a = pts.first(); val b = mid; val c = pts.last()
            val d = 2 * (a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y))
            if (abs(d) < 1e-3f) return null
            val a2 = a.x * a.x + a.y * a.y; val b2 = b.x * b.x + b.y * b.y; val c2 = c.x * c.x + c.y * c.y
            val cx = (a2 * (b.y - c.y) + b2 * (c.y - a.y) + c2 * (a.y - b.y)) / d
            val cy = (a2 * (c.x - b.x) + b2 * (a.x - c.x) + c2 * (b.x - a.x)) / d
            val r = hypot(a.x - cx, a.y - cy)
            if (r < 4f || r > len * 8f) return null   // nearly straight: leave it to line / curve
            val tol = max(3f, min(r, len) * 0.08f)
            var sum = 0f
            for (p in pts) { val e = abs(hypot(p.x - cx, p.y - cy) - r); if (e > tol * 1.8f) return null; sum += e }
            if (sum / pts.size > tol * 0.6f) return null
            // Signed sweep: follow the stroke's actual turning direction.
            var sweep = 0f; var prev = atan2(a.y - cy, a.x - cx)
            for (p in pts) {
                val ang = atan2(p.y - cy, p.x - cx); var dd = ang - prev
                while (dd > PI) dd -= (2 * PI).toFloat(); while (dd < -PI) dd += (2 * PI).toFloat()
                sweep += dd; prev = ang
            }
            if (abs(sweep) < 0.2f || abs(sweep) > 2 * PI * 1.02) return null
            return Arc(cx, cy, r, atan2(a.y - cy, a.x - cx), sweep.coerceIn((-2 * PI).toFloat(), (2 * PI).toFloat()))
        }

        /** Smooth Bézier curve that follows the stroke: Ramer–Douglas–Peucker, then Schneider's fit. */
        fun fitCurve(pts: List<StrokePoint>): Curve? {
            if (pts.size < 2 || length(pts) < 12f) return null
            val raw = pts.map { floatArrayOf(it.x, it.y) }
            val w = pts.maxOf { it.x } - pts.minOf { it.x }; val h = pts.maxOf { it.y } - pts.minOf { it.y }
            val diag = hypot(w, h)
            val simple = CurveFit.rdp(raw, (diag * 0.006f).coerceIn(0.75f, 4f))
            if (simple.size < 2) return null
            return Curve(CurveFit.fit(simple, max(2.5f, diag * 0.02f)))
        }

        /** Smart snap: closed strokes become rectangles / ellipses; open ones a line, an arc, or a smooth curve. */
        fun smart(pts: List<StrokePoint>): QuickShape? {
            val len = length(pts); if (len < 12f) return null
            val s = detect(pts)
            if (s is Rect || s is Ellipse) return s
            val chord = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
            if (chord / len > 0.975f) return Line(pts.first().x, pts.first().y, pts.last().x, pts.last().y)
            return fitArc(pts) ?: fitCurve(pts)
        }

        fun detect(pts: List<StrokePoint>): QuickShape? {
            val s = pts.first(); val e = pts.last()
            var len = 0f
            for (i in 1 until pts.size) len += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            if (len < 12f) return null
            val chord = hypot(e.x - s.x, e.y - s.y)
            if (chord / len > 0.92f) return Line(s.x, s.y, e.x, e.y)
            val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
            val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
            val w = maxX - minX; val h = maxY - minY
            if (chord > 0.25f * max(w, h)) return null
            val tol = 0.12f * max(w, h)
            val nearEdge = pts.count { p ->
                min(min(abs(p.x - minX), abs(p.x - maxX)), min(abs(p.y - minY), abs(p.y - maxY))) < tol
            }
            // A rectangle also reaches into all four corners; a circle stays ~0.21 × size away from them.
            val corners = listOf(minX to minY, maxX to minY, maxX to maxY, minX to maxY).all { (cx, cy) ->
                pts.any { p -> hypot(p.x - cx, p.y - cy) < tol }
            }
            return if (nearEdge > pts.size * 0.85f && corners) Rect(minX, minY, maxX, maxY)
            else Ellipse((minX + maxX) / 2, (minY + maxY) / 2, w / 2, h / 2)
        }
    }
}

/** Ramer–Douglas–Peucker simplification and Philip Schneider's cubic Bézier fitting (Graphics Gems, 1990). */
object CurveFit {
    fun rdp(p: List<FloatArray>, eps: Float): List<FloatArray> {
        // Drop exact repeats first.
        val pts = ArrayList<FloatArray>()
        for (q in p) if (pts.isEmpty() || hypot(q[0] - pts.last()[0], q[1] - pts.last()[1]) > 1e-3f) pts += q
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size); keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<IntArray>(); stack.addLast(intArrayOf(0, pts.size - 1))
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast().let { it[0] to it[1] }
            var best = -1; var bd = eps
            val ax = pts[a][0]; val ay = pts[a][1]; val dx = pts[b][0] - ax; val dy = pts[b][1] - ay
            val l = hypot(dx, dy)
            for (i in a + 1 until b) {
                val d = if (l < 1e-6f) hypot(pts[i][0] - ax, pts[i][1] - ay) else abs((pts[i][0] - ax) * dy - (pts[i][1] - ay) * dx) / l
                if (d > bd) { bd = d; best = i }
            }
            if (best >= 0) { keep[best] = true; stack.addLast(intArrayOf(a, best)); stack.addLast(intArrayOf(best, b)) }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    /** Fits cubic Béziers to [p] within [error] pixels. Returns [x0, y0, (c1x, c1y, c2x, c2y, x, y) per segment]. */
    fun fit(p: List<FloatArray>, error: Float): FloatArray {
        val out = ArrayList<Float>(); out += p[0][0]; out += p[0][1]
        if (p.size == 2) { line(p[0], p[1], out); return out.toFloatArray() }
        val t1 = norm(p[1][0] - p[0][0], p[1][1] - p[0][1])
        val n = p.size - 1
        val t2 = norm(p[n - 1][0] - p[n][0], p[n - 1][1] - p[n][1])
        fitCubic(p, 0, n, t1, t2, error * error, out, 0)
        return out.toFloatArray()
    }

    private fun line(a: FloatArray, b: FloatArray, out: ArrayList<Float>) {
        out += a[0] + (b[0] - a[0]) / 3; out += a[1] + (b[1] - a[1]) / 3
        out += a[0] + (b[0] - a[0]) * 2 / 3; out += a[1] + (b[1] - a[1]) * 2 / 3
        out += b[0]; out += b[1]
    }

    private fun norm(x: Float, y: Float): FloatArray { val l = hypot(x, y); return if (l < 1e-6f) floatArrayOf(0f, 0f) else floatArrayOf(x / l, y / l) }

    private fun fitCubic(p: List<FloatArray>, first: Int, last: Int, t1: FloatArray, t2: FloatArray, errSq: Float, out: ArrayList<Float>, depth: Int) {
        val nPts = last - first + 1
        if (nPts == 2) {
            val d = hypot(p[last][0] - p[first][0], p[last][1] - p[first][1]) / 3
            emit(floatArrayOf(p[first][0], p[first][1], p[first][0] + t1[0] * d, p[first][1] + t1[1] * d,
                p[last][0] + t2[0] * d, p[last][1] + t2[1] * d, p[last][0], p[last][1]), out); return
        }
        var u = chordParams(p, first, last)
        var bez = generate(p, first, last, u, t1, t2)
        var (maxErr, split) = maxError(p, first, last, bez, u)
        if (maxErr < errSq || depth > 24) { emit(bez, out); return }
        if (maxErr < errSq * 4) {
            repeat(4) {
                u = reparameterize(p, first, last, u, bez)
                bez = generate(p, first, last, u, t1, t2)
                val r = maxError(p, first, last, bez, u); maxErr = r.first; split = r.second
                if (maxErr < errSq) { emit(bez, out); return }
            }
        }
        val tc = norm(p[split - 1][0] - p[split + 1][0], p[split - 1][1] - p[split + 1][1])
        fitCubic(p, first, split, t1, tc, errSq, out, depth + 1)
        fitCubic(p, split, last, floatArrayOf(-tc[0], -tc[1]), t2, errSq, out, depth + 1)
    }

    private fun emit(b: FloatArray, out: ArrayList<Float>) { for (i in 2 until 8) out += b[i] }

    private fun chordParams(p: List<FloatArray>, first: Int, last: Int): FloatArray {
        val u = FloatArray(last - first + 1)
        for (i in first + 1..last) u[i - first] = u[i - first - 1] + hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1])
        val tot = u.last(); if (tot > 0) for (i in u.indices) u[i] /= tot
        return u
    }

    private fun generate(p: List<FloatArray>, first: Int, last: Int, u: FloatArray, t1: FloatArray, t2: FloatArray): FloatArray {
        val p0 = p[first]; val p3 = p[last]
        var c00 = 0f; var c01 = 0f; var c11 = 0f; var x0 = 0f; var x1 = 0f
        for (i in u.indices) {
            val t = u[i]; val m = 1 - t
            val b0 = m * m * m; val b1 = 3 * m * m * t; val b2 = 3 * m * t * t; val b3 = t * t * t
            val a0x = t1[0] * b1; val a0y = t1[1] * b1; val a1x = t2[0] * b2; val a1y = t2[1] * b2
            c00 += a0x * a0x + a0y * a0y; c01 += a0x * a1x + a0y * a1y; c11 += a1x * a1x + a1y * a1y
            val q = p[first + i]
            val tx = q[0] - (p0[0] * (b0 + b1) + p3[0] * (b2 + b3)); val ty = q[1] - (p0[1] * (b0 + b1) + p3[1] * (b2 + b3))
            x0 += a0x * tx + a0y * ty; x1 += a1x * tx + a1y * ty
        }
        val det = c00 * c11 - c01 * c01
        val segLen = hypot(p3[0] - p0[0], p3[1] - p0[1])
        var al = if (abs(det) < 1e-9f) 0f else (x0 * c11 - x1 * c01) / det
        var ar = if (abs(det) < 1e-9f) 0f else (c00 * x1 - c01 * x0) / det
        val eps = 1e-6f * segLen
        if (al < eps || ar < eps || al > segLen * 3 || ar > segLen * 3) { al = segLen / 3; ar = segLen / 3 }
        return floatArrayOf(p0[0], p0[1], p0[0] + t1[0] * al, p0[1] + t1[1] * al, p3[0] + t2[0] * ar, p3[1] + t2[1] * ar, p3[0], p3[1])
    }

    private fun bez(b: FloatArray, t: Float, out: FloatArray) {
        val m = 1 - t; val a = m * m * m; val c1 = 3 * m * m * t; val c2 = 3 * m * t * t; val d = t * t * t
        out[0] = a * b[0] + c1 * b[2] + c2 * b[4] + d * b[6]; out[1] = a * b[1] + c1 * b[3] + c2 * b[5] + d * b[7]
    }

    private fun maxError(p: List<FloatArray>, first: Int, last: Int, b: FloatArray, u: FloatArray): Pair<Float, Int> {
        var mx = 0f; var split = (last - first + 1) / 2 + first; val q = FloatArray(2)
        for (i in first + 1 until last) {
            bez(b, u[i - first], q)
            val dx = q[0] - p[i][0]; val dy = q[1] - p[i][1]; val d = dx * dx + dy * dy
            if (d >= mx) { mx = d; split = i }
        }
        return mx to split.coerceIn(first + 1, last - 1)
    }

    private fun reparameterize(p: List<FloatArray>, first: Int, last: Int, u: FloatArray, b: FloatArray): FloatArray {
        val q = FloatArray(2)
        return FloatArray(u.size) { i ->
            val t = u[i]; val pt = p[first + i]
            bez(b, t, q)
            val m = 1 - t
            // First and second derivatives.
            val d1x = 3 * (m * m * (b[2] - b[0]) + 2 * m * t * (b[4] - b[2]) + t * t * (b[6] - b[4]))
            val d1y = 3 * (m * m * (b[3] - b[1]) + 2 * m * t * (b[5] - b[3]) + t * t * (b[7] - b[5]))
            val d2x = 6 * (m * (b[4] - 2 * b[2] + b[0]) + t * (b[6] - 2 * b[4] + b[2]))
            val d2y = 6 * (m * (b[5] - 2 * b[3] + b[1]) + t * (b[7] - 2 * b[5] + b[3]))
            val ex = q[0] - pt[0]; val ey = q[1] - pt[1]
            val num = ex * d1x + ey * d1y; val den = d1x * d1x + d1y * d1y + ex * d2x + ey * d2y
            if (abs(den) < 1e-9f) t else (t - num / den).coerceIn(0f, 1f)
        }
    }
}

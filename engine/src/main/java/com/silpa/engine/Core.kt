package com.silpa.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.util.UUID

/** Canvases are stored as sparse 256px tiles: empty areas cost no memory, so huge canvases are practical. */
const val TILE = 256

const val MASK_SUFFIX = "__mask"

fun tileKey(tx: Int, ty: Int): Long = (tx.toLong() shl 32) or (ty.toLong() and 0xffffffffL)
fun keyX(k: Long): Int = (k shr 32).toInt()
fun keyY(k: Long): Int = k.toInt()

fun newTile(): Bitmap = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)

/** Blend modes. [mode] is null for modes Android can't do natively; those are blended per pixel (see [Blends]). */
enum class SilpaBlend(val label: String, val mode: BlendMode?, val psd: String) {
    Normal("Normal", BlendMode.SRC_OVER, "norm"),
    Multiply("Multiply", BlendMode.MULTIPLY, "mul "),
    Screen("Screen", BlendMode.SCREEN, "scrn"),
    Overlay("Overlay", BlendMode.OVERLAY, "over"),
    Darken("Darken", BlendMode.DARKEN, "dark"),
    Lighten("Lighten", BlendMode.LIGHTEN, "lite"),
    ColorDodge("Color Dodge", BlendMode.COLOR_DODGE, "div "),
    ColorBurn("Color Burn", BlendMode.COLOR_BURN, "idiv"),
    HardLight("Hard Light", BlendMode.HARD_LIGHT, "hLit"),
    SoftLight("Soft Light", BlendMode.SOFT_LIGHT, "sLit"),
    Difference("Difference", BlendMode.DIFFERENCE, "diff"),
    Exclusion("Exclusion", BlendMode.EXCLUSION, "smud"),
    Hue("Hue", BlendMode.HUE, "hue "),
    Saturation("Saturation", BlendMode.SATURATION, "sat "),
    Color("Color", BlendMode.COLOR, "colr"),
    Luminosity("Luminosity", BlendMode.LUMINOSITY, "lum "),
    Add("Add (Glow)", BlendMode.PLUS, "lddg"),
    LinearBurn("Linear Burn", null, "lbrn"),
    VividLight("Vivid Light", null, "vLit"),
    LinearLight("Linear Light", null, "lLit"),
    PinLight("Pin Light", null, "pLit"),
    HardMix("Hard Mix", null, "hMix"),
    Subtract("Subtract", null, "fsub"),
    Divide("Divide", null, "fdiv"),
    DarkerColor("Darker Color", null, "dkCl"),
    LighterColor("Lighter Color", null, "lgCl"),
    ;

    companion object {
        fun fromPsd(key: String) = entries.firstOrNull { it.psd == key } ?: Normal
    }
}

enum class LayerKind { Raster, Group, Adjustment }

/** Non-destructive adjustment carried by an adjustment layer. */
data class AdjustSpec(val kind: FilterKind, val values: List<Float>, val c1: Int = 0xFF140A3C.toInt(), val c2: Int = 0xFFFFD2A0.toInt())

/** Kept on text layers so the text stays editable. (x, y) is the top-left of the rendered text. */
data class TextSpec(
    val text: String, val size: Float, val family: String, val bold: Boolean, val italic: Boolean,
    val align: Int, val outline: Boolean, val color: Int, val x: Float, val y: Float,
)

/**
 * One stroke on a vector layer: the path it was laid along (x, y, pressure, tilt, velocity per point),
 * the brush and colour, and the symmetry transforms that were active. Immutable, so undo snapshots can share it.
 */
class VStroke(val points: FloatArray, val brush: BrushSettings, val color: Int, val transforms: List<FloatArray>, val filled: Boolean) : java.io.Serializable {
    val count get() = points.size / 5
    fun map(m: android.graphics.Matrix, widthScale: Float = 1f): VStroke {
        val out = points.copyOf(); val pt = FloatArray(2)
        for (i in 0 until count) { pt[0] = out[i * 5]; pt[1] = out[i * 5 + 1]; m.mapPoints(pt); out[i * 5] = pt[0]; out[i * 5 + 1] = pt[1] }
        val b = if (widthScale != 1f) brush.copy(size = (brush.size * widthScale).coerceIn(0.5f, 2000f)) else brush
        // Symmetry planes move with the strokes: T' = M · T · M⁻¹.
        val inv = android.graphics.Matrix(); m.invert(inv)
        val tr = transforms.map { t -> android.graphics.Matrix(m).apply { preConcat(android.graphics.Matrix().apply { setValues(t) }); preConcat(inv) }.let { r -> FloatArray(9).also(r::getValues) } }
        return VStroke(out, b, color, tr, filled)
    }
    fun withColor(c: Int) = VStroke(points, brush, c, transforms, filled)
    fun withSize(s: Float) = VStroke(points, brush.copy(size = s.coerceIn(0.5f, 2000f)), color, transforms, filled)
    /** Gentle smoothing of the path (keeps the ends). */
    fun smoothed(): VStroke {
        if (count < 3 || filled) return this
        val out = points.copyOf()
        for (i in 1 until count - 1) for (c in 0..1) out[i * 5 + c] = (points[(i - 1) * 5 + c] + 2 * points[i * 5 + c] + points[(i + 1) * 5 + c]) / 4
        return VStroke(out, brush, color, transforms, filled)
    }
    /** Distance from (x, y) to this stroke's path, in doc pixels (through every symmetry copy). */
    fun distanceTo(x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        val inv = android.graphics.Matrix(); val pt = floatArrayOf(x, y)
        for (t in transforms.ifEmpty { listOf(null) }) {
            pt[0] = x; pt[1] = y
            if (t != null) { val m = android.graphics.Matrix().apply { setValues(t) }; if (m.invert(inv)) inv.mapPoints(pt) }
            for (i in 0 until count) {
                val ax = points[i * 5]; val ay = points[i * 5 + 1]
                val bx = if (i + 1 < count) points[(i + 1) * 5] else ax; val by = if (i + 1 < count) points[(i + 1) * 5 + 1] else ay
                val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
                val tt = if (l2 == 0f) 0f else (((pt[0] - ax) * dx + (pt[1] - ay) * dy) / l2).coerceIn(0f, 1f)
                val ex = ax + dx * tt - pt[0]; val ey = ay + dy * tt - pt[1]
                best = minOf(best, kotlin.math.sqrt(ex * ex + ey * ey))
            }
        }
        return best - brush.size / 2
    }
    private companion object { private const val serialVersionUID = 1L }
}

data class LayerProps(
    val name: String,
    val visible: Boolean,
    val opacity: Float,
    val blend: SilpaBlend,
    val alphaLock: Boolean,
    val clipping: Boolean,
    val locked: Boolean,
    val reference: Boolean,
    val kind: LayerKind = LayerKind.Raster,
    /** Id of the folder this layer sits in (folders hold one level of layers, directly below the folder). */
    val groupId: String? = null,
    val collapsed: Boolean = false,
    val adjust: AdjustSpec? = null,
    val text: TextSpec? = null,
    /** Mask pixels: painted areas hide this layer. Null = no mask. */
    val mask: Layer? = null,
    /** Non-null on vector layers: the strokes that make up the layer's pixels. */
    val vector: List<VStroke>? = null,
)

class Layer(val id: String, var name: String, val width: Int, val height: Int) {
    val tiles = HashMap<Long, Bitmap>()
    var visible = true
    var opacity = 1f
    var blend = SilpaBlend.Normal
    var alphaLock = false
    var clipping = false
    var locked = false
    /** Reference layers are used by the fill tool to find line-art boundaries. */
    var reference = false
    var kind = LayerKind.Raster
    var groupId: String? = null
    var collapsed = false
    var adjust: AdjustSpec? = null
    var text: TextSpec? = null
    var mask: Layer? = null
    var vector: List<VStroke>? = null
    val isVector get() = vector != null
    val isGroup get() = kind == LayerKind.Group
    val isAdjustment get() = kind == LayerKind.Adjustment
    val isRaster get() = kind == LayerKind.Raster
    internal var listener: ((Layer, Long) -> Unit)? = null

    val tilesX get() = (width + TILE - 1) / TILE
    val tilesY get() = (height + TILE - 1) / TILE

    fun getOrCreate(k: Long): Bitmap = tiles.getOrPut(k) { newTile() }

    fun set(k: Long, b: Bitmap?) {
        if (b == null) tiles.remove(k) else tiles[k] = b
        listener?.invoke(this, k)
    }

    fun touched(k: Long) { listener?.invoke(this, k) }

    var props: LayerProps
        get() = LayerProps(name, visible, opacity, blend, alphaLock, clipping, locked, reference, kind, groupId, collapsed, adjust, text, mask, vector)
        set(p) {
            name = p.name; visible = p.visible; opacity = p.opacity; blend = p.blend
            alphaLock = p.alphaLock; clipping = p.clipping; locked = p.locked; reference = p.reference
            kind = p.kind; groupId = p.groupId; collapsed = p.collapsed; adjust = p.adjust; text = p.text; mask = p.mask; vector = p.vector
        }

    fun duplicate(newName: String = "$name copy"): Layer {
        val l = Layer(UUID.randomUUID().toString(), newName, width, height)
        l.props = props.copy(name = newName, mask = null)
        for ((k, b) in tiles) l.tiles[k] = b.copy(Bitmap.Config.ARGB_8888, true)
        mask?.let { m -> l.mask = Layer(l.id + MASK_SUFFIX, "mask", width, height).also { nm -> for ((k, b) in m.tiles) nm.tiles[k] = b.copy(Bitmap.Config.ARGB_8888, true) } }
        return l
    }

    /** Layer pixels with its mask applied (export, merging). */
    fun maskedBitmap(): Bitmap {
        val b = toBitmap()
        val m = mask ?: return b
        val c = Canvas(b); val p = Paint().apply { blendMode = BlendMode.DST_OUT }
        for ((k, t) in m.tiles) c.drawBitmap(t, (keyX(k) * TILE).toFloat(), (keyY(k) * TILE).toFloat(), p)
        return b
    }

    /** Flattens this layer into one full-size bitmap (used by filters, transform, export). */
    fun toBitmap(): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        for ((k, b) in tiles) c.drawBitmap(b, (keyX(k) * TILE).toFloat(), (keyY(k) * TILE).toFloat(), null)
        return out
    }

    /** Pixel bounds of non-transparent content, or null when empty. */
    fun contentBounds(): Rect? {
        if (tiles.isEmpty()) return null
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = Int.MIN_VALUE; var b = Int.MIN_VALUE
        val px = IntArray(TILE * TILE)
        for ((k, bmp) in tiles) {
            bmp.getPixels(px, 0, TILE, 0, 0, TILE, TILE)
            val ox = keyX(k) * TILE; val oy = keyY(k) * TILE
            for (y in 0 until TILE) {
                val row = y * TILE
                for (x in 0 until TILE) {
                    if (px[row + x] ushr 24 != 0) {
                        val gx = ox + x; val gy = oy + y
                        if (gx < l) l = gx; if (gx > r) r = gx
                        if (gy < t) t = gy; if (gy > b) b = gy
                    }
                }
            }
        }
        if (r < l) return null
        return Rect(l, t, minOf(r + 1, width), minOf(b + 1, height))
    }
}

/** Splits a full-size bitmap into tiles, dropping fully transparent ones. */
fun splitIntoTiles(src: Bitmap, width: Int, height: Int): HashMap<Long, Bitmap> {
    val out = HashMap<Long, Bitmap>()
    val tx = (width + TILE - 1) / TILE; val ty = (height + TILE - 1) / TILE
    val px = IntArray(TILE * TILE)
    for (y in 0 until ty) for (x in 0 until tx) {
        val t = newTile()
        Canvas(t).drawBitmap(src, -(x * TILE).toFloat(), -(y * TILE).toFloat(), null)
        t.getPixels(px, 0, TILE, 0, 0, TILE, TILE)
        if (px.any { it ushr 24 != 0 }) out[tileKey(x, y)] = t else t.recycle()
    }
    return out
}

data class AnimationSettings(
    val enabled: Boolean = false,
    val fps: Int = 12,
    val onionSkins: Int = 1,
    val onionOpacity: Float = 0.35f,
    val loop: Boolean = true,
)

class Document(val width: Int, val height: Int) {
    val layers = mutableListOf<Layer>()
    var activeIndex = 0
    var paperColor = Color.WHITE
    var paperVisible = true
    var animation = AnimationSettings()
    /** In animation mode every layer is one frame, Procreate-style. */
    var currentFrame = 0
    var name = "Untitled"
    /** Comic books: pages are separate projects sharing a book id, ordered by [page]. */
    var book: String? = null
    var bookName = ""
    var page = 0

    val tilesX get() = (width + TILE - 1) / TILE
    val tilesY get() = (height + TILE - 1) / TILE

    var onTileChanged: ((Layer, Long) -> Unit)? = null
    var onStructureChanged: (() -> Unit)? = null

    val active: Layer get() = layers[activeIndex.coerceIn(0, layers.lastIndex)]

    fun attach(l: Layer): Layer { l.listener = { layer, k -> onTileChanged?.invoke(layer, k) }; return l }

    fun newLayer(name: String = "Layer ${layers.size + 1}"): Layer =
        attach(Layer(UUID.randomUUID().toString(), name, width, height))

    fun newMask(owner: Layer): Layer = attach(Layer(owner.id + MASK_SUFFIX, "${owner.name} mask", width, height))

    /** Index of the folder header for [l], if it's inside one. */
    fun groupHeader(l: Layer): Int = l.groupId?.let { g -> layers.indexOfFirst { it.id == g } } ?: -1

    /** Indices of the layers inside folder [header]. */
    fun children(header: Layer): List<Int> = layers.indices.filter { layers[it].groupId == header.id }

    fun structureChanged() {
        layers.forEach { attach(it); it.mask?.let(::attach) }
        activeIndex = activeIndex.coerceIn(0, maxOf(0, layers.lastIndex))
        onStructureChanged?.invoke()
    }

    fun allTileKeys(): List<Long> {
        val out = ArrayList<Long>(tilesX * tilesY)
        for (y in 0 until tilesY) for (x in 0 until tilesX) out += tileKey(x, y)
        return out
    }

    fun tileRect(k: Long) = Rect(keyX(k) * TILE, keyY(k) * TILE, keyX(k) * TILE + TILE, keyY(k) * TILE + TILE)
}

internal val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

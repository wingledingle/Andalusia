package com.silpa.feature.studio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.text.Layout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.silpa.engine.Abr
import com.silpa.engine.AdjustSpec
import com.silpa.engine.LayerKind
import com.silpa.engine.TextSpec
import com.silpa.engine.AnimationSettings
import com.silpa.engine.BrushLibrary
import com.silpa.engine.BrushMode
import com.silpa.engine.BrushSettings
import com.silpa.engine.Compositor
import com.silpa.engine.Document
import com.silpa.engine.Edit
import com.silpa.engine.Export
import com.silpa.engine.FilterKind
import com.silpa.engine.Filters
import com.silpa.engine.GifEncoder
import com.silpa.engine.History
import com.silpa.engine.Layer
import com.silpa.engine.LayerProps
import com.silpa.engine.Mp4Encoder
import com.silpa.engine.Ops
import com.silpa.engine.ProjectStore
import com.silpa.engine.Psd
import com.silpa.engine.SelectOp
import com.silpa.engine.Selection
import com.silpa.engine.StrokeEngine
import com.silpa.engine.StrokePoint
import com.silpa.engine.StructureEdit
import com.silpa.engine.Symmetry
import com.silpa.engine.SymmetryKind
import com.silpa.engine.TipShape
import com.silpa.engine.snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class Tool(val label: String, val short: String) { Brush("Brush", "Brush"), Smudge("Smudge", "Smudge"), Eraser("Eraser", "Erase"), Select("Select", "Select"), Transform("Transform", "Move"), Fill("Fill", "Fill"), Eyedropper("Eyedropper", "Pick"), Clone("Clone stamp", "Clone") }

/** Clipboard shared across artworks (kept in memory and in the cache folder). */
object StudioClipboard {
    var bitmap: Bitmap? = null
    var x = 0; var y = 0
    fun file(ctx: android.content.Context) = File(ctx.cacheDir, "clipboard.png")
}
enum class SelectShape(val label: String) { Lasso("Lasso"), Rect("Rectangle"), Ellipse("Ellipse"), Wand("Magic wand"), Pen("Paint") }
enum class FillMode(val label: String) { Flood("Bucket"), Linear("Linear gradient"), Radial("Radial gradient") }
enum class TransformMode(val label: String) { Uniform("Uniform"), Free("Free"), Distort("Distort"), Warp("Warp"), Liquify("Liquify") }
/** What helps a freehand stroke: each one alone, or Smart, which combines them all. */
enum class StrokeAssist(val label: String, val hint: String) {
    Shape("Shape snap", "Hold at the end of a stroke to snap it to a line, rectangle or ellipse"),
    Curve("Curve snap", "Hold at the end of a stroke to turn it into a smooth curve that follows your path"),
    Arc("Arc snap", "Hold at the end of a stroke to snap it to a clean circular arc"),
    Lazy("Lazy brush", "The brush trails your finger on a string and only moves once you pull past the circle"),
    Smart("Smart", "Lazy brush while drawing; hold to snap to a shape, an arc or a smooth curve");
    val snap get() = when (this) {
        Shape -> com.silpa.engine.SnapMode.Shapes; Curve -> com.silpa.engine.SnapMode.Curve
        Arc -> com.silpa.engine.SnapMode.Arc; Smart -> com.silpa.engine.SnapMode.Smart; Lazy -> null
    }
    val lazy get() = this == Lazy || this == Smart
}

enum class DrawMode(val label: String) { Freehand("Freehand"), Line("Line"), Curve("Curve"), Polygon("Polygon"), Rect("Rectangle"), Ellipse("Ellipse") }

enum class Panel { None, Brushes, BrushStudio, Color, Layers, Actions, Bank, Pages }

/** A saved studio arrangement: which panels are docked (large screens) and which hand the tools sit for. */
data class Workspace(val name: String, val docked: List<Panel>, val leftHanded: Boolean, val builtIn: Boolean = false) {
    fun encode() = "$name|${docked.joinToString(",")}|${if (leftHanded) 1 else 0}"
    companion object {
        fun decode(s: String): Workspace? = runCatching {
            val p = s.split("|")
            Workspace(p[0], p[1].split(",").filter { it.isNotBlank() }.map(Panel::valueOf), p[2] == "1")
        }.getOrNull()
        val builtIns = listOf(
            Workspace("Painting", listOf(Panel.Color, Panel.Layers), false, true),
            Workspace("Inking", listOf(Panel.Brushes, Panel.Layers), false, true),
            Workspace("Comics", listOf(Panel.Layers, Panel.Bank), false, true),
            Workspace("Clean canvas", emptyList(), false, true),
        )
    }
}

/** [Guides.perspective] value for curved (4-point curvilinear) perspective. */
const val CURVED_PERSPECTIVE = 4

data class Guides(
    val grid: Boolean = false,
    val gridSize: Int = 100,
    val isometric: Boolean = false,
    val perspective: Int = 0,
    val vps: List<PointF> = emptyList(),
    val assist: Boolean = false,
    val editing: Boolean = false,
)

class SelectionEdit(private val sel: Selection, private val before: Triple<Boolean, Map<Long, Bitmap>, Path?>, private val after: Triple<Boolean, Map<Long, Bitmap>, Path?>) : Edit {
    override val label = "Selection"
    override val bytes = (before.second.size + after.second.size) * 65_536L
    override fun undo() = sel.restore(before)
    override fun redo() = sel.restore(after)
}

/**
 * Owns the open document and every studio operation. The engine is single-threaded (main thread);
 * heavy pixel work runs on Dispatchers.Default and is applied back on main.
 */
/** Process-wide writer so saves still finish after the studio screen (and its ViewModel) is gone. */
object SaveScope {
    val io = Dispatchers.IO.limitedParallelism(1)
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + io)
}

class StudioViewModel(app: Application) : AndroidViewModel(app) {
    val store = ProjectStore(File(app.filesDir, "projects"))
    private val brushFile = File(app.filesDir, "studio_brushes.bin")
    private val customFile = File(app.filesDir, "custom_brushes.bin")
    private val prefs = app.getSharedPreferences("studio", 0)

    var projectId: String? = null; private set
    var doc by mutableStateOf<Document?>(null); private set
    lateinit var selection: Selection; private set
    lateinit var compositor: Compositor; private set
    private lateinit var strokes: StrokeEngine
    val history = History(Runtime.getRuntime().maxMemory() / 4)

    var revision by mutableIntStateOf(0); private set
    /** Bumped whenever a layer's pixels change; thumbnails key on this instead of redrawing every layer. */
    val layerVersions = mutableStateMapOf<String, Int>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    var busy by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)

    var tool by mutableStateOf(Tool.Brush)
    val toolBrush = mutableStateMapOf(
        Tool.Brush to BrushLibrary.byId("Inking/Studio Pen")!!,
        Tool.Smudge to BrushLibrary.byId("Smudge/Finger")!!,
        Tool.Eraser to BrushLibrary.byId("Erasers/Hard Eraser")!!,
        Tool.Clone to BrushLibrary.byId("Painting/Soft Round")!!.copy(mode = BrushMode.Clone, opacityPressure = false, size = 60f),
    )
    /** Painting goes to the active layer's mask instead of its pixels. */
    var editingMask by mutableStateOf(false)
    var cloneSource by mutableStateOf<PointF?>(null)
    var pickingCloneSource by mutableStateOf(false)
    private var cloneOffset: PointF? = null
    val customBrushes = mutableStateListOf<BrushSettings>()
    var color by mutableIntStateOf(prefs.getInt("color", com.silpa.core.design.StudioChrome.DefaultInkArgb))
    /** Second colour: gradients run from [color] to this; the gradient map uses both. */
    var secondaryColor by mutableIntStateOf(prefs.getInt("color2", Color.WHITE))
    var gradientToTransparent by mutableStateOf(true)
    var shapesOpen by mutableStateOf(false)
    /** While the size fader moves, the canvas shows the real brush size. */
    var sizePreviewUntil = 0L
    var bankDrag by mutableStateOf<BankDrag?>(null)
    /** Set by the screen: drops a dragged bank image where the finger was released. */
    var bankDrop: ((BankDrag) -> Unit)? = null
    /** Last Actions tab, so the panel reopens where you left it. */
    var actionsTab by mutableIntStateOf(0)
    val recentColors = mutableStateListOf<Int>()
    var symmetry by mutableStateOf(Symmetry())
    var guides by mutableStateOf(Guides())
    var selectShape by mutableStateOf(SelectShape.Lasso)
    var selectOp by mutableStateOf(SelectOp.Replace)
    var drawMode by mutableStateOf(DrawMode.Freehand); private set
    var shapeFill by mutableStateOf(false)
    /** Vertices of the shape being drawn (doc coords); curve uses [start, end, control]. */
    var shapePoints by mutableStateOf<List<PointF>>(emptyList()); private set
    /** True while a curve waits for its bend drag or a polygon is still collecting points. */
    var shapePending by mutableStateOf(false); private set
    var fillMode by mutableStateOf(FillMode.Flood)
    var fillTolerance by mutableFloatStateOf(24f)
    /** Bucket fill treats gaps this wide in the line art as closed. */
    var gapClosing by mutableFloatStateOf(prefs.getFloat("gap", 2f))
    /** Palettes the user imported (.ase) or made from photos: name → colours. */
    val customPalettes = mutableStateListOf<Pair<String, List<Int>>>()
    var fillAllLayers by mutableStateOf(true)
    var transformMode by mutableStateOf(TransformMode.Uniform); private set
    /** Deformation grid once Warp or Liquify has been used; null while the lift is a plain matrix transform. */
    var mesh by mutableStateOf<com.silpa.engine.WarpMesh?>(null); private set
    var warpHandles by mutableStateOf(FloatArray(32)); private set
    /** Mesh before the current warp-handle edit; handles deform this. */
    private var warpBase: com.silpa.engine.WarpMesh? = null
    var liquifyKind by mutableStateOf(com.silpa.engine.LiquifyKind.Push)
    var liquifySize by mutableStateOf(prefs.getFloat("liquifySize", 120f))
    var liquifyStrength by mutableStateOf(prefs.getFloat("liquifyStrength", 0.6f))
    /** Bumped on every mesh change so the canvas redraws. */
    var meshVersion by mutableStateOf(0); private set

    fun chooseTransformMode(m: TransformMode) {
        val f = floating
        if (f != null && (m == TransformMode.Warp || m == TransformMode.Liquify) && mesh == null) {
            mesh = com.silpa.engine.WarpMesh.fromMatrix(f.bitmap, transformMatrix())
        }
        if (f != null && m == TransformMode.Warp) {
            warpBase = mesh?.copy()
            warpHandles = mesh!!.let { me -> FloatArray(32) { k ->
                val p = k / 2; val gc = Math.round((p % 4) * me.cols / 3f); val gr = Math.round((p / 4) * me.rows / 3f)
                me.verts[(gr * (me.cols + 1) + gc) * 2 + k % 2] } }
            restHandles = warpHandles.copyOf()
        }
        transformMode = m; invalidateView()
    }
    private var restHandles = FloatArray(32)

    /** Drag warp handle [i] to doc point (x, y): the whole image bends smoothly with it. */
    fun moveWarpHandle(i: Int, x: Float, y: Float) {
        val base = warpBase ?: return; val h = warpHandles.copyOf(); h[i * 2] = x; h[i * 2 + 1] = y; warpHandles = h
        // Deform the base mesh by the handle displacement field (smooth through all 16 handles).
        val disp = FloatArray(32) { h[it] - restHandles[it] }
        val field = com.silpa.engine.WarpMesh.fromHandles(disp, base.cols, base.rows)
        val v = FloatArray(base.verts.size) { base.verts[it] + field.verts[it] }
        mesh = com.silpa.engine.WarpMesh(base.cols, base.rows, v, base.rest)
        meshVersion++; invalidateView()
    }

    fun liquifyAt(x: Float, y: Float, dx: Float, dy: Float) {
        val m = mesh ?: return
        m.liquify(liquifyKind, x, y, liquifySize, liquifyStrength, dx, dy)
        meshVersion++; invalidateView()
    }

    fun saveLiquifyPrefs() { prefs.edit().putFloat("liquifySize", liquifySize).putFloat("liquifyStrength", liquifyStrength).apply() }
    var floating: Ops.Floating? by mutableStateOf(null); private set
    var corners by mutableStateOf(FloatArray(8)); private set
    var strokeAssist by mutableStateOf(runCatching { StrokeAssist.valueOf(prefs.getString("assist", "Shape")!!) }.getOrDefault(StrokeAssist.Shape)); private set
    /** Lazy-brush string length, in screen dp (so it feels the same at any zoom). */
    var lazyRadiusDp by mutableFloatStateOf(prefs.getFloat("lazyRadius", 24f)); private set
    fun selectStrokeAssist(a: StrokeAssist) { strokeAssist = a; prefs.edit().putString("assist", a.name).apply(); toast = a.hint }
    fun setLazyRadius(v: Float) { lazyRadiusDp = v; prefs.edit().putFloat("lazyRadius", v).apply() }
    /** Lazy-brush anchor and radius in doc pixels while a lazy stroke is in progress (for the on-canvas string). */
    fun lazyGuide(): FloatArray? = strokes.lazyAnchor()?.let { a -> floatArrayOf(a[0], a[1], a[2]) + strokes.inkHead().let { floatArrayOf(it[0], it[1]) } }

    var stylusOnly by mutableStateOf(prefs.getBoolean("stylusOnly", false))
    var stylusSeen = false
    var colorBlind by mutableIntStateOf(0)
    var fullscreen by mutableStateOf(false)
    var panel by mutableStateOf(Panel.None)
    var selectionVersion by mutableIntStateOf(0); private set
    var referenceImage by mutableStateOf<Bitmap?>(null)
    var leftHanded by mutableStateOf(prefs.getBoolean("leftHanded", false))

    // Animation playback
    var playing by mutableStateOf(false); private set
    var playFrame: Bitmap? by mutableStateOf(null); private set
    private var playJob: Job? = null

    var invalidateView: () -> Unit = {}
    var refitView: () -> Unit = {}

    private val dirty = HashMap<String, MutableSet<Long>>()
    private var saveJob: Job? = null
    private val ioOne = SaveScope.io
    private var timelapseCount = 0
    private var lastTimelapse = 0L

    private val brushTools = setOf(Tool.Smudge, Tool.Eraser, Tool.Clone)
    val brush: BrushSettings get() = toolBrush[if (tool in brushTools) tool else Tool.Brush]!!

    init {
        history.onChanged = { canUndo = history.canUndo; canRedo = history.canRedo }
        runCatching { ObjectInputStream(brushFile.inputStream()).use { @Suppress("UNCHECKED_CAST") (it.readObject() as Map<Tool, BrushSettings>).forEach { (k, v) -> toolBrush[k] = v } } }
        runCatching { if (StudioClipboard.bitmap == null) StudioClipboard.bitmap = BitmapFactory.decodeFile(StudioClipboard.file(app).path) }
        runCatching { ObjectInputStream(customFile.inputStream()).use { @Suppress("UNCHECKED_CAST") customBrushes.addAll(it.readObject() as List<BrushSettings>) } }
        prefs.getString("recent", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.let { recentColors.addAll(it) }
        runCatching { prefs.getString("palettes", null)?.let { org.json.JSONArray(it) }?.let { a -> for (i in 0 until a.length()) { val o = a.getJSONObject(i); val c = o.getJSONArray("colors"); customPalettes += o.getString("name") to (0 until c.length()).map { c.getInt(it) } } } }
    }

    // ---------------- Project lifecycle ----------------

    fun open(id: String) {
        if (projectId == id && doc != null) return
        projectId = id
        viewModelScope.launch {
            busy = "Opening…"
            val d = runCatching { withContext(Dispatchers.IO) { store.load(id) } }.getOrElse { busy = null; toast = "Couldn't open this artwork: ${it.message}"; return@launch }
            attach(d)
            timelapseCount = withContext(Dispatchers.IO) { store.timelapseDir(id).list()?.size ?: 0 }
            busy = null
        }
    }

    private fun attach(d: Document) {
        selection = Selection(d.width, d.height).also { s -> s.onChanged = { selectionVersion++; compositor.invalidateAll(); invalidateView() } }
        compositor = Compositor(d, selection)
        strokes = StrokeEngine(d, selection, compositor)
        d.onTileChanged = { l, k -> dirty.getOrPut(l.id) { HashSet() } += k; compositor.invalidate(k); layerVersions[l.id] = (layerVersions[l.id] ?: 0) + 1; scheduleSave() }
        d.onStructureChanged = {
            if (d.animation.enabled) d.currentFrame = d.activeIndex.coerceIn(0, maxOf(0, d.layers.lastIndex))
            compositor.invalidateAll(); revision++; scheduleSave(); invalidateView()
        }
        history.clear(); selectedStroke = null
        refreshPages(d)
        symmetry = Symmetry(cx = d.width / 2f, cy = d.height / 2f)
        guides = Guides(vps = defaultVps(d, 0))
        doc = d
        revision++
        refitView()
    }

    private fun defaultVps(d: Document, n: Int): List<PointF> = when (n) {
        1 -> listOf(PointF(d.width / 2f, d.height * 0.45f))
        2 -> listOf(PointF(-d.width * 0.3f, d.height * 0.45f), PointF(d.width * 1.3f, d.height * 0.45f))
        3 -> listOf(PointF(-d.width * 0.3f, d.height * 0.35f), PointF(d.width * 1.3f, d.height * 0.35f), PointF(d.width / 2f, d.height * 2.2f))
        CURVED_PERSPECTIVE -> listOf(PointF(d.width * 0.02f, d.height * 0.5f), PointF(d.width * 0.98f, d.height * 0.5f))
        else -> emptyList()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(1500); saveNow() }
    }

    fun saveNow() {
        val d = doc ?: return; val id = projectId ?: return
        if (shapePending) finishShape()
        if (strokes.isActive) return
        val job = store.prepareSave(d, id, dirty.mapValues { it.value.toSet() }, emptySet(), compositor.renderPreview(512))
        dirty.clear()
        SaveScope.scope.launch { runCatching { store.write(job) } }
    }

    override fun onCleared() { saveJob?.cancel(); saveNow(); persistBrushes(); super.onCleared() }

    private fun commit(e: Edit?) {
        if (e == null) return
        var edit: Edit = e
        // A pixel edit on a vector layer that didn't come from its strokes: the layer becomes a plain paint layer
        // (otherwise the next stroke edit would redraw from strokes and lose those pixels). Undo brings the vector back.
        val d = doc
        if (!vectorOp && d != null) {
            val hit = tileLayers(e).filter { it.isVector }.distinct()
            if (hit.isNotEmpty()) {
                val before = d.snapshot(); hit.forEach { it.vector = null }
                edit = com.silpa.engine.CompoundEdit(e.label, listOf(e, StructureEdit("To paint layer", d, before, d.snapshot())))
                toast = "“${hit.first().name}” is now a paint layer (that edit can't be kept as vector lines)"
                selectedStroke = null
            }
        }
        history.push(edit); revision++; invalidateView(); captureTimelapse()
    }

    private fun tileLayers(e: Edit): List<Layer> = when (e) {
        is com.silpa.engine.TileEdit -> listOf(e.layer)
        is com.silpa.engine.CompoundEdit -> e.parts.flatMap(::tileLayers)
        else -> emptyList()
    }

    // ---------------- Comic books ----------------

    /** Pages of the book this artwork belongs to (empty for a single artwork). */
    var bookPages by mutableStateOf<List<com.silpa.engine.ProjectInfo>>(emptyList()); private set
    val currentProjectId get() = projectId

    private fun refreshPages(d: Document? = doc) {
        val b = d?.book ?: run { bookPages = emptyList(); return }
        viewModelScope.launch { bookPages = withContext(Dispatchers.IO) { store.bookPages(b) } }
    }

    fun openPage(id: String) {
        if (id == projectId) return
        if (floating != null) commitTransform(); if (shapePending) finishShape()
        saveNow(); open(id)
    }

    fun addPage() {
        val id = projectId ?: return
        saveNow()
        viewModelScope.launch {
            val nid = withContext(Dispatchers.IO) { store.addPage(id) }
            refreshPages(); openPage(nid); toast = "Page added"
        }
    }

    fun movePage(id: String, delta: Int) { viewModelScope.launch { withContext(Dispatchers.IO) { store.movePage(id, delta) }; refreshPages() } }

    fun deletePage(id: String) {
        if (bookPages.size <= 1) { toast = "A book needs at least one page"; return }
        val current = id == projectId
        viewModelScope.launch {
            if (current) { saveJob?.cancel(); dirty.clear() }
            val next = withContext(Dispatchers.IO) { store.removePage(id) }
            refreshPages()
            if (current && next != null) { projectId = null; open(next) }
            toast = "Page deleted"
        }
    }

    /** Whole book as one PDF or CBZ; pages render one at a time. */
    fun exportBook(cbz: Boolean, onReady: (java.io.File, String) -> Unit) {
        val d = doc ?: return; val b = d.book ?: return
        saveNow()
        busy = "Exporting book…"
        viewModelScope.launch {
            runCatching {
                kotlinx.coroutines.delay(300) // let the autosave of this page land
                withContext(Dispatchers.IO) {
                    val pages = store.bookPages(b)
                    val name = d.bookName.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Comic" }
                    val f = java.io.File(java.io.File(getApplication<Application>().cacheDir, "share").apply { mkdirs() }, name + if (cbz) ".cbz" else ".pdf")
                    f.outputStream().buffered().use { out ->
                        if (cbz) com.silpa.engine.Export.cbz(pages.size, out) { store.renderPage(pages[it].id) }
                        else com.silpa.engine.Export.pdfPages(pages.size, out) { store.renderPage(pages[it].id) }
                    }
                    f
                }
            }.onSuccess { onReady(it, if (cbz) "application/vnd.comicbook+zip" else "application/pdf") }
                .onFailure { toast = if (it is OutOfMemoryError) tooBig else "Export failed: ${it.message}" }
            busy = null
        }
    }

    // ---------------- Vector layers ----------------

    private var vectorOp = false
    private var vectorTarget: Layer? = null
    private var vectorErasing = false
    private var vectorBase: Triple<Map<Long, android.graphics.Bitmap?>, com.silpa.engine.DocState, List<com.silpa.engine.VStroke>>? = null
    /** Index of the stroke picked with the Move tool on a vector layer (null = whole layer). */
    var selectedStroke by mutableStateOf<Int?>(null)
    val activeIsVector get() = doc?.active?.isVector == true && !editingMask

    fun addVectorLayer() = structure("New vector layer") { d ->
        d.layers.add(d.activeIndex + 1, d.newLayer("Vector ${d.layers.count { it.isVector } + 1}").also { it.vector = emptyList() }); d.activeIndex++
    }

    fun rasterizeVector(i: Int) = structure("Rasterize vector") { it.layers[i].vector = null }.also { selectedStroke = null }

    private fun recordsVector(l: Layer) = l.vector != null && !editingMask && !selection.active && !l.alphaLock

    /** Redraw a vector layer's pixels from its strokes. */
    private fun rerenderVector(l: Layer) {
        for (k in l.tiles.keys.toList()) l.set(k, null)
        l.vector?.forEach { strokes.replay(l, it) }
        invalidateView()
    }

    private fun vectorBegin(l: Layer) { val d = doc ?: return; vectorBase = Triple(HashMap(l.tiles), d.snapshot(), l.vector ?: emptyList()) }

    private fun vectorCommit(l: Layer, label: String) {
        val d = doc ?: return; val (beforeTiles, beforeS, base) = vectorBase ?: return
        vectorBase = null
        if (l.vector === base) return
        val after = HashMap(l.tiles); val keys = beforeTiles.keys + after.keys
        val te = com.silpa.engine.TileEdit(label, l, keys.associateWith { beforeTiles[it] }, keys.associateWith { after[it] })
        vectorOp = true
        try { commit(com.silpa.engine.CompoundEdit(label, listOf(te, StructureEdit(label, d, beforeS, d.snapshot())))) } finally { vectorOp = false }
    }

    private fun vectorEdit(label: String, f: (List<com.silpa.engine.VStroke>) -> List<com.silpa.engine.VStroke>) {
        val l = doc?.active?.takeIf { it.isVector } ?: return
        vectorBegin(l); l.vector = f(l.vector!!); rerenderVector(l); vectorCommit(l, label)
    }

    private fun onSelected(f: (com.silpa.engine.VStroke) -> com.silpa.engine.VStroke): (List<com.silpa.engine.VStroke>) -> List<com.silpa.engine.VStroke> = { list ->
        val s = selectedStroke; list.mapIndexed { i, v -> if (s == null || i == s) f(v) else v }
    }

    fun vectorDeleteSelected() { val s = selectedStroke ?: return; vectorEdit("Delete line") { it.filterIndexed { i, _ -> i != s } }; selectedStroke = null }
    fun vectorRecolor() = vectorEdit("Recolour line", onSelected { it.withColor(color) })
    fun vectorWidth(factor: Float) = vectorEdit(if (factor > 1) "Thicker line" else "Thinner line", onSelected { it.withSize(it.brush.size * factor) })
    fun vectorSmooth() = vectorEdit("Smooth line", onSelected { it.smoothed() })
    fun vectorRebrush() = vectorEdit("Change brush", onSelected { com.silpa.engine.VStroke(it.points, brush.copy(size = it.brush.size), it.color, it.transforms, it.filled) })

    /** Tap with the Move tool: pick the nearest line within reach, or none. */
    fun vectorPick(x: Float, y: Float, reach: Float) {
        val list = doc?.active?.vector ?: return
        selectedStroke = list.indices.minByOrNull { list[it].distanceTo(x, y) }?.takeIf { list[it].distanceTo(x, y) < reach }
        invalidateView()
    }

    private var vectorLive = Matrix()
    fun vectorDragBegin() { val l = doc?.active?.takeIf { it.isVector } ?: return; vectorBegin(l); vectorLive = Matrix() }
    /** Apply [m] (doc space) on top of the drag so far: moves/scales/rotates the picked line, or every line. */
    fun vectorDragBy(m: Matrix) {
        val l = doc?.active?.takeIf { it.isVector } ?: return; val base = vectorBase?.third ?: return
        vectorLive.postConcat(m)
        val v = FloatArray(9); vectorLive.getValues(v)
        val scale = kotlin.math.sqrt(kotlin.math.abs(v[0] * v[4] - v[1] * v[3]))
        val s = selectedStroke
        l.vector = base.mapIndexed { i, st -> if (s == null || i == s) st.map(vectorLive, scale) else st }
        rerenderVector(l)
    }
    fun vectorDragCancel() {
        val l = doc?.active ?: return; val b = vectorBase ?: return
        l.vector = b.third; rerenderVector(l); vectorBase = null
    }
    fun vectorDragEnd() { val l = doc?.active?.takeIf { it.isVector } ?: return; vectorCommit(l, if (selectedStroke != null) "Move line" else "Move lines") }

    private fun vectorEraseAt(x: Float, y: Float) {
        val l = doc?.active ?: return; val list = l.vector ?: return
        val r = (toolBrush[Tool.Eraser]?.size ?: 20f) / 2
        val keep = list.filter { it.distanceTo(x, y) > r }
        if (keep.size != list.size) { l.vector = keep; rerenderVector(l) }
    }

    private fun captureTimelapse() {
        val id = projectId ?: return
        val now = System.currentTimeMillis()
        if (now - lastTimelapse < 1500) return
        lastTimelapse = now
        val frame = compositor.renderPreview(720)
        val n = timelapseCount++
        SaveScope.scope.launch {
            runCatching { FileOutputStream(File(store.timelapseDir(id), "%06d.jpg".format(n))).use { Export.image(frame, Bitmap.CompressFormat.JPEG, 82, it) } }
            frame.recycle()
        }
    }

    fun undo() {
        selectedStroke = null
        if (floating != null) { cancelTransform(); return }
        if (shapePending) { if (drawMode == DrawMode.Polygon && shapePoints.size > 1) { shapePoints = shapePoints.dropLast(1); renderShape(null) } else cancelShape(); return }
        if (history.undo()) { revision++; invalidateView() }
    }
    fun redo() { selectedStroke = null; if (history.redo()) { revision++; invalidateView() } }
    fun undoTo(n: Int) { history.undoTo(n); revision++; invalidateView() }

    // ---------------- Brushes & color ----------------

    fun setBrush(b: BrushSettings) {
        val t = when (b.mode) { BrushMode.Smudge -> Tool.Smudge; BrushMode.Erase -> Tool.Eraser; else -> if (tool == Tool.Smudge || tool == Tool.Eraser) tool else Tool.Brush }
        val keep = toolBrush[t]
        toolBrush[t] = if (keep != null && keep.id == b.id) b else b
        if (tool !in listOf(Tool.Brush, Tool.Smudge, Tool.Eraser)) tool = t
        persistBrushes()
    }

    /** Apply a brush to the current tool (smudge/erase tools can use any brush's tip, like Procreate). */
    private val brushSizes = HashMap<String, Pair<Float, Float>>()

    fun useBrushForCurrentTool(picked: BrushSettings) {
        val t = if (tool in brushTools) tool else Tool.Brush
        toolBrush[t]?.let { cur -> brushSizes[cur.id] = cur.size to cur.opacity }
        val b = brushSizes[picked.id]?.let { (sz, op) -> picked.copy(size = sz, opacity = op) } ?: picked
        toolBrush[t] = when (t) {
            Tool.Smudge -> b.copy(mode = BrushMode.Smudge)
            Tool.Eraser -> b.copy(mode = BrushMode.Erase)
            Tool.Clone -> b.copy(mode = BrushMode.Clone)
            else -> if (b.mode == BrushMode.Paint) b else b.copy(mode = BrushMode.Paint)
        }
        if (tool !in listOf(Tool.Brush, Tool.Smudge, Tool.Eraser)) tool = Tool.Brush
        persistBrushes()
    }

    fun updateBrush(f: (BrushSettings) -> BrushSettings) {
        val t = if (tool in brushTools) tool else Tool.Brush
        toolBrush[t] = f(toolBrush[t]!!)
    }

    fun persistBrushes() {
        runCatching { ObjectOutputStream(brushFile.outputStream()).use { it.writeObject(HashMap(toolBrush)) } }
        runCatching { ObjectOutputStream(customFile.outputStream()).use { it.writeObject(ArrayList(customBrushes)) } }
    }

    fun saveCustomBrush(b: BrushSettings) {
        val c = b.copy(id = "Custom/${System.currentTimeMillis()}", set = "My Brushes", custom = true)
        customBrushes += c; useBrushForCurrentTool(c); persistBrushes(); toast = "Saved “${c.name}” to My Brushes"
    }

    fun deleteCustomBrush(b: BrushSettings) { customBrushes.remove(b); persistBrushes() }

    /** Imports a Silpa brush pack (.silpabrushes) or Photoshop brushes (.abr); the file type is sniffed. */
    fun importBrushes(uri: Uri) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val head = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)!!.use { val b = ByteArray(2); it.read(b); b } }.getOrNull() }
        if (head != null && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            busy = "Importing brush pack…"
            val res = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { com.silpa.engine.BrushPack.read(it, File(ctx.filesDir, "brush_tips")) } } }
            busy = null
            res.onSuccess { list -> customBrushes += list; persistBrushes(); toast = "Imported ${list.size} brushes into My Brushes" }
                .onFailure { toast = "Couldn't read that brush pack: ${it.message}" }
        } else importAbr(uri)
    }

    /** Saves every brush in My Brushes as a shareable .silpabrushes pack. */
    fun exportBrushPack(uri: Uri) = viewModelScope.launch {
        val list = customBrushes.toList()
        if (list.isEmpty()) { toast = "Save a brush to My Brushes first"; return@launch }
        val ctx = getApplication<Application>()
        val r = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { com.silpa.engine.BrushPack.write(list, it) } } }
        toast = r.fold({ "Exported ${list.size} brushes" }, { "Export failed: ${it.message}" })
    }

    fun importAbr(uri: Uri) = viewModelScope.launch {
        busy = "Importing brushes…"
        val ctx = getApplication<Application>()
        val res = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { Abr.read(it) } } }
        val tips = res.getOrNull().orEmpty()
        if (tips.isEmpty()) { busy = null; toast = "No readable brushes found in that file (only sampled .abr brushes are supported)"; return@launch }
        val dir = File(ctx.filesDir, "brush_tips").apply { mkdirs() }
        tips.forEachIndexed { i, (name, bmp) ->
            val f = File(dir, "abr_${System.currentTimeMillis()}_$i.png")
            withContext(Dispatchers.IO) { FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            customBrushes += BrushSettings(id = "Custom/abr/${f.name}", name = name, set = "My Brushes", tip = TipShape.Image, tipImagePath = f.path, size = 60f, spacing = 0.15f, custom = true)
        }
        persistBrushes(); busy = null; toast = "Imported ${tips.size} brushes into My Brushes"
    }

    /** Make a stamp brush from any image (e.g. from the Image Bank). */
    fun brushFromImage(bmp: Bitmap, name: String) {
        val dir = File(getApplication<Application>().filesDir, "brush_tips").apply { mkdirs() }
        val f = File(dir, "stamp_${System.currentTimeMillis()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val b = BrushSettings(id = "Custom/${f.name}", name = name, set = "My Brushes", tip = TipShape.Image, tipImagePath = f.path, size = 120f, spacing = 1.2f, sizePressure = false, custom = true)
        customBrushes += b; useBrushForCurrentTool(b); persistBrushes(); toast = "Created stamp brush “$name”"
    }

    fun pickColor(c: Int, remember: Boolean = true) {
        color = c or 0xFF000000.toInt()
        if (remember) { prefs.edit().putInt("color", color).apply(); rememberColor(color) }
    }

    private fun rememberColor(c: Int) {
        recentColors.remove(c); recentColors.add(0, c); while (recentColors.size > 24) recentColors.removeAt(recentColors.lastIndex)
        prefs.edit().putString("recent", recentColors.joinToString(",")).apply()
    }

    fun swapColors() { val c = color; color = secondaryColor; secondaryColor = c; prefs.edit().putInt("color", color).putInt("color2", secondaryColor).apply() }
    fun setSecondary(c: Int) { secondaryColor = c or 0xFF000000.toInt(); prefs.edit().putInt("color2", secondaryColor).apply() }

    // ---- Palettes ----
    private fun savePalettes() {
        val a = org.json.JSONArray()
        customPalettes.forEach { (n, cs) -> a.put(org.json.JSONObject().put("name", n).put("colors", org.json.JSONArray(cs))) }
        prefs.edit().putString("palettes", a.toString()).apply()
    }

    fun importAse(uri: Uri) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val r = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { com.silpa.engine.Ase.read(it) } } }
        r.onSuccess { sw -> if (sw.isEmpty()) toast = "No colours found in that file" else { customPalettes += (uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported") to sw.map { it.second }.take(64); savePalettes(); toast = "Imported ${sw.size} colours" } }
        r.onFailure { toast = it.message ?: "Couldn't read that swatch file" }
    }

    /** Builds a palette of the image's main colours (k-means). */
    fun paletteFromPhoto(uri: Uri) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val bmp = withContext(Dispatchers.IO) { decodeSampled(ctx, uri, 256) } ?: run { toast = "Couldn't read that photo"; return@launch }
        val cols = withContext(Dispatchers.Default) { kmeansPalette(bmp, 10) }
        customPalettes += "Photo palette ${customPalettes.size + 1}" to cols; savePalettes(); toast = "Palette created"
    }

    fun removePalette(i: Int) { customPalettes.removeAt(i); savePalettes() }

    private fun kmeansPalette(b: Bitmap, k: Int): List<Int> {
        val s = Bitmap.createScaledBitmap(b, 64, 64, true)
        val px = IntArray(64 * 64); s.getPixels(px, 0, 64, 0, 0, 64, 64)
        val pts = px.filter { Color.alpha(it) > 128 }.ifEmpty { return emptyList() }
        var cent = (0 until k).map { pts[(it * pts.size / k).coerceAtMost(pts.lastIndex)] }.map { floatArrayOf(Color.red(it).toFloat(), Color.green(it).toFloat(), Color.blue(it).toFloat()) }
        var counts = IntArray(k)
        repeat(10) {
            val sums = Array(k) { FloatArray(3) }; counts = IntArray(k)
            for (c in pts) {
                val r = Color.red(c); val g = Color.green(c); val bl = Color.blue(c)
                var best = 0; var bd = Float.MAX_VALUE
                for ((i, ce) in cent.withIndex()) { val dd = (ce[0] - r) * (ce[0] - r) + (ce[1] - g) * (ce[1] - g) + (ce[2] - bl) * (ce[2] - bl); if (dd < bd) { bd = dd; best = i } }
                sums[best][0] += r.toFloat(); sums[best][1] += g.toFloat(); sums[best][2] += bl.toFloat(); counts[best]++
            }
            cent = cent.mapIndexed { i, c -> if (counts[i] == 0) c else floatArrayOf(sums[i][0] / counts[i], sums[i][1] / counts[i], sums[i][2] / counts[i]) }
        }
        return cent.indices.filter { counts[it] > 0 }.sortedBy { val hsv = FloatArray(3); Color.RGBToHSV(cent[it][0].toInt(), cent[it][1].toInt(), cent[it][2].toInt(), hsv); hsv[2] }
            .map { Color.rgb(cent[it][0].toInt(), cent[it][1].toInt(), cent[it][2].toInt()) }
    }

    /** Drops an image (e.g. dragged from the Image Bank) as a new layer centred on canvas point ([x], [y]). */
    fun dropImage(bmp: Bitmap, name: String, x: Float, y: Float) {
        val d = doc ?: return
        val s = minOf(1f, minOf(d.width, d.height) * 0.45f / maxOf(bmp.width, bmp.height))
        val w = bmp.width * s; val h = bmp.height * s
        val full = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(full).drawBitmap(bmp, null, RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        addLayerWith(name, full = full)
    }

    fun setStylusOnlyPref(v: Boolean) { stylusOnly = v; prefs.edit().putBoolean("stylusOnly", v).apply() }
    fun setLeftHandedPref(v: Boolean) { leftHanded = v; prefs.edit().putBoolean("leftHanded", v).apply() }
    /** Panels pinned into the side dock on large screens (top to bottom). */
    var docked by mutableStateOf(prefs.getString("docked", "")!!.split(",").filter { it.isNotBlank() }.mapNotNull { runCatching { Panel.valueOf(it) }.getOrNull() }); private set
    var savedWorkspaces by mutableStateOf(prefs.getString("workspaces", "")!!.split(";").filter { it.isNotBlank() }.mapNotNull(Workspace::decode)); private set
    private fun saveDock() { prefs.edit().putString("docked", docked.joinToString(",")).apply() }
    fun dock(p: Panel) {
        if (p == Panel.None || p in docked) return
        docked = (docked + p).takeLast(3); if (panel == p) panel = Panel.None; saveDock()
    }
    fun undock(p: Panel) { docked = docked - p; saveDock() }
    fun moveDocked(p: Panel, up: Boolean) {
        val i = docked.indexOf(p); val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in docked.indices) return
        docked = docked.toMutableList().also { java.util.Collections.swap(it, i, j) }; saveDock()
    }
    fun applyWorkspace(w: Workspace) { docked = w.docked; saveDock(); setLeftHandedPref(w.leftHanded); panel = Panel.None; toast = "Workspace: ${w.name}" }
    fun saveWorkspace(name: String) {
        val n = name.trim().replace("|", "").replace(";", "").ifBlank { return }
        savedWorkspaces = savedWorkspaces.filter { it.name != n } + Workspace(n, docked, leftHanded)
        prefs.edit().putString("workspaces", savedWorkspaces.joinToString(";") { it.encode() }).apply()
        toast = "Saved workspace “$n”"
    }
    fun deleteWorkspace(w: Workspace) {
        savedWorkspaces = savedWorkspaces - w
        prefs.edit().putString("workspaces", savedWorkspaces.joinToString(";") { it.encode() }).apply()
    }

    var lowLatencyInk by mutableStateOf(prefs.getBoolean("lowLatencyInk", true)); private set
    fun setLowLatencyInkPref(v: Boolean) { lowLatencyInk = v; prefs.edit().putBoolean("lowLatencyInk", v).apply() }
    var showLatency by mutableStateOf(prefs.getBoolean("showLatency", false)); private set
    fun setShowLatencyPref(v: Boolean) { showLatency = v; prefs.edit().putBoolean("showLatency", v).apply() }

    /**
     * Head of the current stroke for the front-buffer ink preview: (x, y, diameter, colour) in doc space,
     * or null when this stroke can't be previewed exactly (textured brush, selection, alpha lock, mask, symmetry…).
     */
    fun inkHead(): FloatArray? {
        if (!lowLatencyInk || !strokes.isActive || !strokes.solidInk) return null
        val d = doc ?: return null; val l = d.active
        if (selection.active || editingMask || l.alphaLock || l.opacity < 0.99f || !l.visible || l.clipping || tool != Tool.Brush) return null
        if (l.blend != com.silpa.engine.SilpaBlend.Normal) return null
        val h = strokes.inkHead()
        return floatArrayOf(h[0], h[1], h[2], Float.fromBits(strokes.inkColor))
    }

    // ---------------- Painting ----------------

    private var strokeStart: PointF? = null
    private var lockedDir: PointF? = null
    private var lockedCurve: Pair<com.silpa.engine.Curvilinear.Circle, FloatArray>? = null

    /** Drawing assist: snap to perspective / grid directions once the stroke's direction is clear. */
    private fun constrain(p: StrokePoint): StrokePoint {
        val g = guides; val s = strokeStart ?: return p
        if (!g.assist || (g.perspective == 0 && !g.grid)) return p
        if (g.perspective == CURVED_PERSPECTIVE && g.vps.size >= 2) {
            val cv = com.silpa.engine.Curvilinear
            var lock = lockedCurve
            if (lock == null) {
                val dx = p.x - s.x; val dy = p.y - s.y
                val l = hypot(dx, dy)
                if (l < 14f) return StrokePoint(s.x, s.y, p.pressure, p.tilt, p.time)
                val pts = cv.points(floatArrayOf(g.vps[0].x, g.vps[0].y), floatArrayOf(g.vps[1].x, g.vps[1].y))
                val pair = listOf(pts[0] to pts[1], pts[2] to pts[3]).maxBy { (a, b) -> val t = cv.tangent(a, b, s.x, s.y); abs(t[0] * dx / l + t[1] * dy / l) }
                val c = cv.circleThrough(pair.first[0], pair.first[1], pair.second[0], pair.second[1], s.x, s.y)
                lock = c to cv.tangent(pair.first, pair.second, s.x, s.y)
                lockedCurve = lock
            }
            val q = cv.project(lock.first, s.x, s.y, lock.second, p.x, p.y)
            return StrokePoint(q[0], q[1], p.pressure, p.tilt, p.time)
        }
        var dir = lockedDir
        if (dir == null) {
            val dx = p.x - s.x; val dy = p.y - s.y
            if (hypot(dx, dy) < 14f) return StrokePoint(s.x, s.y, p.pressure, p.tilt, p.time)
            val cands = mutableListOf<PointF>()
            g.vps.take(g.perspective).forEach { vp -> val vx = vp.x - s.x; val vy = vp.y - s.y; val l = hypot(vx, vy); if (l > 1) cands += PointF(vx / l, vy / l) }
            if (g.perspective in 1..2 || g.grid) { cands += PointF(1f, 0f); cands += PointF(0f, 1f) }
            if (g.grid && g.isometric) { cands += PointF(cos(Math.toRadians(30.0)).toFloat(), sin(Math.toRadians(30.0)).toFloat()); cands += PointF(cos(Math.toRadians(150.0)).toFloat(), sin(Math.toRadians(150.0)).toFloat()) }
            val l = hypot(dx, dy); val ux = dx / l; val uy = dy / l
            dir = cands.maxByOrNull { abs(it.x * ux + it.y * uy) } ?: return p
            lockedDir = dir
        }
        val t = (p.x - s.x) * dir.x + (p.y - s.y) * dir.y
        return StrokePoint(s.x + dir.x * t, s.y + dir.y * t, p.pressure, p.tilt, p.time)
    }

    /** The layer (or mask) strokes paint into, or null with a message explaining why not. */
    private fun paintTarget(): Layer? {
        val d = doc ?: return null
        val l = d.active
        if (editingMask && l.mask != null) return l.mask
        when {
            l.isGroup -> { toast = "That's a folder. Pick a layer inside it to paint."; return null }
            l.isAdjustment -> { toast = "Adjustment layers have no pixels. Paint on its mask, or pick another layer."; return null }
            l.text != null -> { toast = "“${l.name}” is a text layer. Rasterize it (layer options) to paint on it."; return null }
            l.locked -> { toast = "“${l.name}” is locked"; return null }
            !l.visible -> { toast = "“${l.name}” is hidden — show it to draw"; return null }
        }
        return l
    }

    fun setCloneSource(x: Float, y: Float) { cloneSource = PointF(x, y); cloneOffset = null; pickingCloneSource = false; toast = "Clone source set. Paint to copy from it." }

    fun strokeBegin(p: StrokePoint, eraserTip: Boolean, docPerDp: Float = 1f): Boolean {
        val d = doc ?: return false
        val l = paintTarget() ?: return false
        if (tool == Tool.Clone && !eraserTip) {
            val src = cloneSource ?: run { pickingCloneSource = true; toast = "Tap where to copy from first"; return false }
            val off = cloneOffset ?: PointF(src.x - p.x, src.y - p.y).also { cloneOffset = it }
            strokes.cloneDx = off.x; strokes.cloneDy = off.y
        }
        val b = when { eraserTip -> toolBrush[Tool.Eraser]!!; else -> brush }
        strokeStart = PointF(p.x, p.y); lockedDir = null; lockedCurve = null
        if (recordsVector(l) && (eraserTip || tool == Tool.Eraser)) {
            // Vector eraser: removes whole lines it touches.
            vectorErasing = true; vectorBegin(l); vectorEraseAt(p.x, p.y); selectedStroke = null; return true
        }
        vectorTarget = if (recordsVector(l) && b.mode == BrushMode.Paint && tool != Tool.Clone) l else null
        val lazy = if (strokeAssist.lazy && (tool == Tool.Brush || tool == Tool.Eraser) && b.mode != BrushMode.Smudge && b.mode != BrushMode.Clone) lazyRadiusDp * docPerDp else 0f
        strokes.begin(l, b, color, symmetry, b.smoothing, p, lazy)
        invalidateView(); return true
    }

    fun strokeMove(p: StrokePoint) {
        if (vectorErasing) { vectorEraseAt(p.x, p.y); return }
        if (strokes.isActive) { strokes.add(constrain(p)); invalidateView() }
    }
    fun strokeHold(): Boolean = strokes.isActive && (strokeAssist.snap?.let { strokes.snapToShape(it) } ?: false).also { if (it) invalidateView() }
    /** Where the clone stamp is currently sampling from (for the on-canvas crosshair). */
    fun cloneSampleAt(x: Float, y: Float): PointF? = cloneOffset?.let { PointF(x + it.x, y + it.y) } ?: cloneSource

    fun strokeEnd() {
        if (vectorErasing) { vectorErasing = false; doc?.active?.let { vectorCommit(it, "Erase lines") }; strokeStart = null; return }
        if (!strokes.isActive) return
        val target = vectorTarget; vectorTarget = null
        val v = if (target != null) strokes.toVector() else null
        val e = strokes.end()
        if (e != null && brush.mode == BrushMode.Paint && !editingMask) rememberColor(color)
        val d = doc
        if (target != null && v != null && e != null && d != null) {
            val before = d.snapshot(); target.vector = (target.vector ?: emptyList()) + v
            vectorOp = true
            try { commit(com.silpa.engine.CompoundEdit(e.label, listOf(e, StructureEdit(e.label, d, before, d.snapshot())))) } finally { vectorOp = false }
        } else commit(e)
        strokeStart = null
    }
    fun strokeCancel() {
        if (vectorErasing) { vectorErasing = false; val l = doc?.active; vectorBase?.let { b -> if (l != null) { l.vector = b.third; rerenderVector(l) } }; vectorBase = null }
        vectorTarget = null
        strokes.cancel(); strokeStart = null; invalidateView()
    }
    val strokeActive get() = ::strokes.isInitialized && strokes.isActive

    // ---------------- Shapes ----------------

    fun selectDrawMode(m: DrawMode) { if (shapePending) finishShape(); drawMode = m }

    private fun shapeOutline(points: List<PointF>, live: PointF?): Pair<List<FloatArray>, Boolean> {
        val p = points + listOfNotNull(live)
        fun f(q: PointF) = floatArrayOf(q.x, q.y)
        return when (drawMode) {
            DrawMode.Line -> p.take(2).map(::f) to false
            DrawMode.Curve -> {
                if (p.size < 3) p.take(2).map(::f) to false
                else {
                    val (a, b, c) = Triple(p[0], p[1], p[2])
                    // Control point chosen so the curve passes through where the user dragged.
                    val cx = 2 * c.x - (a.x + b.x) / 2; val cy = 2 * c.y - (a.y + b.y) / 2
                    (0..48).map { i -> val t = i / 48f; val u = 1 - t
                        floatArrayOf(u * u * a.x + 2 * u * t * cx + t * t * b.x, u * u * a.y + 2 * u * t * cy + t * t * b.y) } to false
                }
            }
            DrawMode.Polygon -> p.map(::f) to false
            DrawMode.Rect -> if (p.size < 2) emptyList<FloatArray>() to true else {
                val a = p[0]; val b = p[1]; listOf(floatArrayOf(a.x, a.y), floatArrayOf(b.x, a.y), floatArrayOf(b.x, b.y), floatArrayOf(a.x, b.y)) to true }
            DrawMode.Ellipse -> if (p.size < 2) emptyList<FloatArray>() to true else {
                val a = p[0]; val b = p[1]; val cx = (a.x + b.x) / 2; val cy = (a.y + b.y) / 2; val rx = abs(b.x - a.x) / 2; val ry = abs(b.y - a.y) / 2
                (0 until 96).map { i -> val t = 2 * Math.PI * i / 96; floatArrayOf(cx + (cos(t) * rx).toFloat(), cy + (sin(t) * ry).toFloat()) } to true }
            DrawMode.Freehand -> emptyList<FloatArray>() to false
        }
    }

    private fun renderShape(live: PointF?, closedPolygon: Boolean = false) {
        val (pts, closed) = shapeOutline(shapePoints, live)
        val fillable = drawMode in listOf(DrawMode.Polygon, DrawMode.Rect, DrawMode.Ellipse)
        strokes.renderPath(pts, closed || closedPolygon, shapeFill && fillable && (closed || closedPolygon))
        invalidateView()
    }

    private fun ensureShapeStarted(): Boolean {
        if (strokes.isActive) return true
        val l = paintTarget() ?: return false
        strokes.beginShape(l, if (tool == Tool.Eraser) toolBrush[Tool.Eraser]!! else toolBrush[Tool.Brush]!!, color, symmetry)
        return true
    }

    /** Touch down in a shape mode. Returns the vertex/handle index being dragged, if any. */
    fun shapeDown(x: Float, y: Float) {
        if (!ensureShapeStarted()) return
        val p = PointF(x, y)
        when (drawMode) {
            DrawMode.Curve -> if (shapePending && shapePoints.size >= 2) { shapePoints = shapePoints.take(2) + p; renderShape(null); return }
            DrawMode.Polygon -> { renderShape(p); return }
            else -> Unit
        }
        shapePoints = listOf(p); shapePending = true; renderShape(p)
    }

    fun shapeMove(x: Float, y: Float) {
        if (!strokes.isActive) return
        val p = PointF(x, y)
        when (drawMode) {
            DrawMode.Curve -> if (shapePoints.size >= 2) { shapePoints = shapePoints.take(2) + p; renderShape(null) } else renderShape(p)
            else -> renderShape(p)
        }
    }

    fun shapeUp(x: Float, y: Float, closeRadius: Float) {
        if (!strokes.isActive) return
        val p = PointF(x, y)
        when (drawMode) {
            DrawMode.Line, DrawMode.Rect, DrawMode.Ellipse -> { shapePoints = shapePoints.take(1) + p; renderShape(null); finishShape() }
            DrawMode.Curve -> if (shapePoints.size == 1) { shapePoints = shapePoints + p; renderShape(null) } else finishShape()
            DrawMode.Polygon -> {
                val first = shapePoints.firstOrNull()
                if (first != null && shapePoints.size >= 3 && hypot(first.x - x, first.y - y) < closeRadius) { renderShape(null, closedPolygon = true); commitShape() }
                else { shapePoints = shapePoints + p; renderShape(null) }
            }
            DrawMode.Freehand -> Unit
        }
    }

    /** Commit whatever is pending (curve without a bend becomes a straight line; polygon stays open). */
    fun finishShape() {
        if (!shapePending && !strokes.isActive) return
        if (drawMode == DrawMode.Polygon && shapePoints.size >= 3 && shapeFill) renderShape(null, closedPolygon = true)
        commitShape()
    }

    fun closePolygon() { if (drawMode == DrawMode.Polygon && shapePoints.size >= 3) { renderShape(null, closedPolygon = true); commitShape() } }

    private fun commitShape() {
        val l = doc?.active
        val v = if (l != null && recordsVector(l) && brush.mode == BrushMode.Paint) strokes.toVector() else null
        val e = strokes.end()
        shapePoints = emptyList(); shapePending = false
        val d = doc
        if (e != null && v != null && l != null && d != null) {
            rememberColor(color)
            val before = d.snapshot(); l.vector = (l.vector ?: emptyList()) + v
            vectorOp = true
            try { commit(com.silpa.engine.CompoundEdit(e.label, listOf(e, StructureEdit(e.label, d, before, d.snapshot())))) } finally { vectorOp = false }
        } else if (e != null) { rememberColor(color); commit(e) } else invalidateView()
    }

    fun cancelShape() { strokes.cancel(); shapePoints = emptyList(); shapePending = false; invalidateView() }

    private var toolBeforePick = Tool.Brush
    fun selectTool(t: Tool) { if (t == Tool.Eyedropper && tool != Tool.Eyedropper) toolBeforePick = tool; tool = t }
    fun finishPick() { if (tool == Tool.Eyedropper) tool = toolBeforePick }

    fun eyedrop(x: Float, y: Float, remember: Boolean = false): Int {
        val c = compositor.pixelAt(x.toInt(), y.toInt())
        if (Color.alpha(c) > 0) pickColor(c, remember)
        return c
    }

    /** What the bucket and magic wand "see": reference layers if any are marked, else all layers or just the active one. */
    private suspend fun regionSource(d: Document): Bitmap {
        val snap = Ops.snapshot(d)
        val all = fillAllLayers
        return withContext(Dispatchers.Default) { regionFrom(snap, all) }
    }

    private fun regionFrom(d: Document, fillAll: Boolean): Bitmap {
        val refs = d.layers.filter { it.reference && it.visible }
        return when {
            refs.isNotEmpty() -> Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888).also { out ->
                val c = android.graphics.Canvas(out); refs.forEach { r -> val b = r.toBitmap(); c.drawBitmap(b, 0f, 0f, null); b.recycle() }
                if (!d.active.reference) { val a = d.active.toBitmap(); c.drawBitmap(a, 0f, 0f, null); a.recycle() }
            }
            fillAll -> Compositor(d, Selection(d.width, d.height)).renderFull(paper = false)
            else -> d.active.toBitmap()
        }
    }

    private val tooBig = "This canvas is too large for that on this device. Try a smaller canvas or close other apps."

    fun fill(x: Float, y: Float) {
        val d = doc ?: return
        val l = paintTarget() ?: return
        if (x < 0 || y < 0 || x >= d.width || y >= d.height) return
        busy = "Filling…"
        val tol = fillTolerance.toInt(); val c = color; val gap = gapClosing.toInt()
        prefs.edit().putFloat("gap", gapClosing).apply()
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            runCatching {
                val src = regionSource(d)
                val mask = withContext(Dispatchers.Default) {
                    val px = IntArray(d.width * d.height); src.getPixels(px, 0, d.width, 0, 0, d.width, d.height); src.recycle()
                    Ops.floodMaskGapClosing(px, d.width, d.height, x.toInt(), y.toInt(), tol, gap)
                }
                commit(Ops.fillMask("Fill", l, d, selection, mask, c)); rememberColor(c)
            }.onFailure { toast = if (it is OutOfMemoryError) tooBig else "Fill failed: ${it.message}" }
            busy = null
        }
    }

    fun gradient(x0: Float, y0: Float, x1: Float, y1: Float) {
        val d = doc ?: return
        val l = paintTarget() ?: return
        val end = if (gradientToTransparent) color and 0x00FFFFFF else secondaryColor
        commit(Ops.gradient(l, d, selection, x0, y0, x1, y1, color, end, fillMode == FillMode.Radial))
    }

    // ---------------- Selection ----------------

    private fun selectionChange(f: () -> Unit) {
        val before = selection.snapshot(); f(); commit(SelectionEdit(selection, before, selection.snapshot()))
    }

    fun selectPath(path: Path) = selectionChange { selection.fromPath(path, selectOp) }
    fun selectAll() = selectionChange { selection.selectAll() }
    fun deselect() = selectionChange { selection.clear() }
    fun invertSelection() = selectionChange { selection.invert() }

    fun magicWand(x: Float, y: Float) {
        val d = doc ?: return
        if (x < 0 || y < 0 || x >= d.width || y >= d.height) return
        val tol = fillTolerance.toInt()
        busy = "Selecting…"
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            runCatching {
                val src = regionSource(d)
                val mask = withContext(Dispatchers.Default) {
                    val px = IntArray(d.width * d.height); src.getPixels(px, 0, d.width, 0, 0, d.width, d.height); src.recycle()
                    Ops.floodMask(px, d.width, d.height, x.toInt(), y.toInt(), tol, 0)
                }
                selectionChange { selection.fromMask(mask, selectOp) }
            }.onFailure { toast = if (it is OutOfMemoryError) tooBig else "Selection failed: ${it.message}" }
            busy = null
        }
    }

    fun selectLayerContents(i: Int) {
        val d = doc ?: return; val l = d.layers.getOrNull(i) ?: return
        val full = l.toBitmap(); val px = IntArray(d.width * d.height); full.getPixels(px, 0, d.width, 0, 0, d.width, d.height)
        selectionChange { selection.fromMask(BooleanArray(px.size) { px[it] ushr 24 > 8 }, SelectOp.Replace) }
    }

    fun clearSelected() {
        val d = doc ?: return; val l = d.active
        val p = Paint().apply { blendMode = BlendMode.CLEAR }
        commit(Ops.editTiles("Clear", l, d, selection, allTiles = false) { c, _ -> c.drawPaint(p) })
    }

    fun fillSelected() {
        val d = doc ?: return; val l = d.active
        val p = Paint().apply { color = this@StudioViewModel.color; if (l.alphaLock) blendMode = BlendMode.SRC_ATOP }
        commit(Ops.editTiles("Fill selection", l, d, selection, allTiles = true) { c, _ -> c.drawPaint(p) })
    }

    fun copyToNewLayer(cut: Boolean) {
        val d = doc ?: return; val src = d.active
        val before = d.snapshot()
        val full = src.toBitmap()
        val nl = d.newLayer("${src.name} ${if (cut) "cut" else "copy"}")
        Ops.replaceContent("Copy", nl, full, selection, d)
        val parts = mutableListOf<Edit>()
        if (cut) Ops.editTiles("Cut", src, d, selection, false) { c, _ -> c.drawPaint(Paint().apply { blendMode = BlendMode.CLEAR }) }?.let { parts += it }
        d.layers.add(d.activeIndex + 1, nl); d.activeIndex++; d.structureChanged()
        parts += StructureEdit("New layer", d, before, d.snapshot())
        commit(com.silpa.engine.CompoundEdit(if (cut) "Cut to layer" else "Copy to layer", parts))
    }

    // ---------------- Transform ----------------

    fun beginTransform(): Boolean {
        val d = doc ?: return false
        if (floating != null) return true
        val l = d.active
        if (l.isVector && !editingMask) return false
        if (!l.isRaster) { toast = "Pick a paint layer to move (folders and adjustments can't be transformed)"; return false }
        if (l.locked) { toast = "“${l.name}” is locked"; return false }
        val f = runCatching { Ops.lift(l, selection, d) }.getOrElse { toast = if (it is OutOfMemoryError) tooBig else "Couldn't start transform"; return false }
            ?: run { toast = "Nothing to transform on this layer"; return false }
        floating = f
        compositor.liftedLayer = l; compositor.liftedTiles = f.remainder; compositor.invalidateAll()
        val r = f.origin
        corners = floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom)
        if (transformMode == TransformMode.Warp || transformMode == TransformMode.Liquify) chooseTransformMode(transformMode)
        invalidateView(); return true
    }

    fun transformMatrix(): Matrix {
        val f = floating ?: return Matrix()
        val w = f.bitmap.width.toFloat(); val h = f.bitmap.height.toFloat()
        return Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, corners, 0, 4) }
    }

    fun transformBy(m: Matrix) {
        val c = corners.copyOf(); m.mapPoints(c); corners = c
        mesh?.let { it.transform(m); meshVersion++ }
        warpBase?.transform(m)
        if (mesh != null) { val h = warpHandles.copyOf(); m.mapPoints(h); warpHandles = h; m.mapPoints(restHandles) }
        invalidateView()
    }

    fun moveCorner(i: Int, x: Float, y: Float) {
        val c = corners.copyOf()
        when (transformMode) {
            TransformMode.Distort -> { c[i * 2] = x; c[i * 2 + 1] = y }
            TransformMode.Free -> {
                val o = (i + 2) % 4; val ox = c[o * 2]; val oy = c[o * 2 + 1]
                val px = c[i * 2]; val py = c[i * 2 + 1]
                val sx = if (abs(px - ox) > 1) (x - ox) / (px - ox) else 1f; val sy = if (abs(py - oy) > 1) (y - oy) / (py - oy) else 1f
                Matrix().apply { setScale(sx, sy, ox, oy) }.mapPoints(c)
            }
            TransformMode.Uniform -> {
                val o = (i + 2) % 4; val ox = c[o * 2]; val oy = c[o * 2 + 1]
                val s = hypot(x - ox, y - oy) / hypot(c[i * 2] - ox, c[i * 2 + 1] - oy).coerceAtLeast(1f)
                Matrix().apply { setScale(s, s, ox, oy) }.mapPoints(c)
            }
            TransformMode.Warp, TransformMode.Liquify -> return
        }
        if (mesh != null) {
            val m = Matrix().apply { setPolyToPoly(corners, 0, c, 0, 4) }
            mesh?.transform(m); warpBase?.transform(m)
            val h = warpHandles.copyOf(); m.mapPoints(h); warpHandles = h; m.mapPoints(restHandles); meshVersion++
        }
        corners = c; invalidateView()
    }

    fun transformCenter(): PointF = PointF((corners[0] + corners[2] + corners[4] + corners[6]) / 4, (corners[1] + corners[3] + corners[5] + corners[7]) / 4)
    fun flip(horizontal: Boolean) { val c = transformCenter(); transformBy(Matrix().apply { if (horizontal) setScale(-1f, 1f, c.x, c.y) else setScale(1f, -1f, c.x, c.y) }) }
    fun rotate90() { val c = transformCenter(); transformBy(Matrix().apply { setRotate(90f, c.x, c.y) }) }
    fun resetTransform() {
        floating?.origin?.let { r -> corners = floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom) }
        mesh = null; warpBase = null
        if (transformMode == TransformMode.Warp || transformMode == TransformMode.Liquify) chooseTransformMode(transformMode)
        meshVersion++; invalidateView()
    }
    fun fitTransformToCanvas() {
        val d = doc ?: return; val f = floating ?: return
        val s = minOf(d.width.toFloat() / f.bitmap.width, d.height.toFloat() / f.bitmap.height)
        val w = f.bitmap.width * s; val h = f.bitmap.height * s
        val l = (d.width - w) / 2; val t = (d.height - h) / 2
        corners = floatArrayOf(l, t, l + w, t, l + w, t + h, l, t + h); invalidateView()
    }

    fun commitTransform() {
        val d = doc ?: return; val f = floating ?: return
        val target = compositor.liftedLayer ?: d.active
        val m = transformMatrix()
        val warped = mesh
        val e = if (warped != null) Ops.commitWarp(target, f, warped, d, if (transformMode == TransformMode.Liquify) "Liquify" else "Warp")
            else Ops.commitTransform(target, f, m, d)
        if (warped != null && target.text != null) { target.text = null; toast = "Warped text is now pixels" }
        // Text stays editable if it was only moved; scaling/rotating turns it into pixels.
        target.text?.let { spec ->
            val v = FloatArray(9); m.getValues(v)
            val sx = v[0]; val sy = v[4]; val kx = v[1]; val ky = v[3]
            val pureMove = kotlin.math.abs(kx) < 1e-3f && kotlin.math.abs(ky) < 1e-3f && kotlin.math.abs(sx - 1f) < 1e-3f && kotlin.math.abs(sy - 1f) < 1e-3f && v[6] == 0f && v[7] == 0f
            target.text = if (pureMove) spec.copy(x = spec.x + (v[2] - f.origin.left), y = spec.y + (v[5] - f.origin.top)) else null.also { toast = "Text was scaled or rotated, so it's now pixels" }
        }
        compositor.liftedLayer = null; compositor.liftedTiles = emptyMap(); compositor.invalidateAll()
        floating = null; mesh = null; warpBase = null; transformMode = TransformMode.Uniform
        if (selection.active) { val before = selection.snapshot(); selection.clear(); commit(com.silpa.engine.CompoundEdit("Transform", listOf(e, SelectionEdit(selection, before, selection.snapshot())))) }
        else commit(e)
    }

    fun cancelTransform() {
        compositor.liftedLayer = null; compositor.liftedTiles = emptyMap(); compositor.invalidateAll()
        floating = null; mesh = null; warpBase = null; transformMode = TransformMode.Uniform; invalidateView()
    }

    // ---------------- Layers ----------------

    private fun structure(label: String, f: (Document) -> Unit) {
        val d = doc ?: return
        val before = d.snapshot(); f(d); d.structureChanged()
        commit(StructureEdit(label, d, before, d.snapshot()))
    }

    // ---- Folders ----

    /** New folder containing the active layer. */
    fun addFolder() {
        val d = doc ?: return; val l = d.active
        if (l.isGroup || l.groupId != null) { toast = "Folders can't go inside folders"; return }
        structure("New folder") { doc ->
            val f = doc.newLayer("Folder").also { it.kind = LayerKind.Group }
            l.groupId = f.id
            doc.layers.add(doc.activeIndex + 1, f)
        }
    }

    /** Puts the layer below into the same folder as layer [i] (or makes a folder of the two). */
    fun groupWithBelow(i: Int) {
        val d = doc ?: return
        if (i <= 0) return
        val a = d.layers[i]; val b = d.layers[i - 1]
        if (a.isGroup || b.isGroup) return
        structure("Group layers") { doc ->
            val g = a.groupId ?: doc.newLayer("Folder").also { it.kind = LayerKind.Group; doc.layers.add(i + 1, it) }.id
            a.groupId = g; b.groupId = g
        }
    }

    fun ungroup(i: Int) {
        val d = doc ?: return; val h = d.layers.getOrNull(i)?.takeIf { it.isGroup } ?: return
        structure("Ungroup") { doc -> doc.layers.forEach { if (it.groupId == h.id) it.groupId = null }; doc.layers.remove(h); doc.activeIndex = (i - 1).coerceAtLeast(0) }
    }

    fun removeFromFolder(i: Int) {
        val d = doc ?: return; val l = d.layers.getOrNull(i) ?: return
        val hi = d.groupHeader(l); if (hi < 0) return
        structure("Remove from folder") { doc -> doc.layers.removeAt(i); l.groupId = null; doc.layers.add(hi, l); doc.activeIndex = hi }
    }

    fun toggleCollapsed(i: Int) { val d = doc ?: return; val l = d.layers[i]; l.collapsed = !l.collapsed; d.structureChanged() }

    /** Merges a folder's layers (with its opacity/blend/mask) into one paint layer. */
    fun flattenFolder(i: Int) {
        val d = doc ?: return; val h = d.layers.getOrNull(i)?.takeIf { it.isGroup } ?: return
        val snap = Ops.snapshot(d).also { sd -> sd.layers.retainAll { it.id == h.id || it.groupId == h.id }; sd.paperVisible = false }
        val full = Compositor(snap, Selection(d.width, d.height)).renderFull(paper = false)
        structure("Flatten folder") { doc ->
            val idx = doc.layers.indexOf(h)
            val nl = doc.newLayer(h.name); nl.tiles.putAll(com.silpa.engine.splitIntoTiles(full, doc.width, doc.height))
            doc.layers.removeAll { it.groupId == h.id || it === h }
            val at = (idx - d.children(h).size).coerceIn(0, doc.layers.size)
            doc.layers.add(at, nl); doc.activeIndex = at
        }
        full.recycle()
    }

    // ---- Masks ----

    fun addMask(i: Int) { structure("Add mask") { doc -> val l = doc.layers[i]; if (l.mask == null) l.mask = doc.newMask(l) }; editingMask = true; doc?.activeIndex = i }
    fun deleteMask(i: Int) { structure("Delete mask") { it.layers[i].mask = null }; editingMask = false }
    fun invertMask(i: Int) {
        val d = doc ?: return; val m = d.layers[i].mask ?: return
        val before = HashMap<Long, Bitmap?>(); val after = HashMap<Long, Bitmap?>()
        val out = Paint().apply { blendMode = BlendMode.DST_OUT }
        for (k in d.allTileKeys()) {
            val old = m.tiles[k]
            val n = com.silpa.engine.newTile().apply { eraseColor(Color.BLACK) }
            if (old != null) android.graphics.Canvas(n).drawBitmap(old, 0f, 0f, out)
            before[k] = old; after[k] = n; m.set(k, n)
        }
        commit(com.silpa.engine.TileEdit("Invert mask", m, before, after))
    }
    /** Bakes the mask into the layer's pixels and removes it. */
    fun applyMask(i: Int) {
        val d = doc ?: return; val l = d.layers[i]; if (l.mask == null || !l.isRaster) return
        val baked = l.maskedBitmap()
        val te = Ops.replaceContent("Apply mask", l, baked, Selection(d.width, d.height), d)
        val before = d.snapshot(); l.mask = null; d.structureChanged()
        commit(com.silpa.engine.CompoundEdit("Apply mask", listOfNotNull(te, StructureEdit("Apply mask", d, before, d.snapshot()))))
        editingMask = false
    }

    // ---- Adjustment layers ----

    fun addAdjustmentLayer(kind: FilterKind) {
        structure("Add ${kind.label}") { doc ->
            val a = doc.newLayer(kind.label).also { it.kind = LayerKind.Adjustment; it.adjust = AdjustSpec(kind, kind.defaults, secondaryColor, color); it.groupId = doc.active.groupId.takeIf { _ -> !doc.active.isGroup } }
            doc.layers.add(doc.activeIndex + 1, a); doc.activeIndex++
        }
    }

    /** Live preview while dragging a slider; [commit] records one undo step when the drag ends. */
    fun previewAdjust(i: Int, spec: AdjustSpec) { val d = doc ?: return; d.layers[i].adjust = spec; compositor.invalidateAll(); invalidateView(); revision++ }
    fun commitAdjust(i: Int, from: AdjustSpec, to: AdjustSpec) { val d = doc ?: return; d.layers[i].adjust = from; setLayerProps(i, d.layers[i].props.copy(adjust = to)) }

    // ---- Text ----

    fun updateText(i: Int, spec: TextSpec) {
        val d = doc ?: return; val l = d.layers[i]
        val bmp = Ops.renderText(spec.text, spec.size, spec.color, spec.family, spec.bold, spec.italic, Layout.Alignment.entries[spec.align.coerceIn(0, 2)], (d.width * 0.9f).toInt(), if (spec.outline) spec.size / 10f else 0f)
        val full = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(full).drawBitmap(bmp, spec.x, spec.y, null)
        val noSel = Selection(d.width, d.height)
        val te = Ops.replaceContent("Edit text", l, full, noSel, d)
        val before = d.snapshot(); l.text = spec; l.name = "Text: ${spec.text.take(16)}"; d.structureChanged()
        commit(com.silpa.engine.CompoundEdit("Edit text", listOfNotNull(te, StructureEdit("Edit text", d, before, d.snapshot()))))
    }

    fun rasterizeText(i: Int) = structure("Rasterize text") { it.layers[i].text = null }

    // ---- Selection extras & clipboard ----

    // ---- Selection pen ----
    private var selPenLayer: Layer? = null
    val selectionPenActive get() = selPenLayer != null

    fun selectPenBegin(p: StrokePoint) {
        val d = doc ?: return
        val tmp = Layer("selection-pen", "Selection", d.width, d.height); selPenLayer = tmp
        strokes.begin(tmp, toolBrush[Tool.Brush]!!.copy(mode = BrushMode.Paint, opacity = 1f, glow = false, wetMix = 0f), Color.BLACK, Symmetry(), 0.2f, p)
        invalidateView()
    }

    fun selectPenEnd() {
        val tmp = selPenLayer ?: return
        strokes.end(); selPenLayer = null
        selectionChange { selection.fromLayer(tmp, selectOp) }
    }

    fun featherSelection(radius: Float) = selectionChange { selection.feather(radius) }

    fun copySelectionToClipboard() {
        val d = doc ?: return; val l = d.active
        if (!l.isRaster) { toast = "Pick a paint layer to copy"; return }
        val f = runCatching { Ops.lift(l, selection, d) }.getOrNull() ?: run { toast = "Nothing to copy"; return }
        StudioClipboard.bitmap = f.bitmap; StudioClipboard.x = f.origin.left.toInt(); StudioClipboard.y = f.origin.top.toInt()
        SaveScope.scope.launch { runCatching { FileOutputStream(StudioClipboard.file(getApplication())).use { f.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        toast = "Copied — paste into any artwork"
    }

    /** Saves the selected pixels of the active layer (or, with no selection, the whole visible canvas) into the Image Bank. */
    fun saveToBank() {
        val d = doc ?: return; val l = d.active
        val bmp = if (selection.active) {
            if (!l.isRaster) { toast = "Pick a paint layer to save the selection from"; return }
            runCatching { Ops.lift(l, selection, d) }.getOrNull()?.bitmap ?: run { toast = "The selection is empty on this layer"; return }
        } else runCatching { compositor.renderPreview(2048) }.getOrNull() ?: return
        val source = "From “${d.name}”"
        viewModelScope.launch {
            busy = "Adding to Image Bank…"
            val r = runCatching { com.silpa.ml.Bank.get(getApplication()).import(bmp, source) }.getOrNull()
            busy = null
            toast = when (r) {
                is com.silpa.ml.ImportResult.Added -> "Saved to Image Bank · ${r.items.first().category}"
                is com.silpa.ml.ImportResult.Duplicate -> "Already in your Image Bank"
                is com.silpa.ml.ImportResult.Failed -> "Couldn't add it: ${r.reason}"
                null -> "Couldn't add it to the Image Bank"
            }
        }
    }

    /** Adds an image's main colours as a palette (e.g. from an Image Bank reference). */
    fun paletteFromImage(bmp: Bitmap, name: String) = viewModelScope.launch {
        val small = withContext(Dispatchers.Default) { val s = minOf(1f, 256f / maxOf(bmp.width, bmp.height)); if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true) else bmp }
        val cols = withContext(Dispatchers.Default) { kmeansPalette(small, 10) }
        customPalettes += name to cols; savePalettes(); toast = "Added palette “$name” to Colour → Palettes"
    }

    fun paste() {
        val d = doc ?: return
        val b = StudioClipboard.bitmap ?: run { toast = "Clipboard is empty"; return }
        val fits = StudioClipboard.x + b.width <= d.width && StudioClipboard.y + b.height <= d.height
        val full = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(full)
        if (fits) c.drawBitmap(b, StudioClipboard.x.toFloat(), StudioClipboard.y.toFloat(), null)
        else { val s = minOf(1f, d.width * 0.9f / b.width, d.height * 0.9f / b.height); c.drawBitmap(b, null, RectF((d.width - b.width * s) / 2, (d.height - b.height * s) / 2, (d.width + b.width * s) / 2, (d.height + b.height * s) / 2), Paint(Paint.FILTER_BITMAP_FLAG)) }
        addLayerWith("Pasted", full = full)
    }

    fun selectLayer(i: Int) { val d = doc ?: return; d.activeIndex = i; if (d.animation.enabled) { d.currentFrame = i; compositor.invalidateAll() }; revision++; invalidateView() }
    fun addLayer() = structure("New layer") { d -> d.layers.add(d.activeIndex + 1, d.newLayer()); d.activeIndex++; if (d.animation.enabled) d.currentFrame = d.activeIndex }
    fun duplicateLayer(i: Int) = structure("Duplicate layer") { d ->
        val src = d.layers[i]
        if (src.isGroup) {
            val kids = d.children(src).map { d.layers[it] }
            val nh = d.attach(src.duplicate()); val copies = kids.map { k -> d.attach(k.duplicate(k.name)).also { it.groupId = nh.id } }
            d.layers.addAll(i + 1, copies + nh); d.activeIndex = i + 1 + copies.size
        } else { d.layers.add(i + 1, d.attach(src.duplicate())); d.activeIndex = i + 1 }
    }
    fun deleteLayer(i: Int) {
        val d = doc ?: return
        if (d.layers.size <= 1) { toast = "A drawing needs at least one layer"; return }
        val target = d.layers[i]
        if (d.layers.count { it.isRaster && it.groupId != target.id && it !== target } == 0) { toast = "A drawing needs at least one paint layer"; return }
        structure(if (target.isGroup) "Delete folder" else "Delete layer") { doc ->
            doc.layers.removeAll { it === target || (target.isGroup && it.groupId == target.id) }
            doc.activeIndex = (doc.layers.indexOfLast { it.isRaster }).coerceAtLeast(0).coerceAtMost((i - 1).coerceAtLeast(0)); doc.currentFrame = doc.activeIndex
        }
    }
    /** Moves a layer (a folder moves with its contents). Dropping a layer among a folder's layers puts it in that folder. */
    fun moveLayer(from: Int, to: Int) {
        val d = doc ?: return
        if (to !in d.layers.indices || from == to) return
        structure("Move layer") { doc ->
            val l = doc.layers[from]
            if (l.isGroup) {
                val block = doc.layers.filter { it === l || it.groupId == l.id }
                val firstIdx = doc.layers.indexOf(block.first())
                doc.layers.removeAll(block.toSet())
                val target = (to - (from - firstIdx) - (if (to > from) block.size - 1 - (from - firstIdx) else 0)).coerceIn(0, doc.layers.size)
                // Never drop a folder inside another folder's block.
                var t = target
                while (t in 1 until doc.layers.size && doc.layers[t - 1].groupId != null && doc.layers[t - 1].groupId == doc.layers.getOrNull(t)?.groupId) t++
                doc.layers.addAll(t, block); doc.activeIndex = t + block.size - 1
            } else {
                doc.layers.removeAt(from); doc.layers.add(to, l)
                val above = doc.layers.getOrNull(to + 1)
                l.groupId = when { above == null -> null; above.isGroup && doc.layers.getOrNull(to - 1)?.groupId == above.id -> above.id; above.isGroup -> null; else -> above.groupId }
                doc.activeIndex = to
            }
        }
    }
    fun setLayerProps(i: Int, p: LayerProps) = structure("Layer settings") { it.layers[i].props = p }
    /** Live (not yet committed) change, e.g. while an opacity slider is being dragged. */
    fun touch() { revision++ }
    fun mergeDown(i: Int) {
        val d = doc ?: return
        val e = Ops.mergeDown(d, i)
        if (e == null) toast = if (d.layers.getOrNull(i)?.isGroup == true) "Use “Flatten folder” to merge a folder" else "Can't merge into the layer below" else commit(e)
    }
    fun clearLayer(i: Int) {
        val d = doc ?: return; val l = d.layers[i]
        val before = HashMap<Long, Bitmap?>(l.tiles); l.tiles.keys.toList().forEach { l.set(it, null) }
        commit(com.silpa.engine.TileEdit("Clear layer", l, before, before.keys.associateWith { null }))
    }
    fun fillLayer(i: Int) {
        val d = doc ?: return; val l = d.layers[i]
        val p = Paint().apply { color = this@StudioViewModel.color; if (l.alphaLock) blendMode = BlendMode.SRC_ATOP }
        commit(Ops.editTiles("Fill layer", l, d, selection, allTiles = true) { c, _ -> c.drawPaint(p) })
    }
    fun flatten() {
        val d = doc ?: return
        val full = compositor.renderFull(paper = false)
        structure("Flatten") { doc ->
            val l = doc.newLayer("Flattened"); l.tiles.putAll(com.silpa.engine.splitIntoTiles(full, doc.width, doc.height))
            doc.layers.clear(); doc.layers += l; doc.activeIndex = 0
        }
        full.recycle()
    }

    fun layerThumb(l: Layer, size: Int): Bitmap {
        val d = doc!!
        if (!l.isRaster) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val s = size.toFloat() / maxOf(d.width, d.height)
        val out = Bitmap.createBitmap(maxOf(1, (d.width * s).toInt()), maxOf(1, (d.height * s).toInt()), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out); c.scale(s, s)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((k, t) in l.tiles) c.drawBitmap(t, (com.silpa.engine.keyX(k) * com.silpa.engine.TILE).toFloat(), (com.silpa.engine.keyY(k) * com.silpa.engine.TILE).toFloat(), p)
        return out
    }

    /** Adds a new layer above the active one holding [full] (doc-sized) or a fitted image. */
    fun addLayerWith(name: String, full: Bitmap? = null, fitted: Bitmap? = null, respectSelection: Boolean = false, thenTransform: Boolean = false) {
        structure("Add $name") { d ->
            val l = d.newLayer(name)
            when {
                full != null && respectSelection && selection.active -> Ops.replaceContent(name, l, full, selection, d)
                full != null -> l.tiles.putAll(com.silpa.engine.splitIntoTiles(full, d.width, d.height))
                fitted != null -> Ops.placeBitmap(l, fitted, d)
            }
            d.layers.add(d.activeIndex + 1, l); d.activeIndex++
        }
        if (thenTransform) { tool = Tool.Transform; beginTransform() }
    }

    fun importImageLayer(uri: Uri) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val bmp = withContext(Dispatchers.IO) { decodeSampled(ctx, uri, 4096) } ?: run { toast = "Couldn't read that image"; return@launch }
        addLayerWith("Imported image", fitted = bmp, thenTransform = true)
    }

    // ---------------- Filters ----------------

    fun filterPreview(kind: FilterKind, v: List<Float>, src: Bitmap): Bitmap = Filters.apply(kind, v, src, secondaryColor, color)

    fun applyFilter(kind: FilterKind, v: List<Float>) {
        val d = doc ?: return
        val l = paintTarget() ?: return
        busy = "Applying ${kind.label}…"
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            runCatching {
                val full = l.toBitmap()
                val c1 = secondaryColor; val c2 = color
                val out = withContext(Dispatchers.Default) { Filters.apply(kind, v, full, c1, c2) }
                commit(Ops.replaceContent(kind.label, l, out, selection, d))
            }.onFailure { toast = if (it is OutOfMemoryError) tooBig else "${kind.label} failed: ${it.message}" }
            busy = null
        }
    }

    // ---------------- Text & comics ----------------

    fun addText(text: String, size: Float, family: String, bold: Boolean, italic: Boolean, align: Layout.Alignment, outline: Boolean) {
        val d = doc ?: return
        val bmp = Ops.renderText(text, size, color, family, bold, italic, align, (d.width * 0.9f).toInt(), if (outline) size / 10f else 0f)
        val x = (d.width - bmp.width) / 2f; val y = (d.height - bmp.height) / 2f
        val full = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(full).drawBitmap(bmp, x, y, null)
        addLayerWith("Text: ${text.take(16)}", full = full, thenTransform = true)
        d.active.text = TextSpec(text, size, family, bold, italic, align.ordinal, outline, color, x, y)
    }

    fun addPanels(layout: String, gutter: Float, border: Float, whiteGutters: Boolean) {
        val d = doc ?: return
        val m = minOf(d.width, d.height) * 0.05f
        addLayerWith("Panels", full = Ops.panels(d.width, d.height, Ops.panelLayouts[layout]!!, m, gutter, border, whiteGutters))
    }

    fun addSpeedLines(angle: Float, count: Int) { val d = doc ?: return; addLayerWith("Speed lines", full = Ops.speedLines(d.width, d.height, angle, count, color), respectSelection = true) }
    fun addFocusLines(count: Int, inner: Float) { val d = doc ?: return; addLayerWith("Focus lines", full = Ops.focusLines(d.width, d.height, d.width / 2f, d.height / 2f, count, inner, color), respectSelection = true) }
    fun addScreentone(cell: Float, dot: Float, angle: Float) { val d = doc ?: return; addLayerWith("Screentone", full = Ops.screentone(d.width, d.height, cell, dot, angle, color), respectSelection = true) }
    fun addBalloon(text: String, thought: Boolean) {
        val d = doc ?: return
        val w = d.width * 0.42f; val h = w * 0.62f
        val r = RectF((d.width - w) / 2, d.height * 0.2f, (d.width + w) / 2, d.height * 0.2f + h)
        addLayerWith("Balloon", full = Ops.balloon(d.width, d.height, r, r.centerX() - w * 0.2f, r.bottom + h * 0.5f, text, h * 0.16f, thought), thenTransform = true)
    }

    // ---------------- Guides / symmetry / canvas ----------------

    fun setPerspective(n: Int) { val d = doc ?: return; guides = guides.copy(perspective = n, vps = defaultVps(d, n), assist = n > 0 || guides.assist); invalidateView() }
    fun moveVp(i: Int, x: Float, y: Float) { guides = guides.copy(vps = guides.vps.toMutableList().also { it[i] = PointF(x, y) }); invalidateView() }
    fun setSymmetryKind(k: SymmetryKind) { symmetry = symmetry.copy(kind = k); invalidateView() }
    /** Crop or extend the canvas. [ax]/[ay] in 0..1 pick the anchor (0.5 = centre). Clears undo history. */
    fun resizeCanvas(w: Int, h: Int, ax: Float, ay: Float) {
        val d = doc ?: return
        if (shapePending) finishShape(); if (floating != null) commitTransform()
        busy = "Resizing canvas…"
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            runCatching {
                val nd = Ops.resizeCanvas(d, w, h, ((w - d.width) * ax).toInt(), ((h - d.height) * ay).toInt())
                saveJob?.cancel(); dirty.clear()
                attach(nd); saveNow()
                toast = "Canvas is now $w × $h"
            }.onFailure { toast = if (it is OutOfMemoryError) tooBig else "Resize failed: ${it.message}" }
            busy = null
        }
    }

    fun flipCanvas(horizontal: Boolean) {
        val d = doc ?: return
        val before = d.snapshot()
        val edits = d.layers.mapNotNull { Ops.flipLayer(it, d, horizontal) }.toMutableList<Edit>()
        val m = Matrix().apply { if (horizontal) setScale(-1f, 1f, d.width / 2f, d.height / 2f) else setScale(1f, -1f, d.width / 2f, d.height / 2f) }
        d.layers.filter { it.isVector }.forEach { l -> l.vector = l.vector!!.map { it.map(m) } }
        if (d.layers.any { it.isVector }) edits += StructureEdit("Flip lines", d, before, d.snapshot())
        vectorOp = true
        try { if (edits.isNotEmpty()) commit(com.silpa.engine.CompoundEdit(if (horizontal) "Flip canvas" else "Flip canvas vertically", edits)) } finally { vectorOp = false }
    }

    fun renameArtwork(name: String) { val d = doc ?: return; d.name = name.ifBlank { "Untitled" }; d.structureChanged(); toast = "Renamed to “${d.name}”" }

    fun setPaper(color: Int?, visible: Boolean) { val d = doc ?: return; if (color != null) d.paperColor = color; d.paperVisible = visible; d.structureChanged() }

    // ---------------- Animation ----------------

    fun setAnimation(a: AnimationSettings) { val d = doc ?: return; d.animation = a; d.currentFrame = d.activeIndex; d.structureChanged() }

    fun togglePlay() {
        if (playing) { playJob?.cancel(); playing = false; playFrame = null; invalidateView(); return }
        val d = doc ?: return
        val cache = arrayOfNulls<Bitmap>(d.layers.size)
        playing = true
        playJob = viewModelScope.launch {
            var i = 0
            while (isActive) {
                val start = System.currentTimeMillis()
                val f = cache.getOrNull(i) ?: renderFrame(d, i, 1280).also { if (i < cache.size) cache[i] = it }
                playFrame = f; invalidateView()
                delay((1000L / d.animation.fps.coerceIn(1, 60) - (System.currentTimeMillis() - start)).coerceAtLeast(1))
                i++
                if (i >= d.layers.size) { if (d.animation.loop) i = 0 else break }
            }
            playing = false; playFrame = null; invalidateView()
        }
    }

    private fun renderFrame(d: Document, i: Int, maxSide: Int): Bitmap {
        val saved = d.animation; val cur = d.currentFrame
        d.animation = saved.copy(enabled = true, onionSkins = 0); d.currentFrame = i; compositor.invalidateAll()
        val b = compositor.renderPreview(maxSide)
        d.animation = saved; d.currentFrame = cur; compositor.invalidateAll()
        return b
    }

    private fun renderFrames(d: Document, maxSide: Int): List<Bitmap> {
        val saved = d.animation; val cur = d.currentFrame
        d.animation = saved.copy(enabled = true, onionSkins = 0)
        val out = d.layers.indices.map { i -> d.currentFrame = i; compositor.invalidateAll(); compositor.renderPreview(maxSide) }
        d.animation = saved; d.currentFrame = cur; compositor.invalidateAll()
        return out
    }

    // ---------------- Export ----------------

    enum class Format(val label: String, val ext: String, val mime: String) {
        PNG("PNG", "png", "image/png"), JPG("JPEG", "jpg", "image/jpeg"), WEBP("WebP", "webp", "image/webp"),
        PSD("Photoshop PSD", "psd", "image/vnd.adobe.photoshop"), PDF("PDF", "pdf", "application/pdf"),
        SILPA("Silpa project", "silpa", "application/zip"), GIF("Animated GIF", "gif", "image/gif"),
        MP4("Animation MP4", "mp4", "video/mp4"), PNG_SEQUENCE("PNG sequence (ZIP)", "zip", "application/zip"),
        TIMELAPSE("Timelapse MP4", "mp4", "video/mp4"),
    }

    fun exportName(f: Format) = (doc?.name ?: "Silpa").replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Silpa" } + (if (f == Format.TIMELAPSE) " timelapse" else "") + "." + f.ext

    fun export(f: Format, uri: Uri, then: (() -> Unit)? = null) {
        val ctx = getApplication<Application>()
        exportTo(f, { ctx.contentResolver.openOutputStream(uri)!! }, { file -> ctx.contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } } }, then)
    }

    /** Exports to a cache file for the share sheet. */
    fun exportForShare(f: Format, done: (File) -> Unit) {
        val dir = File(getApplication<Application>().cacheDir, "share").apply { mkdirs() }
        val file = File(dir, exportName(f))
        exportTo(f, { FileOutputStream(file) }, { tmp -> tmp.copyTo(file, overwrite = true) }) { done(file) }
    }

    private fun exportTo(f: Format, open: () -> java.io.OutputStream, copyFile: (File) -> Unit, then: (() -> Unit)?) {
        val d = doc ?: return; val id = projectId ?: return
        saveNow()
        val ctx = getApplication<Application>()
        val prepared = runCatching {
            val flat = if (f in listOf(Format.PNG, Format.JPG, Format.WEBP, Format.PDF, Format.PSD)) compositor.renderFull(paper = f != Format.PNG || d.paperVisible) else null
            val frames = when (f) {
                Format.GIF -> renderFrames(d, 720)
                Format.MP4 -> renderFrames(d, 1280)
                Format.PNG_SEQUENCE -> renderFrames(d, minOf(maxOf(d.width, d.height), 2048))
                else -> null
            }
            flat to frames
        }.getOrElse { toast = if (it is OutOfMemoryError) tooBig else "Export failed: ${it.message}"; return }
        val flat = prepared.first; val frames = prepared.second
        viewModelScope.launch {
            busy = "Exporting ${f.label}…"
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    when (f) {
                        Format.PNG -> open().use { Export.image(flat!!, Bitmap.CompressFormat.PNG, 100, it) }
                        Format.JPG -> open().use { Export.image(flat!!, Bitmap.CompressFormat.JPEG, 95, it) }
                        Format.WEBP -> open().use { Export.image(flat!!, Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }
                        Format.PDF -> open().use { Export.pdf(flat!!, it) }
                        Format.PSD -> open().use { Psd.write(d, flat!!, it) }
                        Format.SILPA -> open().use { store.exportPackage(id, it) }
                        Format.GIF -> open().use { o ->
                            val fr = frames!!
                            GifEncoder(o, fr[0].width, fr[0].height, 1000 / d.animation.fps, d.animation.loop).apply { buildPalette(fr); fr.forEach { addFrame(it) }; finish() }
                        }
                        Format.PNG_SEQUENCE -> open().use { o ->
                            java.util.zip.ZipOutputStream(o).use { zip ->
                                zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION) // PNGs are already compressed
                                frames!!.forEachIndexed { i, fr ->
                                    zip.putNextEntry(java.util.zip.ZipEntry("frame_%04d.png".format(i + 1)))
                                    fr.compress(Bitmap.CompressFormat.PNG, 100, zip); zip.closeEntry()
                                }
                            }
                        }
                        Format.MP4, Format.TIMELAPSE -> {
                            val tmp = File(ctx.cacheDir, "export.mp4")
                            if (f == Format.MP4) {
                                val fr = frames!!
                                val enc = Mp4Encoder(tmp, fr[0].width, fr[0].height, d.animation.fps)
                                repeat(if (d.animation.loop) 3 else 1) { fr.forEach { enc.add(it) } }; enc.finish()
                            } else {
                                val files = store.timelapseDir(id).listFiles()?.sortedBy { it.name }.orEmpty()
                                require(files.isNotEmpty()) { "No timelapse recorded yet — draw something first" }
                                val first = BitmapFactory.decodeFile(files.first().path)
                                val enc = Mp4Encoder(tmp, first.width.coerceAtLeast(320), first.height.coerceAtLeast(320), 30)
                                val step = maxOf(1, files.size / 900)
                                files.filterIndexed { i, _ -> i % step == 0 }.forEach { fl -> BitmapFactory.decodeFile(fl.path)?.let { enc.add(it); it.recycle() } }
                                val last = flat ?: compositor.renderPreview(1280)
                                repeat(45) { enc.add(last) }
                                enc.finish()
                            }
                            copyFile(tmp)
                        }
                    }
                }
            }
            busy = null
            toast = r.fold({ "Exported ${f.label}" }, { "Export failed: ${it.message}" })
            if (r.isSuccess) then?.invoke()
        }
    }

    /** Short timelapse MP4 for a gallery post (null when nothing was recorded). Kept small: ≤ 600 frames at 720px. */
    suspend fun timelapseForGallery(): ByteArray? {
        val id = projectId ?: return null
        val last = compositor.renderPreview(720)
        return withContext(Dispatchers.IO) {
            val files = store.timelapseDir(id).listFiles()?.sortedBy { it.name }.orEmpty()
            if (files.size < 5) return@withContext null
            val first = BitmapFactory.decodeFile(files.first().path) ?: return@withContext null
            val tmp = File(getApplication<Application>().cacheDir, "gallery-timelapse.mp4")
            val enc = Mp4Encoder(tmp, first.width.coerceAtLeast(320), first.height.coerceAtLeast(320), 30)
            val step = maxOf(1, files.size / 600)
            files.filterIndexed { i, _ -> i % step == 0 }.forEach { fl -> BitmapFactory.decodeFile(fl.path)?.let { enc.add(it); it.recycle() } }
            repeat(30) { enc.add(last) }
            enc.finish()
            tmp.readBytes().also { tmp.delete() }.takeIf { it.size < 45_000_000 }
        }
    }

    companion object {
        fun decodeSampled(ctx: android.content.Context, uri: Uri, max: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > max) s *= 2
            return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s; inMutable = true }) }
        }
    }
}

private fun Float.coerceIn(min: Int, max: Int) = coerceIn(min.toFloat(), max.toFloat())

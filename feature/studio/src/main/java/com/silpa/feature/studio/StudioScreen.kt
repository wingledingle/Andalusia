package com.silpa.feature.studio

import com.silpa.core.design.edgeFade
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.silpa.core.design.SilpaSkeuo
import com.silpa.core.design.SkeuoRail
import com.silpa.core.design.SkeuoToolKey
import com.silpa.core.design.Spacing
import com.silpa.engine.SelectOp
import compose.icons.TablerIcons
import compose.icons.tablericons.Check
import compose.icons.tablericons.Writing
import compose.icons.tablericons.WaveSine
import compose.icons.tablericons.Shape
import compose.icons.tablericons.AdjustmentsHorizontal
import compose.icons.tablericons.ArrowBackUp
import compose.icons.tablericons.ArrowForwardUp
import compose.icons.tablericons.ArrowLeft
import compose.icons.tablericons.ArrowsMaximize
import compose.icons.tablericons.Brush
import compose.icons.tablericons.Copy
import compose.icons.tablericons.Bucket
import compose.icons.tablericons.ColorPicker
import compose.icons.tablericons.Eraser
import compose.icons.tablericons.HandFinger
import compose.icons.tablericons.LayersUnion
import compose.icons.tablericons.Marquee2
import compose.icons.tablericons.Maximize
import compose.icons.tablericons.Minimize
import compose.icons.tablericons.Palette
import compose.icons.tablericons.Pencil
import compose.icons.tablericons.Minus
import compose.icons.tablericons.VectorBeizer2
import compose.icons.tablericons.Hexagon
import compose.icons.tablericons.Square
import compose.icons.tablericons.Circle
import compose.icons.tablericons.Line
import compose.icons.tablericons.X
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import compose.icons.tablericons.Photo
import compose.icons.tablericons.Wand
import compose.icons.tablericons.Book
import compose.icons.tablericons.ChevronUp
import compose.icons.tablericons.ChevronDown
import compose.icons.tablericons.Pin
import compose.icons.tablericons.PinnedOff
import androidx.compose.runtime.CompositionLocalProvider
import io.github.skeuocompose.SkeuoOrientation
import io.github.skeuocompose.SkeuoPalettes
import io.github.skeuocompose.SkeuoSlider
import kotlin.math.roundToInt

fun Tool.icon() = when (this) {
    Tool.Brush -> TablerIcons.Brush
    Tool.Smudge -> TablerIcons.HandFinger
    Tool.Eraser -> TablerIcons.Eraser
    Tool.Select -> TablerIcons.Marquee2
    Tool.Transform -> TablerIcons.ArrowsMaximize
    Tool.Fill -> TablerIcons.Bucket
    Tool.Eyedropper -> TablerIcons.ColorPicker
    Tool.Clone -> TablerIcons.Copy
}

/**
 * Studio. Canvas first: hardware-style rails float over the canvas and disappear in full screen.
 * Compact widths get top + bottom rails and bottom-sheet panels; expanded widths get a left tool
 * rail and floating side panels.
 */
@Composable
fun StudioScreen(projectId: String, onBack: () -> Unit, vm: StudioViewModel = viewModel()) {
    // The studio is always dark (panels included) so colours are judged against the same neutral grey in every theme.
    com.silpa.core.design.SilpaTheme(darkTheme = true) { StudioContent(projectId, onBack, vm) }
}

@Composable
private fun StudioContent(projectId: String, onBack: () -> Unit, vm: StudioViewModel) {
    LaunchedEffect(projectId) { vm.open(projectId) }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.saveNow() }
        lifecycle.lifecycle.addObserver(obs); onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val snack = remember { SnackbarHostState() }
    androidx.activity.compose.BackHandler {
        when {
            vm.fullscreen -> vm.fullscreen = false
            vm.panel != Panel.None -> vm.panel = Panel.None
            vm.referenceImage != null -> vm.referenceImage = null
            vm.shapePending -> vm.cancelShape()
            vm.floating != null -> vm.cancelTransform()
            else -> { vm.saveNow(); onBack() }
        }
    }
    LaunchedEffect(vm.toast) { vm.toast?.let { snack.showSnackbar(it); vm.toast = null } }
    var canvasView by remember { mutableStateOf<CanvasView?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    vm.bankDrop = { dr ->
        val cv = canvasView
        if (cv != null) {
            val p = cv.viewToDoc(dr.at.x, dr.at.y)
            val d = vm.doc
            if (d != null && p.x in 0f..d.width.toFloat() && p.y in 0f..d.height.toFloat()) {
                vm.panel = Panel.None
                scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(dr.item.file.path) }?.let { vm.dropImage(it, dr.item.category.trimEnd('s'), p.x, p.y) } }
            } else vm.toast = "Drop it on the canvas"
        }
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(vm.doc) { runCatching { focus.requestFocus() } }
    val context = LocalContext.current
    val share: (java.io.File, String) -> Unit = { file, mime ->
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(com.silpa.core.design.StudioChrome.Backdrop)
        .focusRequester(focus).focusable()
        .onPreviewKeyEvent { e -> handleShortcut(vm, canvasView, e) }) {
        val doc = vm.doc
        val dockable = maxWidth >= 1000.dp
        val dockW = if (dockable && vm.docked.isNotEmpty() && !vm.fullscreen && doc != null) 340.dp else 0.dp
        val areaW = maxWidth - dockW
        val wide = areaW >= 720.dp || maxWidth >= 840.dp && dockW == 0.dp
        // Phones in landscape: too short for stacked rails and bottom sheets.
        val short = !wide && maxHeight < 480.dp
        val screenH = maxHeight; val screenW = maxWidth
        val sidePanels = wide || short
        Box(Modifier.fillMaxSize().padding(start = if (vm.leftHanded) dockW else 0.dp, end = if (vm.leftHanded) 0.dp else dockW)) {
        if (doc != null) {
            AndroidView(
                factory = { ctx ->
                    val cv = CanvasView(ctx, vm) { vm.fullscreen = !vm.fullscreen }.also { canvasView = it }
                    android.widget.FrameLayout(ctx).apply {
                        addView(cv)
                        // Front-buffered wet ink sits above the canvas; it never takes touches.
                        runCatching { InkLayer(ctx) }.getOrNull()?.takeIf { it.available }?.let { il -> addView(il); cv.ink = il }
                    }
                },
                onRelease = { (it as? android.widget.FrameLayout)?.let { fl -> (0 until fl.childCount).map(fl::getChildAt).filterIsInstance<InkLayer>().forEach(InkLayer::release) } },
                modifier = Modifier.fillMaxSize(),
                update = { v ->
                    // Read the state the canvas depends on so changes trigger a redraw.
                    vm.revision; vm.tool; vm.symmetry; vm.guides; vm.selectionVersion; vm.colorBlind; vm.corners; vm.floating; vm.playFrame; vm.meshVersion; vm.transformMode; vm.showLatency
                    canvasView?.invalidate()
                },
            )
        }

        if (vm.fullscreen) {
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(Spacing.s)) {
                SkeuoRail { SkeuoToolKey(TablerIcons.Minimize, "Exit full screen", false, { vm.fullscreen = false }) }
            }
        } else if (doc != null) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.s)) {
                TopRail(vm, wide, short, onBack = { vm.saveNow(); onBack() }, modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())

                val sideAlign = if (vm.leftHanded) Alignment.CenterEnd else Alignment.CenterStart
                if (wide) {
                    Row(Modifier.align(sideAlign), horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                        if (vm.leftHanded) { SizeOpacity(vm, 200.dp); ToolRail(vm, vertical = true) } else { ToolRail(vm, vertical = true); SizeOpacity(vm, 200.dp) }
                    }
                } else if (short) {
                    // Below the top rail, beside the bottom dock: size and opacity side by side, undo/redo live in the top rail.
                    val len = (screenH - 260.dp).coerceIn(64.dp, 140.dp)
                    SizeOpacity(vm, len, Modifier.align(if (vm.leftHanded) Alignment.TopEnd else Alignment.TopStart).padding(top = 64.dp), sideBySide = true)
                } else {
                    SizeOpacity(vm, 104.dp, Modifier.align(sideAlign).padding(bottom = 96.dp))
                }

                @Suppress("UNUSED_VARIABLE") val rev = vm.revision // re-read document state (animation mode etc.) on every change
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    ContextBar(vm, compact = !wide)
                    if (doc.animation.enabled) Timeline(vm)
                    if (!wide) ToolRail(vm, vertical = false, available = areaW - 16.dp)
                }

                val panelMod = if (wide) Modifier.align(if (vm.leftHanded) Alignment.TopStart else Alignment.TopEnd).padding(top = 64.dp).width(380.dp).fillMaxHeight(0.86f)
                else if (short) Modifier.align(if (vm.leftHanded) Alignment.TopStart else Alignment.TopEnd).width(minOf(360.dp, screenW * 0.58f)).fillMaxHeight()
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f)
                AnimatedVisibility(
                    visible = vm.panel != Panel.None && vm.panel !in (if (dockW > 0.dp) vm.docked else emptyList()),
                    enter = if (sidePanels) slideInHorizontally { it / 2 } + fadeIn() else slideInVertically { it } + fadeIn(),
                    exit = if (sidePanels) slideOutHorizontally { it / 2 } + fadeOut() else slideOutVertically { it } + fadeOut(),
                    modifier = panelMod,
                ) {
                    CompositionLocalProvider(LocalDock provides DockCtl(false, if (dockable) ({ vm.dock(vm.panel) }) else null)) {
                        PanelHost(vm, canvasView, share)
                    }
                }
            }
        }
        }
        if (dockW > 0.dp) {
            Column(
                Modifier.align(if (vm.leftHanded) Alignment.CenterStart else Alignment.CenterEnd).width(dockW).fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest).safeDrawingPadding().padding(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                vm.docked.forEach { p ->
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        CompositionLocalProvider(LocalDock provides DockCtl(true, { vm.undock(p) }, up = { vm.moveDocked(p, true) }, down = { vm.moveDocked(p, false) })) {
                            PanelContent(vm, p, canvasView, share) { vm.undock(p) }
                        }
                    }
                }
            }
        }

        vm.referenceImage?.let { ReferenceWindow(vm, it) }

        vm.bankDrag?.let { dr ->
            val dens = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((dr.at.x - with(dens) { 48.dp.toPx() }).roundToInt(), (dr.at.y - with(dens) { 48.dp.toPx() }).roundToInt()) }
                .size(96.dp).shadow(16.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                dr.image?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
            }
        }

        (vm.busy ?: if (doc == null) "Opening…" else null)?.let { msg ->
            Surface(Modifier.align(Alignment.Center), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 8.dp) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(msg)
                }
            }
        }
        // Messages appear under the top rail so they never cover the tool bars they talk about.
        com.silpa.core.design.SilpaSnackbarHost(snack, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 64.dp).widthIn(max = 520.dp))
    }
}

/** Hardware keyboard shortcuts (tablets, Chromebooks). Letters only fire when no panel is open. */
private fun handleShortcut(vm: StudioViewModel, cv: CanvasView?, e: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return false
    val k = e.key; val ctrl = e.isCtrlPressed || e.isMetaPressed
    if (ctrl) when (k) {
        Key.Z -> { if (e.isShiftPressed) vm.redo() else vm.undo(); return true }
        Key.Y -> { vm.redo(); return true }
        Key.C -> { vm.copySelectionToClipboard(); return true }
        Key.V -> { vm.paste(); return true }
        Key.S -> { vm.saveNow(); vm.toast = "Saved"; return true }
        Key.A -> { vm.selectAll(); return true }
        Key.D -> { vm.deselect(); return true }
        Key.I -> { if (e.isShiftPressed) { vm.invertSelection(); return true } }
        Key.J -> { vm.duplicateLayer(vm.doc?.activeIndex ?: return false); return true }
        Key.E -> { vm.mergeDown(vm.doc?.activeIndex ?: return false); return true }
        Key.Zero -> { cv?.fit(); return true }
    }
    if (vm.panel != Panel.None || ctrl) return false
    when (k) {
        Key.B -> vm.selectTool(Tool.Brush); Key.S -> vm.selectTool(Tool.Smudge); Key.E -> vm.selectTool(Tool.Eraser)
        Key.L -> vm.selectTool(Tool.Select); Key.V -> { vm.selectTool(Tool.Transform); vm.beginTransform() }
        Key.G -> vm.selectTool(Tool.Fill); Key.I -> vm.selectTool(Tool.Eyedropper)
        Key.LeftBracket -> vm.updateBrush { it.copy(size = (it.size / 1.15f).coerceAtLeast(0.5f)) }
        Key.RightBracket -> vm.updateBrush { it.copy(size = (it.size * 1.15f).coerceAtMost(1000f)) }
        Key.X -> vm.swapColors()
        Key.Tab, Key.F -> vm.fullscreen = !vm.fullscreen
        Key.Escape -> { if (vm.floating != null) vm.cancelTransform() else vm.deselect() }
        Key.Enter -> { if (vm.floating != null) vm.commitTransform() else if (vm.shapePending) vm.finishShape() else return false }
        Key.N -> vm.addLayer()
        Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine ->
            vm.updateBrush { it.copy(opacity = (listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine).indexOf(k) + 1) / 10f) }
        Key.Zero -> vm.updateBrush { it.copy(opacity = 1f) }
        else -> return false
    }
    return true
}

@Composable
private fun TopRail(vm: StudioViewModel, wide: Boolean, short: Boolean, onBack: () -> Unit, modifier: Modifier) = com.silpa.core.design.CappedFontScale {
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        SkeuoRail {
            SkeuoToolKey(TablerIcons.ArrowLeft, "Back to gallery", false, onBack)
            SkeuoToolKey(TablerIcons.Wand, "Actions", vm.panel == Panel.Actions, { vm.panel = if (vm.panel == Panel.Actions) Panel.None else Panel.Actions })
            if (vm.doc?.book != null) SkeuoToolKey(TablerIcons.Book, "Pages", vm.panel == Panel.Pages, { vm.panel = if (vm.panel == Panel.Pages) Panel.None else Panel.Pages })
            if (short) {
                SkeuoToolKey(TablerIcons.ArrowBackUp, "Undo", false, vm::undo, enabled = vm.canUndo || vm.floating != null)
                SkeuoToolKey(TablerIcons.ArrowForwardUp, "Redo", false, vm::redo, enabled = vm.canRedo)
            }
        }
        SkeuoRail {
            BrushPill(vm)
            if (wide) SkeuoToolKey(TablerIcons.Photo, "Image Bank", vm.panel == Panel.Bank, { vm.panel = if (vm.panel == Panel.Bank) Panel.None else Panel.Bank })
            SkeuoToolKey(TablerIcons.LayersUnion, "Layers", vm.panel == Panel.Layers, { vm.panel = if (vm.panel == Panel.Layers) Panel.None else Panel.Layers })
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Open colors") { vm.panel = if (vm.panel == Panel.Color) Panel.None else Panel.Color }
                    .androidxSemantics("Current color"),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(vm.color)).border(3.dp, com.silpa.core.design.StudioChrome.Label, CircleShape))
            }
            if (wide) SkeuoToolKey(TablerIcons.Maximize, "Full screen", false, { vm.fullscreen = true })
        }
    }
}

private fun Modifier.androidxSemantics(label: String) = this.then(Modifier.semantics { contentDescription = label })

/** Shows which brush is active and opens the library: clearer than an icon that reads as "colors". */
@Composable
private fun BrushPill(vm: StudioViewModel) {
    val b = vm.brush
    val open = vm.panel == Panel.Brushes || vm.panel == Panel.BrushStudio
    Box(
        Modifier.height(48.dp).widthIn(max = 132.dp).clip(RoundedCornerShape(14.dp))
            .background(if (open) com.silpa.core.design.StudioChrome.Selected else com.silpa.core.design.StudioChrome.Key)
            .clickable(onClickLabel = "Open brush library") { vm.panel = if (vm.panel == Panel.Brushes) Panel.None else Panel.Brushes }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column {
            Text(b.name, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(b.set, style = MaterialTheme.typography.labelSmall, color = com.silpa.core.design.StudioChrome.LabelDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ToolRail(vm: StudioViewModel, vertical: Boolean, available: Dp = 1000.dp) = com.silpa.core.design.CappedFontScale {
    // Seven keys must fit even a 320dp phone: shrink spacing first, then keys (never below 40dp).
    val n = Tool.entries.size
    val gap = if (available < 400.dp) 3.dp else 6.dp
    val key = ((available - 12.dp - gap * (n - 1)) / n).coerceIn(40.dp, 48.dp)
    SkeuoRail(vertical = vertical, gap = gap, padding = if (available < 400.dp) 4.dp else 6.dp) {
        Tool.entries.filter { it != Tool.Clone }.forEach { t ->
            SkeuoToolKey(
                icon = t.icon(), label = t.label, selected = vm.tool == t, caption = t.short, size = if (vertical) 48.dp else key,
                onClick = {
                    if (vm.tool == t && t in listOf(Tool.Brush, Tool.Smudge, Tool.Eraser)) vm.panel = if (vm.panel == Panel.Brushes) Panel.None else Panel.Brushes
                    else {
                        if (vm.tool == Tool.Transform && t != Tool.Transform && vm.floating != null) vm.commitTransform()
                        if (vm.shapePending) vm.finishShape()
                        vm.selectTool(t)
                        if (t == Tool.Transform) vm.beginTransform()
                    }
                },
                onLongClick = { if (t in listOf(Tool.Brush, Tool.Smudge, Tool.Eraser)) { vm.tool = t; vm.panel = Panel.BrushStudio } },
            )
        }
    }
}

@Composable
private fun SizeOpacity(vm: StudioViewModel, length: Dp, modifier: Modifier = Modifier, sideBySide: Boolean = false) = com.silpa.core.design.CappedFontScale {
    val b = vm.brush
    val label = com.silpa.core.design.StudioChrome.Label
    val size = @Composable { m: Modifier -> com.silpa.core.design.SilpaFader(sizeToSlider(b.size), { v -> vm.updateBrush { it.copy(size = sliderToSize(v)) }; vm.sizePreviewUntil = System.currentTimeMillis() + 700; vm.invalidateView() }, "Brush size", m) }
    val opacity = @Composable { m: Modifier -> com.silpa.core.design.SilpaFader(b.opacity, { v -> vm.updateBrush { it.copy(opacity = v.coerceIn(0.01f, 1f)) } }, "Brush opacity", m, accent = com.silpa.core.design.StudioChrome.OpacityAccent) }
    SkeuoRail(modifier, vertical = true) {
        if (sideBySide) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("${b.size.roundToInt()}px", style = MaterialTheme.typography.labelSmall, color = label); size(Modifier.height(length)) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("${(b.opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = label); opacity(Modifier.height(length)) }
            }
        } else {
            SkeuoToolKey(TablerIcons.ArrowBackUp, "Undo", false, vm::undo, enabled = vm.canUndo || vm.floating != null)
            SkeuoToolKey(TablerIcons.ArrowForwardUp, "Redo", false, vm::redo, enabled = vm.canRedo)
            Text("${b.size.roundToInt()}px", style = MaterialTheme.typography.labelSmall, color = label)
            size(Modifier.height(length))
            opacity(Modifier.height(length * 0.8f))
            Text("${(b.opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = label)
        }
    }
}

/** Size slider is logarithmic so both 1px pixel work and 1000px washes are reachable. */
fun sizeToSlider(s: Float) = (kotlin.math.ln(s.coerceIn(0.5f, 1000f) / 0.5f) / kotlin.math.ln(2000f)).toFloat()
fun sliderToSize(v: Float) = (0.5f * Math.pow(2000.0, v.toDouble())).toFloat()

@Composable
private fun ContextBar(vm: StudioViewModel, compact: Boolean) {
    val show = vm.tool in listOf(Tool.Select, Tool.Transform, Tool.Fill, Tool.Brush, Tool.Eraser, Tool.Clone) || vm.editingMask
    if (!show) return
    Surface(
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f), shadowElevation = 8.dp,
        modifier = Modifier.widthIn(max = 720.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            val barScroll = rememberScrollState()
            Row(Modifier.edgeFade(barScroll).horizontalScroll(barScroll), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (vm.editingMask) {
                    TextButton({ vm.editingMask = false }) { Text("Done") }
                    Text("Mask: paint hides, erase reveals", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Divider()
                }
                when (vm.tool) {
                    Tool.Clone -> {
                        FilterChip(vm.pickingCloneSource, { vm.pickingCloneSource = !vm.pickingCloneSource }, { Text(if (vm.cloneSource == null) "Tap to set source" else "Change source") })
                        Text(if (vm.pickingCloneSource || vm.cloneSource == null) "Tap the spot to copy from" else "Paint to copy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ vm.selectTool(Tool.Brush) }) { Text("Done") }
                    }
                    Tool.Brush, Tool.Eraser -> if (!vm.shapesOpen && vm.drawMode == DrawMode.Freehand) {
                        FilterChip(false, { vm.shapesOpen = true }, { Text("Lines & shapes") }, leadingIcon = { Icon(TablerIcons.Line, null, Modifier.size(16.dp)) })
                        StrokeAssistChip(vm, compact)
                    } else {
                        IconButton({ vm.selectDrawMode(DrawMode.Freehand); vm.shapesOpen = false }, Modifier.size(40.dp)) { Icon(TablerIcons.X, "Close shapes", Modifier.size(18.dp)) }
                        DrawMode.entries.filter { it != DrawMode.Freehand }.forEach { m ->
                            if (compact) FilterChip(vm.drawMode == m, { vm.selectDrawMode(m) }, { Icon(m.icon(), m.label, Modifier.size(20.dp)) })
                            else FilterChip(vm.drawMode == m, { vm.selectDrawMode(m) }, { Text(m.label) }, leadingIcon = { Icon(m.icon(), null, Modifier.size(16.dp)) })
                        }
                        if (vm.drawMode in listOf(DrawMode.Polygon, DrawMode.Rect, DrawMode.Ellipse)) {
                            Divider(); Text("Fill", style = MaterialTheme.typography.labelLarge); Switch(vm.shapeFill, { vm.shapeFill = it })
                        }
                        if (vm.shapePending) {
                            Divider()
                            if (vm.drawMode == DrawMode.Polygon) TextButton(vm::closePolygon, enabled = vm.shapePoints.size >= 3) { Text("Close") }
                            TextButton(vm::cancelShape) { Text("Cancel") }
                            TextButton(vm::finishShape) { Text("Done") }
                        }
                    }
                    Tool.Select -> {
                        SelectShape.entries.forEach { s -> FilterChip(vm.selectShape == s, { vm.selectShape = s }, { Text(s.label) }) }
                        Divider()
                        SelectOp.entries.forEach { o -> FilterChip(vm.selectOp == o, { vm.selectOp = o }, { Text(o.name) }) }
                        Divider()
                        TextButton(vm::selectAll) { Text("All") }
                        if (!vm.selection.active) TextButton(vm::paste, enabled = StudioClipboard.bitmap != null) { Text("Paste") }
                    }
                    Tool.Transform -> if (vm.activeIsVector) {
                        Text(if (vm.selectedStroke == null) "Vector: tap a line to pick it. Drag moves, pinch scales and turns (all lines when none is picked)" else "Line picked",
                            style = MaterialTheme.typography.labelMedium, modifier = Modifier.widthIn(max = 260.dp))
                        Divider()
                        TextButton(vm::vectorRecolor) { Text("Use colour") }
                        TextButton(vm::vectorRebrush) { Text("Use brush") }
                        TextButton({ vm.vectorWidth(1.25f) }) { Text("Thicker") }
                        TextButton({ vm.vectorWidth(0.8f) }) { Text("Thinner") }
                        TextButton(vm::vectorSmooth) { Text("Smooth") }
                        TextButton(vm::vectorDeleteSelected, enabled = vm.selectedStroke != null) { Text("Delete") }
                        TextButton({ vm.selectedStroke = null }, enabled = vm.selectedStroke != null) { Text("Pick none") }
                    } else {
                        TransformMode.entries.forEach { m -> FilterChip(vm.transformMode == m, { vm.chooseTransformMode(m) }, { Text(m.label) }) }
                        Divider()
                        if (vm.transformMode == TransformMode.Liquify) {
                            com.silpa.engine.LiquifyKind.entries.forEach { k -> FilterChip(vm.liquifyKind == k, { vm.liquifyKind = k }, { Text(k.label) }) }
                            Text("Size", style = MaterialTheme.typography.labelMedium)
                            Slider(vm.liquifySize, { vm.liquifySize = it }, Modifier.width(120.dp), valueRange = 10f..600f, onValueChangeFinished = vm::saveLiquifyPrefs)
                            Text("Strength", style = MaterialTheme.typography.labelMedium)
                            Slider(vm.liquifyStrength, { vm.liquifyStrength = it }, Modifier.width(120.dp), valueRange = 0.05f..1f, onValueChangeFinished = vm::saveLiquifyPrefs)
                            Divider()
                        }
                        TextButton({ vm.flip(true) }) { Text("Flip H") }
                        TextButton({ vm.flip(false) }) { Text("Flip V") }
                        TextButton(vm::rotate90) { Text("Rotate 90°") }
                        TextButton(vm::fitTransformToCanvas) { Text("Fit") }
                        TextButton(vm::resetTransform) { Text("Reset") }
                        TextButton({ vm.cancelTransform(); vm.tool = Tool.Brush }) { Text("Cancel") }
                        TextButton({ vm.commitTransform(); vm.tool = Tool.Brush }) { Text("Done") }
                    }
                    Tool.Fill -> {
                        FillMode.entries.forEach { m -> FilterChip(vm.fillMode == m, { vm.fillMode = m }, { Text(m.label) }) }
                        if (vm.fillMode != FillMode.Flood) {
                            Divider()
                            FilterChip(vm.gradientToTransparent, { vm.gradientToTransparent = !vm.gradientToTransparent }, { Text(if (vm.gradientToTransparent) "Fade to transparent" else "To 2nd colour") },
                                leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(if (vm.gradientToTransparent) Color.Transparent else Color(vm.secondaryColor)).border(1.dp, com.silpa.core.design.SilpaColors.RingOnDarkStrong, CircleShape)) })
                        }
                        Divider()
                        Text("All layers", style = MaterialTheme.typography.labelLarge); Switch(vm.fillAllLayers, { vm.fillAllLayers = it })
                    }
                    else -> Unit
                }
            }
            if (vm.tool == Tool.Select && vm.selection.active) SelectionActions(vm)
            if ((vm.tool == Tool.Brush || vm.tool == Tool.Eraser) && vm.drawMode != DrawMode.Freehand) {
                Text(vm.drawMode.label + " · " + when (vm.drawMode) {
                    DrawMode.Line -> "Drag to draw a straight line"
                    DrawMode.Curve -> if (vm.shapePending) "Now drag to bend it — release to finish" else "Drag to draw a line, then drag again to bend it"
                    DrawMode.Polygon -> if (vm.shapePending) "Tap to add corners · tap the first corner to close" else "Tap to place corners"
                    DrawMode.Rect -> "Drag to draw a rectangle"
                    DrawMode.Ellipse -> "Drag to draw an ellipse"
                    else -> ""
                }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
            }
            if ((vm.tool == Tool.Fill && vm.fillMode == FillMode.Flood) || (vm.tool == Tool.Select && vm.selectShape == SelectShape.Wand)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tolerance ${vm.fillTolerance.roundToInt()}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(110.dp))
                    Slider(vm.fillTolerance, { vm.fillTolerance = it }, valueRange = 0f..255f, modifier = Modifier.widthIn(max = 360.dp))
                }
            }
            if (vm.tool == Tool.Fill && vm.fillMode == FillMode.Flood) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gap closing ${vm.gapClosing.roundToInt()} px", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(110.dp))
                    Slider(vm.gapClosing, { vm.gapClosing = it }, valueRange = 0f..12f, steps = 11, modifier = Modifier.widthIn(max = 360.dp))
                }
            }
            if (vm.tool == Tool.Select && vm.selectShape == SelectShape.Pen) Text("Paint to select with your current brush", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** What you can do with the current selection: its own row, so the actions are visible as soon as something is selected. */
@Composable
private fun SelectionActions(vm: StudioViewModel) {
    var feather by remember { mutableStateOf(false) }
    val sc = rememberScrollState()
    Row(Modifier.edgeFade(sc).horizontalScroll(sc).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Selection", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp, end = 4.dp))
        TextButton(vm::copySelectionToClipboard) { Text("Copy") }
        TextButton(vm::paste, enabled = StudioClipboard.bitmap != null) { Text("Paste") }
        TextButton({ vm.copyToNewLayer(true) }) { Text("Cut → layer") }
        TextButton({ vm.copyToNewLayer(false) }) { Text("Copy → layer") }
        TextButton(vm::saveToBank) { Text("Save to Bank") }
        TextButton(vm::fillSelected) { Text("Fill") }
        TextButton(vm::clearSelected) { Text("Clear") }
        TextButton({ feather = true }) { Text("Feather") }
        TextButton(vm::invertSelection) { Text("Invert") }
        TextButton(vm::deselect) { Text("Deselect") }
    }
    if (feather) {
        var r by remember { mutableStateOf(12f) }
        androidx.compose.material3.AlertDialog({ feather = false }, title = { Text("Feather selection") }, text = {
            Column { Text("Softens the edge by ${r.roundToInt()} px"); Slider(r, { r = it }, valueRange = 1f..150f) }
        }, confirmButton = { TextButton({ feather = false; vm.featherSelection(r) }) { Text("Feather") } }, dismissButton = { TextButton({ feather = false }) { Text("Cancel") } })
    }
}

fun StrokeAssist.icon() = when (this) {
    StrokeAssist.Shape -> TablerIcons.Shape
    StrokeAssist.Curve -> TablerIcons.WaveSine
    StrokeAssist.Arc -> TablerIcons.Circle
    StrokeAssist.Lazy -> TablerIcons.Writing
    StrokeAssist.Smart -> TablerIcons.Wand
}

/** Stroke assist picker: each helper on its own, or Smart (all of them together). */
@Composable
private fun StrokeAssistChip(vm: StudioViewModel, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        val a = vm.strokeAssist
        FilterChip(true, { open = true }, { Text(a.label, maxLines = 1) }, leadingIcon = { Icon(a.icon(), null, Modifier.size(16.dp)) },
            modifier = Modifier.semantics { contentDescription = "Stroke assist: ${a.label}" })
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            Text("Stroke assist", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            StrokeAssist.entries.forEach { m ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Column { Text(m.label); Text(m.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    leadingIcon = { Icon(m.icon(), null, Modifier.size(20.dp)) },
                    trailingIcon = { if (m == a) Icon(TablerIcons.Check, "Selected", Modifier.size(18.dp)) },
                    onClick = { vm.selectStrokeAssist(m) },
                    modifier = Modifier.widthIn(max = 340.dp)
                )
            }
            if (a.lazy) Column(Modifier.padding(horizontal = 16.dp).widthIn(max = 340.dp)) {
                Text("Lazy radius: ${vm.lazyRadiusDp.toInt()} dp", style = MaterialTheme.typography.labelMedium)
                Slider(vm.lazyRadiusDp, vm::setLazyRadius, valueRange = 4f..80f)
            }
            Text("Brush StreamLine (in brush settings) still smooths every mode.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(max = 340.dp))
        }
    }
}

fun DrawMode.icon() = when (this) {
    DrawMode.Freehand -> TablerIcons.Pencil
    DrawMode.Line -> TablerIcons.Minus
    DrawMode.Curve -> TablerIcons.VectorBeizer2
    DrawMode.Polygon -> TablerIcons.Hexagon
    DrawMode.Rect -> TablerIcons.Square
    DrawMode.Ellipse -> TablerIcons.Circle
}

@Composable
private fun Divider() = Box(Modifier.width(1.dp).height(28.dp).background(MaterialTheme.colorScheme.outlineVariant))

@Composable
fun PanelSurface(title: String, onClose: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val dock = LocalDock.current
    Surface(
        shape = RoundedCornerShape(if (dock.docked) 16.dp else 24.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = if (dock.docked) 0.dp else 16.dp, tonalElevation = 2.dp,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions()
                if (dock.docked) {
                    dock.up?.let { IconButton(it) { Icon(TablerIcons.ChevronUp, "Move panel up") } }
                    dock.down?.let { IconButton(it) { Icon(TablerIcons.ChevronDown, "Move panel down") } }
                    dock.toggle?.let { IconButton(it) { Icon(TablerIcons.PinnedOff, "Undock panel") } }
                } else {
                    dock.toggle?.let { IconButton(it) { Icon(TablerIcons.Pin, "Dock panel to the side") } }
                    TextButton(onClose) { Text("Done") }
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

/** Whether the panel being shown sits in the side dock, and how to dock/undock/reorder it. */
class DockCtl(val docked: Boolean, val toggle: (() -> Unit)?, val up: (() -> Unit)? = null, val down: (() -> Unit)? = null)
val LocalDock = androidx.compose.runtime.staticCompositionLocalOf { DockCtl(false, null) }

@Composable
private fun PanelHost(vm: StudioViewModel, canvasView: CanvasView?, share: (java.io.File, String) -> Unit) =
    PanelContent(vm, vm.panel, canvasView, share) { vm.panel = Panel.None }

@Composable
private fun PanelContent(vm: StudioViewModel, which: Panel, canvasView: CanvasView?, share: (java.io.File, String) -> Unit, close: () -> Unit) {
    when (which) {
        Panel.Brushes -> BrushesPanel(vm, close)
        Panel.BrushStudio -> BrushStudioPanel(vm, close)
        Panel.Color -> ColorPanel(vm, close)
        Panel.Layers -> LayersPanel(vm, close)
        Panel.Actions -> ActionsPanel(vm, canvasView, share, close)
        Panel.Bank -> StudioBankPanel(vm, close)
        Panel.Pages -> PagesPanel(vm, share, close)
        Panel.None -> Box(Modifier.heightIn(min = 1.dp))
    }
}

package com.silpa.feature.studio

import com.silpa.core.design.edgeFade
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.silpa.engine.Adjust
import com.silpa.engine.AdjustSpec
import com.silpa.engine.FilterKind
import com.silpa.engine.Layer
import com.silpa.engine.SilpaBlend
import compose.icons.TablerIcons
import compose.icons.tablericons.Adjustments
import compose.icons.tablericons.ChevronDown
import compose.icons.tablericons.ChevronRight
import compose.icons.tablericons.Eye
import compose.icons.tablericons.EyeOff
import compose.icons.tablericons.Folder
import compose.icons.tablericons.GripVertical
import compose.icons.tablericons.Lock
import compose.icons.tablericons.Photo
import compose.icons.tablericons.Plus
import compose.icons.tablericons.Typography
import compose.icons.tablericons.VectorBeizer2
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayersPanel(vm: StudioViewModel, close: () -> Unit) {
    val doc = vm.doc ?: return
    val anim = doc.animation.enabled
    @Suppress("UNUSED_VARIABLE") val rev = vm.revision
    var expanded by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var editingText by remember { mutableStateOf<Int?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var pickAdjust by remember { mutableStateOf(false) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var rowH by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current.density
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::importImageLayer) }

    // Top layer first; children of collapsed folders are hidden.
    val rows = doc.layers.indices.reversed().filter { i ->
        val l = doc.layers[i]
        val h = doc.groupHeader(l)
        h < 0 || !doc.layers[h].collapsed
    }

    PanelSurface(if (anim) "Frames" else "Layers", close, actions = {
        IconButton({ pick.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(TablerIcons.Photo, "Insert photo as layer") }
        Box {
            IconButton({ addMenu = true }) { Icon(TablerIcons.Plus, "Add") }
            DropdownMenu(addMenu, { addMenu = false }) {
                DropdownMenuItem({ Text(if (anim) "New frame" else "New layer") }, { addMenu = false; vm.addLayer() })
                if (!anim) DropdownMenuItem({ Text("New vector layer") }, { addMenu = false; vm.addVectorLayer() })
                if (!anim) {
                    DropdownMenuItem({ Text("New folder (with current layer)") }, { addMenu = false; vm.addFolder() })
                    DropdownMenuItem({ Text("Adjustment layer…") }, { addMenu = false; pickAdjust = true })
                }
                DropdownMenuItem({ Text("Paste") }, { addMenu = false; vm.paste() }, enabled = StudioClipboard.bitmap != null)
            }
        }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rows, key = { doc.layers[it].id }) { i ->
                val l = doc.layers[i]
                val active = i == doc.activeIndex
                val dragging = dragId == l.id
                val inFolder = l.groupId != null
                Column(
                    Modifier.fillMaxWidth().padding(start = if (inFolder) 18.dp else 0.dp)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragY else 0f; shadowElevation = if (dragging) 16f else 0f }
                        .onSizeChanged { if (!dragging) rowH = it.height.toFloat() + 6 * density }
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Select ${l.name}") { if (active) expanded = if (expanded == l.id) null else l.id else { vm.selectLayer(i); vm.editingMask = false } },
                ) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(TablerIcons.GripVertical, "Drag to reorder ${l.name}", Modifier.size(26.dp).pointerInput(l.id, i) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragId = l.id; dragY = 0f; expanded = null },
                                onDragEnd = {
                                    val steps = kotlin.math.round(dragY / rowH).toInt()
                                    val to = (i - steps).coerceIn(0, doc.layers.lastIndex)
                                    dragId = null; dragY = 0f
                                    if (to != i) vm.moveLayer(i, to)
                                },
                                onDragCancel = { dragId = null; dragY = 0f },
                            ) { c, d -> c.consume(); dragY += d.y }
                        }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        LayerThumb(vm, l)
                        l.mask?.let { m ->
                            Spacer(Modifier.width(6.dp))
                            val editing = vm.editingMask && active
                            val mt = remember(m.id, vm.layerVersions[m.id]) { vm.layerThumb(m, 96).asImageBitmap() }
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(Color.White)
                                .border(if (editing) 3.dp else 1.dp, if (editing) MaterialTheme.colorScheme.primary else com.silpa.core.design.SilpaColors.PaperEdgeStrong, RoundedCornerShape(6.dp))
                                .clickable(onClickLabel = if (editing) "Stop editing mask" else "Edit mask") { vm.selectLayer(i); vm.editingMask = !editing }
                                .semantics { contentDescription = "Mask of ${l.name}" }) { Image(mt, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (anim && l.isRaster) "Frame ${doc.layers.take(i + 1).count { it.isRaster }} · ${l.name}" else l.name,
                                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            Text(subtitle(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (l.isGroup) IconButton({ vm.toggleCollapsed(i) }) { Icon(if (l.collapsed) TablerIcons.ChevronRight else TablerIcons.ChevronDown, if (l.collapsed) "Expand folder" else "Collapse folder") }
                        if (l.locked) Icon(TablerIcons.Lock, "Locked", Modifier.size(18.dp))
                        IconButton({ vm.setLayerProps(i, l.props.copy(visible = !l.visible)) }) { Icon(if (l.visible) TablerIcons.Eye else TablerIcons.EyeOff, if (l.visible) "Hide ${l.name}" else "Show ${l.name}") }
                    }
                    if (expanded == l.id && active) LayerOptions(vm, i, l, onRename = { renaming = i }, onEditText = { editingText = i })
                }
            }
            item {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(doc.paperColor)).clickable(onClickLabel = "Set paper to current colour") { vm.setPaper(vm.color, true) })
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Paper", style = MaterialTheme.typography.labelLarge)
                        Text("Tap swatch to use current colour", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ vm.setPaper(null, !doc.paperVisible) }) { Icon(if (doc.paperVisible) TablerIcons.Eye else TablerIcons.EyeOff, "Toggle paper / transparent background") }
                }
            }
            item { TextButton(vm::flatten, Modifier.fillMaxWidth()) { Text("Flatten all layers") } }
        }
    }
    renaming?.let { i ->
        var name by remember { mutableStateOf(doc.layers[i].name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.setLayerProps(i, doc.layers[i].props.copy(name = name.ifBlank { "Layer" })); renaming = null }) { Text("Rename") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } })
    }
    editingText?.let { i -> TextDialog(vm, editIndex = i) { editingText = null } }
    if (pickAdjust) AlertDialog(onDismissRequest = { pickAdjust = false }, title = { Text("Adjustment layer") }, text = {
        Column {
            Text("Changes everything below it without touching the pixels. Edit or hide it any time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Adjust.layerKinds.forEach { k -> FilterChip(false, { pickAdjust = false; vm.addAdjustmentLayer(k) }, { Text(k.label) }) } }
        }
    }, confirmButton = { TextButton({ pickAdjust = false }) { Text("Cancel") } })
}

private fun subtitle(l: Layer) = when {
    l.isGroup -> "Folder · ${(l.opacity * 100).roundToInt()}%" + if (l.blend != SilpaBlend.Normal) " · ${l.blend.label}" else ""
    l.isAdjustment -> "Adjustment · ${(l.opacity * 100).roundToInt()}%"
    else -> buildString {
        append(l.blend.label); append(" · "); append((l.opacity * 100).roundToInt()); append('%')
        if (l.text != null) append(" · text"); if (l.isVector) append(" · vector ${l.vector!!.size}"); if (l.clipping) append(" · clipped"); if (l.alphaLock) append(" · α-lock")
        if (l.reference) append(" · reference"); if (l.locked) append(" · locked")
    }
}

@Composable
private fun LayerThumb(vm: StudioViewModel, l: Layer) {
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(if (l.isRaster) Color.White else MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        when {
            l.isGroup -> Icon(TablerIcons.Folder, null, Modifier.size(28.dp))
            l.isAdjustment -> Icon(TablerIcons.Adjustments, null, Modifier.size(28.dp))
            else -> {
                val thumb = remember(l.id, vm.layerVersions[l.id], vm.doc?.width) { vm.layerThumb(l, 120).asImageBitmap() }
                Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (l.isVector) Icon(TablerIcons.VectorBeizer2, "Vector layer", Modifier.align(Alignment.BottomEnd).size(16.dp).background(com.silpa.core.design.SilpaColors.CobaltBadge, RoundedCornerShape(4.dp)).padding(1.dp), tint = Color.White)
                if (l.text != null) Icon(TablerIcons.Typography, "Text layer", Modifier.align(Alignment.BottomEnd).size(16.dp).background(com.silpa.core.design.SilpaColors.CobaltBadge, RoundedCornerShape(4.dp)).padding(1.dp), tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayerOptions(vm: StudioViewModel, i: Int, l: Layer, onRename: () -> Unit, onEditText: () -> Unit) {
    val doc = vm.doc ?: return
    Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
        var startOpacity by remember(l.id) { mutableStateOf<Float?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Opacity", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(96.dp))
            Slider(l.opacity, { v -> if (startOpacity == null) startOpacity = l.opacity; l.opacity = v; vm.compositor.invalidateAll(); vm.invalidateView(); vm.touch() },
                onValueChangeFinished = { startOpacity?.let { s0 -> val v = l.opacity; l.opacity = s0; vm.setLayerProps(i, l.props.copy(opacity = v)) }; startOpacity = null }, modifier = Modifier.weight(1f))
            Text("${(l.opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(44.dp))
        }
        if (l.isAdjustment) l.adjust?.let { spec -> AdjustEditor(vm, i, spec) }
        if (!l.isAdjustment) {
            Text("Blend mode", style = MaterialTheme.typography.labelMedium)
            val rowScroll = rememberScrollState()
            Row(Modifier.edgeFade(rowScroll).horizontalScroll(rowScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SilpaBlend.entries.forEach { m -> FilterChip(l.blend == m, { vm.setLayerProps(i, l.props.copy(blend = m)) }, { Text(m.label) }) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (l.isRaster) {
                FilterChip(l.alphaLock, { vm.setLayerProps(i, l.props.copy(alphaLock = !l.alphaLock)) }, { Text("Alpha lock") })
                FilterChip(l.reference, { vm.setLayerProps(i, l.props.copy(reference = !l.reference)) }, { Text("Reference") })
                FilterChip(l.locked, { vm.setLayerProps(i, l.props.copy(locked = !l.locked)) }, { Text("Lock") })
            }
            if (!l.isGroup) FilterChip(l.clipping, { vm.setLayerProps(i, l.props.copy(clipping = !l.clipping)) }, { Text("Clipping mask") })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onRename) { Text("Rename") }
            TextButton({ vm.duplicateLayer(i) }) { Text("Duplicate") }
            if (l.isGroup) {
                TextButton({ vm.flattenFolder(i) }) { Text("Flatten folder") }
                TextButton({ vm.ungroup(i) }) { Text("Ungroup") }
            } else {
                TextButton({ vm.mergeDown(i) }, enabled = i > 0 && doc.layers[i - 1].isRaster) { Text("Merge down") }
                if (l.groupId != null) TextButton({ vm.removeFromFolder(i) }) { Text("Take out of folder") }
                else if (i > 0 && !doc.layers[i - 1].isGroup && doc.layers[i - 1].groupId == null) TextButton({ vm.groupWithBelow(i) }) { Text("Group with below") }
            }
            TextButton({ vm.moveLayer(i, i + 1) }, enabled = i < doc.layers.lastIndex) { Text("Move up") }
            TextButton({ vm.moveLayer(i, i - 1) }, enabled = i > 0) { Text("Move down") }
            if (l.isRaster) {
                if (l.text != null) { TextButton(onEditText) { Text("Edit text") }; TextButton({ vm.rasterizeText(i) }) { Text("Rasterize") } }
                if (l.isVector) TextButton({ vm.rasterizeVector(i) }) { Text("Rasterize vector") }
                TextButton({ vm.selectLayerContents(i); vm.tool = Tool.Select }) { Text("Select") }
                TextButton({ vm.copySelectionToClipboard() }) { Text("Copy") }
                TextButton({ vm.fillLayer(i) }) { Text("Fill") }
                TextButton({ vm.clearLayer(i) }) { Text("Clear") }
            }
            if (l.mask == null) TextButton({ vm.addMask(i) }) { Text("Add mask") }
            else {
                TextButton({ vm.editingMask = !vm.editingMask }) { Text(if (vm.editingMask) "Stop editing mask" else "Edit mask") }
                TextButton({ vm.invertMask(i) }) { Text("Invert mask") }
                if (l.isRaster) TextButton({ vm.applyMask(i) }) { Text("Apply mask") }
                TextButton({ vm.deleteMask(i) }) { Text("Delete mask") }
            }
            TextButton({ vm.deleteLayer(i) }) { Text(if (l.isGroup) "Delete folder" else "Delete", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun AdjustEditor(vm: StudioViewModel, i: Int, spec: AdjustSpec) {
    var start by remember(i) { mutableStateOf<AdjustSpec?>(null) }
    spec.kind.params.forEachIndexed { pi, (name, range) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp))
            Slider(spec.values.getOrElse(pi) { range.start }.coerceIn(range.start, range.endInclusive), { v ->
                if (start == null) start = spec
                vm.previewAdjust(i, spec.copy(values = spec.values.toMutableList().also { it[pi] = v }))
            }, valueRange = range, onValueChangeFinished = { start?.let { s0 -> vm.commitAdjust(i, s0, vm.doc!!.layers[i].adjust!!) }; start = null }, modifier = Modifier.weight(1f))
            Text(spec.values.getOrElse(pi) { 0f }.let { if (range.endInclusive <= 3f) "%.2f".format(it) else it.roundToInt().toString() }, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(44.dp))
        }
    }
    if (spec.kind == FilterKind.GradientMap) TextButton({ vm.commitAdjust(i, spec, spec.copy(c1 = vm.secondaryColor, c2 = vm.color)) }) { Text("Use my main & second colours") }
}

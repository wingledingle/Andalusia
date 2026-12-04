package com.silpa.feature.studio

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import compose.icons.TablerIcons
import compose.icons.tablericons.ChevronDown
import compose.icons.tablericons.ChevronUp
import compose.icons.tablericons.Trash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Page strip for comic books: open, reorder, add and delete pages, and export the whole book. */
@Composable
fun PagesPanel(vm: StudioViewModel, share: (java.io.File, String) -> Unit, close: () -> Unit) {
    val pages = vm.bookPages
    PanelSurface("${vm.doc?.bookName?.ifBlank { "Comic" } ?: "Comic"} · ${pages.size} pages", close) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
                    val current = p.id == vm.currentProjectId
                    val thumb by produceState<ImageBitmap?>(null, p.id, p.modified) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(p.thumb.path)?.asImageBitmap() } }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(onClickLabel = "Open page ${i + 1}") { vm.openPage(p.id) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(56.dp, 76.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).border(1.dp, com.silpa.core.design.SilpaColors.PaperEdge, RoundedCornerShape(4.dp))) {
                            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Page ${i + 1}", style = MaterialTheme.typography.titleSmall)
                            Text(if (current) "Open now" else "Tap to open", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton({ vm.movePage(p.id, -1) }, enabled = i > 0) { Icon(TablerIcons.ChevronUp, "Move page ${i + 1} earlier") }
                        IconButton({ vm.movePage(p.id, 1) }, enabled = i < pages.lastIndex) { Icon(TablerIcons.ChevronDown, "Move page ${i + 1} later") }
                        IconButton({ vm.deletePage(p.id) }, enabled = pages.size > 1) { Icon(TablerIcons.Trash, "Delete page ${i + 1}") }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(vm::addPage) { Text("Add page") }
                TextButton({ vm.exportBook(false, share) }) { Text("Export PDF") }
                TextButton({ vm.exportBook(true, share) }) { Text("Export CBZ") }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

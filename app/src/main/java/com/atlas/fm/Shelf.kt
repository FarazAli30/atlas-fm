@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.atlas.fm
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.roundToInt

@Composable fun Shelf(vm: VM) {
    if (!vm.shelfOn && vm.shelf.isEmpty()) return
    var off by remember { mutableStateOf(Offset(40f, 500f)) }; var open by remember { mutableStateOf(true) }; var hi by remember { mutableStateOf(false) }
    Surface(Modifier.offset { IntOffset(off.x.roundToInt(), off.y.roundToInt()) }.width(230.dp).dragAndDropTarget({ true }, object : DragAndDropTarget {
        override fun onEntered(event: DragAndDropEvent) { hi = true }
        override fun onExited(event: DragAndDropEvent) { hi = false }
        override fun onEnded(event: DragAndDropEvent) { hi = false }
        override fun onDrop(event: DragAndDropEvent): Boolean {
            hi = false
            val cd = event.toAndroidDragEvent().clipData ?: return false
            val t = if (cd.itemCount > 0) cd.getItemAt(0).text?.toString() ?: "" else ""
            if (!t.startsWith("atlas:")) return false
            val known = vm.all()
            vm.park(t.removePrefix("atlas:").lines().filter { it.isNotEmpty() }.map { p -> known.firstOrNull { it.path == p } ?: if (RP.isRem(p)) Item(p, p.substringAfterLast('/'), false, 0, 0) else Fs.item(File(p)) })
            return true
        }
    }), shape = RoundedCornerShape(16.dp), tonalElevation = if (hi) 16.dp else 8.dp, shadowElevation = 10.dp, color = if (hi) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(8.dp)) {
            Row(Modifier.fillMaxWidth().pointerInput(Unit) { detectDragGestures { c, d -> c.consume(); off += d } }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Inbox, null, Modifier.padding(4.dp))
                Text("Drop zone (${vm.shelf.size})", Modifier.weight(1f), fontSize = 13.sp)
                IconButton({ open = !open }, Modifier.size(32.dp)) { Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
                IconButton({ vm.shelfOn = false; vm.shelf.clear() }, Modifier.size(32.dp)) { Icon(Icons.Default.Close, null) }
            }
            if (open) {
                if (vm.shelf.isEmpty()) Text("Drag files here, or park a selection, then browse elsewhere and drop them.", fontSize = 11.sp, modifier = Modifier.padding(4.dp))
                LazyColumn(Modifier.heightIn(max = 160.dp)) {
                    items(vm.shelf.toList(), key = { it.path }) { i -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(i.name, Modifier.weight(1f).padding(start = 4.dp), fontSize = 12.sp, maxLines = 1, overflow = Ell)
                        IconButton({ vm.shelf.remove(i) }, Modifier.size(28.dp)) { Icon(Icons.Default.Close, null, Modifier.size(14.dp)) }
                    } }
                }
                if (vm.shelf.isNotEmpty()) Row {
                    TextButton({ vm.shelfDrop(true) }, contentPadding = PaddingValues(6.dp)) { Text("Move here", fontSize = 12.sp) }
                    TextButton({ vm.shelfDrop(false) }, contentPadding = PaddingValues(6.dp)) { Text("Copy here", fontSize = 12.sp) }
                    TextButton({ vm.shelf.clear() }, contentPadding = PaddingValues(6.dp)) { Text("Clear", fontSize = 12.sp) }
                }
            }
        }
    }
}

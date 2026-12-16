@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.foundation.*
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun Context.act(): Activity? { var c = this; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }

fun Modifier.dragItems(vm: VM, i: Item, c: Context): Modifier = dragAndDropSource {
    detectDragGesturesAfterLongPress(onDragStart = {
        val t = vm.tab
        if (i.path !in t.sel) t.sel.add(i.path)
        val l = vm.selected()
        val cd = ClipData.newPlainText("atlas", "atlas:" + l.joinToString("\n") { it.path })
        @Suppress("DEPRECATION")
        l.filter { !it.rem && !it.arc && !it.dir && !it.path.startsWith("vlt://") }.forEach { runCatching { cd.addItem(ClipData.Item(Fs.uri(c, it.file))) } }
        startTransfer(DragAndDropTransferData(cd, null, View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ))
    }, onDrag = { _, _ -> }, onDragEnd = {}, onDragCancel = {})
}

fun Modifier.dropTo(vm: VM, ctx: Context, hi: ((Boolean) -> Unit)? = null, dest: () -> String?): Modifier = dragAndDropTarget(
    shouldStartDragAndDrop = { true },
    target = object : DragAndDropTarget {
        override fun onEntered(event: DragAndDropEvent) { hi?.invoke(true) }
        override fun onExited(event: DragAndDropEvent) { hi?.invoke(false) }
        override fun onEnded(event: DragAndDropEvent) { hi?.invoke(false) }
        override fun onDrop(event: DragAndDropEvent): Boolean {
            hi?.invoke(false)
            val d = dest() ?: return false
            if (d.contains("!/")) return false
            val ev = event.toAndroidDragEvent(); val cd = ev.clipData ?: return false
            val first = if (cd.itemCount > 0) cd.getItemAt(0).text?.toString() ?: "" else ""
            if (first.startsWith("atlas:")) { vm.drop(first.removePrefix("atlas:").lines().filter { it.isNotEmpty() }, d); return true }
            val uris = (0 until cd.itemCount).mapNotNull { cd.getItemAt(it).uri }
            if (uris.isEmpty()) return false
            ctx.act()?.let { runCatching { ActivityCompat.requestDragAndDropPermissions(it, ev) } }
            vm.importUris(uris, d); return true
        }
    })

@Composable fun Ico(vm: VM, i: Item, s: Dp) {
    val c = LocalContext.current
    Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.22f)).background(MaterialTheme.colorScheme.surfaceContainer), Alignment.Center) {
        val pk = if (!i.rem && !i.arc && Exts.on("icons")) IconExt.pack.let { IconExt.iconFor(i) } else null
        val (v, col) = ico(i)
        when {
            !i.arc && !i.rem && (i.ext in IMG || i.ext in VID) -> AsyncImage(i.file, null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            !i.arc && !i.rem && !i.dir && i.ext in Thumb.EXT && Exts.on("thumbs") -> SubcomposeAsyncImage(ThumbReq(i.file), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop,
                error = { Icon(v, null, Modifier.fillMaxSize(0.8f), col) })
            pk != null -> AsyncImage(pk, null, Modifier.fillMaxSize(0.8f))
            else -> Icon(v, null, Modifier.fillMaxSize(0.8f), col)
        }
        vm.tags[i.path]?.let { Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(TC[it.coerceIn(0, TC.lastIndex)], CircleShape)) }
    }
}

@Composable fun Cell(vm: VM, t: Tb, i: Item) {
    val s = i.path in t.sel; val c = LocalContext.current; var hi by remember { mutableStateOf(false) }; val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(3.dp).clip(RoundedCornerShape(14.dp))
        .background(if (s) cs.primary else if (hi) cs.primaryContainer else Color.Transparent)
        .then(if (i.dir) Modifier.dropTo(vm, c, { hi = it }) { i.path } else Modifier)
        .then(if (i.arc) Modifier else Modifier.dragItems(vm, i, c))
        .clickable { vm.tap(i, c) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(vm, i, 76.dp)
        Text(i.name, Modifier.padding(top = 6.dp), maxLines = 2, overflow = Ell, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, color = if (s) cs.onPrimary else cs.onSurface)
    }
}

@Composable fun Rw(vm: VM, i: Item, s: Boolean, det: Boolean, pad: Int = 0, lead: @Composable () -> Unit = {}, click: () -> Unit) {
    val c = LocalContext.current; var hi by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp).clip(RoundedCornerShape(12.dp)).background(if (s || hi) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .then(if (i.dir) Modifier.dropTo(vm, c, { hi = it }) { i.path } else Modifier)
        .then(if (i.arc) Modifier else Modifier.dragItems(vm, i, c))
        .clickable(onClick = click).padding(start = (8 + pad * 16).dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        lead(); Ico(vm, i, 40.dp); Spacer(Modifier.width(12.dp))
        if (det) {
            Text(i.name, Modifier.weight(1f), maxLines = 1, overflow = Ell)
            Text(if (i.dir) "" else Fs.fmt(i.size), Modifier.width(64.dp), fontSize = 12.sp)
            Text(Fs.date(i.mod), Modifier.width(96.dp), fontSize = 12.sp)
        } else Column(Modifier.weight(1f)) {
            Text(i.name, maxLines = 1, overflow = Ell)
            Text(listOf(if (i.dir) "" else Fs.fmt(i.size), Fs.date(i.mod), if (vm.tab.results != null) i.path.substringBeforeLast('/').removePrefix(vm.root) else "").filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, maxLines = 1, overflow = Ell, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable fun Hd(vm: VM, n: String, s: Srt, m: Modifier) {
    Text(n + if (vm.sort == s) (if (vm.asc) " ▲" else " ▼") else "", m.clickable { vm.setSort(s, if (vm.sort == s) !vm.asc else true) }.padding(vertical = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (vm.sort == s) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable fun Peek(vm: VM, i: Item) {
    val c = LocalContext.current
    val txt by produceState("", i) { value = if (!i.dir && !i.rem && !i.arc && i.ext in TXT) withContext(Dispatchers.IO) { runCatching { i.file.bufferedReader().use { r -> val b = CharArray(240); String(b, 0, r.read(b).coerceAtLeast(0)) } }.getOrDefault("") } else "" }
    Row(Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { if (i.dir) vm.go(i.path) else vm.tap(i, c) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(vm, i, 56.dp)
        Column(Modifier.padding(start = 10.dp)) {
            Text(i.name, maxLines = 1, overflow = Ell)
            Text(i.path.substringBeforeLast('/'), fontSize = 11.sp, maxLines = 1, overflow = Ell, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (txt.isNotEmpty()) Text(txt.replace('\n', ' '), fontSize = 11.sp, maxLines = 2, overflow = Ell)
            else if (!i.dir) Text(Fs.fmt(i.size) + " · " + Fs.date(i.mod), fontSize = 11.sp)
        }
    }
}

@Composable fun FileView(vm: VM, t: Tb) {
    val c = LocalContext.current; val l = t.results ?: t.items
    if (t.view == V.Miller && t.results == null) { Miller(vm, t); return }
    if (l.isEmpty() && !(t.view == V.Tree && t.results == null)) { Box(Modifier.fillMaxSize(), Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!t.loading) Icon(Icons.Default.FolderOpen, null, Modifier.size(56.dp), MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f))
            Text(if (t.loading) "Loading…" else "This folder is empty", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) } }; return }
    when {
        t.view == V.Tree && t.results == null -> LazyColumn(Modifier.fillMaxSize()) {
            items(t.tree, key = { it.first.path }) { (i, d) ->
                Rw(vm, i, i.path in t.sel, false, d, lead = {
                    if (i.dir) Icon(if (i.path in t.exp) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight, null, Modifier.size(24.dp).clickable { vm.toggleExp(t, i) })
                    else Spacer(Modifier.width(24.dp))
                }, click = { if (t.sel.isNotEmpty()) vm.hold(i) else if (i.dir) vm.toggleExp(t, i) else vm.tap(i, c) })
            }
        }
        t.view == V.Grid || t.view == V.Tree || t.view == V.Miller -> LazyVerticalGrid(GridCells.Adaptive(92.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(6.dp)) {
            items(l, key = { it.path }) { Cell(vm, t, it) }
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            if (t.view == V.Details) stickyHeader {
                Surface(color = MaterialTheme.colorScheme.background) { Row(Modifier.fillMaxWidth().padding(start = 66.dp, end = 12.dp)) { Hd(vm, "Name", Srt.Name, Modifier.weight(1f)); Hd(vm, "Size", Srt.Size, Modifier.width(64.dp)); Hd(vm, "Modified", Srt.Date, Modifier.width(96.dp)) } }
            }
            items(l, key = { it.path }) { i -> Rw(vm, i, i.path in t.sel, t.view == V.Details, click = { vm.tap(i, c) }) }
        }
    }
}

@Composable fun Miller(vm: VM, t: Tb) {
    val c = LocalContext.current; val ls = rememberLazyListState()
    LaunchedEffect(t.cols.size, t.path) { ls.scrollToItem((t.cols.size - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxSize(), ls) {
        itemsIndexed(t.cols) { n, (_, l) ->
            Row {
                LazyColumn(Modifier.width(220.dp).fillMaxHeight()) {
                    items(l, key = { it.path }) { i -> Rw(vm, i, i.path in t.sel || i.path == t.cols.getOrNull(n + 1)?.first, false, click = { vm.tap(i, c) }) }
                }
                VerticalDivider()
            }
        }
    }
}

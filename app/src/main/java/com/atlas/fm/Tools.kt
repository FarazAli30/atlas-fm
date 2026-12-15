@file:OptIn(ExperimentalMaterial3Api::class)
package com.atlas.fm
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable fun Tools(vm: VM, mode: String, close: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            when (mode) { "treemap" -> Treemap(vm, close); "junk" -> Junk(vm, close); else -> Clean(vm, mode == "dupes", close) }
        }
    }
}

private class TI(val name: String, val size: Long, val dir: Boolean, val path: String)
private class TR(val t: TI, val x: Float, val y: Float, val w: Float, val h: Float)

private fun layout(v: List<TI>, x0: Float, y0: Float, w0: Float, h0: Float): List<TR> {
    val out = mutableListOf<TR>(); var x = x0; var y = y0; var w = w0; var h = h0
    val tot = v.sumOf { it.size.toDouble() }; if (tot <= 0) return out
    var rest = v.map { it to it.size * (w * h) / tot }
    while (rest.isNotEmpty() && w > 1f && h > 1f) {
        val side = min(w, h).toDouble()
        fun worst(r: List<Pair<TI, Double>>): Double { val s = r.sumOf { it.second }; return max(side * side * r.maxOf { it.second } / (s * s), s * s / (side * side * r.minOf { it.second })) }
        val row = mutableListOf(rest[0]); var i = 1
        while (i < rest.size && worst(row + rest[i]) <= worst(row)) { row.add(rest[i]); i++ }
        val s = row.sumOf { it.second }
        if (w >= h) { val cw = (s / h).toFloat(); var yy = y; row.forEach { (t, a) -> val ch = (a / cw).toFloat(); out.add(TR(t, x, yy, cw, ch)); yy += ch }; x += cw; w -= cw }
        else { val rh = (s / w).toFloat(); var xx = x; row.forEach { (t, a) -> val cw = (a / rh).toFloat(); out.add(TR(t, xx, y, cw, rh)); xx += cw }; y += rh; h -= rh }
        rest = rest.drop(row.size)
    }
    return out
}

@Composable fun ColumnScope.Treemap(vm: VM, close: () -> Unit) {
    var path by remember { mutableStateOf(vm.root) }; val c = androidx.compose.ui.platform.LocalContext.current
    val data by produceState<List<TI>?>(null, path) {
        value = null
        value = withContext(Dispatchers.IO) {
            Native.lines(Native.sf("") { Native.treemap(path) }).mapNotNull { l -> val p = l.split('\t'); if (p.size < 3) null else TI(File(p[2]).name, p[0].toLongOrNull() ?: 0, p[1] == "1", p[2]) }.take(70)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ if (path != vm.root && File(path).parent != null) path = File(path).parent!! else close() }) { Icon(Icons.Default.ArrowBack, null) }
        Column(Modifier.weight(1f)) { Text("Disk space treemap", style = MaterialTheme.typography.titleMedium); Text(path.removePrefix(vm.root).ifEmpty { "/" }, fontSize = 11.sp, maxLines = 1, overflow = Ell) }
        TextButton({ vm.go(path); close() }) { Text("Open") }
    }
    val d = data
    if (d == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    if (d.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty") }; return }
    Text("Total " + Fs.fmt(d.sumOf { it.size }) + " · tap a folder to drill down", Modifier.padding(horizontal = 12.dp), fontSize = 12.sp)
    BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
        val dn = LocalDensity.current; val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val rs = remember(d, w, h) { layout(d, 0f, 0f, w, h) }
        rs.forEach { r ->
            val hue = (r.t.name.hashCode().let { if (it < 0) -it else it } % 360).toFloat()
            val col = if (r.t.dir) Color.hsv(hue, .45f, .75f) else Color.hsv(hue, .25f, .55f)
            with(dn) {
                Box(Modifier.offset { IntOffset(r.x.roundToInt(), r.y.roundToInt()) }.size((r.w - 2f).coerceAtLeast(1f).toDp(), (r.h - 2f).coerceAtLeast(1f).toDp()).background(col)
                    .clickable { if (r.t.dir) path = r.t.path else vm.quick(Fs.item(File(r.t.path))).also { close() } }.padding(3.dp)) {
                    if (r.w > 70f && r.h > 34f) Column { Text(r.t.name, fontSize = 11.sp, maxLines = 1, overflow = Ell, color = Color.Black); Text(Fs.fmt(r.t.size), fontSize = 10.sp, color = Color.Black.copy(alpha = .7f)) }
                }
            }
        }
    }
}

@Composable fun ColumnScope.Junk(vm: VM, close: () -> Unit) {
    class Row0(val cat: String, val size: Long, val path: String)
    var rows by remember { mutableStateOf<List<Row0>?>(null) }; val on = remember { mutableStateListOf("Cache", "Thumbnails", "Temp files", "Empty folders", "Logs") }
    var confirm by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }; var tick by remember { mutableIntStateOf(0) }
    val sc = rememberCoroutineScope()
    LaunchedEffect(tick) { rows = null; rows = withContext(Dispatchers.IO) { Native.lines(Native.sf("") { Native.junk(vm.root) }).mapNotNull { l -> val p = l.split('\t'); if (p.size < 3) null else Row0(p[0], p[1].toLongOrNull() ?: 0, p[2]) } } }
    Row(verticalAlignment = Alignment.CenterVertically) { IconButton(close) { Icon(Icons.Default.ArrowBack, null) }; Text("Junk & clutter cleanup", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium) }
    val r = rows
    if (r == null || busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(if (busy) "Cleaning…" else "Scanning…", Modifier.padding(12.dp)); return }
    val groups = r.groupBy { it.cat }
    if (groups.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Nothing to clean 🎉") }; return }
    val sel = r.filter { it.cat in on && !vm.blocked().any { b -> it.path.startsWith(b) } }
    LazyColumn(Modifier.weight(1f)) {
        items(groups.entries.sortedByDescending { e -> e.value.sumOf { it.size } }.toList()) { (cat, l) ->
            Row(Modifier.fillMaxWidth().clickable { if (!on.remove(cat)) on.add(cat) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(cat in on, null)
                Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(cat); Text("${l.size} items · " + when (cat) { "APK installers" -> "installers you may still want"; "Trash" -> "Atlas trash & system trash"; "Empty folders" -> "folders with nothing inside"; else -> "safe to remove" }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(Fs.fmt(l.sumOf { it.size }))
            }
        }
    }
    Button({ confirm = true }, Modifier.fillMaxWidth().padding(12.dp), enabled = sel.isNotEmpty()) { Text("Clean ${Fs.fmt(sel.sumOf { it.size })}") }
    if (confirm) AlertDialog({ confirm = false }, title = { Text("Delete ${sel.size} items permanently?") }, text = { Text("Selected categories: " + on.joinToString() + ". This cannot be undone.") },
        confirmButton = { TextButton({ confirm = false; busy = true; sc.launch { withContext(Dispatchers.IO) { sel.forEach { x -> if (x.path.startsWith(vm.root)) Native.del(File(x.path)) } }; busy = false; tick++; vm.msg = "Cleaned"; Idx.dirty(vm.getApplication(), vm.viewModelScope0(), vm.root, vm.hidden) } }) { Text("Delete") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}

@Composable fun ColumnScope.Clean(vm: VM, dup: Boolean, close: () -> Unit) {
    var rows by remember { mutableStateOf<List<Pair<String, Item>>?>(null) }; val pick = remember { mutableStateListOf<String>() }
    LaunchedEffect(dup) {
        rows = withContext(Dispatchers.IO) {
            val r = Native.sf("") { if (dup) Native.dupes(vm.root, 1L shl 20) else Native.large(vm.root, 50L shl 20, 200) }
            Native.lines(r).mapNotNull { l ->
                val p = l.split('\t')
                if (dup && p.size >= 3) p[0] to Item(p[2], File(p[2]).name, false, p[1].toLongOrNull() ?: 0, File(p[2]).lastModified())
                else if (!dup && p.size >= 2) "" to Item(p[1], File(p[1]).name, false, p[0].toLongOrNull() ?: 0, 0) else null
            }.sortedWith(compareBy({ it.first }, { it.second.mod }))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(close) { Icon(Icons.Default.ArrowBack, null) }
        Text(if (dup) "Duplicate finder" else "Large files (> 50 MB)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (dup) TextButton({ pick.clear(); rows?.groupBy { it.first }?.values?.forEach { g -> g.drop(1).forEach { pick.add(it.second.path) } } }) { Text("Keep oldest") }
    }
    val r = rows
    if (r == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (r.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text(if (dup) "No duplicates found" else "No large files") }
    else LazyColumn(Modifier.weight(1f)) {
        items(r, key = { it.second.path }) { (_, i) ->
            Row(Modifier.fillMaxWidth().clickable { if (!pick.remove(i.path)) pick.add(i.path) }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(i.path in pick, null); Ico(vm, i, 40.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(i.name, maxLines = 1, overflow = Ell)
                    Text("${Fs.fmt(i.size)} · ${i.path.substringBeforeLast('/').removePrefix(vm.root)}", fontSize = 11.sp, maxLines = 1, overflow = Ell)
                }
            }
        }
    }
    if (pick.isNotEmpty()) Button({
        val l = r?.map { it.second }?.filter { it.path in pick } ?: emptyList()
        vm.del(l); rows = r?.filter { it.second.path !in pick }; pick.clear()
    }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Move ${pick.size} to trash") }
}

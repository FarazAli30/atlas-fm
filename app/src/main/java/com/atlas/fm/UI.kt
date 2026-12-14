@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface D {
    data class Ren(val i: Item) : D
    data class Bat(val l: List<Item>) : D
    data class New(val dir: Boolean) : D
    data class Props(val i: Item) : D
    data class Tag(val i: Item) : D
    data class Conv(val i: Item) : D
    data class Lck(val i: Item) : D
    data object Sorting : D
    data class Del(val l: List<Item>) : D
    data object Pal : D
    data object Prefs : D
}

val TC = listOf(0xFFEF5350, 0xFFFFA726, 0xFFFFEE58, 0xFF66BB6A, 0xFF42A5F5, 0xFFAB47BC).map { Color(it) }
val Ell = TextOverflow.Ellipsis

fun ico(i: Item): Pair<ImageVector, Color> = when {
    i.dir -> Icons.Default.Folder to Color(0xFFFFB74D)
    i.ext in IMG -> Icons.Default.Image to Color(0xFF4DB6AC)
    i.ext in VID -> Icons.Default.Movie to Color(0xFFBA68C8)
    i.ext in AUD -> Icons.Default.MusicNote to Color(0xFFF06292)
    i.ext == "pdf" -> Icons.Default.PictureAsPdf to Color(0xFFE57373)
    i.ext == "apk" -> Icons.Default.Android to Color(0xFF81C784)
    Fs.isArc(i.name) -> Icons.Default.FolderZip to Color(0xFFFF8A65)
    i.ext in TXT -> Icons.Default.Code to Color(0xFF64B5F6)
    else -> Icons.Default.Description to Color(0xFF90A4AE)
}

fun viewIcon(v: V) = when (v) {
    V.Grid -> Icons.Default.GridView
    V.List -> Icons.Default.ViewList
    V.Details -> Icons.Default.TableRows
    V.Miller -> Icons.Default.ViewColumn
    V.Tree -> Icons.Default.AccountTree
}

fun fz(q: String, s: String): Boolean { var i = 0; for (c in s.lowercase()) if (i < q.length && c == q[i].lowercaseChar()) i++; return i == q.length }

fun crumbs(p: String, root: String): List<Pair<String, String>> {
    val a = p.substringBefore("!/"); val inner = if (p.contains("!/")) p.substringAfter("!/").trim('/') else null
    val pre = if (a.startsWith(root)) root else ""
    val o = mutableListOf((if (pre.isEmpty()) "/" else "Internal") to pre.ifEmpty { "/" })
    var cur = ""
    a.removePrefix(pre).split('/').filter { it.isNotEmpty() }.forEach { cur += "/$it"; o.add(it to pre + cur) }
    if (inner != null) {
        o[o.lastIndex] = o.last().first to "$a!/"
        var acc = ""
        inner.split('/').filter { it.isNotEmpty() }.forEach { acc += (if (acc.isEmpty()) "" else "/") + it; o.add(it to "$a!/$acc") }
    }
    return o
}

@Composable fun Root(vm: VM) {
    val dr = rememberDrawerState(DrawerValue.Closed); val sc = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }
    var d by remember { mutableStateOf<D?>(null) }; var scr by remember { mutableStateOf("") }
    val t = vm.tab
    LaunchedEffect(vm.msg) { vm.msg?.let { snack.showSnackbar(it); vm.msg = null } }
    BackHandler(scr == "" && (t.sel.isNotEmpty() || t.q.isNotEmpty() || t.back.isNotEmpty() || (t.path != vm.root && vm.parent(t.path) != null))) {
        when { t.sel.isNotEmpty() -> t.sel.clear(); t.q.isNotEmpty() -> vm.search(t, ""); t.back.isNotEmpty() -> vm.back(); else -> vm.up() }
    }
    BackHandler(scr != "") { scr = "" }
    Box {
        ModalNavigationDrawer(drawerContent = { Drawer(vm, { sc.launch { dr.close() } }, { scr = it }, { d = it }) }, drawerState = dr) {
            Scaffold(
                topBar = { Chrome(vm, { d = it }, { sc.launch { dr.open() } }) },
                snackbarHost = { SnackbarHost(snack) },
                bottomBar = { Bottom(vm) },
                floatingActionButton = { Fab(vm) { d = it } }
            ) { p -> Panes(vm, Modifier.padding(p)) }
        }
        if (scr != "") Clean(vm, scr == "dupes") { scr = "" }
        Dialogs(vm, d, { d = it }) { scr = it }
    }
}

@Composable fun Chrome(vm: VM, o: (D) -> Unit, menu: () -> Unit) {
    val t = vm.tab; var s by remember { mutableStateOf(false) }; var vmn by remember { mutableStateOf(false) }; var mm by remember { mutableStateOf(false) }
    val arc = t.path.contains("!/")
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.statusBarsPadding()) {
            if (t.sel.isNotEmpty()) SelBar(vm, o) else Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(menu) { Icon(Icons.Default.Menu, null) }
                IconButton({ vm.back() }, enabled = t.back.isNotEmpty()) { Icon(Icons.Default.ArrowBack, null) }
                IconButton({ vm.up() }) { Icon(Icons.Default.ArrowUpward, null) }
                Crumbs(vm, Modifier.weight(1f))
                IconButton({ s = !s; if (!s) vm.search(t, "") }) { Icon(Icons.Default.Search, null) }
                Box {
                    IconButton({ vmn = true }) { Icon(viewIcon(t.view), null) }
                    DropdownMenu(vmn, { vmn = false }) { V.entries.forEach { v -> DropdownMenuItem({ Text(v.name) }, { vmn = false; vm.setView(v) }, leadingIcon = { Icon(viewIcon(v), null) }) } }
                }
                Box {
                    IconButton({ mm = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(mm, { mm = false }) {
                        val l = buildList<Pair<String, () -> Unit>> {
                            add("Command palette" to { o(D.Pal) })
                            add("Sort…" to { o(D.Sorting) })
                            add((if (vm.hidden) "Hide hidden files" else "Show hidden files") to { vm.updateHidden(!vm.hidden) })
                            add("New tab" to { vm.newTab() })
                            add("Reopen closed tab" to { vm.reopen() })
                            add((if (vm.panes.size > 1) "Close split" else "Split pane") to { vm.split() })
                            add("Undo" to { vm.undoLast() })
                            add("Select all" to { vm.selectAll() })
                            add("Refresh" to { vm.refresh() })
                            if (arc) add("Extract archive" to { vm.extract(t.path) })
                            add("Settings" to { o(D.Prefs) })
                        }
                        l.forEach { (n, f) -> DropdownMenuItem({ Text(n) }, { mm = false; f() }) }
                    }
                }
            }
            if (s && t.sel.isEmpty()) OutlinedTextField(t.q, { vm.search(t, it) }, Modifier.fillMaxWidth().padding(horizontal = 8.dp), placeholder = { Text("Search in ${t.title}") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
        }
    }
}

@Composable fun Crumbs(vm: VM, m: Modifier) {
    val p = vm.tab.path; val segs = remember(p) { crumbs(p, vm.root) }; val ls = rememberLazyListState()
    LaunchedEffect(p) { ls.scrollToItem(segs.lastIndex.coerceAtLeast(0)) }
    LazyRow(m, ls, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(segs) { i, s -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (i > 0) Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp))
            Text(s.first, Modifier.clip(RoundedCornerShape(6.dp)).clickable { vm.go(s.second) }.padding(horizontal = 6.dp, vertical = 8.dp), maxLines = 1,
                color = if (i == segs.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

@Composable fun SelBar(vm: VM, o: (D) -> Unit) {
    val t = vm.tab; val l = vm.selected(); val c = LocalContext.current; var m by remember { mutableStateOf(false) }
    val one = l.singleOrNull(); val arc = t.path.contains("!/")
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ t.sel.clear() }) { Icon(Icons.Default.Close, null) }
        Text("${t.sel.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (!arc) {
            IconButton({ vm.clip = l; vm.cut = false; t.sel.clear() }) { Icon(Icons.Default.ContentCopy, null) }
            IconButton({ vm.clip = l; vm.cut = true; t.sel.clear() }) { Icon(Icons.Default.ContentCut, null) }
            IconButton({ o(D.Del(l)) }) { Icon(Icons.Default.Delete, null) }
            IconButton({ Fs.share(c, l.map { it.file }) }) { Icon(Icons.Default.Share, null) }
        }
        Box {
            IconButton({ m = true }) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(m, { m = false }) {
                val a = buildList<Pair<String, () -> Unit>> {
                    add("Select all" to { vm.selectAll() })
                    if (!arc) {
                        add("Compress to ZIP" to { vm.zip(l); t.sel.clear() })
                        if (one == null) add("Batch rename" to { o(D.Bat(l)) })
                        if (one != null) {
                            add("Rename" to { o(D.Ren(one)) })
                            add("Tag" to { o(D.Tag(one)) })
                            add("Properties" to { o(D.Props(one)) })
                            if (!one.dir) add("Open with…" to { Fs.open(c, one.file) })
                            if (one.dir) add((if (one.path in vm.favs) "Remove favorite" else "Add favorite") to { vm.fav(one.path) })
                            if (one.dir) add(if (one.path in vm.locks) "Remove lock" to { vm.unlockFolder(one.path) } else "Lock folder" to { o(D.Lck(one)) })
                            if (Fs.isArc(one.name)) add("Extract here" to { vm.extract(one.path); t.sel.clear() })
                            if (Convert.targets(one).isNotEmpty()) add("Convert…" to { o(D.Conv(one)) })
                        }
                    } else if (one != null) add("Properties" to { o(D.Props(one)) })
                }
                a.forEach { (n, f) -> DropdownMenuItem({ Text(n) }, { m = false; f() }) }
            }
        }
    }
}

@Composable fun Bottom(vm: VM) {
    val t = vm.tab
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding()) {
            if (vm.clip.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${vm.clip.size} to ${if (vm.cut) "move" else "copy"}", Modifier.weight(1f))
                TextButton({ vm.clip = emptyList() }) { Text("Cancel") }
                Button({ vm.paste() }) { Text("Paste here") }
            }
            Text("${(t.results ?: t.items).size} items" + if (t.sel.isNotEmpty()) " · ${t.sel.size} selected" else "", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable fun Fab(vm: VM, o: (D) -> Unit) {
    if (vm.tab.path.contains("!/")) return
    var m by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton({ m = true }) { Icon(Icons.Default.Add, null) }
        DropdownMenu(m, { m = false }) {
            DropdownMenuItem({ Text("New folder") }, { m = false; o(D.New(true)) }, leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) })
            DropdownMenuItem({ Text("New file") }, { m = false; o(D.New(false)) }, leadingIcon = { Icon(Icons.Default.NoteAdd, null) })
        }
    }
}

@Composable fun Drawer(vm: VM, close: () -> Unit, scr: (String) -> Unit, o: (D) -> Unit) {
    val c = LocalContext.current
    fun go(p: String) { vm.go(p); close() }
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Atlas", Modifier.padding(20.dp), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Fs.vols(c).forEach { (n, p) ->
                val (tot, av) = Fs.space(p)
                NavigationDrawerItem({
                    Column {
                        Text(n)
                        if (tot > 0) {
                            LinearProgressIndicator({ 1f - av.toFloat() / tot }, Modifier.fillMaxWidth().padding(top = 4.dp))
                            Text("${Fs.fmt(av)} free of ${Fs.fmt(tot)}", fontSize = 11.sp)
                        }
                    }
                }, false, { go(p) }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.SdStorage, null) })
            }
            Text("Places", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.labelLarge)
            listOf("Downloads" to Environment.DIRECTORY_DOWNLOADS, "Camera" to Environment.DIRECTORY_DCIM, "Pictures" to Environment.DIRECTORY_PICTURES,
                "Music" to Environment.DIRECTORY_MUSIC, "Movies" to Environment.DIRECTORY_MOVIES, "Documents" to Environment.DIRECTORY_DOCUMENTS).forEach { (n, e) ->
                val p = Environment.getExternalStoragePublicDirectory(e).path
                NavigationDrawerItem({ Text(n) }, false, { go(p) }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.Folder, null) })
            }
            if (vm.favs.isNotEmpty()) Text("Favorites", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.labelLarge)
            vm.favs.forEach { p -> NavigationDrawerItem({ Text(p.substringAfterLast('/')) }, false, { go(p) }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.Star, null) }) }
            if (vm.locks.isNotEmpty()) Text("Private", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.labelLarge)
            vm.locks.forEach { p -> NavigationDrawerItem({ Text(p.substringAfterLast('/')) }, false, { go(p) }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.Lock, null) }) }
            Text("Tags", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.padding(horizontal = 20.dp)) { TC.forEachIndexed { n, col -> Box(Modifier.padding(end = 10.dp).size(28.dp).background(col, CircleShape).clickable { vm.byTag(n); close() }) } }
            Text("Tools", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.labelLarge)
            NavigationDrawerItem({ Text("Disk cleanup") }, false, { scr("clean"); close() }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.CleaningServices, null) })
            NavigationDrawerItem({ Text("Duplicate finder") }, false, { scr("dupes"); close() }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.FileCopy, null) })
            NavigationDrawerItem({ Text("Trash") }, false, { go(vm.trash) }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.DeleteSweep, null) })
            NavigationDrawerItem({ Text("Settings") }, false, { o(D.Prefs); close() }, Modifier.padding(horizontal = 12.dp), icon = { Icon(Icons.Default.Settings, null) })
        }
    }
}

@Composable fun Panes(vm: VM, m: Modifier) {
    val land = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val one: @Composable (Int) -> Unit = { n ->
        val pn = vm.panes[n]
        Column(Modifier.fillMaxSize()
            .then(if (vm.panes.size > 1 && n == vm.ap) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .pointerInput(n) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); vm.ap = n } }) {
            TabsRow(vm, pn); if (pn.tab.busy) LinearProgressIndicator(Modifier.fillMaxWidth()); Box(Modifier.weight(1f)) { FileView(vm, pn.tab) }
        }
    }
    if (vm.panes.size == 1) Box(m) { one(0) }
    else if (land) Row(m) { vm.panes.indices.forEach { n -> Box(Modifier.weight(1f)) { one(n) } } }
    else Column(m) { vm.panes.indices.forEach { n -> Box(Modifier.weight(1f)) { one(n) } } }
}

@Composable fun TabsRow(vm: VM, pn: Pane) {
    if (pn.tabs.size < 2) return
    ScrollableTabRow(pn.cur, edgePadding = 4.dp, divider = {}) {
        pn.tabs.forEachIndexed { i, t ->
            Tab(i == pn.cur, { pn.cur = i; vm.ap = vm.panes.indexOf(pn) }) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.title, Modifier.widthIn(max = 120.dp), maxLines = 1, overflow = Ell)
                    Icon(Icons.Default.Close, null, Modifier.padding(start = 6.dp).size(16.dp).clickable { vm.closeTab(pn, i) })
                }
            }
        }
    }
}

@Composable fun Ico(vm: VM, i: Item, s: Dp) {
    Box(Modifier.size(s), Alignment.Center) {
        if (!i.arc && (i.ext in IMG || i.ext in VID)) AsyncImage(i.file, null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
        else { val (v, c) = ico(i); Icon(v, null, Modifier.fillMaxSize(0.8f), c) }
        vm.tags[i.path]?.let { Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(TC[it.coerceIn(0, TC.lastIndex)], CircleShape)) }
    }
}

@Composable fun Cell(vm: VM, t: Tb, i: Item) {
    val s = i.path in t.sel; val c = LocalContext.current
    Column(Modifier.padding(3.dp).clip(RoundedCornerShape(12.dp))
        .background(if (s) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = { vm.tap(i, c) }, onLongClick = { vm.hold(i) }).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(vm, i, 72.dp)
        Text(i.name, Modifier.padding(top = 4.dp), maxLines = 2, overflow = Ell, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable fun Rw(vm: VM, i: Item, s: Boolean, det: Boolean, pad: Int = 0, lead: @Composable () -> Unit = {}, click: () -> Unit, hold: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (s) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = click, onLongClick = hold).padding(start = (8 + pad * 16).dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        lead(); Ico(vm, i, 40.dp); Spacer(Modifier.width(12.dp))
        if (det) {
            Text(i.name, Modifier.weight(1f), maxLines = 1, overflow = Ell)
            Text(if (i.dir) "" else Fs.fmt(i.size), Modifier.width(64.dp), fontSize = 12.sp)
            Text(Fs.date(i.mod), Modifier.width(96.dp), fontSize = 12.sp)
        } else Column(Modifier.weight(1f)) {
            Text(i.name, maxLines = 1, overflow = Ell)
            Text(listOf(if (i.dir) "" else Fs.fmt(i.size), Fs.date(i.mod)).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable fun Hd(vm: VM, n: String, s: Srt, m: Modifier) {
    Text(n + if (vm.sort == s) (if (vm.asc) " ▲" else " ▼") else "", m.clickable { vm.setSort(s, if (vm.sort == s) !vm.asc else true) }.padding(vertical = 8.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
}

@Composable fun FileView(vm: VM, t: Tb) {
    val c = LocalContext.current; val l = t.results ?: t.items
    if (t.view == V.Miller && t.results == null) { Miller(vm, t); return }
    if (l.isEmpty() && !(t.view == V.Tree && t.results == null)) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty", color = MaterialTheme.colorScheme.onSurfaceVariant) }; return }
    when {
        t.view == V.Tree && t.results == null -> LazyColumn(Modifier.fillMaxSize()) {
            items(t.tree, key = { it.first.path }) { (i, d) ->
                Rw(vm, i, i.path in t.sel, false, d, lead = {
                    if (i.dir) Icon(if (i.path in t.exp) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight, null, Modifier.size(24.dp).clickable { vm.toggleExp(t, i) })
                    else Spacer(Modifier.width(24.dp))
                }, click = { if (i.dir) vm.toggleExp(t, i) else vm.tap(i, c) }, hold = { vm.hold(i) })
            }
        }
        t.view == V.Grid || t.view == V.Tree || t.view == V.Miller -> LazyVerticalGrid(GridCells.Adaptive(92.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(6.dp)) {
            items(l, key = { it.path }) { Cell(vm, t, it) }
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            if (t.view == V.Details) stickyHeader {
                Surface { Row(Modifier.fillMaxWidth().padding(start = 60.dp, end = 12.dp)) { Hd(vm, "Name", Srt.Name, Modifier.weight(1f)); Hd(vm, "Size", Srt.Size, Modifier.width(64.dp)); Hd(vm, "Modified", Srt.Date, Modifier.width(96.dp)) } }
            }
            items(l, key = { it.path }) { i -> Rw(vm, i, i.path in t.sel, t.view == V.Details, click = { vm.tap(i, c) }, hold = { vm.hold(i) }) }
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
                    items(l, key = { it.path }) { i -> Rw(vm, i, i.path in t.sel || i.path == t.cols.getOrNull(n + 1)?.first, false, click = { vm.tap(i, c) }, hold = { vm.hold(i) }) }
                }
                VerticalDivider()
            }
        }
    }
}

@Composable fun Inp(title: String, init: String, x: () -> Unit, pw: Boolean = false, ok: (String) -> Unit) {
    var v by remember { mutableStateOf(init) }
    AlertDialog(x, confirmButton = { TextButton({ if (v.isNotBlank()) { ok(v.trim()); x() } }) { Text("OK") } }, dismissButton = { TextButton(x) { Text("Cancel") } }, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, singleLine = true, visualTransformation = if (pw) PasswordVisualTransformation() else VisualTransformation.None) })
}

@Composable fun Dialogs(vm: VM, d: D?, set: (D?) -> Unit, scr: (String) -> Unit) {
    val t = vm.tab; val x = { set(null) }
    when (d) {
        is D.Ren -> Inp("Rename", d.i.name, x) { vm.rename(d.i, it) }
        is D.Bat -> Inp("Batch rename (base name)", "File", x) { vm.batch(d.l, it); t.sel.clear() }
        is D.New -> Inp(if (d.dir) "New folder" else "New file", "", x) { vm.create(it, d.dir) }
        is D.Props -> Props(d.i, x)
        is D.Tag -> AlertDialog(x, confirmButton = {}, dismissButton = { TextButton(x) { Text("Cancel") } }, title = { Text("Tag") }, text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TC.forEachIndexed { n, col -> Box(Modifier.padding(3.dp).size(32.dp).background(col, CircleShape).clickable { vm.tag(d.i.path, n); t.sel.clear(); x() }) }
                Icon(Icons.Default.Close, null, Modifier.padding(3.dp).size(32.dp).clickable { vm.tag(d.i.path, -1); t.sel.clear(); x() })
            }
        })
        is D.Conv -> AlertDialog(x, confirmButton = {}, dismissButton = { TextButton(x) { Text("Cancel") } }, title = { Text("Convert to") }, text = {
            Column { Convert.targets(d.i).forEach { f -> TextButton({ vm.conv(d.i, f); t.sel.clear(); x() }) { Text(f.uppercase()) } } }
        })
        is D.Lck -> Inp("Set folder password", "", x, true) { vm.lock(d.i.path, it); t.sel.clear() }
        is D.Del -> AlertDialog(x, title = { Text(if (d.l.all { it.path.startsWith(vm.trash + "/") }) "Delete ${d.l.size} forever?" else "Move ${d.l.size} to trash?") },
            confirmButton = { TextButton({ vm.del(d.l); x() }) { Text("Delete") } }, dismissButton = { TextButton(x) { Text("Cancel") } })
        D.Sorting -> AlertDialog(x, confirmButton = { TextButton(x) { Text("Done") } }, title = { Text("Sort by") }, text = {
            Column {
                Srt.entries.forEach { s -> Row(Modifier.fillMaxWidth().clickable { vm.setSort(s, vm.asc) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(vm.sort == s, { vm.setSort(s, vm.asc) }); Text(s.name) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Ascending", Modifier.weight(1f)); Switch(vm.asc, { vm.setSort(vm.sort, it) }) }
            }
        })
        D.Pal -> Palette(vm, set, scr)
        D.Prefs -> AlertDialog(x, confirmButton = { TextButton(x) { Text("Done") } }, title = { Text("Settings") }, text = {
            Column {
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                THEMES.forEachIndexed { n, s -> Row(Modifier.fillMaxWidth().clickable { vm.updateTheme(n) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(vm.theme == n, { vm.updateTheme(n) }); Text(s) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Show hidden files", Modifier.weight(1f)); Switch(vm.hidden, { vm.updateHidden(it) }) }
                if (!Native.ok) Text("Native core not loaded", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        })
        null -> {}
    }
    vm.pv?.let { Preview(vm, it) { vm.pv = null } }
    vm.ask?.let { Inp("Password", "", { vm.ask = null }, true) { vm.unlock(it) } }
}

@Composable fun Props(i: Item, x: () -> Unit) {
    val sz by produceState(-1L, i) {
        value = if (i.arc) i.size else withContext(Dispatchers.IO) { Native.sf(-1L) { Native.dirSize(i.path) }.takeIf { it >= 0 } ?: i.file.walkTopDown().sumOf { it.length() } }
    }
    AlertDialog(x, confirmButton = { TextButton(x) { Text("Close") } }, title = { Text(i.name) }, text = {
        Column {
            Text(i.path, fontSize = 12.sp)
            Text("Size: " + if (sz < 0) "…" else Fs.fmt(sz))
            if (i.mod > 0) Text("Modified: " + Fs.date(i.mod))
            Text("Type: " + if (i.dir) "Folder" else Fs.mime(i.file))
        }
    })
}

@Composable fun Palette(vm: VM, set: (D?) -> Unit, scr: (String) -> Unit) {
    var q by remember { mutableStateOf("") }; val x = { set(null) }; val t = vm.tab
    val cmds = listOf<Pair<String, () -> Unit>>(
        "New tab" to { vm.newTab() }, "Close tab" to { vm.closeTab(vm.panes[vm.ap], vm.panes[vm.ap].cur) }, "Reopen closed tab" to { vm.reopen() },
        "Toggle split pane" to { vm.split() }, "Undo" to { vm.undoLast() }, "Refresh" to { vm.refresh() }, "Toggle hidden files" to { vm.updateHidden(!vm.hidden) },
        "Select all" to { vm.selectAll() }, "New folder" to { set(D.New(true)) }, "New file" to { set(D.New(false)) }, "Sort…" to { set(D.Sorting) },
        "Settings" to { set(D.Prefs) }, "Disk cleanup" to { scr("clean") }, "Duplicate finder" to { scr("dupes") }, "Open trash" to { vm.go(vm.trash) },
        "Go to internal storage" to { vm.go(vm.root) }, "Go back" to { vm.back() }, "Go up" to { vm.up() }
    ) + V.entries.map { v -> "View: ${v.name}" to { vm.setView(v) } }
    val ds by produceState(emptyList<Item>(), q) {
        value = if (q.length < 2) emptyList() else {
            delay(120)
            withContext(Dispatchers.IO) { Native.sf("") { Native.search(vm.root, q, 60, vm.hidden, vm.blocked().joinToString("\n")) }.lines().filter { it.isNotEmpty() }.map { Fs.item(File(it)) }.filter { it.dir }.take(8) }
        }
    }
    val hits = cmds.filter { fz(q, it.first) }.take(8)
    Dialog(x, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(12.dp), placeholder = { Text("Command or folder…") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(hits) { (n, f) -> ListItem({ Text(n) }, Modifier.clickable { x(); f() }, leadingContent = { Icon(Icons.Default.Search, null) }) }
                    items(ds) { i -> ListItem({ Text(i.name) }, Modifier.clickable { x(); vm.go(i.path) }, supportingContent = { Text(i.path, maxLines = 1, overflow = Ell) }, leadingContent = { Icon(Icons.Default.Folder, null) }) }
                }
            }
        }
    }
}

@Composable fun Preview(vm: VM, i: Item, close: () -> Unit) {
    val c = LocalContext.current; val f by produceState<File?>(null, i) { value = runCatching { vm.real(i) }.getOrNull() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.Default.Close, null) }
                    Text(i.name, Modifier.weight(1f), maxLines = 1, overflow = Ell)
                    f?.let { y ->
                        IconButton({ Fs.open(c, y) }) { Icon(Icons.Default.OpenInNew, null) }
                        IconButton({ Fs.share(c, listOf(y)) }) { Icon(Icons.Default.Share, null) }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    val x = f
                    when {
                        x == null -> CircularProgressIndicator()
                        i.ext in IMG -> AsyncImage(x, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        i.ext in VID || i.ext in AUD -> AndroidView({ cx ->
                            VideoView(cx).apply { setMediaController(MediaController(cx).also { it.setAnchorView(this) }); setVideoPath(x.path); setOnPreparedListener { start() } }
                        }, Modifier.fillMaxSize())
                        i.ext in TXT -> Txt(x)
                        i.ext == "pdf" -> Pdf(x)
                        else -> Text("No preview")
                    }
                }
            }
        }
    }
}

@Composable fun Txt(f: File) {
    val t by produceState("…", f) {
        value = withContext(Dispatchers.IO) { runCatching { f.bufferedReader().use { r -> val b = CharArray(100_000); String(b, 0, r.read(b).coerceAtLeast(0)) } }.getOrDefault("Unreadable") }
    }
    SelectionContainer { Text(t, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
}

@Composable fun Pdf(f: File) {
    val pdf = remember(f) { runCatching { PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    if (pdf == null) { Text("Cannot open this PDF (damaged or password protected)", Modifier.padding(16.dp)); return }
    val r: PdfRenderer = pdf
    DisposableEffect(r) { onDispose { synchronized(r) { r.close() } } }
    LazyColumn(Modifier.fillMaxSize()) {
        items(r.pageCount) { n ->
            val bm by produceState<Bitmap?>(null, n) {
                value = withContext(Dispatchers.IO) {
                    synchronized(r) { runCatching {
                        val p = r.openPage(n)
                        val b = Bitmap.createBitmap(1080, (1080f * p.height / p.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); p.close(); b
                    }.getOrNull() }
                }
            }
            bm?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().padding(vertical = 2.dp), contentScale = ContentScale.FillWidth) }
        }
    }
}

@Composable fun Clean(vm: VM, dup: Boolean, close: () -> Unit) {
    var rows by remember { mutableStateOf<List<Pair<String, Item>>?>(null) }; val pick = remember { mutableStateListOf<String>() }
    LaunchedEffect(dup) {
        rows = withContext(Dispatchers.IO) {
            val r = Native.sf("") { if (dup) Native.dupes(vm.root, 1L shl 20) else Native.large(vm.root, 50L shl 20, 100) }
            r.lines().filter { it.isNotBlank() }.mapNotNull { l ->
                val p = l.split('\t')
                if (dup && p.size >= 3) p[0] to Item(p[2], File(p[2]).name, false, p[1].toLongOrNull() ?: 0, 0)
                else if (!dup && p.size >= 2) "" to Item(p[1], File(p[1]).name, false, p[0].toLongOrNull() ?: 0, 0) else null
            }.sortedBy { it.first }
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.Default.ArrowBack, null) }
                Text(if (dup) "Duplicate finder" else "Disk cleanup (files > 50 MB)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (dup) TextButton({ pick.clear(); rows?.groupBy { it.first }?.values?.forEach { g -> g.drop(1).forEach { pick.add(it.second.path) } } }) { Text("Select extras") }
            }
            val r = rows
            if (r == null) LinearProgressIndicator(Modifier.fillMaxWidth().weight(1f, false))
            else LazyColumn(Modifier.weight(1f)) {
                items(r, key = { it.second.path }) { (_, i) ->
                    Row(Modifier.fillMaxWidth().clickable { if (!pick.remove(i.path)) pick.add(i.path) }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(i.path in pick, null); Ico(vm, i, 40.dp)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(i.name, maxLines = 1, overflow = Ell)
                            Text("${Fs.fmt(i.size)} · ${i.path.substringBeforeLast('/')}", fontSize = 11.sp, maxLines = 1, overflow = Ell)
                        }
                    }
                }
            }
            if (pick.isNotEmpty()) Button({
                val l = r?.map { it.second }?.filter { it.path in pick } ?: emptyList()
                vm.del(l); rows = r?.filter { it.second.path !in pick }; pick.clear()
            }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Move ${pick.size} to trash") }
        }
    }
}

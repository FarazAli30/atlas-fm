@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

val TC = listOf(0xFFEF5350, 0xFFFFA726, 0xFFFFEE58, 0xFF66BB6A, 0xFF42A5F5, 0xFFAB47BC).map { Color(it) }
val Ell = TextOverflow.Ellipsis

fun ico(i: Item): Pair<ImageVector, Color> = when {
    i.vault -> Icons.Default.Lock to Color(0xFF4DB6AC)
    i.dir -> Icons.Default.Folder to Color(0xFF8793AD)
    i.ext in IMG -> Icons.Default.Image to Color(0xFF4DB6AC)
    i.ext in VID -> Icons.Default.Movie to Color(0xFFBA68C8)
    i.ext in AUD -> Icons.Default.MusicNote to Color(0xFFF06292)
    i.ext == "pdf" -> Icons.Default.PictureAsPdf to Color(0xFFE57373)
    i.ext == "apk" -> Icons.Default.Android to Color(0xFF81C784)
    Fs.isArc(i.name) -> Icons.Default.FolderZip to Color(0xFFFF8A65)
    i.ext in Docs.EXT -> Icons.Default.Article to Color(0xFF7986CB)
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

/** Ranked fuzzy filter (Atlas nucleo matcher in the native core). */
fun <T> rk(q: String, l: List<T>, key: (T) -> String): List<T> = if (q.isBlank()) l else Native.ranked(q, l.map(key)).mapNotNull { l.getOrNull(it) }

fun fz(q: String, s: String): Boolean { var i = 0; for (c in s.lowercase()) if (i < q.length && c == q[i].lowercaseChar()) i++; return i == q.length }

fun crumbs(p: String, root: String, vm: VM? = null): List<Pair<String, String>> {
    if (RP.isRem(p)) {
        val id = RP.id(p); val o = mutableListOf((vm?.conns?.firstOrNull { it.id == id }?.name ?: "Remote") to RP.make(id, ""))
        var acc = ""; RP.path(p).split('/').filter { it.isNotEmpty() }.forEach { acc += "/$it"; o.add(it to RP.make(id, acc)) }
        return o
    }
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
    val t = vm.tab
    LaunchedEffect(vm.msg) { vm.msg?.let { snack.showSnackbar(it); vm.msg = null } }
    BackHandler(vm.scr == "" && (t.sel.isNotEmpty() || t.q.isNotEmpty() || t.back.isNotEmpty() || (t.path != vm.root && vm.parent(t.path) != null))) {
        when { t.sel.isNotEmpty() -> t.sel.clear(); t.q.isNotEmpty() -> vm.search(t, ""); t.back.isNotEmpty() -> vm.back(); else -> vm.up() }
    }
    BackHandler(vm.scr != "") { vm.scr = "" }
    Box {
        ModalNavigationDrawer(drawerContent = { Drawer(vm) { sc.launch { dr.close() } } }, drawerState = dr) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = { Chrome(vm) { sc.launch { dr.open() } } },
                snackbarHost = { SnackbarHost(snack) },
                bottomBar = { Bottom(vm) },
                floatingActionButton = { Fab(vm) }
            ) { p -> Panes(vm, Modifier.padding(p)) }
        }
        Shelf(vm)
        if (vm.scr != "") Tools(vm, vm.scr) { vm.scr = "" }
        Dialogs(vm)
    }
}

@Composable fun Chrome(vm: VM, menu: () -> Unit) {
    val t = vm.tab; var vmn by remember { mutableStateOf(false) }; var mm by remember { mutableStateOf(false) }
    val arc = t.path.contains("!/")
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.statusBarsPadding()) {
            if (t.sel.isNotEmpty()) SelBar(vm) else Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(menu) { Icon(Icons.Default.Menu, null) }
                Row(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { vm.sOn = !vm.sOn; if (!vm.sOn) vm.search(t, "") }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(if (t.q.isEmpty()) "Search ${t.title}" else t.q, maxLines = 1, overflow = Ell, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton({ vmn = true }) { Icon(viewIcon(t.view), null) }
                    Pop(vmn, { vmn = false }) { V.entries.forEach { v -> DropdownMenuItem({ Text(v.name) }, { vmn = false; vm.setView(v) }, leadingIcon = { Icon(viewIcon(v), null) }) } }
                }
                IconButton({ mm = true }) { Icon(Icons.Default.MoreVert, null) }
                if (mm) MoreSheet(vm, arc) { mm = false }
            }
            if (t.sel.isEmpty()) NavBar(vm)
            if ((vm.sOn || t.q.isNotEmpty()) && t.sel.isEmpty()) {
                OutlinedTextField(t.q, { vm.search(t, it) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).onFocusChanged { vm.typing = it.isFocused },
                    shape = RoundedCornerShape(16.dp), placeholder = { Text(if (vm.contentMode) "Search file contents in ${t.title}" else "Search in ${t.title} (includes subfolders)") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { FilterChip(vm.contentMode, { vm.contentMode = !vm.contentMode; vm.search(t, t.q) }, { Text("Contents") }, Modifier.padding(end = 6.dp)) })
                if (t.q.isNotEmpty()) (t.results ?: emptyList()).firstOrNull()?.let { Peek(vm, it) }
            }
        }
    }
}

@Composable fun NavBar(vm: VM) {
    val t = vm.tab; val on = MaterialTheme.colorScheme.onSurface; val off = MaterialTheme.colorScheme.onSurface.copy(alpha = .3f)
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).height(40.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.back() }, Modifier.size(38.dp), enabled = t.back.isNotEmpty()) { Icon(Icons.Default.ArrowBack, null, Modifier.size(18.dp), if (t.back.isNotEmpty()) on else off) }
        IconButton({ vm.up() }, Modifier.size(38.dp)) { Icon(Icons.Default.ArrowUpward, null, Modifier.size(18.dp)) }
        val f = t.path in vm.favs
        IconButton({ vm.fav(t.path) }, Modifier.size(38.dp)) { Icon(if (f) Icons.Default.Star else Icons.Default.StarBorder, null, Modifier.size(18.dp), if (f) MaterialTheme.colorScheme.primary else on) }
        Crumbs(vm, Modifier.weight(1f))
    }
}

@Composable fun Crumbs(vm: VM, m: Modifier) {
    val p = vm.tab.path; val segs = remember(p, vm.conns) { crumbs(p, vm.root, vm) }; val ls = rememberLazyListState(); val c = LocalContext.current
    LaunchedEffect(p) { ls.scrollToItem(segs.lastIndex.coerceAtLeast(0)) }
    LazyRow(m, ls, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(segs) { i, s -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (i > 0) Icon(Icons.Default.ChevronRight, null, Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
            Text(s.first, Modifier.clip(RoundedCornerShape(6.dp)).dropTo(vm, c) { s.second }.clickable { vm.go(s.second) }.padding(horizontal = 6.dp, vertical = 8.dp), maxLines = 1, fontSize = 14.sp, fontWeight = if (i == segs.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                color = if (i == segs.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

@Composable fun SelBar(vm: VM) {
    val t = vm.tab; val l = vm.selected(); val c = LocalContext.current
    val arc = t.path.contains("!/")
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ t.sel.clear() }) { Icon(Icons.Default.Close, null) }
        Text("${t.sel.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (!arc) {
            IconButton({ vm.copySys(l); t.sel.clear() }) { Icon(Icons.Default.ContentCopy, null) }
            IconButton({ vm.clip = l; vm.cut = true; t.sel.clear() }) { Icon(Icons.Default.ContentCut, null) }
            IconButton({ vm.dlg = D.Del(l) }) { Icon(Icons.Default.Delete, null) }
            if (l.none { it.rem }) IconButton({ Fs.share(c, l.map { it.file }) }) { Icon(Icons.Default.Share, null) }
        }
        IconButton({ vm.dlg = D.Ring(l) }) { Icon(Icons.Default.Bolt, null) }
        IconButton({ vm.dlg = D.Ctx(l) }) { Icon(Icons.Default.MoreVert, null) }
    }
}

@Composable fun Bottom(vm: VM) {
    val t = vm.tab
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding()) {
            vm.prog?.let { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title + if (p.total > 0) " · ${Fs.fmt(p.now)} / ${Fs.fmt(p.total)}" else "", fontSize = 12.sp)
                        if (p.total > 0) LinearProgressIndicator({ (p.now.toFloat() / p.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    TextButton({ p.job?.cancel() }) { Text("Cancel") }
                }
            }
            if (vm.clip.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${vm.clip.size} to ${if (vm.cut) "move" else "copy"}", Modifier.weight(1f))
                TextButton({ vm.clip = emptyList() }) { Text("Cancel") }
                Button({ vm.paste() }) { Text("Paste here") }
            }
            val l = t.results ?: t.items; val nd = l.count { it.dir }; val mu = MaterialTheme.colorScheme.onSurfaceVariant
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, null, Modifier.size(14.dp), mu); Text(" $nd", fontSize = 12.sp, color = mu)
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Default.Description, null, Modifier.size(14.dp), mu); Text(" ${l.size - nd}", fontSize = 12.sp, color = mu)
                }
                Spacer(Modifier.weight(1f))
                val x = (if (t.sel.isNotEmpty()) "${t.sel.size} selected" else "") + (if (Idx.busy) (if (t.sel.isNotEmpty()) " · " else "") + "indexing…" else "")
                if (x.isNotEmpty()) Text(x, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable fun Fab(vm: VM) {
    if (vm.tab.path.contains("!/")) return
    var m by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton({ m = true }, shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, elevation = FloatingActionButtonDefaults.elevation(2.dp, 2.dp, 2.dp, 2.dp)) { Icon(Icons.Default.Add, null) }
        Pop(m, { m = false }) {
            DropdownMenuItem({ Text("New folder") }, { m = false; vm.dlg = D.New(true) }, leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) })
            DropdownMenuItem({ Text("New file") }, { m = false; vm.dlg = D.New(false) }, leadingIcon = { Icon(Icons.Default.NoteAdd, null) })
        }
    }
}

@Composable fun Sec(t: String) = Text(t, Modifier.padding(24.dp, 18.dp, 24.dp, 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable fun Drawer(vm: VM, close: () -> Unit) {
    val c = LocalContext.current
    fun go(p: String) { vm.go(p); close() }
    val m = Modifier.padding(horizontal = 12.dp)
    @Composable fun item(n: String, ic: ImageVector, p: String? = null, f: () -> Unit) {
        val sel = p != null && p == vm.tab.path; val pr = MaterialTheme.colorScheme.primary
        NavigationDrawerItem({ Text(n, maxLines = 1, overflow = Ell, fontSize = 14.sp) }, sel, f, (if (p != null) m.dropTo(vm, c) { p } else m).height(46.dp), icon = { Icon(ic, null, Modifier.size(20.dp)) },
            shape = RoundedCornerShape(12.dp), colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = pr.copy(alpha = .16f), selectedIconColor = pr, selectedTextColor = MaterialTheme.colorScheme.onSurface))
    }
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.background, drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp), windowInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(Modifier.padding(20.dp, 20.dp, 20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Text("A", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary) }
                Spacer(Modifier.width(12.dp)); Text("Atlas", style = MaterialTheme.typography.headlineSmall)
            }
            Fs.vols(c).forEach { (n, p) ->
                val (tot, av) = Fs.space(p); val sel = vm.tab.path == p
                Column(m.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = .16f) else MaterialTheme.colorScheme.surfaceContainer)
                    .dropTo(vm, c) { p }.clickable { go(p) }.padding(14.dp, 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SdStorage, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                        Text(n, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        if (tot > 0) Text("${Fs.fmt(av)} free", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (tot > 0) LinearProgressIndicator({ 1f - av.toFloat() / tot }, Modifier.fillMaxWidth().padding(top = 10.dp).height(4.dp).clip(CircleShape), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outline, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
                }
            }
            Sec("Connections")
            vm.conns.forEach { cn ->
                val s = vm.mst[cn.id]
                ListItem({ Text(cn.name, maxLines = 1, overflow = Ell) }, Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp)).dropTo(vm, c) { RP.make(cn.id, "") }.combinedClickable(onClick = { vm.openConn(cn); close() }, onLongClick = { vm.dlg = D.Conn(cn) }),
                    leadingContent = { Icon(if (Rems.oauth(cn.kind)) Icons.Default.Cloud else Icons.Default.Dns, null) },
                    supportingContent = { Text(when (s) { "ok" -> "Connected"; "connecting" -> "Connecting…"; "error" -> "Failed — tap to retry"; else -> cn.kind.uppercase() }, fontSize = 11.sp) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent))
            }
            item("Add connection", Icons.Default.Add) { vm.dlg = D.Conn(null); close() }
            Sec("Places")
            listOf("Downloads" to Environment.DIRECTORY_DOWNLOADS, "Camera" to Environment.DIRECTORY_DCIM, "Pictures" to Environment.DIRECTORY_PICTURES,
                "Music" to Environment.DIRECTORY_MUSIC, "Movies" to Environment.DIRECTORY_MOVIES, "Documents" to Environment.DIRECTORY_DOCUMENTS).forEach { (n, e) ->
                val p = Environment.getExternalStoragePublicDirectory(e).path
                item(n, Icons.Default.Folder, p) { go(p) }
            }
            if (vm.favs.isNotEmpty()) Sec("Favorites")
            vm.favs.forEach { p -> item(p.substringAfterLast('/'), Icons.Default.Star, p) { go(p) } }
            if (vm.locks.isNotEmpty()) Sec("Private vaults")
            vm.locks.forEach { p -> item(p.substringAfterLast('/'), Icons.Default.Lock) { go(p) } }
            Sec("Tags")
            Row(Modifier.padding(horizontal = 20.dp)) { TC.forEachIndexed { n, col -> Box(Modifier.padding(end = 10.dp).size(28.dp).background(col, CircleShape).clickable { vm.byTag(n); close() }) } }
            Sec("Tools")
            item("Disk space treemap", Icons.Default.Dashboard) { vm.scr = "treemap"; close() }
            item("Junk & clutter cleanup", Icons.Default.CleaningServices) { vm.scr = "junk"; close() }
            item("Duplicate finder", Icons.Default.FileCopy) { vm.scr = "dupes"; close() }
            item("Large files", Icons.Default.Storage) { vm.scr = "large"; close() }
            item("Workspace profiles", Icons.Default.Layers) { vm.dlg = D.Profiles; close() }
            item("Drop zone", Icons.Default.Inbox) { vm.shelfOn = !vm.shelfOn; close() }
            item("Trash", Icons.Default.DeleteSweep, vm.trash) { go(vm.trash) }
            item("Settings", Icons.Default.Settings) { vm.dlg = D.Prefs; close() }
        }
    }
}

@Composable fun Panes(vm: VM, m: Modifier) {
    val c = LocalContext.current
    val one: @Composable (Int) -> Unit = { n ->
        val pn = vm.panes[n]
        Column(Modifier.fillMaxSize()
            .then(if (vm.panes.size > 1 && n == vm.ap) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .dropTo(vm, c) { pn.tab.path }
            .pointerInput(n) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); vm.ap = n } }) {
            TabsRow(vm, pn); if (pn.tab.busy || pn.tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth()); Box(Modifier.weight(1f)) { FileView(vm, pn.tab) }
        }
    }
    if (vm.panes.size == 1) Box(m) { one(0) }
    else if (vm.splitH) Row(m) { vm.panes.indices.forEach { n -> Box(Modifier.weight(1f)) { one(n) } } }
    else Column(m) { vm.panes.indices.forEach { n -> Box(Modifier.weight(1f)) { one(n) } } }
}

@Composable fun TabsRow(vm: VM, pn: Pane) {
    if (pn.tabs.size < 2) return
    val c = LocalContext.current; val pr = MaterialTheme.colorScheme.primary; val sh = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        pn.tabs.forEachIndexed { i, t ->
            val on = i == pn.cur
            Row(Modifier.clip(sh).background(if (on) pr.copy(alpha = .16f) else MaterialTheme.colorScheme.surfaceContainer).then(if (on) Modifier.border(1.dp, pr.copy(alpha = .6f), sh) else Modifier)
                .dropTo(vm, c) { t.path }.clickable { pn.cur = i; vm.ap = vm.panes.indexOf(pn) }
                .pointerInput(i, vm.panes.size) {
                    var dx = 0f; var dy = 0f
                    detectDragGesturesAfterLongPress(onDragStart = { dx = 0f; dy = 0f }, onDrag = { _, o -> dx += o.x; dy += o.y },
                        onDragEnd = { if (abs(dx) > 160 || abs(dy) > 90) vm.dragSplit(pn, i, abs(dx) > abs(dy)) })
                }.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Folder, null, Modifier.size(15.dp), if (on) pr else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.title, Modifier.padding(start = 6.dp).widthIn(max = 110.dp), maxLines = 1, overflow = Ell, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                Icon(Icons.Default.Close, null, Modifier.padding(start = 4.dp).size(18.dp).clip(CircleShape).clickable { vm.closeTab(pn, i) }.padding(2.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable fun Pop(e: Boolean, d: () -> Unit, c: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    DropdownMenu(e, d, shape = RoundedCornerShape(18.dp), containerColor = cs.surfaceContainer, tonalElevation = 0.dp, shadowElevation = 12.dp, border = BorderStroke(1.dp, cs.outline), content = c)
}

@Composable fun MoreSheet(vm: VM, arc: Boolean, close: () -> Unit) {
    val cs = MaterialTheme.colorScheme; val t = vm.tab; val a = vm.acts().associateBy { it.id }
    fun go(id: String) { close(); a[id]?.run() }
    val grid = listOf(Triple("palette", "Commands", Icons.Default.Terminal), Triple("jump", "Jump", Icons.Default.Bolt), Triple("newtab", "New tab", Icons.Default.Tab), Triple("split", "Split", Icons.Default.VerticalSplit),
        Triple("sort", "Sort", Icons.Default.SwapVert), Triple("hidden", "Hidden", Icons.Default.Visibility), Triple("undo", "Undo", Icons.Default.Undo), Triple("refresh", "Refresh", Icons.Default.Refresh))
    val rows = listOf(Triple("reopen", "Reopen closed tab", Icons.Default.History), Triple("selectall", "Select all", Icons.Default.SelectAll), Triple("treemap", "Disk space treemap", Icons.Default.Dashboard),
        Triple("junk", "Junk & clutter cleanup", Icons.Default.CleaningServices), Triple("profiles", "Workspace profiles", Icons.Default.Layers), Triple("shelf", "Drop zone", Icons.Default.Inbox), Triple("settings", "Settings", Icons.Default.Settings))
    ModalBottomSheet(close, containerColor = cs.surfaceContainer, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            grid.chunked(4).forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { r.forEach { (id, l, ic) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { go(id) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(54.dp).background(cs.background, RoundedCornerShape(18.dp)), Alignment.Center) { Icon(ic, null, Modifier.size(24.dp), cs.primary) }
                    Text(l, Modifier.padding(top = 6.dp), fontSize = 11.sp, maxLines = 1, color = cs.onSurfaceVariant)
                } } } }
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = cs.outline)
            @Composable fun row(l: String, ic: ImageVector, f: () -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = f).padding(horizontal = 10.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(ic, null, Modifier.size(22.dp), cs.onSurfaceVariant); Spacer(Modifier.width(16.dp)); Text(l, fontSize = 15.sp)
            }
            rows.forEach { (id, l, ic) -> if (a[id] != null) row(l, ic) { go(id) } }
            if (arc) row("Extract archive", Icons.Default.Unarchive) { close(); vm.extract(t.path) }
            if (vm.inVault()) {
                val sid = t.path.removePrefix("vlt://").substringBefore('/').toLongOrNull() ?: 0L
                row("Lock vault", Icons.Default.Lock) { close(); vm.closeVault(sid) }
                row("Decrypt & restore folder", Icons.Default.LockOpen) { close(); vm.restoreVault(sid) }
            }
        }
    }
}

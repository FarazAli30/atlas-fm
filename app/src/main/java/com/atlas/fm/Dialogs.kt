@file:OptIn(ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

sealed interface D {
    data class Ren(val i: Item) : D
    data class Bat(val l: List<Item>) : D
    data class New(val dir: Boolean) : D
    data class Props(val i: Item) : D
    data class Tag(val i: Item) : D
    data class Wheel(val i: Item) : D
    data class Lck(val i: Item) : D
    data class Vault(val i: Item) : D
    data class Conflict(val l: List<Item>, val dest: String, val move: Boolean, val names: List<String>) : D
    data class Del(val l: List<Item>) : D
    data class Ctx(val l: List<Item>) : D
    data class Ring(val l: List<Item>) : D
    data class Conn(val c: com.atlas.fm.Conn?) : D
    data class KeyCap(val id: String) : D
    data object Sorting : D
    data object Cmd : D
    data object Jump : D
    data object Prefs : D
    data object Theme : D
    data object Profiles : D
    data object Conns : D
}

@Composable fun Inp(title: String, init: String, x: () -> Unit, pw: Boolean = false, ok: (String) -> Unit) {
    var v by remember { mutableStateOf(init) }
    AlertDialog(x, confirmButton = { TextButton({ if (v.isNotBlank()) { ok(v.trim()); x() } }) { Text("OK") } }, dismissButton = { TextButton(x) { Text("Cancel") } }, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, singleLine = true, visualTransformation = if (pw) PasswordVisualTransformation() else VisualTransformation.None) })
}

@Composable fun Dialogs(vm: VM) {
    val t = vm.tab; val x = { vm.dlg = null }
    when (val d = vm.dlg) {
        is D.Ren -> Inp("Rename", d.i.name, x) { vm.rename(d.i, it) }
        is D.Bat -> BatchDlg(vm, d.l, x)
        is D.New -> Inp(if (d.dir) "New folder" else "New file", "", x) { vm.create(it, d.dir) }
        is D.Props -> Props(vm, d.i, x)
        is D.Tag -> AlertDialog(x, confirmButton = {}, dismissButton = { TextButton(x) { Text("Cancel") } }, title = { Text("Tag") }, text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TC.forEachIndexed { n, col -> Box(Modifier.padding(3.dp).size(32.dp).background(col, CircleShape).clickable { vm.tag(d.i.path, n); t.sel.clear(); x() }) }
                Icon(Icons.Default.Close, null, Modifier.padding(3.dp).size(32.dp).clickable { vm.tag(d.i.path, -1); t.sel.clear(); x() })
            }
        })
        is D.Wheel -> ConvWheel(vm, d.i, x)
        is D.Ring -> QuickRing(vm, d.l, x)
        is D.Ctx -> CtxMenu(vm, d.l, x)
        is D.Lck -> Inp("Vault password (12+ characters)", "", x, true) { vm.lockFolder(d.i, it); t.sel.clear() }
        is D.Vault -> Inp("Unlock “${d.i.name}”", "", x, true) { vm.openVault(d.i, it) }
        is D.Conflict -> AlertDialog(x, title = { Text("${d.names.size} item(s) already exist") }, text = { Text(d.names.take(4).joinToString("\n") + if (d.names.size > 4) "\n…" else "") },
            confirmButton = { TextButton({ x(); vm.transfer(d.l, d.dest, d.move, 1) }) { Text("Replace") } },
            dismissButton = { Row { TextButton({ x(); vm.transfer(d.l, d.dest, d.move, 0) }) { Text("Keep both") }; TextButton({ x(); vm.transfer(d.l, d.dest, d.move, 2) }) { Text("Skip") } } })
        is D.Del -> AlertDialog(x, title = { Text(if (d.l.any { it.rem } || d.l.all { it.path.startsWith(vm.trash + "/") } || vm.b("notrash", false)) "Delete ${d.l.size} permanently?" else "Move ${d.l.size} to trash?") },
            confirmButton = { TextButton({ vm.del(d.l); x() }) { Text("Delete") } }, dismissButton = { TextButton(x) { Text("Cancel") } })
        D.Sorting -> AlertDialog(x, confirmButton = { TextButton(x) { Text("Done") } }, title = { Text("Sort by") }, text = {
            Column {
                Srt.entries.forEach { s -> Row(Modifier.fillMaxWidth().clickable { vm.setSort(s, vm.asc) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(vm.sort == s, { vm.setSort(s, vm.asc) }); Text(s.name) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Ascending", Modifier.weight(1f)); Switch(vm.asc, { vm.setSort(vm.sort, it) }) }
            }
        })
        D.Cmd -> Palette(vm, x)
        D.Jump -> Jump(vm, x)
        D.Prefs -> SettingsDlg(vm, x)
        D.Theme -> ThemeEditor(vm, x)
        D.Profiles -> Profiles(vm, x)
        D.Conns -> ConnList(vm, x)
        is D.Conn -> ConnDlg(vm, d.c, x)
        is D.KeyCap -> KeyCap(vm, d.id) { vm.dlg = D.Prefs }
        null -> {}
    }
    vm.pv?.let { QuickLook(vm, it) { vm.pv = null } }
    vm.arcAsk?.let { a -> Inp("Archive password", "", { vm.arcAsk = null }, true) { vm.arcPassword(a, it) } }
    vm.ask?.let { Inp("Password", "", { vm.ask = null }, true) { vm.unlock(it) } }
}

@Composable fun Props(vm: VM, i: Item, x: () -> Unit) {
    val sz by produceState(-1L, i) {
        value = if (i.arc || i.rem) i.size else withContext(Dispatchers.IO) { Native.sf(-1L) { Native.dirSize(i.path) }.takeIf { it >= 0 } ?: i.file.walkTopDown().sumOf { it.length() } }
    }
    AlertDialog(x, confirmButton = { TextButton(x) { Text("Close") } }, title = { Text(i.name) }, text = {
        Column {
            Text(i.path, fontSize = 12.sp)
            Text("Size: " + if (sz < 0) "…" else Fs.fmt(sz))
            if (i.mod > 0) Text("Modified: " + Fs.date(i.mod))
            Text("Type: " + if (i.dir) "Folder" else if (i.rem || i.arc) i.ext.uppercase() else Fs.mime(i.file))
        }
    })
}

private fun batchName(i: Item, n: Int, pat: String, find: String, rep: String, rx: Boolean, cs: Int, start: Int, step: Int): String {
    val base = i.name.substringBeforeLast('.', i.name); val ext = if (i.name.contains('.') && !i.dir) i.name.substringAfterLast('.') else ""
    var r = Regex("\\{n(?::(\\d+))?}").replace(pat) { m -> (start + n * step).toString().padStart(m.groupValues[1].toIntOrNull() ?: 1, '0') }
        .replace("{name}", base).replace("{ext}", ext).replace("{parent}", File(i.path).parentFile?.name ?: "")
        .replace("{date}", java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(i.mod))
    if (find.isNotEmpty()) r = runCatching { if (rx) r.replace(Regex(find), rep) else r.replace(find, rep) }.getOrDefault(r)
    r = when (cs) { 1 -> r.lowercase(); 2 -> r.uppercase(); 3 -> r.split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }; else -> r }
    return if (pat.contains("{ext}") || ext.isEmpty()) r else "$r.$ext"
}

@Composable fun BatchDlg(vm: VM, l: List<Item>, x: () -> Unit) {
    var pat by remember { mutableStateOf("{name}") }; var find by remember { mutableStateOf("") }; var rep by remember { mutableStateOf("") }
    var rx by remember { mutableStateOf(false) }; var cs by remember { mutableIntStateOf(0) }; var st by remember { mutableStateOf("1") }; var sp by remember { mutableStateOf("1") }
    val out = l.mapIndexed { n, i -> i to batchName(i, n, pat, find, rep, rx, cs, st.toIntOrNull() ?: 1, sp.toIntOrNull() ?: 1) }
    val bad = out.map { it.second }.toSet().size != out.size || out.any { it.second.isBlank() || '/' in it.second }
    AlertDialog(x, title = { Text("Batch rename") }, confirmButton = { TextButton({ vm.batch(out.map { it.first.file to it.second }); vm.tab.sel.clear(); x() }, enabled = !bad) { Text("Rename") } }, dismissButton = { TextButton(x) { Text("Cancel") } }, text = {
        Column {
            OutlinedTextField(pat, { pat = it }, Modifier.fillMaxWidth(), label = { Text("Pattern: {name} {n:3} {date} {parent} {ext}") }, singleLine = true)
            Row { OutlinedTextField(find, { find = it }, Modifier.weight(1f), label = { Text("Find") }, singleLine = true); Spacer(Modifier.width(6.dp)); OutlinedTextField(rep, { rep = it }, Modifier.weight(1f), label = { Text("Replace") }, singleLine = true) }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(rx, { rx = it }); Text("Regex", fontSize = 12.sp); Spacer(Modifier.width(8.dp))
                listOf("Aa", "a", "A", "Ab").forEachIndexed { n, s -> FilterChip(cs == n, { cs = n }, { Text(s) }, Modifier.padding(end = 4.dp)) } }
            Row { OutlinedTextField(st, { st = it }, Modifier.weight(1f), label = { Text("Start") }, singleLine = true); Spacer(Modifier.width(6.dp)); OutlinedTextField(sp, { sp = it }, Modifier.weight(1f), label = { Text("Step") }, singleLine = true) }
            if (bad) Text("Names must be unique and valid", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            LazyColumn(Modifier.heightIn(max = 180.dp)) { items(out) { (i, n) -> Text("${i.name} → $n", fontSize = 11.sp, maxLines = 1, overflow = Ell) } }
        }
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CtxMenu(vm: VM, l: List<Item>, x: () -> Unit) {
    val c = LocalContext.current; var q by remember { mutableStateOf("") }; val one = l.singleOrNull(); val arc = l.any { it.arc }; val loc = l.none { it.rem || it.arc }
    val cb = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val a = buildList<Pair<String, () -> Unit>> {
        if (one != null) add("Open" to { vm.tab.sel.clear(); vm.tap(one, c) })
        if (one != null && vm.previewable(one)) add("Quick Look" to { vm.quick(one) })
        if (one != null && !one.dir && loc) add("Open with…" to { Fs.open(c, one.file, true) })
        if (one != null && one.dir && !arc) { add("Open in new tab" to { vm.newTab(one.path) }); add("Paste into folder" to { vm.transfer(vm.clip, one.path, vm.cut) }) }
        if (!arc) {
            add("Copy" to { vm.copySys(l); vm.tab.sel.clear() }); add("Cut" to { vm.clip = l; vm.cut = true; vm.tab.sel.clear() })
            add("Delete" to { vm.dlg = D.Del(l) }); add("Park in drop zone" to { vm.park(l) })
            if (one != null) add("Rename" to { vm.dlg = D.Ren(one) }) else add("Batch rename" to { vm.dlg = D.Bat(l) })
            if (loc) add("Compress to ZIP" to { vm.zip(l); vm.tab.sel.clear() })
            if (loc && l.any { !it.dir }) add("Share…" to { Fs.share(c, l.map { it.file }) })
            if (one != null) add("Tag" to { vm.dlg = D.Tag(one) })
            if (one != null && Convert.targets(one).isNotEmpty()) add("Convert…" to { vm.dlg = D.Wheel(one) })
        }
        if (one != null && loc && !one.dir && (one.ext in IMG || one.ext in AUD)) add("Use as… (wallpaper, ringtone)" to { Fs.useAs(c, one.file) })
        if (one != null && loc && !one.dir && (one.ext in IMG || one.ext == "pdf")) add("Print…" to { Fs.print(c, one.file) })
        if (one != null && loc && Fs.isArc(one.name)) add("Extract here" to { vm.extract(one.path); vm.tab.sel.clear() })
        if (one != null && loc && one.ext in setOf("zip", "atx")) add("Install as extension" to { vm.installExt(one.file) })
        if (one != null && one.vault) add("Unlock vault…" to { vm.dlg = D.Vault(one) })
        if (one != null && one.dir && !arc && !one.vault && !vm.inVault()) { add((if (one.path in vm.favs) "Remove favorite" else "Add favorite") to { vm.fav(one.path) }); if (one.path in vm.locks) add("Remove old password lock" to { vm.unlockFolder(one.path) }); add("Encrypt as private vault…" to { vm.dlg = D.Lck(one) }) }
        if (one != null) { add("Copy path" to { cb.setPrimaryClip(ClipData.newPlainText("path", one.path)) }); add("Properties" to { vm.dlg = D.Props(one) }) }
        Exts.active().forEach { e -> addAll(e.itemActs(vm, l)) }
    }
    val hits = rk(q, a) { it.first }; val cs = MaterialTheme.colorScheme
    ModalBottomSheet(x, containerColor = cs.surfaceContainer, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (one != null) { Ico(vm, one, 48.dp); Spacer(Modifier.width(14.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(one?.name ?: "${l.size} items selected", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = Ell)
                    if (one != null) Text(listOf(if (one.dir) "" else Fs.fmt(one.size), Fs.date(one.mod)).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
            if (a.size > 12) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged { vm.typing = it.isFocused }, shape = RoundedCornerShape(16.dp), placeholder = { Text("Filter actions") }, singleLine = true)
            HorizontalDivider(Modifier.padding(top = 8.dp), color = cs.outline)
            LazyColumn(Modifier.heightIn(max = 460.dp), contentPadding = PaddingValues(8.dp)) {
                items(hits) { (n, f) ->
                    val col = if (n == "Delete") cs.error else cs.onSurface
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { x(); f() }.padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(aic(n), null, Modifier.size(22.dp), if (n == "Delete") cs.error else cs.onSurfaceVariant); Spacer(Modifier.width(16.dp)); Text(n, fontSize = 15.sp, color = col)
                    }
                }
            }
        }
    }
}

fun aic(n: String) = when {
    n.startsWith("Open in new") || n.startsWith("Open with") -> Icons.Default.OpenInNew
    n.startsWith("Open") -> Icons.Default.FolderOpen
    n == "Quick Look" -> Icons.Default.Visibility
    n.startsWith("Paste") -> Icons.Default.ContentPaste
    n == "Copy path" -> Icons.Default.Link
    n == "Copy" -> Icons.Default.ContentCopy
    n == "Cut" -> Icons.Default.ContentCut
    n == "Delete" -> Icons.Default.Delete
    n.startsWith("Park") -> Icons.Default.Inbox
    n == "Rename" || n == "Batch rename" -> Icons.Default.DriveFileRenameOutline
    n.startsWith("Compress") -> Icons.Default.FolderZip
    n.startsWith("Share") -> Icons.Default.Share
    n == "Tag" -> Icons.Default.Label
    n.startsWith("Convert") -> Icons.Default.Autorenew
    n.startsWith("Use as") -> Icons.Default.Wallpaper
    n.startsWith("Print") -> Icons.Default.Print
    n.startsWith("Extract") -> Icons.Default.Unarchive
    n.startsWith("Install") -> Icons.Default.Extension
    n.startsWith("Unlock") -> Icons.Default.LockOpen
    n.contains("favorite") -> Icons.Default.Star
    n.startsWith("Encrypt") || n.contains("lock") -> Icons.Default.Lock
    n == "Properties" -> Icons.Default.Info
    else -> Icons.Default.Bolt
}

@Composable fun Palette(vm: VM, x: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val all = remember { vm.acts() }
    val ds by produceState(emptyList<Item>(), q) {
        value = if (q.length < 2) emptyList() else {
            delay(80)
            withContext(Dispatchers.IO) { Native.lines(Native.sf("") { Native.indexQuery(q, 8, 1, "", vm.blocked().joinToString("\n")).ifEmpty { Native.search(vm.root, q, 60, vm.hidden, vm.blocked().joinToString("\n")) } }).map { Fs.item(File(it)) }.filter { it.dir }.take(8) }
        }
    }
    val hits = rk(q, all) { it.title }.take(10)
    Dialog(x, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(12.dp).onFocusChanged { vm.typing = it.isFocused }, placeholder = { Text("Command or folder…") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    items(hits) { a -> ListItem({ Text(a.title) }, Modifier.clickable { x(); a.run() }, leadingContent = { Icon(Icons.Default.Search, null) }, trailingContent = (vm.keys[a.id] ?: a.def)?.let { k -> { Text(k, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } }) }
                    items(ds) { i -> ListItem({ Text(i.name) }, Modifier.clickable { x(); vm.go(i.path) }, supportingContent = { Text(i.path, maxLines = 1, overflow = Ell) }, leadingContent = { Icon(Icons.Default.Folder, null) }) }
                }
            }
        }
    }
}

@Composable fun Jump(vm: VM, x: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val rs by produceState(emptyList<String>(), q) {
        value = withContext(Dispatchers.IO) {
            val rec = rk(q, vm.st.recents().filter { File(it).isDirectory }) { File(it).name }.take(6)
            if (q.isBlank()) rec.take(12) else {
                delay(50)
                val ix = Native.lines(Native.sf("") { Native.indexQuery(q, 25, 1, "", vm.blocked().joinToString("\n")) }).ifEmpty { Native.lines(Native.sf("") { Native.search(vm.root, q, 60, vm.hidden, vm.blocked().joinToString("\n")) }).filter { File(it).isDirectory } }
                (rec + ix).distinct().take(25)
            }
        }
    }
    Dialog(x, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(12.dp).onFocusChanged { vm.typing = it.isFocused }, placeholder = { Text("Jump to folder…") }, singleLine = true, leadingIcon = { Icon(Icons.Default.FolderOpen, null) })
                LazyColumn(Modifier.heightIn(max = 440.dp)) { items(rs) { p -> ListItem({ Text(p.substringAfterLast('/').ifEmpty { "/" }) }, Modifier.clickable { x(); vm.go(p) }, supportingContent = { Text(p.removePrefix(vm.root), maxLines = 1, overflow = Ell) }, leadingContent = { Icon(Icons.Default.Folder, null) }) } }
            }
        }
    }
}

@Composable fun Profiles(vm: VM, x: () -> Unit) {
    var n by remember { mutableStateOf("") }
    AlertDialog(x, confirmButton = { TextButton(x) { Text("Close") } }, title = { Text("Workspace profiles") }, text = {
        Column {
            vm.profiles.keys.sorted().forEach { p -> ListItem({ Text(p) }, Modifier.clickable { vm.loadProfile(p); x() }, trailingContent = { IconButton({ vm.delProfile(p) }) { Icon(Icons.Default.Delete, null) } }) }
            if (vm.profiles.isEmpty()) Text("No profiles yet. Save the current tabs and split layout below.", fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(n, { n = it }, Modifier.weight(1f), label = { Text("Profile name") }, singleLine = true)
                TextButton({ if (n.isNotBlank()) { vm.saveProfile(n.trim()); n = "" } }) { Text("Save") }
            }
        }
    })
}

@Composable fun KeyCap(vm: VM, id: String, back: () -> Unit) {
    Dialog(back) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, modifier = Modifier.focusableKey { combo -> vm.keys = (vm.keys + (id to combo)).also { vm.st.setKeys(it) }; back() }) {
            Column(Modifier.padding(24.dp)) {
                Text("Press the new shortcut", style = MaterialTheme.typography.titleMedium)
                Text(vm.acts().firstOrNull { it.id == id }?.title ?: id, fontSize = 13.sp)
                TextButton({ vm.keys = (vm.keys - id).also { vm.st.setKeys(it) }; back() }) { Text("Reset to default") }
            }
        }
    }
}


@Composable private fun Modifier.focusableKey(f: (String) -> Unit): Modifier {
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    return this.focusRequester(fr).focusable().onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent
        if (n.action != android.view.KeyEvent.ACTION_DOWN || n.keyCode in setOf(57, 58, 59, 60, 113, 114, 117, 118)) return@onPreviewKeyEvent false
        val k = android.view.KeyEvent.keyCodeToString(n.keyCode).removePrefix("KEYCODE_").lowercase().removePrefix("dpad_").let { when (it) { "forward_del" -> "delete"; "del" -> "backspace"; else -> it } }
        f(norm(listOfNotNull(if (n.isCtrlPressed) "ctrl" else null, if (n.isAltPressed) "alt" else null, if (n.isShiftPressed) "shift" else null, if (n.isMetaPressed) "meta" else null, k).joinToString("+"))); true
    }
}

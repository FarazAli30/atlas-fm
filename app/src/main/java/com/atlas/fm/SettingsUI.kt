@file:OptIn(ExperimentalMaterial3Api::class)
package com.atlas.fm
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private class SI(val title: String, val tags: String, val body: @Composable () -> Unit)

@Composable fun SettingsDlg(vm: VM, x: () -> Unit) {
    var q by remember { mutableStateOf("") }
    @Composable fun sw(t: String, v: Boolean, f: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f)); Switch(v, f) }
    val acts = remember { vm.acts() }
    val l = listOf(
        SI("Theme", "appearance dark light glass nord dracula rose pine ember colors") {
            THEMES.forEachIndexed { n, s -> Row(Modifier.fillMaxWidth().clickable { vm.updateTheme(n) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(vm.theme == n, { vm.updateTheme(n) }); Text(s) } }
            TextButton({ vm.dlg = D.Theme }) { Text("Theme editor…") }
        },
        SI("Show hidden files", "dotfiles") { sw("Show hidden files", vm.hidden) { vm.updateHidden(it) } },
        SI("Default view", "grid list details miller tree") {
            Text("New tabs open with this view; each tab remembers its own.", fontSize = 12.sp)
            Row { V.entries.forEach { v -> FilterChip(vm.st.view == v.name, { vm.st.view = v.name; vm.pref("dv", v.name) }, { Text(v.name) }, Modifier.padding(end = 4.dp)) } }
        },
        SI("Use trash for delete", "permanent recycle") { sw("Move deleted files to trash", !vm.b("notrash", false)) { vm.pref("notrash", !it) } },
        SI("Restore session", "tabs split relaunch startup") { sw("Restore tabs and split layout on launch", vm.b("restore", true)) { vm.pref("restore", it) } },
        SI("Workspace profiles", "save switch layouts") { TextButton({ vm.dlg = D.Profiles }) { Text("Manage profiles…") } },
        SI("Connections", "cloud network smb sftp ftp webdav drive dropbox onedrive mount") { TextButton({ vm.dlg = D.Conns }) { Text("Manage connections…") } },
        SI("Search index", "indexing fuzzy fast rebuild") {
            Text(if (Idx.busy) "Indexing…" else "${Idx.n} items indexed", fontSize = 13.sp)
            TextButton({ Idx.rebuild(vm.getApplication(), vm.viewModelScope0(), vm.root, vm.hidden) }) { Text("Rebuild now") }
        },
        SI("Keyboard shortcuts", "keybindings hotkeys remap keys") {
            Text("Hardware keyboard shortcuts. Tap to remap.", fontSize = 12.sp)
            acts.forEach { a -> Row(Modifier.fillMaxWidth().clickable { vm.dlg = D.KeyCap(a.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(a.title, Modifier.weight(1f), fontSize = 13.sp); Text(vm.keys[a.id] ?: a.def ?: "—", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) } }
            TextButton({ vm.keys = emptyMap(); vm.st.setKeys(emptyMap()) }) { Text("Reset all shortcuts") }
        },
        SI("Extensions", "plugins sdk pandoc opus icons thumbnails cloud documents") {
            Exts.all.forEach { e -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(e.name); Text(e.desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (e is Decl) IconButton({ Exts.remove(e) }) { Icon(Icons.Default.Delete, null) }
                Switch(Exts.on(e), { Exts.set(e, it) }) } }
            Text("Install a declarative extension by opening its .zip in the file manager → Install as extension.", fontSize = 11.sp)
        },
        SI("Icon packs", "vscode vsix material icon theme") {
            Text("Open a .vsix icon theme in the file manager and choose “Install as icon pack”.", fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().clickable { IconExt.select("") }, verticalAlignment = Alignment.CenterVertically) { RadioButton(IconExt.active.isEmpty(), { IconExt.select("") }); Text("Default") }
            IconExt.packs().forEach { n -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { RadioButton(IconExt.active == n, { IconExt.select(n) }); Text(n, Modifier.weight(1f)); IconButton({ IconExt.remove(n) }) { Icon(Icons.Default.Delete, null) } } }
        },
        SI("Cloud client IDs", "oauth google drive onedrive dropbox") {
            listOf("gdrive" to "Google Drive", "onedrive" to "OneDrive", "dropbox" to "Dropbox").forEach { (k, n) ->
                var v by remember { mutableStateOf(vm.set["cid.$k"] ?: "") }
                OutlinedTextField(v, { v = it; vm.pref("cid.$k", it) }, Modifier.fillMaxWidth().padding(vertical = 2.dp), label = { Text("$n client ID") }, singleLine = true)
            }
        },
        SI("About", "version native core") { Text(if (Native.ok) "Native core loaded" else "Native core not loaded", color = if (Native.ok) Color.Unspecified else MaterialTheme.colorScheme.error) }
    ).let { rk(q, it) { s -> s.title + " " + s.tags } }
    Dialog(x, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(x) { Icon(Icons.Default.ArrowBack, null) }
                    OutlinedTextField(q, { q = it }, Modifier.weight(1f).padding(end = 12.dp).onFocusChanged { vm.typing = it.isFocused }, placeholder = { Text("Search settings…") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                    items(l) { s -> Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f), RoundedCornerShape(12.dp)).padding(12.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); s.body() } }
                }
            }
        }
    }
}

@Composable fun ThemeEditor(vm: VM, x: () -> Unit) {
    var p by remember { mutableStateOf(vm.custom) }; var ver by remember { mutableIntStateOf(0) }
    fun up(n: Pal) { p = n; vm.updateCustom(n) }
    val fields = listOf("Background" to p.bg, "Text" to p.fg, "Accent" to p.pri, "Accent text" to p.onPri, "Surface" to p.muted, "Muted text" to p.mutedFg, "Border" to p.line)
    AlertDialog(x, confirmButton = { TextButton(x) { Text("Done") } }, title = { Text("Theme editor") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Start from", fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState())) { PALS.forEach { (k, v) -> AssistChip({ ver++; up(v) }, { Text(THEMES[k]) }, Modifier.padding(end = 4.dp)) } }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Dark", Modifier.weight(1f)); Switch(p.dark, { up(Pal(it, p.bg, p.fg, p.pri, p.onPri, p.muted, p.mutedFg, p.line, p.glass)) }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Glass (translucent)", Modifier.weight(1f)); Switch(p.glass, { up(Pal(p.dark, p.bg, p.fg, p.pri, p.onPri, p.muted, p.mutedFg, p.line, it)) }) }
            fields.forEachIndexed { n, (label, c) ->
                var t by remember(ver) { mutableStateOf(hs(c)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp).background(Color(c.toInt()), RoundedCornerShape(6.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)))
                    OutlinedTextField(t, { v -> t = v; val h = hx(v); if (h >= 0) up(when (n) {
                        0 -> Pal(p.dark, h, p.fg, p.pri, p.onPri, p.muted, p.mutedFg, p.line, p.glass); 1 -> Pal(p.dark, p.bg, h, p.pri, p.onPri, p.muted, p.mutedFg, p.line, p.glass)
                        2 -> Pal(p.dark, p.bg, p.fg, h, p.onPri, p.muted, p.mutedFg, p.line, p.glass); 3 -> Pal(p.dark, p.bg, p.fg, p.pri, h, p.muted, p.mutedFg, p.line, p.glass)
                        4 -> Pal(p.dark, p.bg, p.fg, p.pri, p.onPri, h, p.mutedFg, p.line, p.glass); 5 -> Pal(p.dark, p.bg, p.fg, p.pri, p.onPri, p.muted, h, p.line, p.glass)
                        else -> Pal(p.dark, p.bg, p.fg, p.pri, p.onPri, p.muted, p.mutedFg, h, p.glass) }) },
                        Modifier.weight(1f).padding(start = 8.dp, top = 2.dp), label = { Text(label) }, singleLine = true)
                }
            }
            Text("Hex: #RRGGBB or #RRGGBBAA (alpha for glass)", fontSize = 11.sp)
        }
    })
}

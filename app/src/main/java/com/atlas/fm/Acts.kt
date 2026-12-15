package com.atlas.fm
import android.app.Application

fun VM.acts(): List<Act> {
    val c = getApplication<Application>()
    fun sel() = selected()
    fun one() = sel().singleOrNull()
    val l = mutableListOf(
        Act("palette", "Command palette", "ctrl+shift+p") { dlg = D.Cmd },
        Act("jump", "Quick folder jump", "ctrl+k") { dlg = D.Jump },
        Act("newtab", "New tab", "ctrl+t") { newTab() },
        Act("closetab", "Close tab", "ctrl+w") { closeTab(panes[ap], panes[ap].cur) },
        Act("reopen", "Reopen closed tab", "ctrl+shift+t") { reopen() },
        Act("nexttab", "Next tab", "ctrl+tab") { nextTab(1) },
        Act("prevtab", "Previous tab", "ctrl+shift+tab") { nextTab(-1) },
        Act("split", "Toggle split pane (side by side)", "ctrl+backslash") { split(true) },
        Act("splitv", "Toggle split pane (stacked)", null) { split(false) },
        Act("movetab", "Move tab to other pane", null) { moveTab(panes[ap], panes[ap].cur) },
        Act("quicklook", "Quick Look", "space") { if (pv != null) pv = null else one()?.takeIf { previewable(it) }?.let { quick(it) } },
        Act("ring", "Quick actions ring", "q") { if (sel().isNotEmpty()) dlg = D.Ring(sel()) },
        Act("ctx", "Context menu", "shift+f10") { if (sel().isNotEmpty()) dlg = D.Ctx(sel()) },
        Act("refresh", "Refresh", "f5") { refresh() },
        Act("rename", "Rename", "f2") { one()?.let { dlg = D.Ren(it) } ?: sel().takeIf { it.size > 1 }?.let { dlg = D.Bat(it) } },
        Act("batch", "Batch rename", null) { sel().takeIf { it.isNotEmpty() }?.let { dlg = D.Bat(it) } },
        Act("delete", "Delete", "delete") { sel().takeIf { it.isNotEmpty() }?.let { dlg = D.Del(it) } },
        Act("copy", "Copy", "ctrl+c") { sel().takeIf { it.isNotEmpty() }?.let { copySys(it); tab.sel.clear() } },
        Act("cut", "Cut", "ctrl+x") { sel().takeIf { it.isNotEmpty() }?.let { clip = it; cut = true; tab.sel.clear() } },
        Act("paste", "Paste", "ctrl+v") { if (clip.isNotEmpty()) paste() },
        Act("selectall", "Select all", "ctrl+a") { selectAll() },
        Act("undo", "Undo", "ctrl+z") { undoLast() },
        Act("back", "Go back", "alt+left") { back() },
        Act("forward", "Go forward", "alt+right") { fwd() },
        Act("up", "Go up", "alt+up") { up() },
        Act("home", "Go to internal storage", null) { go(root) },
        Act("trash", "Open trash", null) { go(trash) },
        Act("open", "Open", "enter") { one()?.let { tab.sel.clear(); tap(it, c) } },
        Act("search", "Search", "ctrl+f") { sOn = true },
        Act("newfolder", "New folder", "ctrl+shift+n") { dlg = D.New(true) },
        Act("newfile", "New file", "ctrl+n") { dlg = D.New(false) },
        Act("hidden", "Toggle hidden files", "ctrl+h") { updateHidden(!hidden) },
        Act("props", "Properties", "alt+enter") { one()?.let { dlg = D.Props(it) } },
        Act("sort", "Sort…", null) { dlg = D.Sorting },
        Act("settings", "Settings", "ctrl+comma") { dlg = D.Prefs },
        Act("themes", "Theme editor", null) { dlg = D.Theme },
        Act("profiles", "Workspace profiles", "ctrl+shift+o") { dlg = D.Profiles },
        Act("conns", "Connections (cloud & network)", null) { dlg = D.Conns },
        Act("shelf", "Toggle floating drop zone", "ctrl+shift+d") { shelfOn = !shelfOn },
        Act("park", "Park selection in drop zone", null) { park(sel()) },
        Act("treemap", "Disk space treemap", null) { scr = "treemap" },
        Act("junk", "Junk & clutter cleanup", null) { scr = "junk" },
        Act("dupes", "Duplicate finder", null) { scr = "dupes" },
        Act("large", "Large files", null) { scr = "large" },
        Act("reindex", "Rebuild search index", null) { Idx.rebuild(c, viewModelScope0(), root, hidden) },
        Act("zip", "Compress to ZIP", null) { sel().takeIf { it.isNotEmpty() }?.let { zip(it); tab.sel.clear() } },
        Act("extract", "Extract archive here", null) { (one()?.path ?: tab.path).takeIf { Fs.isArc(it.substringBefore("!/")) }?.let { extract(it) } },
        Act("fav", "Toggle favorite", null) { one()?.takeIf { it.dir }?.let { fav(it.path) } }
    )
    V.entries.forEachIndexed { n, v -> l.add(Act("view.${v.name}", "View: ${v.name}", "ctrl+${n + 1}") { setView(v) }) }
    Exts.active().forEach { e -> if (e is Decl) { } }
    return l
}

package com.atlas.fm
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File

enum class V { Grid, List, Details, Miller, Tree }

class Tb(p: String, v: V) {
    var path by mutableStateOf(p)
    var view by mutableStateOf(v)
    var items by mutableStateOf(listOf<Item>())
    var cols by mutableStateOf(listOf<Pair<String, List<Item>>>())
    var tree by mutableStateOf(listOf<Pair<Item, Int>>())
    var results by mutableStateOf<List<Item>?>(null)
    var q by mutableStateOf("")
    val exp = mutableStateListOf<String>()
    val sel = mutableStateListOf<String>()
    val back = mutableStateListOf<String>()
    val fwd = mutableStateListOf<String>()
    val title get() = (if (path.contains("!/")) path.substringAfter("!/").trim('/').ifEmpty { path.substringBefore("!/") } else path).substringAfterLast('/').ifEmpty { "/" }
}

class Pane {
    val tabs = mutableStateListOf<Tb>()
    var cur by mutableIntStateOf(0)
    val tab get() = tabs[cur]
}

class VM(a: Application) : AndroidViewModel(a) {
    val st = Store(a)
    val root: String = Environment.getExternalStorageDirectory().absolutePath
    val trash = "$root/.AtlasTrash"
    val panes = mutableStateListOf(Pane().apply { tabs.add(Tb(root, V.valueOf(st.view))) })
    var ap by mutableIntStateOf(0)
    val tab get() = panes[ap].tab
    var clip by mutableStateOf(listOf<Item>())
    var cut = false
    var hidden by mutableStateOf(st.hidden)
    var sort by mutableStateOf(Srt.valueOf(st.sort))
    var asc by mutableStateOf(true)
    var theme by mutableIntStateOf(st.theme)
    var msg by mutableStateOf<String?>(null)
    var pv by mutableStateOf<Item?>(null)
    var ask by mutableStateOf<String?>(null)
    var favs by mutableStateOf(st.favs())
    var tags by mutableStateOf(st.tags())
    var locks by mutableStateOf(st.locks())
    private val undo = ArrayDeque<Pair<String, () -> Unit>>()
    private val closed = ArrayDeque<String>()
    private val unl = mutableSetOf<String>()
    private val cache = HashMap<String, List<Triple<String, Long, Boolean>>>()
    private var sj: Job? = null

    fun all(t: Tb = tab): List<Item> = t.results ?: when (t.view) { V.Tree -> t.tree.map { it.first }; V.Miller -> t.cols.flatMap { it.second }; else -> t.items }
    fun selected(t: Tb = tab) = all(t).filter { it.path in t.sel }
    fun selectAll() { tab.sel.clear(); tab.sel.addAll(all().map { it.path }) }

    private fun flat(p: String, d: Int, e: List<String>): List<Pair<Item, Int>> =
        Fs.list(p, hidden, sort, asc).flatMap { listOf(it to d) + if (it.dir && it.path in e) flat(it.path, d + 1, e) else emptyList() }

    private fun miller(p: String): List<Pair<String, List<Item>>> {
        val parts = mutableListOf<String>(); var f: File? = File(p)
        while (f != null && f.path.length >= root.length) { parts.add(0, f.path); f = f.parentFile }
        if (parts.isEmpty()) parts.add(p)
        return parts.takeLast(4).map { it to Fs.list(it, hidden, sort, asc) }
    }

    private fun arc(p: String): List<Item> {
        val a = p.substringBefore("!/"); val i = p.substringAfter("!/").trim('/'); val pre = if (i.isEmpty()) "" else "$i/"
        val es = cache.getOrPut(a) {
            Native.sf("") { Native.archiveList(a) }.lines().filter { it.isNotEmpty() }.mapNotNull { l ->
                val s = l.split('\t'); if (s.size < 3) null else Triple(s[0], s[1].toLongOrNull() ?: 0L, s[2] == "1")
            }
        }
        val seen = LinkedHashMap<String, Item>()
        for ((n, sz, d) in es) {
            if (!n.startsWith(pre) || n == pre) continue
            val r = n.removePrefix(pre); val nm = r.substringBefore('/'); val isD = d || r.trimEnd('/').contains('/')
            if (nm.isNotEmpty()) seen.putIfAbsent(nm, Item("$a!/$pre$nm", nm, isD, if (isD) 0 else sz, 0, true))
        }
        return seen.values.sortedWith(compareBy<Item> { !it.dir }.thenBy { it.name.lowercase() })
    }

    fun load(t: Tb) {
        viewModelScope.launch {
            val p = t.path; val v = t.view; val ex = t.exp.toList(); val isA = p.contains("!/")
            val r = withContext(Dispatchers.IO) {
                Triple(
                    if (isA) arc(p) else Fs.list(p, hidden, sort, asc),
                    if (v == V.Miller && !isA) miller(p) else emptyList(),
                    if (v == V.Tree && !isA) flat(p, 0, ex) else emptyList()
                )
            }
            if (t.path == p) { t.items = r.first; t.cols = r.second; t.tree = r.third }
        }
    }

    fun refresh() { panes.forEach { pn -> pn.tabs.forEach { load(it) } } }

    fun parent(p: String): String? = if (!p.contains("!/")) File(p).parent else {
        val a = p.substringBefore("!/"); val i = p.substringAfter("!/").trimEnd('/')
        if (i.isEmpty()) File(a).parent else "$a!/" + i.substringBeforeLast('/', "")
    }

    fun go(p: String, t: Tb = tab, push: Boolean = true) {
        if (p in locks && p !in unl) { ask = p; return }
        if (push && p != t.path) { t.back.add(t.path); t.fwd.clear() }
        t.path = p; t.q = ""; t.results = null; t.sel.clear(); load(t)
    }
    fun unlock(pw: String) { val p = ask ?: return; if (st.check(p, pw)) { unl.add(p); ask = null; go(p) } else msg = "Wrong password" }
    fun back() { val t = tab; t.back.removeLastOrNull()?.let { t.fwd.add(t.path); go(it, t, false) } }
    fun fwd() { val t = tab; t.fwd.removeLastOrNull()?.let { t.back.add(t.path); go(it, t, false) } }
    fun up() { parent(tab.path)?.let { go(it) } }

    fun tap(i: Item, c: Context) {
        if (tab.sel.isNotEmpty()) { hold(i); return }
        when {
            i.dir -> go(i.path)
            !i.arc && Fs.isArc(i.name) -> go(i.path + "!/")
            i.ext in IMG || i.ext in VID || i.ext in AUD || i.ext in TXT || i.ext == "pdf" || i.arc -> pv = i
            else -> Fs.open(c, i.file)
        }
    }
    fun hold(i: Item) { val s = tab.sel; if (!s.remove(i.path)) s.add(i.path) }
    fun toggleExp(t: Tb, i: Item) { if (!t.exp.remove(i.path)) t.exp.add(i.path); load(t) }

    fun setView(v: V) { tab.view = v; st.view = v.name; load(tab) }
    fun setSort(s: Srt, a: Boolean) { sort = s; asc = a; st.sort = s.name; refresh() }
    fun setHidden(b: Boolean) { hidden = b; st.hidden = b; refresh() }
    fun setTheme(n: Int) { theme = n; st.theme = n }

    fun search(t: Tb, q: String) {
        t.q = q; sj?.cancel()
        if (q.isBlank()) { t.results = null; return }
        sj = viewModelScope.launch {
            delay(150)
            val base = if (t.path.contains("!/")) root else t.path
            val r = withContext(Dispatchers.IO) {
                if (Native.ok) Native.sf("") { Native.search(base, q, 300) }.lines().filter { it.isNotEmpty() }.map { Fs.item(File(it)) } else Fs.walk(base, q)
            }
            if (t.q == q) t.results = r
        }
    }
    fun byTag(c: Int) { tab.results = tags.filter { it.value == c }.keys.map { File(it) }.filter { it.exists() }.map { Fs.item(it) } }

    fun fav(p: String) { st.fav(p); favs = st.favs() }
    fun tag(p: String, c: Int) { st.tag(p, c); tags = st.tags() }
    fun lock(p: String, pw: String) { st.lock(p, pw); locks = st.locks() }
    fun unlockFolder(p: String) { st.unlock(p); locks = st.locks() }

    fun newTab(p: String = tab.path) { val pn = panes[ap]; pn.tabs.add(Tb(p, tab.view).also { load(it) }); pn.cur = pn.tabs.lastIndex }
    fun closeTab(pn: Pane, i: Int) {
        if (pn.tabs.size < 2) return
        closed.addLast(pn.tabs[i].path); pn.tabs.removeAt(i)
        if (i < pn.cur || pn.cur >= pn.tabs.size) pn.cur = (pn.cur - 1).coerceAtLeast(0)
    }
    fun reopen() { closed.removeLastOrNull()?.let { newTab(it) } }
    fun split() {
        if (panes.size == 1) panes.add(Pane().apply { tabs.add(Tb(tab.path, tab.view).also { load(it) }) }) else { panes.removeAt(panes.lastIndex); ap = 0 }
    }

    private fun io(ok: String? = null, b: () -> Unit) {
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { b() }; ok?.let { msg = it } } catch (e: Exception) { msg = e.message ?: "Error" }
            refresh()
        }
    }
    fun undoLast() { undo.removeLastOrNull()?.let { (n, f) -> io("Undid $n") { f() } } }

    fun paste() {
        val d = tab.path; val c = clip; val m = cut
        if (d.contains("!/")) return
        io("Done") {
            val mv = mutableListOf<Pair<File, File>>()
            c.forEach { i ->
                val t = Fs.uniq(File(d), i.name)
                if (m) { if (!i.file.renameTo(t)) { Fs.copy(i.file, t); i.file.deleteRecursively() }; mv.add(t to i.file) } else Fs.copy(i.file, t)
            }
            if (m) undo.addLast("Move" to { mv.forEach { (t, o) -> t.renameTo(o) } })
        }
        if (m) clip = emptyList()
    }
    fun del(l: List<Item>) {
        val perm = tab.path.startsWith(trash)
        io("Deleted") {
            val tr = File(trash).apply { mkdirs() }; val mv = mutableListOf<Pair<File, File>>()
            l.forEach { i ->
                if (perm) i.file.deleteRecursively() else {
                    val t = Fs.uniq(tr, i.name)
                    if (!i.file.renameTo(t)) { Fs.copy(i.file, t); i.file.deleteRecursively() }
                    mv.add(t to i.file)
                }
            }
            if (mv.isNotEmpty()) undo.addLast("Delete" to { mv.forEach { (t, o) -> t.renameTo(o) } })
        }
        tab.sel.clear()
    }
    fun rename(i: Item, n: String) = io("Renamed") {
        val t = File(i.file.parentFile, n)
        check(!t.exists()) { "Name exists" }
        i.file.renameTo(t); undo.addLast("Rename" to { t.renameTo(i.file); Unit })
    }
    fun batch(l: List<Item>, base: String) = io("Renamed") {
        val m = l.mapIndexed { n, i -> i.file to File(i.file.parentFile, "$base ${n + 1}" + i.file.extension.let { if (it.isEmpty()) "" else ".$it" }) }
        m.forEach { (a, b) -> a.renameTo(b) }; undo.addLast("Rename" to { m.forEach { (a, b) -> b.renameTo(a) } })
    }
    fun create(n: String, dir: Boolean) { val d = tab.path; io("Created") { val f = File(d, n); if (dir) f.mkdirs() else f.createNewFile() } }
    fun zip(l: List<Item>) = io("Zipped") {
        val d = l[0].file.parentFile!!
        Fs.zip(l.map { it.file }, Fs.uniq(d, (if (l.size == 1) l[0].file.nameWithoutExtension else "Archive") + ".zip"))
    }
    fun extract(path: String) = io("Extracted") {
        val a = File(path.substringBefore("!/")); val d = Fs.uniq(a.parentFile!!, a.nameWithoutExtension); d.mkdirs()
        check(Native.sf(false) { Native.extract(a.path, d.path) }) { "Extract failed" }
    }
    fun conv(i: Item, f: String) = io("Converted") {
        val bm = BitmapFactory.decodeFile(i.path) ?: error("Bad image")
        val (cf, e) = when (f) { "PNG" -> Bitmap.CompressFormat.PNG to "png"; "WEBP" -> Bitmap.CompressFormat.WEBP to "webp"; else -> Bitmap.CompressFormat.JPEG to "jpg" }
        Fs.uniq(i.file.parentFile!!, i.file.nameWithoutExtension + "." + e).outputStream().use { bm.compress(cf, 92, it) }
    }
    suspend fun real(i: Item): File = if (!i.arc) i.file else withContext(Dispatchers.IO) {
        val (a, e) = i.path.split("!/", limit = 2)
        File(getApplication<Application>().cacheDir, "arc/" + e.substringAfterLast('/')).also { it.parentFile!!.mkdirs(); Native.sf(false) { Native.extractOne(a, e, it.path) } }
    }

    init { refresh() }
}

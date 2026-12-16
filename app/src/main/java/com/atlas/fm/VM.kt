package com.atlas.fm
import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class V { Grid, List, Details, Miller, Tree }

class Tb(p: String, v: V) {
    var path by mutableStateOf(p)
    var view by mutableStateOf(v)
    var items by mutableStateOf(listOf<Item>())
    var cols by mutableStateOf(listOf<Pair<String, List<Item>>>())
    var tree by mutableStateOf(listOf<Pair<Item, Int>>())
    var results by mutableStateOf<List<Item>?>(null)
    var q by mutableStateOf("")
    var busy by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var job: Job? = null
    var lj: Job? = null
    val exp = mutableStateListOf<String>()
    val sel = mutableStateListOf<String>()
    val back = mutableStateListOf<String>()
    val fwd = mutableStateListOf<String>()
    val title: String get() = if (RP.isRem(path)) (RP.path(path).trimEnd('/').substringAfterLast('/').ifEmpty { "Remote" })
        else (if (path.contains("!/")) path.substringAfter("!/").trim('/').ifEmpty { path.substringBefore("!/") } else path).substringAfterLast('/').ifEmpty { "/" }
}

class Pane {
    val tabs = mutableStateListOf<Tb>()
    var cur by mutableIntStateOf(0)
    val tab get() = tabs[cur.coerceIn(0, tabs.lastIndex)]
}

class Prog(val title: String) {
    val done = AtomicLong(0)
    var total by mutableLongStateOf(0)
    var now by mutableLongStateOf(0)
    var job: Job? = null
    fun tick(n: Long) { now = done.addAndGet(n); if (job?.isActive == false) throw CancellationException() }
}

class Act(val id: String, val title: String, val def: String?, val run: () -> Unit)

class VM(a: Application) : AndroidViewModel(a) {
    val st = Store(a)
    val root: String = Environment.getExternalStorageDirectory().absolutePath
    val trash = "$root/.AtlasTrash"
    val panes = mutableStateListOf<Pane>()
    var ap by mutableIntStateOf(0)
    var splitH by mutableStateOf(true)
    val tab get() = panes[ap.coerceIn(0, panes.lastIndex)].tab
    var clip by mutableStateOf(listOf<Item>())
    var cut = false
    var hidden by mutableStateOf(st.hidden)
    var sort by mutableStateOf(Srt.valueOf(st.sort))
    var asc by mutableStateOf(true)
    var theme by mutableIntStateOf(st.theme)
    var custom by mutableStateOf(palOf(st.get("custom")))
    var msg by mutableStateOf<String?>(null)
    var pv by mutableStateOf<Item?>(null)
    var pvList by mutableStateOf(listOf<Item>())
    var ask by mutableStateOf<String?>(null)
    var dlg by mutableStateOf<D?>(null)
    var scr by mutableStateOf("")
    var typing = false
    var sOn by mutableStateOf(false)
    var favs by mutableStateOf(st.favs())
    var tags by mutableStateOf(st.tags())
    var locks by mutableStateOf(st.locks())
    var conns by mutableStateOf(st.conns())
    val mst = mutableStateMapOf<String, String>()
    val shelf = mutableStateListOf<Item>()
    var shelfOn by mutableStateOf(false)
    var prog by mutableStateOf<Prog?>(null)
    val set = mutableStateMapOf<String, String>().apply { putAll(st.prefs()) }
    var keys by mutableStateOf(st.keys())
    var profiles by mutableStateOf(st.profiles())
    private val undo = ArrayDeque<Pair<String, () -> Unit>>()
    private val closed = ArrayDeque<String>()
    private val unl = mutableSetOf<String>()
    private val cache = HashMap<String, List<Triple<String, Long, Boolean>>>()
    private val rems = ConcurrentHashMap<String, Rem>()
    private val mx = Mutex()
    private val app get() = getApplication<Application>()
    fun viewModelScope0() = viewModelScope

    fun b(k: String, d: Boolean) = (set[k] ?: if (d) "1" else "0") == "1"
    fun pref(k: String, v: String) { set[k] = v; st.setPref(k, v) }
    fun pref(k: String, v: Boolean) = pref(k, if (v) "1" else "0")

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

    var arcAsk by mutableStateOf<String?>(null)
    var contentMode by mutableStateOf(false)
    fun arcPassword(a: String, pw: String) { Native.pw[a] = pw; cache.remove(a); arcAsk = null; refresh() }
    private fun arcEntries(a: String): List<Triple<String, Long, Boolean>> {
        cache[a]?.let { return it }
        val l = Native.lines(Native.alist(a)).mapNotNull { x -> val s = x.split('\t'); if (s.size < 3) null else Triple(s[0], s[1].toLongOrNull() ?: 0L, s[2] == "1") }
        if (l.isEmpty() && Native.needsPw(Native.lastErr)) arcAsk = a else cache[a] = l
        return l
    }
    private fun arc(p: String): List<Item> {
        val a = p.substringBefore("!/"); val i = p.substringAfter("!/").trim('/'); val pre = if (i.isEmpty()) "" else "$i/"
        val seen = LinkedHashMap<String, Item>()
        for ((n, sz, d) in arcEntries(a)) {
            if (!n.startsWith(pre) || n == pre) continue
            val r = n.removePrefix(pre); val nm = r.substringBefore('/'); val isD = d || r.trimEnd('/').contains('/')
            if (nm.isNotEmpty()) seen.putIfAbsent(nm, Item("$a!/$pre$nm", nm, isD, if (isD) 0 else sz, 0, true))
        }
        return seen.values.sortedWith(compareBy<Item> { !it.dir }.thenBy { it.name.lowercase() })
    }
    private fun arcSearch(p: String, q: String): List<Item> {
        val a = p.substringBefore("!/"); val pre = p.substringAfter("!/").trim('/').let { if (it.isEmpty()) "" else "$it/" }
        return arcEntries(a).filter { it.first.startsWith(pre) && it.first.trimEnd('/').substringAfterLast('/').contains(q, true) }.take(300)
            .map { (n, sz, d) -> Item("$a!/${n.trimEnd('/')}", n.trimEnd('/').substringAfterLast('/'), d, sz, 0, true) }
    }

    suspend fun rem(id: String): Rem = withContext(Dispatchers.IO) {
        rems[id] ?: mx.withLock {
            rems[id] ?: run {
                val c = conns.firstOrNull { it.id == id } ?: error("Connection removed")
                check(Exts.kindOn(c.kind)) { "Extension disabled" }
                mst[id] = "connecting"
                try { Rems.open(app, c) { n -> st.putConn(n) }.also { rems[id] = it; mst[id] = "ok" } } catch (e: Throwable) { mst[id] = "error"; throw e }
            }
        }
    }
    private fun ritems(p: String, l: List<RItem>) = Fs.sorted(l.map { Item(RP.make(RP.id(p), RP.join(RP.path(p), it.name)), it.name, it.dir, it.size, it.mod) }.filter { hidden || !it.name.startsWith(".") }, sort, asc)

    fun load(t: Tb) {
        t.lj?.cancel()
        val p = t.path; val v = t.view; val ex = t.exp.toList(); val isA = p.contains("!/"); val isR = RP.isRem(p); val isV = inVault(p)
        t.lj = viewModelScope.launch {
            if (isR) t.loading = true
            try {
                val r = withContext(Dispatchers.IO) {
                    if (isV) Triple(vitems(p), emptyList(), emptyList())
                    else if (isR) Triple(ritems(p, withTimeout(60_000) { rem(RP.id(p)).list(RP.path(p)) }), emptyList(), emptyList())
                    else Triple(
                        if (isA) arc(p) else Fs.list(p, hidden, sort, asc),
                        if (v == V.Miller && !isA) miller(p) else emptyList(),
                        if (v == V.Tree && !isA) flat(p, 0, ex) else emptyList()
                    )
                }
                if (t.path == p) { t.items = r.first; t.cols = r.second; t.tree = r.third }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { msg = if (isR) "Remote: " + (e.message ?: "failed") else if (isV) (e.message ?: "Vault error") else "Cannot open folder" }
            finally { if (t.path == p) t.loading = false }
        }
    }

    fun refresh() { panes.forEach { pn -> pn.tabs.forEach { load(it) } } }
    private val vroots = HashMap<Long, String>()
    private val vparent = HashMap<String, String>()
    fun vaultProfile(): String = st.get("vprof").ifEmpty { java.util.UUID.randomUUID().toString().also { st.put("vprof", it) } }
    fun openVault(i: Item, pw: String) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Native.sf("!ERR\tnative") { Native.vaultOpen(i.path, pw, vaultProfile()) } }
            if (Native.isErr(r)) msg = if (Native.lastErr.contains("wrong_password")) "Wrong password" else "Cannot open vault: " + Native.lastErr
            else { val sid = r.toLong(); vroots[sid] = i.path; go("vlt://$sid/") }
        }
    }
    fun lockFolder(i: Item, pw: String) {
        if (pw.length < 12) { msg = "Use at least 12 characters"; return }
        msg = "Encrypting ${i.name}…"
        io { val r = Native.sf("!ERR\tnative") { Native.vaultProtect(i.path, pw, vaultProfile()) }; if (Native.isErr(r)) error("Vault failed: " + Native.lastErr) }
    }
    fun closeVault(sid: Long) { Native.sf("") { Native.vaultClose(sid) }; val r = vroots.remove(sid); panes.flatMap { it.tabs }.filter { it.path.startsWith("vlt://$sid/") }.forEach { t -> go(r?.let { File(it).parent } ?: root, t) } }
    fun restoreVault(sid: Long) {
        val folder = vroots[sid]?.let { File(it).parent } ?: root
        io("Vault decrypted") { val r = Native.sf("!ERR\tnative") { Native.vaultRestore(sid) }; if (Native.isErr(r)) error("Restore failed: " + Native.lastErr) }
        vroots.remove(sid); panes.flatMap { it.tabs }.filter { it.path.startsWith("vlt://$sid/") }.forEach { t -> go(folder, t) }
    }
    fun inVault(p: String = tab.path) = p.startsWith("vlt://")
    private fun vsid(p: String) = p.removePrefix("vlt://").substringBefore('/').toLongOrNull() ?: 0L
    private fun vid(p: String) = p.removePrefix("vlt://").substringAfter('/', "")
    private fun vitems(p: String): List<Item> {
        val r = Native.sf("!ERR\tnative") { Native.vaultList(vsid(p), vid(p)) }
        if (Native.isErr(r)) error("Vault locked")
        return Fs.sorted(Native.lines(r).mapNotNull { l -> val f = l.split('\t'); if (f.size < 5) null else {
            val path = "vlt://${vsid(p)}/${f[0]}"; vparent[path] = p
            Item(path, f[1], f[2] == "1", f[3].toLongOrNull() ?: 0, (f[4].toLongOrNull() ?: 0).let { if (it < 100_000_000_000L) it * 1000 else it }) } }, sort, asc)
    }
    fun parent(p: String): String? = when {
        inVault(p) -> if (vid(p).isEmpty()) vroots[vsid(p)]?.let { File(it).parent } else vparent[p]
        RP.isRem(p) -> RP.parent(p) ?: root
        !p.contains("!/") -> File(p).parent
        else -> { val a = p.substringBefore("!/"); val i = p.substringAfter("!/").trimEnd('/'); if (i.isEmpty()) File(a).parent else "$a!/" + i.substringBeforeLast('/', "") }
    }

    fun go(p: String, t: Tb = tab, push: Boolean = true) {
        blocked().firstOrNull { p == it || p.startsWith("$it/") }?.let { ask = it; return }
        if (push && p != t.path) { t.back.add(t.path); t.fwd.clear() }
        t.job?.cancel(); t.busy = false; t.path = p; t.q = ""; t.results = null; t.sel.clear(); load(t)
        if (!p.contains("!/") && !RP.isRem(p) && !inVault(p)) st.visit(p)
    }
    fun unlock(pw: String) { val p = ask ?: return; if (st.check(p, pw)) { unl.add(p); ask = null; go(p) } else msg = "Wrong password" }
    fun back() { val t = tab; t.back.removeLastOrNull()?.let { t.fwd.add(t.path); go(it, t, false) } }
    fun fwd() { val t = tab; t.fwd.removeLastOrNull()?.let { t.back.add(t.path); go(it, t, false) } }
    fun up() { parent(tab.path)?.let { go(it) } }

    fun previewable(i: Item) = !i.dir && !i.vault && (i.ext in IMG || i.ext in VID || i.ext in AUD || i.ext in TXT || i.ext == "pdf" || i.ext == "apk" || Exts.preview(i) != null || i.arc)
    fun quick(i: Item) { val k: Collection<String>? = if (i.ext in IMG) IMG else if (i.ext in VID) VID else null; pvList = if (k != null) all().filter { it.ext in k && previewable(it) } else listOf(i); pv = i }
    fun tap(i: Item, c: Context) {
        if (tab.sel.isNotEmpty()) { hold(i); return }
        when {
            i.vault -> dlg = D.Vault(i)
            i.dir -> go(i.path)
            !i.arc && !i.rem && Fs.isArc(i.name) && i.ext != "apk" -> go(i.path + "!/")
            previewable(i) -> quick(i)
            i.rem -> viewModelScope.launch { runCatching { Fs.open(c, real(i)) }.onFailure { msg = it.message } }
            else -> Fs.open(c, i.file)
        }
    }
    fun hold(i: Item) { val s = tab.sel; if (!s.remove(i.path)) s.add(i.path) }
    fun toggleExp(t: Tb, i: Item) { if (i.path in blocked()) { ask = i.path; return }; if (!t.exp.remove(i.path)) t.exp.add(i.path); load(t) }

    fun setView(v: V) { tab.view = v; st.view = v.name; load(tab) }
    fun setSort(s: Srt, a: Boolean) { sort = s; asc = a; st.sort = s.name; refresh() }
    fun updateHidden(b: Boolean) { hidden = b; st.hidden = b; refresh(); Idx.rebuild(app, viewModelScope, root, b) }
    fun updateTheme(n: Int) { theme = n; st.theme = n }
    fun updateCustom(p: Pal) { custom = p; st.put("custom", palJson(p)); updateTheme(9) }

    private val lock = Mutex()
    fun blocked() = locks - unl
    fun search(t: Tb, q: String) {
        t.q = q; t.job?.cancel(); t.busy = false
        if (q.isBlank()) { t.results = null; return }
        t.results = t.items.filter { it.name.contains(q.trim(), true) }
        val base = t.path
        if (RP.isRem(base) || inVault(base)) return
        if (contentMode && !base.contains("!/")) {
            t.results = emptyList(); t.busy = true
            t.job = viewModelScope.launch {
                delay(350)
                val r = withContext(Dispatchers.IO) { Native.lines(Native.sf("") { Native.contentSearch(base, q.trim(), 300) }).map { Fs.item(File(it)) } }
                if (t.q == q && t.path == base) { t.results = r; t.busy = false }
            }
            return
        }
        if (base.contains("!/")) { t.results = arcSearch(base, q.trim()); return }
        val h = hidden; val skip = blocked(); t.busy = true
        t.job = viewModelScope.launch {
            delay(if (Idx.n > 0) 40 else 250)
            val r = lock.withLock { withContext(Dispatchers.IO) {
                if (Native.ok) Native.lines(Native.sf("") { Native.search(base, q.trim(), 300, h, skip.joinToString("\n")) }).map { Fs.item(File(it)) }
                else Fs.walk(base, q.trim(), h, skip)
            } }
            if (t.q == q && t.path == base) { t.results = r; t.busy = false }
        }
    }
    fun byTag(c: Int) { tab.results = tags.filter { it.value == c }.keys.map { File(it) }.filter { it.exists() }.map { Fs.item(it) } }
    fun fav(p: String) { st.fav(p); favs = st.favs() }
    fun tag(p: String, c: Int) { st.tag(p, c); tags = st.tags() }
    fun lock(p: String, pw: String) { st.lock(p, pw); locks = st.locks() }
    fun relock() {
        unl.clear(); vroots.keys.toList().forEach { closeVault(it) }
        panes.flatMap { it.tabs }.forEach { t -> t.results = null; t.q = ""; if (locks.any { t.path == it || t.path.startsWith("$it/") }) { t.path = root; t.back.clear(); t.fwd.clear(); t.sel.clear(); load(t) } }
    }
    fun unlockFolder(p: String) { if (p !in unl) { msg = "Open the folder with its password first"; return }; st.unlock(p); locks = st.locks() }

    fun newTab(p: String = tab.path, pn: Pane = panes[ap]) { pn.tabs.add(Tb(p, tab.view).also { load(it) }); pn.cur = pn.tabs.lastIndex }
    fun closeTab(pn: Pane, i: Int) {
        if (pn.tabs.size < 2) { if (panes.size > 1) { panes.remove(pn); ap = 0 }; return }
        closed.addLast(pn.tabs[i].path); pn.tabs.removeAt(i)
        if (i < pn.cur || pn.cur >= pn.tabs.size) pn.cur = (pn.cur - 1).coerceAtLeast(0)
    }
    fun reopen() { closed.removeLastOrNull()?.let { newTab(it) } }
    fun nextTab(d: Int) { val pn = panes[ap]; pn.cur = (pn.cur + d + pn.tabs.size) % pn.tabs.size }
    fun split(h: Boolean = true) {
        if (panes.size == 1) { splitH = h; val n = Tb(tab.path, tab.view); panes.add(Pane().apply { tabs.add(n) }); load(n); ap = 1 }
        else { ap = 0; panes.removeAt(panes.lastIndex) }
    }
    fun dragSplit(pn: Pane, i: Int, h: Boolean) {
        val t = pn.tabs[i]
        if (panes.size == 1) {
            if (pn.tabs.size < 2) { split(h); return }
            pn.tabs.removeAt(i); pn.cur = pn.cur.coerceAtMost(pn.tabs.lastIndex); splitH = h
            panes.add(Pane().apply { tabs.add(t) }); ap = 1
        } else moveTab(pn, i)
    }
    fun moveTab(pn: Pane, i: Int) {
        if (panes.size < 2 || pn.tabs.size < 2) return
        val to = panes.first { it !== pn }; val t = pn.tabs.removeAt(i); pn.cur = pn.cur.coerceAtMost(pn.tabs.lastIndex)
        to.tabs.add(t); to.cur = to.tabs.lastIndex; ap = panes.indexOf(to)
    }

    private fun sess(): String {
        val o = JSONObject().put("ap", ap).put("h", splitH).put("closed", JSONArray(closed.toList()))
        o.put("panes", JSONArray().apply { panes.forEach { pn -> put(JSONObject().put("cur", pn.cur).put("tabs", JSONArray().apply { pn.tabs.forEach { t -> put(JSONObject().put("p", t.path).put("v", t.view.name)) } })) } })
        return o.toString()
    }
    private fun restore(j: String): Boolean = runCatching {
        val o = JSONObject(j); val ps = o.getJSONArray("panes"); val np = mutableListOf<Pane>()
        for (i in 0 until ps.length()) {
            val po = ps.getJSONObject(i); val ts = po.getJSONArray("tabs"); val pn = Pane()
            for (k in 0 until ts.length()) { val t = ts.getJSONObject(k); val p = t.getString("p")
                val ok = RP.isRem(p) || (p.substringBefore("!/").let { File(it).exists() })
                pn.tabs.add(Tb(if (ok) p else root, runCatching { V.valueOf(t.getString("v")) }.getOrDefault(V.Grid))) }
            if (pn.tabs.isEmpty()) continue
            pn.cur = po.optInt("cur").coerceIn(0, pn.tabs.lastIndex); np.add(pn)
        }
        require(np.isNotEmpty())
        panes.clear(); panes.addAll(np.take(2)); ap = o.optInt("ap").coerceIn(0, panes.lastIndex); splitH = o.optBoolean("h", true)
        closed.clear(); o.optJSONArray("closed")?.let { a -> for (i in 0 until a.length()) closed.addLast(a.getString(i)) }
        refresh(); true
    }.getOrDefault(false)
    fun saveProfile(n: String) { st.putProfile(n, sess()); profiles = st.profiles() }
    fun loadProfile(n: String) { profiles[n]?.let { if (restore(it)) msg = "Profile “$n”" } }
    fun delProfile(n: String) { st.delProfile(n); profiles = st.profiles() }

    fun park(l: List<Item>) { l.filter { !it.arc && shelf.none { s -> s.path == it.path } }.forEach { shelf.add(it) }; shelfOn = true; tab.sel.clear() }
    fun shelfDrop(move: Boolean) { val l = shelf.toList(); transfer(l, tab.path, move); shelf.clear() }

    private fun valid(n: String) = require(n.isNotBlank() && n != "." && n != ".." && '/' !in n) { "Invalid name" }
    private fun io(ok: String? = null, b: suspend () -> Unit) {
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { b() }; ok?.let { msg = it } } catch (e: CancellationException) { throw e } catch (e: Throwable) { msg = e.message ?: "Error" }
            refresh(); Idx.dirty(app, viewModelScope, root, hidden)
        }
    }
    fun undoLast() { undo.removeLastOrNull()?.let { (n, f) -> io("Undid $n") { f() } } }

    private suspend fun ls(i: Item): List<Item> = if (i.rem) ritems(i.path, rem(RP.id(i.path)).list(RP.path(i.path))) else Fs.list(i.path, true, Srt.Name, true)
    private suspend fun input(i: Item): InputStream = if (i.rem) rem(RP.id(i.path)).read(RP.path(i.path)) else i.file.inputStream()
    private suspend fun taken(d: String): Set<String> = if (RP.isRem(d)) rem(RP.id(d)).list(RP.path(d)).map { it.name }.toSet() else File(d).list()?.toSet() ?: emptySet()
    private suspend fun mk(d: String, n: String) { if (RP.isRem(d)) rem(RP.id(d)).mkdir(RP.join(RP.path(d), n)) else File(d, n).mkdirs() }
    private suspend fun xcopy(i: Item, d: String, p: Prog, forced: String? = null) {
        val name = forced ?: Fs.uniqName(taken(d), i.name)
        if (!currentCoroutineContext().isActive) throw CancellationException()
        val sub = if (RP.isRem(d)) RP.make(RP.id(d), RP.join(RP.path(d), name)) else File(d, name).path
        if (i.dir) { mk(d, name); ls(i).forEach { xcopy(it, sub, p, it.name) } }
        else input(i).use { ins ->
            val cs = object : java.io.FilterInputStream(ins) {
                override fun read(b: ByteArray, o: Int, l: Int) = super.read(b, o, l).also { if (it > 0) p.tick(it.toLong()) }
            }
            if (RP.isRem(d)) rem(RP.id(d)).write(RP.path(sub), cs, i.size) else File(sub).outputStream().use { cs.copyTo(it, 128 * 1024) }
        }
    }
    private suspend fun xdel(i: Item) { if (i.rem) rem(RP.id(i.path)).delete(RP.path(i.path), i.dir) else { Native.del(i.file); Unit } }
    private fun sizeOf(i: Item) = if (i.dir && !i.rem) Native.sf(-1L) { Native.dirSize(i.path) }.coerceAtLeast(0) else i.size

    fun transfer(src: List<Item>, dest: String, move: Boolean, policy: Int = -1) {
        val c = src.filter { !it.arc }
        if (dest.contains("!/") || c.isEmpty()) return
        if (dest.contains("/.atlas-vault-")) { msg = "Open the vault first, then paste into it"; return }
        if (inVault(dest) || c.any { inVault(it.path) }) { vaultTransfer(c, dest, move); return }
        if (policy < 0 && !RP.isRem(dest)) { val hit = c.filter { File(dest, it.name).exists() && File(dest, it.name).path != it.path }.map { it.name }; if (hit.isNotEmpty()) { dlg = D.Conflict(c, dest, move, hit); return } }
        if (c.any { it.dir && (dest == it.path || dest.startsWith(it.path + "/")) }) { msg = "Cannot put a folder inside itself"; return }
        val p = Prog(if (move) "Moving" else "Copying"); prog = p
        p.job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    p.total = c.sumOf { sizeOf(it) }
                    val mv = mutableListOf<Pair<File, File>>()
                    for (i in c) {
                        ensureActive()
                        if (!i.rem && !RP.isRem(dest)) {
                            val t0 = File(dest, i.name)
                            if (t0.exists() && t0.path != i.path) { if (policy == 2) continue; if (policy == 1) Native.del(t0) }
                            val t = if (policy == 1 && t0.path != i.path) t0 else Fs.uniq(File(dest), i.name)
                            if (move) { if (!i.file.renameTo(t)) { Fs.pcopy(i.file, t) { p.tick(it) }; Native.del(i.file) }; mv.add(t to i.file) }
                            else Fs.pcopy(i.file, t) { p.tick(it) }
                        } else { xcopy(i, dest, p); if (move) xdel(i) }
                    }
                    if (move && mv.isNotEmpty()) undo.addLast("Move" to { mv.forEach { (t, o) -> if (!o.exists()) t.renameTo(o) } })
                }
                msg = "Done"
            } catch (e: CancellationException) { msg = "Cancelled" } catch (e: Throwable) { msg = e.message ?: "Error" }
            finally { prog = null; refresh(); Idx.dirty(app, viewModelScope, root, hidden) }
        }
        if (move) clip = emptyList()
    }
    private fun vaultTransfer(c: List<Item>, dest: String, move: Boolean) {
        io(if (move) "Done" else "Done") {
            if (inVault(dest)) {
                check(c.none { inVault(it.path) || it.rem }) { "Copy out of the vault first" }
                val r = Native.sf("!ERR\tnative") { Native.vaultImport(vsid(dest), c.joinToString("\n") { it.path }, vid(dest)) }
                if (Native.isErr(r)) error("Import failed: " + Native.lastErr)
                if (move) c.forEach { Native.del(it.file) }
            } else {
                check(!RP.isRem(dest)) { "Export to a local folder" }
                c.forEach { i -> if (i.dir) { val t = Fs.uniq(File(dest), i.name); val r = Native.sf("!ERR\tnative") { Native.vaultExport(vsid(i.path), vid(i.path), t.path) }; if (Native.isErr(r)) error("Export failed: " + Native.lastErr) }
                    else { val t = Fs.uniq(File(dest), i.name); val r = Native.sf("!ERR\tnative") { Native.vaultExport(vsid(i.path), vid(i.path), t.path) }; if (Native.isErr(r)) error("Export failed: " + Native.lastErr) } }
            }
        }
        if (move) clip = emptyList()
    }
    fun paste() = transfer(clip, tab.path, cut)
    fun drop(paths: List<String>, dest: String) {
        val l = paths.map { p -> if (RP.isRem(p) || inVault(p)) all().plus(shelf).firstOrNull { it.path == p } ?: Item(p, p.substringAfterLast('/'), false, 0, 0) else Fs.item(File(p)) }
        val same = !RP.isRem(dest) && l.none { it.rem }
        transfer(l.filter { it.path.substringBeforeLast('/') != dest }, dest, same)
    }
    fun importUris(uris: List<android.net.Uri>, dest: String) = io("Imported") {
        uris.forEach { u ->
            val n = app.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
            app.contentResolver.openInputStream(u)?.use { ins ->
                if (RP.isRem(dest)) rem(RP.id(dest)).write(RP.join(RP.path(dest), Fs.uniqName(taken(dest), n)), ins, -1) else Fs.uniq(File(dest), n).outputStream().use { ins.copyTo(it) }
            }
        }
    }
    fun copySys(l: List<Item>) { clip = l; cut = false; Fs.sysClip(app, l.filter { !it.rem && !it.arc }.map { it.file }) }
    private fun noVault() = inVault().also { if (it) msg = "Not supported inside a vault — copy out, or restore the folder" }
    fun del(l: List<Item>, permanent: Boolean = false) {
        if (noVault()) return
        io("Deleted") {
            val tr = File(trash).apply { mkdirs() }; val mv = mutableListOf<Pair<File, File>>()
            l.forEach { i ->
                if (i.rem) xdel(i)
                else if (permanent || i.path.startsWith("$trash/") || b("notrash", false)) Native.del(i.file) else {
                    val t = Fs.uniq(tr, i.name)
                    if (!i.file.renameTo(t)) { Fs.pcopy(i.file, t) {}; Native.del(i.file) }
                    mv.add(t to i.file)
                }
            }
            if (mv.isNotEmpty()) undo.addLast("Delete" to { mv.forEach { (t, o) -> if (!o.exists()) t.renameTo(o) } })
        }
        tab.sel.clear()
    }
    fun rename(i: Item, n: String) { if (!noVault()) rename0(i, n) }
    private fun rename0(i: Item, n: String) = io("Renamed") {
        valid(n)
        if (i.rem) { val d = RP.path(i.path).substringBeforeLast('/'); rem(RP.id(i.path)).rename(RP.path(i.path), "$d/$n".replace("//", "/")); return@io }
        val t = File(i.file.parentFile, n)
        check(!t.exists()) { "Name exists" }
        i.file.renameTo(t); undo.addLast("Rename" to { t.renameTo(i.file); Unit })
    }
    fun batch(m: List<Pair<File, String>>) = io("Renamed") {
        val l = m.map { (f, n) -> valid(n); f to File(f.parentFile, n) }.filter { it.first.name != it.second.name }
        check(l.map { it.second.path }.toSet().size == l.size) { "Duplicate target names" }
        check(l.none { it.second.exists() && l.none { x -> x.first == it.second } }) { "A target name already exists" }
        val tmp = l.map { (a, b) -> Triple(a, File(a.parentFile, ".atlas-tmp-${System.nanoTime()}-${b.name}"), b) }
        tmp.forEach { (a, t, _) -> a.renameTo(t) }; tmp.forEach { (_, t, b) -> t.renameTo(b) }
        undo.addLast("Rename" to { l.forEach { (a, b) -> if (!a.exists()) b.renameTo(a) } })
    }
    fun create(n: String, dir: Boolean) {
        if (noVault()) return
        val d = tab.path
        io("Created") { valid(n); if (RP.isRem(d)) { val r = rem(RP.id(d)); val q = RP.join(RP.path(d), n); if (dir) r.mkdir(q) else r.write(q, "".byteInputStream(), 0) } else { val f = File(d, n); check(!f.exists()) { "Name exists" }; if (dir) f.mkdirs() else f.createNewFile() } }
    }
    fun zip(l: List<Item>) = io("Zipped") {
        val d = l[0].file.parentFile!!
        Fs.zip(l.map { it.file }, Fs.uniq(d, (if (l.size == 1) l[0].file.nameWithoutExtension else "Archive") + ".zip"))
    }
    fun extract(path: String) = io("Extracted") {
        val a = File(path.substringBefore("!/")); val d = Fs.uniq(a.parentFile!!, a.nameWithoutExtension); d.mkdirs()
        check(Native.aext(a.path, d.path)) { "Extract failed" }
    }
    fun conv(i: Item, f: String) {
        viewModelScope.launch {
            msg = "Converting ${i.name}…"
            msg = try { "Saved " + Convert.run(app, real(i), f).name }
            catch (e: CancellationException) { throw e } catch (e: Throwable) { e.message ?: "Conversion failed" }
            refresh()
        }
    }
    fun install(f: File) { runCatching { msg = "Installed icon pack " + IconExt.install(f) }.onFailure { msg = "Not an icon pack" }; refresh() }
    fun installExt(f: File) { runCatching { msg = "Installed " + Exts.install(f) }.onFailure { msg = it.message ?: "Install failed" } }

    suspend fun real(i: Item): File = withContext(Dispatchers.IO) {
        when {
            inVault(i.path) -> File(app.cacheDir, "vlt/${vsid(i.path)}/${i.path.hashCode()}/${i.name}").also { f -> f.parentFile!!.mkdirs(); f.delete()
                val r = Native.sf("!ERR\tnative") { Native.vaultExport(vsid(i.path), vid(i.path), f.path) }; if (Native.isErr(r)) error("Vault export failed: " + Native.lastErr) }
            i.rem -> File(app.cacheDir, "rem/${RP.id(i.path)}/${i.path.hashCode()}/${i.name}").also { f ->
                if (!f.exists() || (i.size > 0 && f.length() != i.size)) { f.parentFile!!.mkdirs(); rem(RP.id(i.path)).read(RP.path(i.path)).use { s -> f.outputStream().use { s.copyTo(it) } } }
            }
            !i.arc -> i.file
            else -> { val (a, e) = i.path.split("!/", limit = 2)
                File(app.cacheDir, "arc/" + e.substringAfterLast('/')).also { it.parentFile!!.mkdirs(); Native.aone(a, e, it.path) } }
        }
    }

    fun mount(c: Conn) { viewModelScope.launch { runCatching { rem(c.id) }.onFailure { msg = c.name + ": " + (it.message ?: "failed") } } }
    fun saveConn(c: Conn) { st.putConn(c); conns = st.conns(); rems.remove(c.id)?.close(); mst.remove(c.id) }
    fun delConn(id: String) { rems.remove(id)?.close(); mst.remove(id); st.delConn(id); conns = st.conns() }
    fun openConn(c: Conn) { go(RP.make(c.id, "")) }

    fun key(e: android.view.KeyEvent): Boolean {
        val code = e.keyCode
        if (typing && dlg == null && !sOn) typing = false
        if (code in setOf(59, 60, 113, 114, 57, 58, 117, 118)) return false
        val k = android.view.KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").lowercase().removePrefix("dpad_").let {
            when (it) { "forward_del" -> "delete"; "del" -> "backspace"; "numpad_enter" -> "enter"; "page_up" -> "pageup"; "page_down" -> "pagedown"; else -> it }
        }
        val combo = norm(listOfNotNull(if (e.isCtrlPressed) "ctrl" else null, if (e.isAltPressed) "alt" else null, if (e.isShiftPressed) "shift" else null, if (e.isMetaPressed) "meta" else null, k).joinToString("+"))
        if (typing && !combo.contains('+')) return false
        if (dlg != null && combo != "escape") return false
        val a = acts().firstOrNull { (keys[it.id] ?: it.def)?.let { x -> norm(x) } == combo } ?: return false
        a.run(); return true
    }

    init {
        Exts.init(a, st); Fs.profile = vaultProfile()
        val rs = b("restore", true) && st.session.isNotEmpty() && restore(st.session)
        if (!rs) { panes.add(Pane().apply { tabs.add(Tb(root, V.valueOf(st.view))) }); refresh() }
        viewModelScope.launch { snapshotFlow { sess() }.debounce(700).collect { st.session = it } }
        Idx.start(a, viewModelScope, root, hidden)
        viewModelScope.launch { delay(600); conns.filter { it.auto && Exts.kindOn(it.kind) }.forEach { c -> launch { runCatching { rem(c.id) } } } }
    }
}

fun norm(s: String): String {
    val p = s.lowercase().split('+'); val m = listOf("ctrl", "alt", "shift", "meta").filter { it in p }
    return (m + p.filter { it !in m }).joinToString("+")
}

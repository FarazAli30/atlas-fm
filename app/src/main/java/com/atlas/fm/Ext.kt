package com.atlas.fm
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Extension SDK: implement [Ext] and add it to [Exts.all]. */
interface Ext {
    val id: String
    val name: String
    val desc: String
    fun targets(i: Item): List<String> = emptyList()
    suspend fun convert(c: Context, i: Item, f: File, to: String, out: File): Boolean = false
    fun claims(i: Item): Boolean = false
    @Composable fun Preview(i: Item, f: File) {}
    fun itemActs(vm: VM, l: List<Item>): List<Pair<String, () -> Unit>> = emptyList()
}

object Exts {
    val en = mutableStateMapOf<String, Boolean>()
    val decl = mutableStateListOf<Ext>()
    val first: List<Ext> = listOf(DocPrev, PandocExt, OpusExt, AtlasConv, IconExt, ThumbExt, CloudExt, NetExt)
    val all: List<Ext> get() = first + decl
    private lateinit var st: Store
    private lateinit var ctx: Context
    fun init(c: Context, s: Store) { ctx = c.applicationContext; st = s; all.forEach { en[it.id] = s.get("ext.${it.id}", "1") == "1" }; loadDecl(); IconExt.load(c, s) }
    fun on(e: Ext) = en[e.id] ?: true
    fun on(id: String) = en[id] ?: true
    fun set(e: Ext, b: Boolean) { en[e.id] = b; st.put("ext.${e.id}", if (b) "1" else "0") }
    fun active() = all.filter { on(it) }
    fun kindOn(kind: String) = if (Rems.oauth(kind)) on("cloud") else on("net")
    fun targets(i: Item) = active().flatMap { it.targets(i) }.distinct()
    fun preview(i: Item) = active().firstOrNull { it.claims(i) }
    fun loadDecl() {
        decl.clear()
        File(ctx.filesDir, "extensions").listFiles()?.forEach { d -> runCatching { decl.add(Decl(JSONObject(File(d, "extension.json").readText()), d.name)); en.putIfAbsent("x." + d.name, true) } }
    }
    fun install(z: File): String {
        val d = File(ctx.filesDir, "extensions/${z.nameWithoutExtension}").apply { deleteRecursively(); mkdirs() }
        ZipFile(z).use { zf -> zf.entries().asSequence().filter { !it.isDirectory && !it.name.contains("..") }.forEach { e -> File(d, e.name).apply { parentFile?.mkdirs() }.outputStream().use { o -> zf.getInputStream(e).copyTo(o) } } }
        check(File(d, "extension.json").exists()) { "extension.json missing" }
        loadDecl(); return d.name
    }
    fun remove(e: Ext) { if (e is Decl) { File(ctx.filesDir, "extensions/${e.dir}").deleteRecursively(); loadDecl() } }
}

class Decl(private val m: JSONObject, val dir: String) : Ext {
    override val id = "x.$dir"
    override val name = m.optString("name", dir)
    override val desc = m.optString("description", "Declarative extension v" + m.optString("version", "1"))
    override fun itemActs(vm: VM, l: List<Item>): List<Pair<String, () -> Unit>> {
        val cs = m.optJSONArray("commands") ?: return emptyList()
        return (0 until cs.length()).map { cs.getJSONObject(it) }.filter { c ->
            val a = c.optJSONArray("accepts"); val any = c.optBoolean("any", false)
            l.isNotEmpty() && l.all { i -> any || (!i.dir && a != null && (0 until a.length()).any { k -> a.getString(k).equals(i.ext, true) }) }
        }.mapNotNull { c ->
            val n = c.optJSONObject("intent") ?: return@mapNotNull null
            c.optString("title", c.optString("id")) to {
                val app = vm.getApplication<android.app.Application>()
                runCatching {
                    val f = l[0].file; val i = Intent(n.optString("action", Intent.ACTION_VIEW)).setDataAndType(Fs.uri(app, f), n.optString("mime", Fs.mime(f))).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    n.optString("package").takeIf { it.isNotEmpty() }?.let { p -> i.setPackage(p) }
                    app.startActivity(i)
                }.onFailure { vm.msg = "App not available" }
            }
        }
    }
}

object DocPrev : Ext {
    override val id = "docs"; override val name = "Document previews"; override val desc = "Text preview for DOCX, XLSX, PPTX, ODT/ODS/ODP, EPUB and RTF"
    override fun claims(i: Item) = i.ext in Docs.EXT
    @Composable override fun Preview(i: Item, f: File) {
        val t by produceState("…", f) { value = withContext(Dispatchers.IO) { Docs.text(f) } }
        SelectionContainer { Text(t, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
    }
}

object PandocExt : Ext {
    override val id = "pandoc"; override val name = "Pandoc-style conversion"; override val desc = "Offline Markdown / HTML / TXT / DOCX / ODT document conversion"
    override fun targets(i: Item) = if (i.dir || i.arc) emptyList() else Pandoc.targets(i.ext)
    override suspend fun convert(c: Context, i: Item, f: File, to: String, out: File) = Pandoc.convert(f, to, out)
}

object OpusExt : Ext {
    override val id = "opus"; override val name = "Opus & lossless audio"; override val desc = "Convert audio/video soundtracks to Opus, FLAC and WAV"
    override fun targets(i: Item) = if (!i.dir && !i.arc && (i.ext in AUD || i.ext in VID)) Audio.targets(i.ext) else emptyList()
    override suspend fun convert(c: Context, i: Item, f: File, to: String, out: File) = withContext(Dispatchers.IO) { Audio.convert(c, f, to, out); true }
}

object AtlasConv : Ext {
    override val id = "atlasconv"; override val name = "Atlas native converters"; override val desc = "Images, PDF/Office documents, subtitles, e-books, vectors, FLAC/PCM via the Atlas Rust core"
    private val memo = HashMap<String, List<String>>()
    override fun targets(i: Item) = if (i.dir || i.arc || i.rem || !Native.ok || i.path.startsWith("vlt://")) emptyList() else memo.getOrPut(i.path + i.mod) { Native.lines(Native.sf("") { Native.convOptions(i.path) }).map { it.substringBefore('\t') } }
    override suspend fun convert(c: Context, i: Item, f: File, to: String, out: File) = withContext(Dispatchers.IO) {
        val r = Native.sf("!ERR\tnative") { Native.convRun(f.path, to, out.parent ?: "") }
        if (Native.isErr(r)) throw Exception(Native.lastErr.ifEmpty { "Conversion failed" })
        val o = File(r); o == out || o.renameTo(out) || run { o.copyTo(out, true); o.delete(); true }
    }
}

object ThumbExt : Ext {
    override val id = "thumbs"; override val name = "Custom thumbnails"; override val desc = "APK icons, PDF first pages, album art and Office/EPUB covers in grids"
}
object CloudExt : Ext {
    override val id = "cloud"; override val name = "Cloud drives"; override val desc = "Google Drive, OneDrive and Dropbox in the sidebar"
}
object NetExt : Ext {
    override val id = "net"; override val name = "Network drives"; override val desc = "SMB, SFTP, FTP/FTPS and WebDAV connections"
}

object IconExt : Ext {
    override val id = "icons"; override val name = "VS Code icon packs"; override val desc = "Install a .vsix icon theme (e.g. Material Icon Theme) from the file manager"
    class Pack(val dir: File, val defs: Map<String, File>, val exts: Map<String, String>, val names: Map<String, String>, val folders: Map<String, String>, val file: String?, val folder: String?)
    var pack by mutableStateOf<Pack?>(null)
    var active by mutableStateOf("")
    private lateinit var root: File
    private lateinit var st: Store
    fun packs() = root.listFiles()?.filter { it.isDirectory }?.map { it.name } ?: emptyList()
    fun init0(c: Context, s: Store) { root = File(c.filesDir, "iconpacks"); st = s }
    fun load(c: Context, s: Store) { init0(c, s); select(s.get("iconpack")) }
    fun select(n: String) {
        active = n; st.put("iconpack", n); pack = null
        if (n.isEmpty()) return
        pack = runCatching { parse(File(root, n)) }.getOrNull()
    }
    fun remove(n: String) { File(root, n).deleteRecursively(); if (active == n) select("") }
    override fun claims(i: Item) = false
    override fun itemActs(vm: VM, l: List<Item>) = l.singleOrNull()?.takeIf { it.ext == "vsix" }?.let { v ->
        listOf("Install as icon pack" to { vm.install(v.file) })
    } ?: emptyList()
    fun install(f: File): String {
        val n = f.nameWithoutExtension; val d = File(root, n).apply { deleteRecursively(); mkdirs() }
        ZipFile(f).use { z -> z.entries().asSequence().filter { !it.isDirectory && !it.name.contains("..") && it.name.startsWith("extension/") }.forEach { e -> File(d, e.name.removePrefix("extension/")).apply { parentFile?.mkdirs() }.outputStream().use { o -> z.getInputStream(e).copyTo(o) } } }
        parse(d); select(n); return n
    }
    private fun parse(d: File): Pack {
        val pj = JSONObject(File(d, "package.json").readText())
        val t = pj.getJSONObject("contributes").getJSONArray("iconThemes").getJSONObject(0)
        val tf = File(d, t.getString("path")); val j = JSONObject(tf.readText())
        val defs = HashMap<String, File>(); val dj = j.getJSONObject("iconDefinitions")
        dj.keys().forEach { k -> dj.getJSONObject(k).optString("iconPath").takeIf { it.endsWith(".svg") || it.endsWith(".png") }?.let { p -> defs[k] = File(tf.parentFile, p).canonicalFile } }
        fun m(k: String) = j.optJSONObject(k)?.let { o -> o.keys().asSequence().associate { it.lowercase() to o.getString(it) } } ?: emptyMap()
        return Pack(d, defs, m("fileExtensions"), m("fileNames"), m("folderNames"), j.optString("file").ifEmpty { null }, j.optString("folder").ifEmpty { null })
    }
    fun iconFor(i: Item): File? {
        val p = pack ?: return null
        if (i.rem && false) return null
        val n = i.name.lowercase()
        val id = if (i.dir) p.folders[n] ?: p.folder else p.names[n] ?: run {
            var r: String? = null; var s = n
            while (r == null && s.contains('.')) { s = s.substringAfter('.'); r = p.exts[s] }
            r ?: p.file
        }
        return id?.let { p.defs[it] }?.takeIf { it.exists() }
    }
}

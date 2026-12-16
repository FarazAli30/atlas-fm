package com.atlas.fm
import java.io.File

object Native {
    val ok = runCatching { System.loadLibrary("atlas_core") }.isSuccess
    @JvmStatic external fun search(root: String, q: String, n: Int, hidden: Boolean, skip: String): String
    @JvmStatic external fun archiveList(p: String): String
    @JvmStatic external fun extract(p: String, d: String): Boolean
    @JvmStatic external fun extractOne(p: String, e: String, o: String): Boolean
    @JvmStatic external fun large(root: String, min: Long, n: Int): String
    @JvmStatic external fun dupes(root: String, min: Long): String
    @JvmStatic external fun dirSize(p: String): Long
    @JvmStatic external fun indexBuild(root: String, hidden: Boolean): String
    @JvmStatic external fun indexQuery(q: String, n: Int, mode: Int, under: String, skip: String): String
    @JvmStatic external fun indexSave(p: String): String
    @JvmStatic external fun indexLoad(p: String): String
    @JvmStatic external fun indexCount(): String
    @JvmStatic external fun junk(root: String): String
    @JvmStatic external fun treemap(p: String): String
    @JvmStatic external fun pdel(p: String): Boolean
    @JvmStatic external fun atlasInit(home: String, config: String, data: String, cache: String, trash: String): String
    @JvmStatic external fun aArcList(p: String, inner: String, pw: String): String
    @JvmStatic external fun aArcExtract(p: String, inner: String, dest: String, pw: String): String
    @JvmStatic external fun aArcExtractAll(p: String, dest: String, pw: String): String
    @JvmStatic external fun contentSearch(root: String, q: String, n: Int): String
    @JvmStatic external fun rank(q: String, items: String): String
    @JvmStatic external fun highlight(t: String, ext: String): String
    @JvmStatic external fun convOptions(p: String): String
    @JvmStatic external fun convRun(p: String, ext: String, outDir: String): String
    @JvmStatic external fun vaultProtect(src: String, pw: String, profile: String): String
    @JvmStatic external fun vaultOpen(root: String, pw: String, profile: String): String
    @JvmStatic external fun vaultName(root: String, profile: String): String
    @JvmStatic external fun vaultList(sid: Long, parent: String): String
    @JvmStatic external fun vaultExport(sid: Long, id: String, dest: String): String
    @JvmStatic external fun vaultImport(sid: Long, paths: String, parent: String): String
    @JvmStatic external fun vaultRestore(sid: Long): String
    @JvmStatic external fun vaultClose(sid: Long): String
    val pw = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile var lastErr = ""
    fun isErr(s: String) = s.startsWith("!ERR").also { if (it) lastErr = s.substringAfter('\t', "") }
    fun needsPw(e: String) = e.contains("assword", true) || e.contains("encrypted", true)
    fun <T> sf(d: T, b: () -> T): T = if (ok) runCatching(b).getOrDefault(d) else d
    private fun rar(p: String) = p.endsWith(".rar", true)
    private fun flat(p: String, w: String, dir: String, depth: Int, o: StringBuilder): Boolean {
        val r = sf("!ERR\tnative") { aArcList(p, dir, w) }
        if (isErr(r)) return false
        for (l in lines(r)) {
            val f = l.split('\t'); if (f.size < 3) continue
            val full = if (dir.isEmpty()) f[0] else "$dir/${f[0]}"
            o.append(if (f[2] == "true") "$full/\t0\t1\n" else "$full\t${f[1]}\t0\n")
            if (f[2] == "true" && depth < 24 && !flat(p, w, full, depth + 1, o)) return false
        }
        return true
    }
    fun alist(p: String): String {
        if (rar(p)) return Rar.list(p)
        val w = pw[p] ?: ""
        if (w.isEmpty()) { val own = sf("") { archiveList(p) }; if (own.isNotEmpty()) return own }
        lastErr = ""
        val o = StringBuilder(); return if (flat(p, w, "", 0, o)) o.toString() else ""
    }
    fun aext(p: String, d: String): Boolean {
        if (rar(p)) return Rar.extract(p, d)
        val w = pw[p] ?: ""
        if (w.isEmpty() && sf(false) { extract(p, d) }) return true
        return !isErr(sf("!ERR\tnative") { aArcExtractAll(p, d, w) })
    }
    fun aone(p: String, e: String, o: String): Boolean {
        if (rar(p)) return Rar.one(p, e, o)
        val w = pw[p] ?: ""
        if (w.isEmpty() && sf(false) { extractOne(p, e, o) }) return true
        return !isErr(sf("!ERR\tnative") { aArcExtract(p, e, o, w) })
    }
    fun ranked(q: String, l: List<String>): List<Int> =
        if (!ok || q.isBlank()) l.indices.filter { q.isBlank() || fzy(q, l[it]) } else sf(l.indices.filter { fzy(q, l[it]) }) { rank(q, l.joinToString("\n") { it.replace('\n', ' ') }).split(',').mapNotNull { it.toIntOrNull() } }
    private fun fzy(q: String, s: String): Boolean { var i = 0; for (c in s.lowercase()) if (i < q.length && c == q[i].lowercaseChar()) i++; return i == q.length }
    fun idxCount() = sf(0) { indexCount().toInt() }
    fun del(f: File) = sf(false) { pdel(f.path) } || f.deleteRecursively()
    fun lines(s: String) = s.lines().filter { it.isNotEmpty() }
}

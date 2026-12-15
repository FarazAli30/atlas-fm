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
    fun <T> sf(d: T, b: () -> T): T = if (ok) runCatching(b).getOrDefault(d) else d
    private fun rar(p: String) = p.endsWith(".rar", true)
    fun alist(p: String) = if (rar(p)) Rar.list(p) else sf("") { archiveList(p) }
    fun aext(p: String, d: String) = if (rar(p)) Rar.extract(p, d) else sf(false) { extract(p, d) }
    fun aone(p: String, e: String, o: String) = if (rar(p)) Rar.one(p, e, o) else sf(false) { extractOne(p, e, o) }
    fun idxCount() = sf(0) { indexCount().toInt() }
    fun del(f: File) = sf(false) { pdel(f.path) } || f.deleteRecursively()
    fun lines(s: String) = s.lines().filter { it.isNotEmpty() }
}

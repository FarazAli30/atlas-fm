package com.atlas.fm

object Native {
    val ok = runCatching { System.loadLibrary("atlas_core") }.isSuccess
    @JvmStatic external fun search(root: String, q: String, n: Int, hidden: Boolean, skip: String): String
    @JvmStatic external fun archiveList(p: String): String
    @JvmStatic external fun extract(p: String, d: String): Boolean
    @JvmStatic external fun extractOne(p: String, e: String, o: String): Boolean
    @JvmStatic external fun large(root: String, min: Long, n: Int): String
    @JvmStatic external fun dupes(root: String, min: Long): String
    @JvmStatic external fun dirSize(p: String): Long
    fun <T> sf(d: T, b: () -> T): T = if (ok) runCatching(b).getOrDefault(d) else d
}

package com.atlas.fm
import android.content.Context
import java.security.MessageDigest

class Store(c: Context) {
    private val p = c.getSharedPreferences("a", 0)
    var view: String
        get() = p.getString("v", "Grid")!!
        set(x) { p.edit().putString("v", x).apply() }
    var sort: String
        get() = p.getString("s", "Name")!!
        set(x) { p.edit().putString("s", x).apply() }
    var theme: Int
        get() = p.getInt("th", 0)
        set(x) { p.edit().putInt("th", x).apply() }
    var hidden: Boolean
        get() = p.getBoolean("h", false)
        set(x) { p.edit().putBoolean("h", x).apply() }
    private fun ss(k: String): Set<String> = p.getStringSet(k, emptySet())!!.toSet()
    private fun put(k: String, v: Set<String>) { p.edit().putStringSet(k, v).apply() }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun favs() = ss("f")
    fun fav(x: String) { val s = ss("f"); put("f", if (x in s) s - x else s + x) }
    fun tags() = ss("t").associate { it.substringAfter('|') to it.substringBefore('|').toInt() }
    fun tag(x: String, c: Int) { put("t", ss("t").filterNot { it.substringAfter('|') == x }.toSet() + (if (c >= 0) setOf("$c|$x") else emptySet())) }
    fun locks() = ss("l").map { it.substringAfter('|') }.toSet()
    fun lock(x: String, pw: String) { put("l", ss("l") + "${sha(pw)}|$x") }
    fun check(x: String, pw: String) = "${sha(pw)}|$x" in ss("l")
    fun unlock(x: String) { put("l", ss("l").filterNot { it.substringAfter('|') == x }.toSet()) }
}

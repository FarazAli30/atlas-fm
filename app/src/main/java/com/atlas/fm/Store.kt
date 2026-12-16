package com.atlas.fm
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class Conn(val id: String, val kind: String, val name: String, val host: String = "", val port: Int = 0, val user: String = "", val pass: String = "", val path: String = "", val auto: Boolean = true, val extra: String = "")

class Store(c: Context) {
    private val p = c.getSharedPreferences("a", 0)
    fun get(k: String, d: String = "") = p.getString(k, d) ?: d
    fun put(k: String, v: String) { p.edit().putString(k, v).apply() }
    var view: String
        get() = p.getString("v", "Grid")!!
        set(x) { p.edit().putString("v", x).apply() }
    var sort: String
        get() = p.getString("s", "Name")!!
        set(x) { p.edit().putString("s", x).apply() }
    var theme: Int
        get() = p.getInt("th", 8)
        set(x) { p.edit().putInt("th", x).apply() }
    var hidden: Boolean
        get() = p.getBoolean("h", false)
        set(x) { p.edit().putBoolean("h", x).apply() }
    var session: String
        get() = get("session")
        set(x) { put("session", x) }
    private fun ss(k: String): Set<String> = p.getStringSet(k, emptySet())!!.toSet()
    private fun putS(k: String, v: Set<String>) { p.edit().putStringSet(k, v).apply() }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun favs() = ss("f")
    fun fav(x: String) { val s = ss("f"); putS("f", if (x in s) s - x else s + x) }
    fun tags() = ss("t").associate { it.substringAfter('|') to it.substringBefore('|').toInt() }
    fun tag(x: String, c: Int) { putS("t", ss("t").filterNot { it.substringAfter('|') == x }.toSet() + (if (c >= 0) setOf("$c|$x") else emptySet())) }
    fun locks() = ss("l").map { it.substringAfter('|') }.toSet()
    fun lock(x: String, pw: String) { putS("l", ss("l") + "${Secret.hash(pw)}|$x") }
    fun check(x: String, pw: String) = ss("l").any { it.substringAfter('|') == x && it.substringBefore('|').let { h -> if (h.contains(':')) Secret.verify(pw, h) else h == sha(pw) } }
    fun unlock(x: String) { putS("l", ss("l").filterNot { it.substringAfter('|') == x }.toSet()) }

    private fun obj(k: String) = runCatching { JSONObject(get(k, "{}")) }.getOrDefault(JSONObject())
    private fun map(k: String) = obj(k).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
    private fun putMap(k: String, m: Map<String, String>) = put(k, JSONObject(m).toString())
    fun profiles() = map("profiles")
    fun putProfile(n: String, j: String) = putMap("profiles", profiles() + (n to j))
    fun delProfile(n: String) = putMap("profiles", profiles() - n)
    fun keys() = map("keys")
    fun setKeys(m: Map<String, String>) = putMap("keys", m)
    fun prefs() = map("prefs")
    fun setPref(k: String, v: String) = putMap("prefs", prefs() + (k to v))
    fun visit(path: String) {
        val m = map("visits").toMutableMap(); val n = m[path]?.substringBefore(',')?.toIntOrNull() ?: 0
        m[path] = "${n + 1},${System.currentTimeMillis()}"
        if (m.size > 300) m.entries.sortedBy { it.value.substringAfter(',').toLongOrNull() ?: 0 }.take(m.size - 250).forEach { m.remove(it.key) }
        putMap("visits", m)
    }
    fun recents(): List<String> {
        val now = System.currentTimeMillis()
        return map("visits").entries.map { (k, v) ->
            val (n, t) = v.split(',').let { (it[0].toIntOrNull() ?: 0) to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
            k to n * 100.0 / (1 + (now - t) / 86_400_000.0)
        }.sortedByDescending { it.second }.map { it.first }
    }
    fun conns(): List<Conn> = runCatching {
        val a = JSONArray(get("conns", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it)
            Conn(o.getString("id"), o.getString("kind"), o.getString("name"), o.optString("host"), o.optInt("port"), o.optString("user"), Secret.dec(o.optString("pass")), o.optString("path"), o.optBoolean("auto", true), Secret.dec(o.optString("extra")))
        }
    }.getOrDefault(emptyList())
    private fun saveConns(l: List<Conn>) = put("conns", JSONArray().apply { l.forEach { c -> put(JSONObject().put("id", c.id).put("kind", c.kind).put("name", c.name).put("host", c.host).put("port", c.port).put("user", c.user).put("pass", Secret.enc(c.pass)).put("path", c.path).put("auto", c.auto).put("extra", Secret.enc(c.extra))) } }.toString())
    fun putConn(c: Conn) { val l = conns(); saveConns(if (l.any { it.id == c.id }) l.map { if (it.id == c.id) c else it } else l + c) }
    fun delConn(id: String) = saveConns(conns().filter { it.id != id })
}

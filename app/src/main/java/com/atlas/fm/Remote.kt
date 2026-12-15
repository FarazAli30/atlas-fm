package com.atlas.fm
import android.content.Context
import android.util.Xml
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationService
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class RItem(val name: String, val dir: Boolean, val size: Long, val mod: Long)

interface Rem {
    fun list(p: String): List<RItem>
    fun read(p: String): InputStream
    fun write(p: String, ins: InputStream, len: Long)
    fun mkdir(p: String)
    fun delete(p: String, dir: Boolean)
    fun rename(a: String, b: String)
    fun close() {}
}

object RP {
    fun isRem(p: String) = p.startsWith("rem://")
    fun id(p: String) = p.removePrefix("rem://").substringBefore('/')
    fun path(p: String) = "/" + p.removePrefix("rem://").substringAfter('/', "").trim('/')
    fun make(id: String, p: String) = "rem://$id/" + p.trim('/')
    fun join(d: String, n: String) = d.trimEnd('/') + "/" + n
    fun parent(p: String): String? { val q = path(p); return if (q == "/") null else make(id(p), q.trimEnd('/').substringBeforeLast('/', "")) }
}

val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).build()
private val OCT = "application/octet-stream".toMediaType()
private val JSON = "application/json".toMediaType()

fun Response.chk(): Response { if (!isSuccessful) { val b = runCatching { body?.string()?.take(160) }.getOrNull(); close(); throw IOException("HTTP $code ${b ?: ""}") }; return this }
fun call(r: Request): Response = http.newCall(r).execute().chk()
fun jcall(r: Request): JSONObject = call(r).use { JSONObject(it.body!!.string()) }
fun stream(i: InputStream, len: Long) = object : RequestBody() {
    override fun contentType() = OCT
    override fun contentLength() = len
    override fun isOneShot() = true
    override fun writeTo(s: BufferedSink) { i.source().use { s.writeAll(it) } }
}
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
private fun iso(s: String?) = runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(s!!.take(19))!!.time }.getOrDefault(0L)
private class Wrap(i: InputStream, val done: () -> Unit) : FilterInputStream(i) { override fun close() { try { super.close() } finally { done() } } }

class OA(private val ctx: Context, private val c: Conn, private val save: (Conn) -> Unit) {
    private var st = AuthState.jsonDeserialize(c.extra)
    private val svc by lazy { AuthorizationService(ctx) }
    @Synchronized fun token(): String {
        val l = CountDownLatch(1); var t: String? = null; var er: Throwable? = null
        st.performActionWithFreshTokens(svc) { a, _, e -> t = a; er = e; l.countDown() }
        if (!l.await(40, TimeUnit.SECONDS)) throw IOException("Sign-in timeout")
        er?.let { throw IOException(it.message ?: "Sign in again") }
        save(c.copy(extra = st.jsonSerializeString()))
        return t ?: throw IOException("Sign in again")
    }
    fun req(url: String) = Request.Builder().url(url).header("Authorization", "Bearer ${token()}")
}

class Ftp(private val c: Conn, tls: Boolean) : Rem {
    private val f: FTPClient = if (tls) FTPSClient() else FTPClient()
    init {
        f.connectTimeout = 20000; f.defaultTimeout = 30000; f.controlEncoding = "UTF-8"
        f.connect(c.host, if (c.port > 0) c.port else 21)
        check(f.login(c.user.ifEmpty { "anonymous" }, c.pass.ifEmpty { "atlas@" })) { "Login failed" }
        if (f is FTPSClient) { f.execPBSZ(0); f.execPROT("P") }
        f.enterLocalPassiveMode(); f.setFileType(FTP.BINARY_FILE_TYPE)
    }
    private fun a(p: String) = (c.path.trimEnd('/') + p).ifEmpty { "/" }
    @Synchronized override fun list(p: String) = (f.listFiles(a(p)) ?: emptyArray()).filter { it.name != "." && it.name != ".." }.map { RItem(it.name, it.isDirectory, it.size, it.timestamp?.timeInMillis ?: 0) }
    @Synchronized override fun read(p: String): InputStream {
        val i = f.retrieveFileStream(a(p)) ?: throw IOException("Cannot read")
        return Wrap(i) { runCatching { f.completePendingCommand() } }
    }
    @Synchronized override fun write(p: String, ins: InputStream, len: Long) { ins.use { check(f.storeFile(a(p), it)) { "Upload failed" } } }
    @Synchronized override fun mkdir(p: String) { check(f.makeDirectory(a(p))) { "Cannot create folder" } }
    @Synchronized override fun delete(p: String, dir: Boolean) {
        if (dir) { list(p).forEach { delete(RP.join(p, it.name), it.dir) }; check(f.removeDirectory(a(p))) { "Delete failed" } } else check(f.deleteFile(a(p))) { "Delete failed" }
    }
    @Synchronized override fun rename(a: String, b: String) { check(f.rename(a(a), a(b))) { "Rename failed" } }
    override fun close() { runCatching { f.logout(); f.disconnect() } }
}

class Sftp(private val c: Conn, fp: (String) -> Unit) : Rem {
    private val s: Session
    private val ch: ChannelSftp
    init {
        val j = JSch()
        val key = c.extra.substringAfter("key=", "").substringBefore('\n')
        if (key.isNotEmpty()) j.addIdentity(key, c.pass.ifEmpty { null })
        s = j.getSession(c.user, c.host, if (c.port > 0) c.port else 22)
        if (key.isEmpty()) s.setPassword(c.pass)
        s.setConfig("StrictHostKeyChecking", "no"); s.timeout = 20000
        s.connect(20000)
        val seen = s.hostKey.getFingerPrint(j); val known = c.extra.substringAfter("fp=", "").substringBefore('\n')
        if (known.isEmpty()) fp(seen) else if (known != seen) { s.disconnect(); throw IOException("Host key changed") }
        ch = s.openChannel("sftp") as ChannelSftp; ch.connect(20000)
    }
    private fun a(p: String) = (c.path.trimEnd('/') + p).ifEmpty { "/" }
    @Synchronized override fun list(p: String) = ch.ls(a(p)).filterIsInstance<ChannelSftp.LsEntry>().filter { it.filename != "." && it.filename != ".." }.map { RItem(it.filename, it.attrs.isDir, it.attrs.size, it.attrs.mTime * 1000L) }
    @Synchronized override fun read(p: String): InputStream = ch.get(a(p))
    @Synchronized override fun write(p: String, ins: InputStream, len: Long) { ins.use { ch.put(it, a(p)) } }
    @Synchronized override fun mkdir(p: String) { ch.mkdir(a(p)) }
    @Synchronized override fun delete(p: String, dir: Boolean) { if (dir) { list(p).forEach { delete(RP.join(p, it.name), it.dir) }; ch.rmdir(a(p)) } else ch.rm(a(p)) }
    @Synchronized override fun rename(a: String, b: String) { ch.rename(a(a), a(b)) }
    override fun close() { runCatching { ch.disconnect(); s.disconnect() } }
}

class Smb(private val c: Conn) : Rem {
    private val cx = BaseContext(PropertyConfiguration(Properties().apply { setProperty("jcifs.smb.client.minVersion", "SMB202"); setProperty("jcifs.smb.client.maxVersion", "SMB311") }))
        .withCredentials(if (c.user.isEmpty()) NtlmPasswordAuthenticator() else NtlmPasswordAuthenticator(c.user.substringBefore('\\', "").ifEmpty { null }, c.user.substringAfter('\\'), c.pass))
    private fun u(p: String, dir: Boolean = false): SmbFile {
        val b = "smb://${c.host}${if (c.port > 0) ":${c.port}" else ""}/" + (c.path.trim('/') + "/" + p.trim('/')).trim('/')
        return SmbFile(if (dir && !b.endsWith("/")) "$b/" else b, cx)
    }
    init { u("/", true).exists() }
    override fun list(p: String) = u(p, true).listFiles().map { RItem(it.name.trimEnd('/'), it.isDirectory, if (it.isDirectory) 0 else it.length(), it.lastModified()) }
    override fun read(p: String): InputStream = u(p).inputStream
    override fun write(p: String, ins: InputStream, len: Long) { ins.use { i -> u(p).outputStream.use { i.copyTo(it, 128 * 1024) } } }
    override fun mkdir(p: String) { u(p, true).mkdirs() }
    override fun delete(p: String, dir: Boolean) { u(p, dir).delete() }
    override fun rename(a: String, b: String) { u(a, false).let { f -> f.renameTo(u(b, f.isDirectory)) } }
}

class Dav(private val c: Conn) : Rem {
    private val base = (if (c.host.startsWith("http")) c.host else "https://${c.host}${if (c.port > 0) ":${c.port}" else ""}").trimEnd('/') + "/" + c.path.trim('/')
    private val au = if (c.user.isEmpty()) null else Credentials.basic(c.user, c.pass)
    private fun url(p: String) = base.trimEnd('/') + p.split('/').joinToString("/") { enc(it) }
    private fun rq(u: String) = Request.Builder().url(u).apply { au?.let { header("Authorization", it) } }
    init { call(rq(url("/")).method("PROPFIND", "".toRequestBody()).header("Depth", "0").build()).close() }
    override fun list(p: String): List<RItem> {
        val r = call(rq(url(p).trimEnd('/') + "/").method("PROPFIND", "".toRequestBody()).header("Depth", "1").build())
        val x = Xml.newPullParser().apply { setFeature("http://xmlpull.org/v1/doc/features.html#process-namespaces", true); setInput(r.body!!.byteStream(), null) }
        val o = mutableListOf<RItem>(); var href = ""; var dir = false; var len = 0L; var mod = 0L; var tag = ""; var first = true
        val fm = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        while (x.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) when (x.eventType) {
            org.xmlpull.v1.XmlPullParser.START_TAG -> { tag = x.name; if (tag == "response") { href = ""; dir = false; len = 0; mod = 0 }; if (tag == "collection") dir = true }
            org.xmlpull.v1.XmlPullParser.TEXT -> { val t = x.text.trim(); if (t.isNotEmpty()) when (tag) { "href" -> href = t; "getcontentlength" -> len = t.toLongOrNull() ?: 0; "getlastmodified" -> mod = runCatching { fm.parse(t)!!.time }.getOrDefault(0) } }
            org.xmlpull.v1.XmlPullParser.END_TAG -> if (x.name == "response") {
                if (first) first = false else {
                    val n = URLDecoder.decode(href.replace("+", "%2B"), "UTF-8").trimEnd('/').substringAfterLast('/')
                    if (n.isNotEmpty()) o.add(RItem(n, dir, len, mod))
                }
            }
        }
        r.close()
        return o
    }
    override fun read(p: String): InputStream = call(rq(url(p)).build()).body!!.byteStream()
    override fun write(p: String, ins: InputStream, len: Long) { call(rq(url(p)).put(stream(ins, len)).build()).close() }
    override fun mkdir(p: String) { call(rq(url(p)).method("MKCOL", null).build()).close() }
    override fun delete(p: String, dir: Boolean) { call(rq(url(p)).delete().build()).close() }
    override fun rename(a: String, b: String) { call(rq(url(a)).method("MOVE", null).header("Destination", url(b)).header("Overwrite", "F").build()).close() }
}

class Dropbox(private val o: OA) : Rem {
    private fun api(ep: String, j: JSONObject) = jcall(o.req("https://api.dropboxapi.com/2/files/$ep").post(j.toString().toRequestBody(JSON)).build())
    private fun a(p: String) = if (p == "/") "" else p
    override fun list(p: String): List<RItem> {
        val out = mutableListOf<RItem>()
        var r = api("list_folder", JSONObject().put("path", a(p)).put("limit", 2000))
        while (true) {
            val e = r.getJSONArray("entries")
            for (i in 0 until e.length()) e.getJSONObject(i).let { out.add(RItem(it.getString("name"), it.getString(".tag") == "folder", it.optLong("size"), iso(it.optString("server_modified")))) }
            if (!r.getBoolean("has_more")) break
            r = api("list_folder/continue", JSONObject().put("cursor", r.getString("cursor")))
        }
        return out
    }
    override fun read(p: String): InputStream = call(o.req("https://content.dropboxapi.com/2/files/download").header("Dropbox-API-Arg", JSONObject().put("path", a(p)).toString()).post("".toRequestBody()).build()).body!!.byteStream()
    override fun write(p: String, ins: InputStream, len: Long) {
        call(o.req("https://content.dropboxapi.com/2/files/upload").header("Dropbox-API-Arg", JSONObject().put("path", a(p)).put("mode", "overwrite").toString()).post(stream(ins, len)).build()).close()
    }
    override fun mkdir(p: String) { api("create_folder_v2", JSONObject().put("path", a(p))) }
    override fun delete(p: String, dir: Boolean) { api("delete_v2", JSONObject().put("path", a(p))) }
    override fun rename(a: String, b: String) { api("move_v2", JSONObject().put("from_path", a(a)).put("to_path", a(b))) }
}

class OneDrive(private val o: OA) : Rem {
    private val g = "https://graph.microsoft.com/v1.0/me/drive"
    private fun at(p: String) = if (p == "/") "$g/root" else "$g/root:" + p.split('/').joinToString("/") { enc(it) }
    private fun ch(p: String) = if (p == "/") "$g/root/children" else at(p) + ":/children"
    override fun list(p: String): List<RItem> {
        val out = mutableListOf<RItem>(); var u: String? = ch(p) + "?\$top=500"
        while (u != null) {
            val r = jcall(o.req(u).build()); val v = r.getJSONArray("value")
            for (i in 0 until v.length()) v.getJSONObject(i).let { out.add(RItem(it.getString("name"), it.has("folder"), it.optLong("size"), iso(it.optString("lastModifiedDateTime")))) }
            u = r.optString("@odata.nextLink").ifEmpty { null }
        }
        return out
    }
    override fun read(p: String): InputStream = call(o.req(at(p) + ":/content").build()).body!!.byteStream()
    override fun write(p: String, ins: InputStream, len: Long) {
        if (len in 0..(3L shl 20)) { call(o.req(at(p) + ":/content").put(stream(ins, len)).build()).close(); return }
        val up = jcall(o.req(at(p) + ":/createUploadSession").post("{}".toRequestBody(JSON)).build()).getString("uploadUrl")
        val sz = 10L * 327_680; val buf = ByteArray(sz.toInt()); var off = 0L
        ins.use { i ->
            while (true) {
                var n = 0; while (n < buf.size) { val k = i.read(buf, n, buf.size - n); if (k < 0) break; n += k }
                if (n == 0) break
                val end = off + n - 1; val tot = if (len >= 0) len else if (n < buf.size) off + n else "*"
                call(Request.Builder().url(up).put(buf.copyOf(n).toRequestBody(OCT)).header("Content-Range", "bytes $off-$end/$tot").build()).close()
                off += n; if (n < buf.size) break
            }
        }
    }
    override fun mkdir(p: String) {
        val par = p.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
        jcall(o.req(ch(par)).post(JSONObject().put("name", p.trimEnd('/').substringAfterLast('/')).put("folder", JSONObject()).toString().toRequestBody(JSON)).build())
    }
    override fun delete(p: String, dir: Boolean) { call(o.req(at(p)).delete().build()).close() }
    override fun rename(a: String, b: String) {
        val j = JSONObject().put("name", b.substringAfterLast('/'))
        if (a.substringBeforeLast('/') != b.substringBeforeLast('/')) { val par = b.substringBeforeLast('/').ifEmpty { "/" }; j.put("parentReference", JSONObject().put("path", "/drive/root:" + (if (par == "/") "" else par))) }
        call(o.req(at(a)).patch(j.toString().toRequestBody(JSON)).build()).close()
    }
}

class Drive(private val o: OA) : Rem {
    private val ids = HashMap<String, String>().apply { put("/", "root") }
    private val api = "https://www.googleapis.com/drive/v3/files"
    private fun q(s: String) = enc(s)
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")
    private fun id(p: String): String {
        val k = "/" + p.trim('/')
        ids[k]?.let { return it }
        val par = id(k.substringBeforeLast('/').ifEmpty { "/" }); val n = k.substringAfterLast('/')
        val f = jcall(o.req("$api?q=${q("'$par' in parents and name='${esc(n)}' and trashed=false")}&fields=files(id)&pageSize=1").build()).getJSONArray("files")
        if (f.length() == 0) throw IOException("Not found: $n")
        return f.getJSONObject(0).getString("id").also { ids[k] = it }
    }
    override fun list(p: String): List<RItem> {
        val par = id(p); val out = mutableListOf<RItem>(); var pt = ""
        do {
            val r = jcall(o.req("$api?q=${q("'$par' in parents and trashed=false")}&fields=nextPageToken,files(id,name,mimeType,size,modifiedTime)&pageSize=1000${if (pt.isEmpty()) "" else "&pageToken=$pt"}").build())
            val f = r.getJSONArray("files")
            for (i in 0 until f.length()) f.getJSONObject(i).let { x ->
                val d = x.getString("mimeType") == "application/vnd.google-apps.folder"
                ids[RP.join(p, x.getString("name"))] = x.getString("id")
                out.add(RItem(x.getString("name"), d, x.optString("size").toLongOrNull() ?: 0, iso(x.optString("modifiedTime"))))
            }
            pt = r.optString("nextPageToken")
        } while (pt.isNotEmpty())
        return out
    }
    override fun read(p: String): InputStream {
        val i = id(p)
        val m = jcall(o.req("$api/$i?fields=mimeType").build()).getString("mimeType")
        return call((if (m.startsWith("application/vnd.google-apps")) o.req("$api/$i/export?mimeType=application/pdf") else o.req("$api/$i?alt=media")).build()).body!!.byteStream()
    }
    override fun write(p: String, ins: InputStream, len: Long) {
        val k = "/" + p.trim('/'); val ex = runCatching { id(k) }.getOrNull()
        val meta = JSONObject().apply { if (ex == null) { put("name", k.substringAfterLast('/')); put("parents", JSONArray().put(id(k.substringBeforeLast('/').ifEmpty { "/" }))) } }
        val b = o.req(if (ex == null) "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable" else "https://www.googleapis.com/upload/drive/v3/files/$ex?uploadType=resumable")
        val r = call((if (ex == null) b.post(meta.toString().toRequestBody(JSON)) else b.patch(meta.toString().toRequestBody(JSON))).build())
        val loc = r.header("Location") ?: throw IOException("Upload failed"); r.close()
        val u = call(Request.Builder().url(loc).put(stream(ins, len)).build())
        if (ex == null) runCatching { ids[k] = JSONObject(u.body!!.string()).getString("id") }
        u.close()
    }
    override fun mkdir(p: String) {
        val k = "/" + p.trim('/')
        val r = jcall(o.req(api).post(JSONObject().put("name", k.substringAfterLast('/')).put("mimeType", "application/vnd.google-apps.folder").put("parents", JSONArray().put(id(k.substringBeforeLast('/').ifEmpty { "/" }))).toString().toRequestBody(JSON)).build())
        ids[k] = r.getString("id")
    }
    override fun delete(p: String, dir: Boolean) { call(o.req("$api/${id(p)}").delete().build()).close(); ids.keys.removeAll { it == "/" + p.trim('/') || it.startsWith("/" + p.trim('/') + "/") } }
    override fun rename(a: String, b: String) {
        val i = id(a); val pa = a.substringBeforeLast('/').ifEmpty { "/" }; val pb = b.substringBeforeLast('/').ifEmpty { "/" }
        val u = "$api/$i" + if (pa != pb) "?addParents=${id(pb)}&removeParents=${id(pa)}" else ""
        call(o.req(u).patch(JSONObject().put("name", b.substringAfterLast('/')).toString().toRequestBody(JSON)).build()).close()
        ids.keys.removeAll { it == "/" + a.trim('/') || it.startsWith("/" + a.trim('/') + "/") }
    }
}

object Rems {
    val KINDS = listOf("sftp" to "SFTP", "ftp" to "FTP", "ftps" to "FTPS", "smb" to "SMB / Windows share", "webdav" to "WebDAV", "gdrive" to "Google Drive", "onedrive" to "OneDrive", "dropbox" to "Dropbox")
    fun oauth(k: String) = k in setOf("gdrive", "onedrive", "dropbox")
    fun open(ctx: Context, c: Conn, save: (Conn) -> Unit): Rem = when (c.kind) {
        "ftp" -> Ftp(c, false)
        "ftps" -> Ftp(c, true)
        "sftp" -> Sftp(c) { fp -> save(c.copy(extra = c.extra.lines().filterNot { it.startsWith("fp=") }.joinToString("\n") + "\nfp=$fp")) }
        "smb" -> Smb(c)
        "webdav" -> Dav(c)
        "dropbox" -> Dropbox(OA(ctx, c, save))
        "onedrive" -> OneDrive(OA(ctx, c, save))
        "gdrive" -> Drive(OA(ctx, c, save))
        else -> error("Unknown connection type")
    }
}

@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun QuickLook(vm: VM, i: Item, close: () -> Unit) {
    val c = LocalContext.current
    val l = remember(i) { vm.pvList.takeIf { x -> x.any { it.path == i.path } } ?: listOf(i) }
    val ps = rememberPagerState(l.indexOfFirst { it.path == i.path }.coerceAtLeast(0)) { l.size }
    var zoom by remember { mutableStateOf(false) }
    val cur = l[ps.currentPage.coerceIn(0, l.lastIndex)]
    val f by produceState<File?>(null, cur) { value = runCatching { vm.real(cur) }.getOrNull() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.Default.Close, null) }
                    Column(Modifier.weight(1f)) { Text(cur.name, maxLines = 1, overflow = Ell); if (l.size > 1) Text("${ps.currentPage + 1} / ${l.size}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    f?.let { y ->
                        IconButton({ Fs.open(c, y, true) }) { Icon(Icons.Default.OpenInNew, null) }
                        IconButton({ Fs.share(c, listOf(y)) }) { Icon(Icons.Default.Share, null) }
                    }
                }
                HorizontalPager(ps, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !zoom) { n -> Body(vm, l[n]) { zoom = it } }
            }
        }
    }
}

@Composable fun Body(vm: VM, i: Item, onZoom: (Boolean) -> Unit) {
    val f by produceState<File?>(null, i) { value = runCatching { vm.real(i) }.getOrNull() }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        val x = f
        val e = Exts.preview(i)
        when {
            x == null -> CircularProgressIndicator()
            i.ext in IMG -> Zoom(x, onZoom)
            i.ext in VID || i.ext in AUD -> AndroidView({ cx -> VideoView(cx).apply { setMediaController(MediaController(cx).also { it.setAnchorView(this) }); setVideoPath(x.path); setOnPreparedListener { start() } } }, Modifier.fillMaxSize())
            i.ext == "pdf" -> Pdf(x)
            i.ext == "apk" -> ApkInfo(x)
            e != null -> e.Preview(i, x)
            i.ext in TXT -> Code(x, i.ext)
            else -> Text("No preview")
        }
    }
}

@Composable fun Zoom(f: File, onZoom: (Boolean) -> Unit) {
    var s by remember { mutableFloatStateOf(1f) }; var o by remember { mutableStateOf(Offset.Zero) }
    val ts = rememberTransformableState { z, p, _ -> s = (s * z).coerceIn(1f, 8f); o = if (s > 1f) o + p else Offset.Zero; onZoom(s > 1.02f) }
    AsyncImage(f, null, Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { s = if (s > 1f) 1f else 2.5f; o = Offset.Zero; onZoom(s > 1.02f) }) }
        .transformable(ts, canPan = { s > 1f }).graphicsLayer(scaleX = s, scaleY = s, translationX = o.x, translationY = o.y), contentScale = ContentScale.Fit)
}

private val KW = setOf("fun", "val", "var", "class", "object", "interface", "if", "else", "for", "while", "when", "return", "import", "package", "def", "function", "const", "let", "public", "private", "protected", "static", "void", "int", "long", "float", "double", "boolean", "string", "true", "false", "null", "None", "True", "False", "new", "this", "self", "fn", "mut", "pub", "use", "struct", "enum", "impl", "match", "in", "is", "as", "try", "catch", "throw", "async", "await", "from", "with", "lambda", "elif", "except", "final", "override", "extends", "implements", "export", "default", "switch", "case", "break", "continue", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "CREATE", "TABLE")
private val TOK = Regex("(/\\*[\\s\\S]*?\\*/|//[^\\n]*|<!--[\\s\\S]*?-->|(?m)^\\s*#[^\\n]*)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')|(\\b\\d+(?:\\.\\d+)?\\b)|(\\b[A-Za-z_][A-Za-z0-9_]*\\b)")

private val KC = mapOf(1 to Color(0xFFC678DD), 2 to Color(0xFFE5C07B), 3 to Color(0xFFD19A66), 4 to Color(0xFF6AAB73), 5 to Color(0xFF7F8C8D), 6 to Color(0xFF56B6C2), 7 to Color(0xFF6AAB73), 8 to Color(0xFFE06C75), 9 to Color(0xFF61AFEF), 10 to Color(0xFFE06C75), 11 to Color(0xFFE5C07B), 12 to Color(0xFF61AFEF))

fun highlight(t: String, ext: String): AnnotatedString {
    if (t.length > 200_000 || ext in setOf("txt", "csv", "tsv", "srt", "vtt")) return AnnotatedString(t)
    if (Native.ok) {
        val sp = Native.sf("") { Native.highlight(t, ext) }
        if (sp.isNotEmpty()) return buildAnnotatedString {
            append(t)
            sp.split(';').forEach { x -> val f = x.split(','); if (f.size == 3) { val c = KC[f[0].toIntOrNull()]; val a = f[1].toIntOrNull(); val b = f[2].toIntOrNull()
                if (c != null && a != null && b != null && a < b && b <= t.length) addStyle(SpanStyle(color = c), a, b) } }
        }
    }
    if (t.length > 60_000) return AnnotatedString(t)
    val cm = Color(0xFF7F8C8D); val st = Color(0xFF6AAB73); val nm = Color(0xFFD19A66); val kw = Color(0xFFC678DD)
    return buildAnnotatedString {
        append(t); var last = 0
        TOK.findAll(t).forEach { m ->
            val c = when { m.groups[1] != null -> cm; m.groups[2] != null -> st; m.groups[3] != null -> nm; m.groups[4] != null && m.value in KW -> kw; else -> null }
            if (c != null) addStyle(SpanStyle(color = c), m.range.first, m.range.last + 1)
            last = m.range.last
        }
    }
}

fun mdAnnot(t: String, code: Color, link: Color): AnnotatedString = buildAnnotatedString {
    val inl = Regex("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|`(.+?)`|\\[(.+?)]\\((.+?)\\)")
    fun line(s: String) {
        var p = 0
        inl.findAll(s).forEach { m ->
            append(s.substring(p, m.range.first)); p = m.range.last + 1
            when {
                m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
                m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groupValues[2]) }
                m.groupValues[3].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code.copy(alpha = .15f))) { append(m.groupValues[3]) }
                else -> withStyle(SpanStyle(color = link, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)) { append(m.groupValues[4]) }
            }
        }
        append(s.substring(p))
    }
    var fence = false
    for (l in t.lines()) {
        if (l.trimStart().startsWith("```")) { fence = !fence; continue }
        if (fence) { withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code.copy(alpha = .15f))) { append(l) }; append("\n"); continue }
        val h = Regex("^(#{1,6})\\s+(.*)").find(l)
        when {
            h != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (26 - h.groupValues[1].length * 2).sp)) { line(h.groupValues[2]) }
            Regex("^\\s*[-*+]\\s+").containsMatchIn(l) -> { append("  •  "); line(l.replace(Regex("^\\s*[-*+]\\s+"), "")) }
            l.startsWith(">") -> withStyle(SpanStyle(color = Color.Gray, fontStyle = FontStyle.Italic)) { line(l.removePrefix(">").trim()) }
            else -> line(l)
        }
        append("\n")
    }
}

@Composable fun Code(f: File, ext: String) {
    val t by produceState(AnnotatedString("…"), f) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val s = f.bufferedReader().use { r -> val b = CharArray(200_000); String(b, 0, r.read(b).coerceAtLeast(0)) }
                if (ext in MD) mdAnnot(s, Color.Gray, Color(0xFF64B5F6)) else highlight(s, ext)
            }.getOrDefault(AnnotatedString("Unreadable"))
        }
    }
    SelectionContainer { Text(t, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), fontFamily = if (ext in MD) FontFamily.Default else FontFamily.Monospace, fontSize = if (ext in MD) 14.sp else 12.sp) }
}

@Composable fun ApkInfo(f: File) {
    val c = LocalContext.current
    val pi = remember(f) { c.packageManager.getPackageArchiveInfo(f.path, 0) }
    Column(Modifier.padding(20.dp)) {
        if (pi == null) Text("Not a valid APK") else {
            Text(pi.packageName, style = MaterialTheme.typography.titleMedium)
            Text("Version ${pi.versionName ?: "?"}")
            Text(Fs.fmt(f.length()))
        }
    }
}

@Composable fun Pdf(f: File) {
    val pdf = remember(f) { runCatching { PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    if (pdf == null) { Text("Cannot open this PDF (damaged or password protected)", Modifier.padding(16.dp)); return }
    val r: PdfRenderer = pdf
    DisposableEffect(r) { onDispose { synchronized(r) { r.close() } } }
    LazyColumn(Modifier.fillMaxSize()) {
        items(r.pageCount) { n ->
            val bm by produceState<Bitmap?>(null, n) {
                value = withContext(Dispatchers.IO) {
                    synchronized(r) { runCatching {
                        val p = r.openPage(n)
                        val b = Bitmap.createBitmap(1080, (1080f * p.height / p.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); p.close(); b
                    }.getOrNull() }
                }
            }
            bm?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().padding(vertical = 2.dp), contentScale = ContentScale.FillWidth) }
        }
    }
}

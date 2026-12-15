package com.atlas.fm
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.*

class RI(val icon: ImageVector, val label: String, val run: () -> Unit)

/** Press, drag and release on a sector (or just tap it). */
@Composable fun Radial(title: String, items: List<RI>, x: () -> Unit) {
    if (items.isEmpty()) { x(); return }
    Dialog(x, DialogProperties(usePlatformDefaultWidth = false)) {
        var hi by remember { mutableIntStateOf(-1) }
        val pri = MaterialTheme.colorScheme.primary; val sv = MaterialTheme.colorScheme.surfaceVariant
        val onP = MaterialTheme.colorScheme.onPrimary; val onS = MaterialTheme.colorScheme.onSurface; val dn = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val n = items.size
            val cx = w / 2; val cy = h / 2; val ro = min(w, h) * 0.46f; val ri = ro * 0.36f; val mid = (ro + ri) / 2
            fun hit(o: Offset): Int {
                val dx = o.x - cx; val dy = o.y - cy; val d = hypot(dx, dy)
                if (d < ri * 0.85f || d > ro * 1.12f) return -1
                var a = atan2(dy, dx) + PI / 2 + PI / n
                a = ((a % (2 * PI)) + 2 * PI) % (2 * PI)
                return (a / (2 * PI / n)).toInt().coerceAtMost(n - 1)
            }
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(items) {
                awaitEachGesture {
                    val d = awaitFirstDown(); hi = hit(d.position)
                    while (true) { val p = awaitPointerEvent().changes.first(); p.consume(); hi = hit(p.position); if (!p.pressed) break }
                    val pick = hi; hi = -1
                    x(); if (pick >= 0) items[pick].run()
                }
            })
            Canvas(Modifier.fillMaxSize()) {
                val sw = 360f / n
                for (i in 0 until n) drawArc(if (i == hi) pri else sv.copy(alpha = .96f), -90f + i * sw - sw / 2 + 1.5f, sw - 3f, false,
                    Offset(cx - mid, cy - mid), Size(2 * mid, 2 * mid), style = Stroke(ro - ri))
            }
            Text(title, Modifier.align(Alignment.Center).width(with(dn) { (ri * 1.6f).toDp() }), color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3)
            items.forEachIndexed { i, it ->
                val th = -PI / 2 + i * 2 * PI / n; val px = cx + mid * cos(th).toFloat(); val py = cy + mid * sin(th).toFloat()
                val bw = with(dn) { 64.dp.toPx() }; val bh = with(dn) { 52.dp.toPx() }
                Column(Modifier.size(64.dp, 52.dp).offset { IntOffset((px - bw / 2).roundToInt(), (py - bh / 2).roundToInt()) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(it.icon, null, Modifier.size(24.dp), if (i == hi) onP else onS)
                    Text(it.label, fontSize = 10.sp, maxLines = 1, color = if (i == hi) onP else onS)
                }
            }
        }
    }
}

fun fmtIcon(f: String): ImageVector = when (f) {
    "jpg", "png", "webp", "gif", "bmp" -> Icons.Default.Image
    "pdf" -> Icons.Default.PictureAsPdf
    "mp4" -> Icons.Default.Movie
    "m4a", "flac", "opus", "wav", "mp3" -> Icons.Default.MusicNote
    "zip" -> Icons.Default.FolderZip
    "html", "md", "txt", "docx" -> Icons.Default.Description
    else -> Icons.Default.Transform
}

@Composable fun ConvWheel(vm: VM, i: Item, x: () -> Unit) =
    Radial(i.name, Convert.targets(i).map { f -> RI(fmtIcon(f), f.uppercase()) { vm.conv(i, f); vm.tab.sel.clear() } }, x)

@Composable fun QuickRing(vm: VM, l: List<Item>, x: () -> Unit) {
    val one = l.singleOrNull(); val c = androidx.compose.ui.platform.LocalContext.current; val arc = l.any { it.arc }
    val r = buildList {
        if (one != null && vm.previewable(one)) add(RI(Icons.Default.Visibility, "Preview") { vm.quick(one) })
        if (!arc) {
            add(RI(Icons.Default.ContentCopy, "Copy") { vm.copySys(l); vm.tab.sel.clear() })
            add(RI(Icons.Default.ContentCut, "Cut") { vm.clip = l; vm.cut = true; vm.tab.sel.clear() })
            add(RI(Icons.Default.Delete, "Delete") { vm.dlg = D.Del(l) })
            if (l.none { it.rem }) add(RI(Icons.Default.Share, "Share") { Fs.share(c, l.map { it.file }) })
            add(RI(Icons.Default.Inbox, "Park") { vm.park(l) })
            if (one != null) add(RI(Icons.Default.Edit, "Rename") { vm.dlg = D.Ren(one) }) else add(RI(Icons.Default.Edit, "Batch") { vm.dlg = D.Bat(l) })
            add(RI(Icons.Default.Compress, "Zip") { vm.zip(l.filter { !it.rem }); vm.tab.sel.clear() })
            if (one != null && Convert.targets(one).isNotEmpty()) add(RI(Icons.Default.Transform, "Convert") { vm.dlg = D.Wheel(one) })
            if (one != null) add(RI(Icons.Default.Label, "Tag") { vm.dlg = D.Tag(one) })
        }
        if (one != null) add(RI(Icons.Default.Info, "Info") { vm.dlg = D.Props(one) })
        add(RI(Icons.Default.MoreHoriz, "More…") { vm.dlg = D.Ctx(l) })
    }
    Radial("${l.size} selected", r, x)
}

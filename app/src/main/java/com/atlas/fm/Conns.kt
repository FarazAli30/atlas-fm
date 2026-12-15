@file:OptIn(ExperimentalMaterial3Api::class)
package com.atlas.fm
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.openid.appauth.*
import java.util.UUID

private class OP(val auth: String, val tok: String, val scope: String, val redir: String, val extra: Map<String, String>)
private val OPS = mapOf(
    "gdrive" to OP("https://accounts.google.com/o/oauth2/v2/auth", "https://oauth2.googleapis.com/token", "https://www.googleapis.com/auth/drive", "com.atlas.fm:/oauth2redirect", mapOf("access_type" to "offline", "prompt" to "consent")),
    "onedrive" to OP("https://login.microsoftonline.com/common/oauth2/v2.0/authorize", "https://login.microsoftonline.com/common/oauth2/v2.0/token", "Files.ReadWrite.All offline_access User.Read", "com.atlas.fm://oauth", emptyMap()),
    "dropbox" to OP("https://www.dropbox.com/oauth2/authorize", "https://api.dropboxapi.com/oauth2/token", "files.metadata.read files.metadata.write files.content.read files.content.write", "com.atlas.fm://oauth", mapOf("token_access_type" to "offline"))
)

@Composable fun ConnList(vm: VM, x: () -> Unit) {
    AlertDialog(x, confirmButton = { TextButton(x) { Text("Close") } }, dismissButton = { TextButton({ vm.dlg = D.Conn(null) }) { Text("Add") } }, title = { Text("Connections") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (vm.conns.isEmpty()) Text("No connections yet.", fontSize = 13.sp)
            vm.conns.forEach { c -> ListItem({ Text(c.name) }, Modifier.clickable { x(); vm.openConn(c) }, supportingContent = { Text(c.kind.uppercase() + (if (c.host.isNotEmpty()) " · ${c.host}" else "")) },
                trailingContent = { IconButton({ vm.dlg = D.Conn(c) }) { Icon(Icons.Default.Edit, null) } }) }
        }
    })
}

@Composable fun ConnDlg(vm: VM, old: Conn?, x: () -> Unit) {
    val c = LocalContext.current
    var kind by remember { mutableStateOf(old?.kind ?: Rems.KINDS.first { Exts.kindOn(it.first) }.first) }
    var name by remember { mutableStateOf(old?.name ?: "") }; var host by remember { mutableStateOf(old?.host ?: "") }; var port by remember { mutableStateOf(old?.port?.takeIf { it > 0 }?.toString() ?: "") }
    var user by remember { mutableStateOf(old?.user ?: "") }; var pass by remember { mutableStateOf(old?.pass ?: "") }; var path by remember { mutableStateOf(old?.path ?: "") }
    var auto by remember { mutableStateOf(old?.auto ?: true) }; var extra by remember { mutableStateOf(old?.extra ?: "") }
    var key by remember { mutableStateOf(old?.extra?.substringAfter("key=", "")?.substringBefore('\n') ?: "") }
    var menu by remember { mutableStateOf(false) }; var cid by remember { mutableStateOf(vm.set["cid.$kind"] ?: "") }
    val svc = remember { AuthorizationService(c) }
    DisposableEffect(Unit) { onDispose { svc.dispose() } }
    val oa = Rems.oauth(kind)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data ?: return@rememberLauncherForActivityResult
        val resp = AuthorizationResponse.fromIntent(d); val ex = AuthorizationException.fromIntent(d)
        if (resp != null) svc.performTokenRequest(resp.createTokenExchangeRequest()) { tr, e2 ->
            val s = AuthState(resp, ex); s.update(tr, e2)
            if (s.isAuthorized) { extra = s.jsonSerializeString(); vm.msg = "Signed in" } else vm.msg = "Sign-in failed: " + (e2?.errorDescription ?: "")
        } else vm.msg = "Sign-in cancelled"
    }
    fun fld(l: String, v: String, f: (String) -> Unit, pw: Boolean = false) = @Composable { OutlinedTextField(v, f, Modifier.fillMaxWidth().padding(vertical = 2.dp), label = { Text(l) }, singleLine = true, visualTransformation = if (pw) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None) }
    AlertDialog(x, title = { Text(if (old == null) "Add connection" else "Edit connection") },
        confirmButton = { TextButton({
            if (name.isBlank()) { vm.msg = "Enter a name"; return@TextButton }
            if (oa && extra.isEmpty()) { vm.msg = "Sign in first"; return@TextButton }
            if (!oa && host.isBlank()) { vm.msg = "Enter a host"; return@TextButton }
            if (oa) vm.pref("cid.$kind", cid)
            val ex = if (kind == "sftp") extra.lines().filterNot { it.startsWith("key=") }.joinToString("\n") + (if (key.isNotBlank()) "\nkey=$key" else "") else extra
            vm.saveConn(Conn(old?.id ?: UUID.randomUUID().toString().take(8), kind, name.trim(), host.trim(), port.toIntOrNull() ?: 0, user, pass, path, auto, ex)); x()
        }) { Text("Save") } },
        dismissButton = { Row { if (old != null) TextButton({ vm.delConn(old.id); x() }) { Text("Remove") }; TextButton(x) { Text("Cancel") } } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) { Text(Rems.KINDS.first { it.first == kind }.second) }
                    DropdownMenu(menu, { menu = false }) { Rems.KINDS.filter { Exts.kindOn(it.first) }.forEach { (k, n) -> DropdownMenuItem({ Text(n) }, { kind = k; menu = false; cid = vm.set["cid.$k"] ?: ""; if (old == null) extra = "" }) } }
                }
                fld("Name", name, { name = it })()
                if (oa) {
                    fld("OAuth client ID (from your own app registration)", cid, { cid = it })()
                    Text(if (extra.isNotEmpty()) "✓ Signed in" else "Not signed in", fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                    Button({ if (cid.isBlank()) vm.msg = "Enter the client ID first" else OPS[kind]?.let { o ->
                        val cfg = AuthorizationServiceConfiguration(Uri.parse(o.auth), Uri.parse(o.tok))
                        val rq = AuthorizationRequest.Builder(cfg, cid.trim(), ResponseTypeValues.CODE, Uri.parse(o.redir)).setScope(o.scope).setAdditionalParameters(o.extra).build()
                        launcher.launch(svc.getAuthorizationRequestIntent(rq))
                    } }) { Text(if (extra.isEmpty()) "Sign in" else "Sign in again") }
                } else {
                    fld(if (kind == "webdav") "URL or host" else "Host", host, { host = it })()
                    fld("Port (optional)", port, { port = it.filter(Char::isDigit) })()
                    fld(if (kind == "smb") "User (DOMAIN\\user) — empty = guest" else "User", user, { user = it })()
                    fld(if (kind == "sftp") "Password / key passphrase" else "Password", pass, { pass = it }, true)()
                    fld(if (kind == "smb") "Share / folder (e.g. media/movies)" else "Start folder", path, { path = it })()
                    if (kind == "sftp") fld("Private key file (optional)", key, { key = it })()
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Auto-mount on startup", Modifier.weight(1f)); Switch(auto, { auto = it }) }
            }
        })
}

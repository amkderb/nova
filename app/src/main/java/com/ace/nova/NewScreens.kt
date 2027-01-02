package com.ace.nova

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessagesScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var smsTick by remember { mutableStateOf(0) }
    var waTick by remember { mutableStateOf(0) }
    var exTick by remember { mutableStateOf(0) }
    fun syncNow() {
        status = "syncing SMS..."
        scope.launch {
            val n = withContext(Dispatchers.IO) { MessageCenter.syncSms(ctx, store) }
            smsTick++
            status = if (n < 0) "couldn't read SMS (permission or system block)" else "read $n SMS messages (inbox + sent)"
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res[Manifest.permission.READ_SMS] == true || ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (ok) syncNow() else status = "READ_SMS permission is needed to read the inbox"
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val raw = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(3000000) } ?: "" }
                    val n = MessageCenter.importExport(store, raw)
                    exTick++
                    status = if (n == 0) "no WhatsApp messages found in that file" else "imported $n WhatsApp messages from the export"
                } catch (e: Exception) { status = "import failed: " + (e.message ?: "") }
            }
        }
    }
    val sms = remember(smsTick) { try { JSONArray(store.smsContext) } catch (e: Exception) { JSONArray() } }
    val wa = remember(waTick) { try { JSONArray(store.waNotifications) } catch (e: Exception) { JSONArray() } }
    val ex = remember(exTick) { try { JSONArray(store.waExport) } catch (e: Exception) { JSONArray() } }
    val df = remember { SimpleDateFormat("dd/MM HH:mm", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("messages context", t, onBack)
        Text("SMS: " + sms.length() + " \u00b7 WhatsApp notifications: " + wa.length() + " \u00b7 exported WhatsApp messages: " + ex.length(), color = Color(t.accent2), fontSize = 12.sp)
        Text("Everything here is passed to the assistant as context when you chat.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
        Row {
            Button(onClick = {
                val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                if (ok) syncNow() else permLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
            }) { Text("read full SMS inbox", color = Color(t.bg)) }
            TextButton(onClick = { exportPicker.launch("*/*") }) { Text("import WhatsApp export", color = Color(t.accent2)) }
        }
        Row {
            TextButton(onClick = {
                val sb = StringBuilder()
                val sd = MessageCenter.smsDigest(store, 40); if (sd.isNotBlank()) sb.append("SMS:\n").append(sd).append("\n")
                val wd = MessageCenter.whatsappDigest(store, 40); if (wd.isNotBlank()) sb.append("WhatsApp:\n").append(wd).append("\n")
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("context", sb.toString()))
                status = "copied context digest - paste it in chat"
            }) { Text("copy context", color = Color(t.accent2)) }
            TextButton(onClick = {
                store.smsContext = "[]"; store.waNotifications = "[]"; store.waExport = "[]"
                smsTick++; waTick++; exTick++; status = "cleared local message context"
            }) { Text("clear", color = Color(t.accent2)) }
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        Text("recent SMS (in and out)", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        if (sms.length() == 0) Text("none read yet", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        for (i in 0 until Math.min(sms.length(), 12)) {
            val o = sms.optJSONObject(i) ?: continue
            val d = try { df.format(Date(o.optLong("date"))) } catch (e: Exception) { "" }
            Text("[" + o.optString("dir") + "] " + o.optString("address") + " \u00b7 " + d + "\n" + o.optString("body"), color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
        Text("WhatsApp (new, from notifications)", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        if (wa.length() == 0) Text("none captured yet - allow notification access and turn it on in Connectors", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        for (i in 0 until Math.min(wa.length(), 12)) {
            val o = wa.optJSONObject(i) ?: continue
            Text("[" + o.optString("chat") + "] " + o.optString("from") + ": " + o.optString("text"), color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
        Text("WhatsApp export (old chats)", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        if (ex.length() == 0) Text("none imported yet", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        val start = Math.max(0, ex.length() - 12)
        for (i in start until ex.length()) {
            val o = ex.optJSONObject(i) ?: continue
            Text("" + o.optString("date") + " " + o.optString("from") + ": " + o.optString("text"), color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

@Composable
fun TaskRunnerScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf("sort my folders and files per subject") }
    var treeUri by remember { mutableStateOf(store.prefs.getString("task_tree_uri", "") ?: "") }
    var folderName by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf(listOf<TaskStep>()) }
    var progress by remember { mutableStateOf(listOf<String>()) }
    var running by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<Pair<TaskStep, CompletableDeferred<Boolean>>?>(null) }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (e: Exception) { }
            treeUri = uri.toString()
            store.prefs.edit().putString("task_tree_uri", treeUri).apply()
            folderName = try { DocumentFile.fromTreeUri(ctx, uri)?.name ?: uri.lastPathSegment ?: "" } catch (e: Exception) { "" }
        }
    }
    fun refreshFolder() {
        if (treeUri.isNotBlank()) folderName = try { DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri))?.name ?: "" } catch (e: Exception) { "" }
    }
    LaunchedEffect(Unit) { refreshFolder() }
    fun addLine(s: String) { progress = (progress + s).takeLast(160) }
    fun makePlan() {
        val p = DeviceTaskRunner.plan(task, treeUri)
        steps = p
        progress = listOf("planned " + p.size + " steps")
    }
    fun runPlan() {
        if (running) return
        if (task.isBlank()) { addLine("type a task first"); return }
        val plan = DeviceTaskRunner.plan(task, treeUri)
        steps = plan
        running = true
        progress = listOf("starting " + plan.size + " steps")
        scope.launch {
            var i = 0
            for (s in plan) {
                i++
                if (s.kind == "unsupported" || s.kind == "need_folder") { addLine("step " + i + "/" + plan.size + ": " + s.title); continue }
                if (s.destructive) {
                    val d = CompletableDeferred<Boolean>()
                    pendingConfirm = Pair(s, d)
                    val ok = d.await()
                    pendingConfirm = null
                    if (!ok) { addLine("step " + i + "/" + plan.size + ": skipped " + s.title); continue }
                } else {
                    addLine("step " + i + "/" + plan.size + ": " + s.title)
                }
                val r = DeviceTaskRunner.executeStep(ctx, store, s) { line -> scope.launch { addLine("  " + line) } }
                addLine("  -> " + r)
                if (s.kind == "screen" && !ScreenControl.enabled(ctx)) addLine("  screen control is off - enable accessibility in Settings")
            }
            addLine("done")
            running = false
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("device task runner", t, onBack)
        Text("Plans the task, runs steps one by one, shows progress and asks before anything destructive. Files only inside the folder you pick with the system picker.", color = Color(t.text).copy(alpha = 0.65f), fontSize = 11.sp)
        Text("example: sort my folders and files per subject  \u00b7  open whatsapp then tap Search then type gado then back", color = Color(t.text).copy(alpha = 0.5f), fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
        NovaField(task, { task = it }, t, "task in plain words")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Button(onClick = { treePicker.launch(null) }) { Text("pick folder", color = Color(t.bg)) }
            Text("  " + (if (folderName.isBlank()) "no folder picked" else folderName), color = Color(t.accent2), fontSize = 12.sp)
        }
        Row(modifier = Modifier.padding(top = 6.dp)) {
            Button(onClick = { makePlan() }, enabled = !running) { Text("plan", color = Color(t.bg)) }
            TextButton(onClick = { runPlan() }, enabled = !running) { Text(if (running) "running..." else "run", color = Color(t.accent)) }
            TextButton(onClick = {
                DeviceTaskRunner.enqueue(ctx, store, task.trim(), treeUri)
                if (store.backgroundWork) { BackgroundWork.start(ctx); addLine("queued for background work (runs with screen off or locked)") }
                else addLine("queued - turn on Background work in Settings to run it with the screen off")
            }) { Text("queue background", color = Color(t.accent2)) }
        }
        if (steps.isNotEmpty()) {
            Text("steps (" + steps.size + ")", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            for ((idx, s) in steps.withIndex()) {
                Text((idx + 1).toString() + ". " + s.title + (if (s.destructive) "  [asks first]" else "") + (if (s.detail.isNotBlank()) "  - " + s.detail else ""), color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 1.dp))
            }
        }
        Text("progress", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Text(progress.joinToString("\n"), color = Color(t.text), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        val pc = pendingConfirm
        if (pc != null) {
            AlertDialog(onDismissRequest = { }, title = { Text("confirm step", color = Color(t.accent)) }, text = { Text("Run this step? " + pc.first.title + (if (pc.first.detail.isNotBlank()) "\n" + pc.first.detail else ""), color = Color(t.text)) },
                confirmButton = { TextButton(onClick = { pc.second.complete(true) }) { Text("allow once", color = Color(t.accent)) } },
                dismissButton = { TextButton(onClick = { pc.second.complete(false) }) { Text("skip", color = Color(t.text).copy(alpha = 0.6f)) } })
        }
    }
}

@Composable
fun MintDesktopScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var vncUrl by remember { mutableStateOf(store.mintVncUrl) }
    var keysUrl by remember { mutableStateOf(store.mintKeysUrl) }
    var token by remember { mutableStateOf(store.mintKeyToken) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var buttons by remember { mutableStateOf(MintKeys.load(store)) }
    var editing by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }
    fun startDesktop() {
        val gh = store.ghToken
        if (gh.isBlank()) { status = "add a GitHub token in Connectors first"; return }
        if (busy) return
        busy = true
        status = "starting the Mint desktop (loads saved state, VNC + tunnel, about 2-3 min)..."
        scope.launch {
            try {
                val rid = "d" + System.currentTimeMillis()
                withContext(Dispatchers.IO) { Gh.dispatchMint(gh, "desktop", rid) }
                var found = false
                for (i in 0..70) {
                    delay(5000)
                    val r = withContext(Dispatchers.IO) { Gh.mintResult(gh, rid) }
                    if (r != null) {
                        val v = r.optString("vnc_url", "")
                        val k = r.optString("keys_url", "")
                        val tk = r.optString("key_token", "")
                        if (v.isNotBlank() && k.isNotBlank()) {
                            vncUrl = v; keysUrl = k; token = tk
                            store.mintVncUrl = v; store.mintKeysUrl = k; store.mintKeyToken = tk; store.mintDesktopRun = rid
                            status = "desktop is live for about 40 minutes. tap open viewer, then use the buttons below."
                            found = true
                            break
                        }
                    }
                }
                if (!found) status = "the desktop link didn't show up yet - check the Mint shell workflow on GitHub and tap start again"
            } catch (e: Exception) { status = "failed: " + (e.message ?: "") }
            busy = false
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("Mint desktop", t, onBack)
        Text("One persistent Mint machine across runs (home state, browser profile and WhatsApp Web session saved). Open the viewer in your browser, then use these buttons to send key presses to the Mint.", color = Color(t.text).copy(alpha = 0.65f), fontSize = 11.sp)
        Row(modifier = Modifier.padding(top = 6.dp)) {
            Button(onClick = { startDesktop() }, enabled = !busy) { Text(if (busy) "starting..." else "start desktop", color = Color(t.bg)) }
            if (vncUrl.isNotBlank()) TextButton(onClick = { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vncUrl))) } catch (e: Exception) { } }) { Text("open viewer", color = Color(t.accent)) }
        }
        if (vncUrl.isNotBlank()) {
            Text("viewer: " + vncUrl, color = Color(t.accent2), fontSize = 10.sp)
            TextButton(onClick = {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("mint viewer", vncUrl))
                status = "viewer link copied"
            }) { Text("copy viewer link", color = Color(t.accent2)) }
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Text("keys", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (editing) "done editing" else "edit buttons", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.clickable {
                if (editing) { MintKeys.save(store, buttons) }
                editing = !editing
            }.padding(6.dp))
        }
        Text("sends key presses to the Mint through the tunnel; each button maps to any xdotool key name (a, space, Return, Shift_L, ctrl+c...)", color = Color(t.text).copy(alpha = 0.5f), fontSize = 10.sp)
        if (!editing) {
            for (row in buttons.chunked(4)) {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (b in row) {
                        Button(onClick = {
                            val ku = keysUrl; val tk = token
                            if (ku.isBlank()) { status = "start the desktop first" } else {
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { MintKeys.send(ku, tk, b.key) }
                                    status = r + " (" + b.label + ")"
                                }
                            }
                        }, modifier = Modifier.padding(end = 6.dp)) { Text(b.label, color = Color(t.bg)) }
                    }
                }
            }
        } else {
            for ((idx, b) in buttons.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    NovaField(b.label, { v -> buttons = buttons.toMutableList().also { it[idx] = b.copy(label = v) } }, t, "label", single = true, modifier = Modifier.weight(1f))
                    Text(" ", color = Color(t.text))
                    NovaField(b.key, { v -> buttons = buttons.toMutableList().also { it[idx] = b.copy(key = v) } }, t, "key", single = true, modifier = Modifier.weight(1f))
                    Text("x", color = Color(t.accent2), modifier = Modifier.clickable { buttons = buttons.filterIndexed { i, _ -> i != idx } }.padding(6.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                NovaField(newLabel, { newLabel = it }, t, "new label", single = true, modifier = Modifier.weight(1f))
                Text(" ", color = Color(t.text))
                NovaField(newKey, { newKey = it }, t, "key", single = true, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (newLabel.isNotBlank() && newKey.isNotBlank()) {
                        buttons = buttons + MintButton(newLabel.trim(), newKey.trim())
                        newLabel = ""; newKey = ""
                    }
                }) { Text("add", color = Color(t.accent)) }
            }
            Button(onClick = { MintKeys.save(store, buttons); editing = false; status = "saved " + buttons.size + " buttons" }) { Text("save layout", color = Color(t.bg)) }
        }
    }
}

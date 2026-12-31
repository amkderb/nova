package com.ace.nova

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    lateinit var store: Store
    lateinit var tts: TtsManager
    val wakeEvents = mutableIntStateOf(0)
    var wakeText = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext)
        Notify.ensureChannels(this)
        tts = TtsManager(this, store)
        ProactiveWorker.schedule(this)
        handleIntent(intent)
        setContent { AppRoot(this, store, tts) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }
    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("wake", false) == true) {
            wakeText.value = intent.getStringExtra("wake_text") ?: ""
            wakeEvents.intValue++
        }
    }
    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}

data class Attachment(val kind: String, val name: String, val mime: String, val text: String = "", val b64: String = "")

@Composable
fun AppRoot(activity: MainActivity, store: Store, tts: TtsManager) {
    var tick by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(if (store.onboarded) "chat" else "onboard") }
    val t = remember(tick) { store.theme() }
    val bump: () -> Unit = { tick++ }
    MaterialTheme(colorScheme = colorSchemeFor(t)) {
        Surface(modifier = Modifier.fillMaxSize().background(Color(t.bg))) {
            Box(modifier = Modifier.fillMaxSize().background(Color(t.bg))) {
                when (screen) {
                    "onboard" -> OnboardingScreen(store, t) { store.onboarded = true; bump(); screen = "chat" }
                    "chat" -> ChatScreen(activity, store, tts, t, bump) { screen = it }
                    "settings" -> SettingsScreen(store, t, { screen = "chat" }, { screen = it; bump() })
                    "memory" -> MemoryScreen(store, t, { screen = "settings" }, bump)
                    "import" -> ImportScreen(store, t, { screen = "settings" }, bump)
                    "themes" -> ThemesScreen(store, t, { screen = "settings" }, bump)
                    "voice" -> VoiceScreen(store, tts, t, { screen = "settings" })
                    "permissions" -> PermissionsScreen(store, t, { screen = "settings" }, bump)
                    "connectors" -> ConnectorsScreen(store, t, { screen = "settings" })
                    "notes" -> NotesScreen(store, t, { screen = "settings" })
                    "browser" -> BrowserScreen(store, t, { screen = "settings" })
                    "terminal" -> TerminalScreen(store, t, { screen = "settings" })
                    "screencontrol" -> ScreenControlScreen(store, t, { screen = "settings" })
                    else -> ChatScreen(activity, store, tts, t, bump) { screen = it }
                }
            }
        }
    }
}

fun describeAction(act: JSONObject): String {
    return when (act.optString("type")) {
        "alarm" -> "set an alarm for " + String.format(java.util.Locale.US, "%02d:%02d", act.optInt("hour", 7), act.optInt("minute", 0))
        "timer" -> "set a timer for " + act.optInt("seconds", 300) + " seconds"
        "reminder" -> "set a reminder: " + act.optString("text", "")
        "note" -> "save a note: " + act.optString("text", "")
        "open_app" -> "open " + act.optString("name", "")
        "screen_read" -> "read your screen"
        "screen_tap_text" -> "tap \"" + act.optString("text", "") + "\" on screen"
        "screen_type" -> "type \"" + act.optString("text", "") + "\" on screen"
        "screen_back" -> "press back"
        "screen_home" -> "go to the home screen"
        "mint" -> "run in Linux Mint: " + act.optString("command", "")
        "image" -> "generate an image: " + act.optString("prompt", "")
        else -> "do " + act.optString("type")
    }
}

@Composable
fun ChatScreen(activity: MainActivity, store: Store, tts: TtsManager, t: NovaTheme, bump: () -> Unit, onNavigate: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<ChatMsg>() }
    var sessionId by remember { mutableStateOf(store.lastSession) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var showSessions by remember { mutableStateOf(false) }
    var sessions by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var pending by remember { mutableStateOf<Triple<String, String, JSONObject>?>(null) }
    var attach by remember { mutableStateOf(listOf<Attachment>()) }
    var coding by remember { mutableStateOf(store.coding) }
    var web by remember { mutableStateOf(store.web) }
    val voice = remember { VoiceInput(ctx) }
    val listState = rememberLazyListState()

    fun addMsg(m: ChatMsg) { messages.add(m) }

    fun executeAction(act: JSONObject) {
        val type = act.optString("type")
        if (type == "mint") { runMintCmd(ctx, store, scope, messages, act.optString("command", "")); return }
        if (type == "image") {
            scope.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Api.call("image", JSONObject().put("prompt", act.optString("prompt"))) }
                    addMsg(ChatMsg("assistant", "here's your image", "image", emptyList(), listOf(r.optString("image_url"))))
                } catch (e: Exception) { addMsg(ChatMsg("assistant", "image failed: " + (e.message ?: ""), "error")) }
            }
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) { DeviceActions.execute(ctx, store, act) }
            addMsg(ChatMsg("assistant", res, "device"))
            if (type == "note") {
                try { withContext(Dispatchers.IO) { Api.call("notes_add", JSONObject().put("account_id", store.accountId).put("text", act.optString("text")).put("kind", "note")) } } catch (e: Exception) { }
            }
            if (type == "reminder") {
                try {
                    val b = JSONObject().put("account_id", store.accountId).put("text", act.optString("text")).put("kind", "reminder")
                    val at = DeviceActions.resolveTime(act)
                    b.put("due_at", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(at)))
                    withContext(Dispatchers.IO) { Api.call("notes_add", b) }
                } catch (e: Exception) { }
            }
        }
    }

    fun requestAction(ability: String, act: JSONObject) {
        if (!store.permit(ability)) {
            addMsg(ChatMsg("assistant", Commands.abilityLabel(ability) + " is turned off in your permissions checklist. Turn it on in Settings > Permissions and ask again.", "device"))
            return
        }
        if (store.autoAllowed(ability) || act.optString("type") == "note") { executeAction(act); return }
        pending = Triple(ability, "Want me to " + describeAction(act) + "?", act)
    }

    fun sendMessage(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        addMsg(ChatMsg("user", text))
        input = ""
        partial = ""
        busy = true
        scope.launch {
            val cmd = Commands.parse(text)
            if (cmd != null) {
                requestAction(cmd.first, cmd.second)
                busy = false
                return@launch
            }
            try {
                val body = JSONObject()
                    .put("account_id", store.accountId)
                    .put("message", text)
                    .put("coding", coding)
                    .put("web", web && store.permit("web"))
                    .put("local_time", Api.nowIso())
                if (sessionId.isNotBlank()) body.put("session_id", sessionId)
                if (IS_NOVEX && attach.isNotEmpty()) {
                    val arr = JSONArray()
                    for (a in attach) {
                        val o = JSONObject().put("kind", a.kind).put("name", a.name).put("mime", a.mime)
                        if (a.kind == "text") o.put("text", a.text) else o.put("data_base64", a.b64)
                        arr.put(o)
                    }
                    body.put("attachments", arr)
                    attach = listOf()
                }
                val r = withContext(Dispatchers.IO) { Api.call("chat", body) }
                val sid = r.optString("session_id", "")
                if (sid.isNotBlank()) { sessionId = sid; store.lastSession = sid }
                val reply = r.optString("reply", "")
                val model = r.optString("model", "")
                val srcs = ArrayList<SourceLink>()
                val sa = r.optJSONArray("sources")
                if (sa != null) for (i in 0 until sa.length()) { val o = sa.optJSONObject(i) ?: continue; srcs.add(SourceLink(o.optString("title"), o.optString("url"))) }
                val imgs = ArrayList<String>()
                val ia = r.optJSONArray("images")
                if (ia != null) for (i in 0 until ia.length()) imgs.add(ia.optString(i))
                var note = r.optString("note", "")
                if (model == "nova-v0" && IS_NOVEX && note.isBlank() && store.permit("chat")) note = ""
                val acts = r.optJSONArray("actions")
                if (acts != null) {
                    for (i in 0 until acts.length()) {
                        val a = acts.optJSONObject(i) ?: continue
                        val ability = when (a.optString("type")) { "mint" -> "mint"; "image" -> "images"; "screen_read", "screen_tap_text", "screen_type", "screen_back", "screen_home" -> "screen"; else -> "device" }
                        requestAction(ability, a)
                    }
                }
                addMsg(ChatMsg("assistant", reply, model, srcs, imgs, note))
                if (store.autoSpeak) tts.speak(reply)
            } catch (e: Exception) {
                addMsg(ChatMsg("assistant", "error: " + (e.message ?: "couldn't reach the server"), "offline"))
            }
            busy = false
        }
    }

    fun startListening(autoSend: Boolean) {
        if (!store.permit("voice")) { addMsg(ChatMsg("assistant", "Microphone & voice is off in your permissions checklist.", "device")); return }
        WakeService.paused = true
        listening = true
        partial = ""
        voice.start(object : VoiceInput.Callbacks {
            override fun onPartial(t: String) { partial = t }
            override fun onResult(t: String) { listening = false; WakeService.paused = false; if (autoSend) sendMessage(t) else input = t }
            override fun onError(msg: String) { listening = false; WakeService.paused = false; addMsg(ChatMsg("assistant", "voice: " + msg, "device")) }
            override fun onEnd() { listening = false; WakeService.paused = false }
        })
    }

    fun stopListening() { voice.stop(); listening = false; WakeService.paused = false }

    fun loadSession(id: String) {
        scope.launch {
            messages.clear()
            sessionId = id
            store.lastSession = id
            try {
                val r = withContext(Dispatchers.IO) { Api.call("session_messages", JSONObject().put("session_id", id).put("account_id", store.accountId)) }
                val arr = r.optJSONArray("messages") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val role = o.optString("role")
                    if (role != "user" && role != "assistant") continue
                    val srcs = ArrayList<SourceLink>()
                    val sa = o.optJSONArray("sources")
                    if (sa != null) for (j in 0 until sa.length()) { val s = sa.optJSONObject(j) ?: continue; srcs.add(SourceLink(s.optString("title"), s.optString("url"))) }
                    messages.add(ChatMsg(role, o.optString("content"), o.optString("model"), srcs))
                }
            } catch (e: Exception) { addMsg(ChatMsg("assistant", "couldn't load that chat: " + (e.message ?: ""), "offline")) }
        }
    }

    fun fetchSessions() {
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Api.call("sessions_list", JSONObject().put("account_id", store.accountId)) }
                val arr = r.optJSONArray("sessions") ?: JSONArray()
                val out = ArrayList<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val upd = o.optString("updated_at", "").take(16).replace("T", " ")
                    out.add(Pair(o.optString("id"), o.optString("title", "chat") + "  ·  " + upd))
                }
                sessions = out
            } catch (e: Exception) { sessions = listOf() }
        }
    }

    // profile refresh + last session
    LaunchedEffect(Unit) {
        try {
            val r = withContext(Dispatchers.IO) { Api.call("profile_get", JSONObject().put("account_id", store.accountId)) }
            val p = r.optJSONObject("profile")
            if (p != null) {
                val fa = p.optJSONArray("facts") ?: JSONArray()
                val fl = ArrayList<String>()
                for (i in 0 until fa.length()) fl.add(fa.optString(i))
                store.setFacts(fl)
                store.persona = p.optString("persona", "")
                store.instructions = p.optString("instructions", "")
            }
        } catch (e: Exception) { }
        if (store.lastSession.isNotBlank() && messages.isEmpty()) loadSession(store.lastSession)
    }

    // wake word handoff
    val wakeN = activity.wakeEvents.intValue
    LaunchedEffect(wakeN) {
        if (wakeN > 0) {
            val wt = activity.wakeText.value
            activity.wakeText.value = ""
            if (wt.length > 2) sendMessage(wt) else startListening(true)
        }
    }

    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && IS_NOVEX) {
            scope.launch {
                try {
                    val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0) }
                    if (bytes.isEmpty()) { addMsg(ChatMsg("assistant", "couldn't read that image", "device")); return@launch }
                    if (bytes.size > 3_500_000) { addMsg(ChatMsg("assistant", "image too big, pick one under 3.5 MB", "device")); return@launch }
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    attach = attach + Attachment("image", "image", mime, "", b64)
                } catch (e: Exception) { addMsg(ChatMsg("assistant", "couldn't read that image", "device")) }
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && IS_NOVEX) {
            scope.launch {
                try {
                    val txt = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(30000) } ?: "" }
                    if (txt.isNotBlank()) attach = attach + Attachment("text", uri.lastPathSegment ?: "file.txt", "text/plain", txt)
                } catch (e: Exception) { }
            }
        }
    }
    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startListening(true) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { try { notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS) } catch (e: Exception) { } }

    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }

    fun openUrl(u: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { } }

    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().imePadding().padding(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("\u2630", color = Color(t.accent), fontSize = 22.sp, modifier = Modifier.clickable { fetchSessions(); showSessions = true }.padding(6.dp))
            Column {
                Text(if (IS_NOVEX) "Novex" else "Nova", color = Color(t.accent), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(if (IS_NOVEX) "own + heavy" else "nova-v0", color = Color(t.accent2), fontSize = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("code", color = if (coding) Color(t.accent) else Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.clickable { coding = !coding; store.coding = coding }.padding(5.dp))
                Text("web", color = if (web) Color(t.accent) else Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.clickable { web = !web; store.web = web }.padding(5.dp))
                Text("+", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { messages.clear(); sessionId = ""; store.lastSession = "" }.padding(5.dp))
                Text("\u2699", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { onNavigate("settings") }.padding(5.dp))
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(messages) { m -> MessageBubble(m, t) { openUrl(it) } }
            if (listening) item { Text("listening\u2026 " + partial, color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
            if (busy) item { Text("thinking\u2026", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
        }
        if (attach.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in attach) Text("[" + a.kind + " " + a.name.take(18) + "]", color = Color(t.accent2), fontSize = 11.sp)
                Text("clear", color = Color(t.accent), fontSize = 11.sp, modifier = Modifier.clickable { attach = listOf() })
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (IS_NOVEX) {
                Text("img", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.clickable { imgPicker.launch("image/*") }.padding(4.dp))
                Text("doc", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.clickable { docPicker.launch("text/*") }.padding(4.dp))
            }
            OutlinedTextField(
                value = if (listening && partial.isNotBlank()) partial else input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                placeholder = { Text("ask " + (if (IS_NOVEX) "novex" else "nova") + "\u2026", color = Color(t.text).copy(alpha = 0.4f)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(t.accent), unfocusedBorderColor = Color(t.accent).copy(alpha = 0.35f),
                    cursorColor = Color(t.accent), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)
                )
            )
            Text(if (listening) "\u25A0" else "\uD83C\uDFA4", fontSize = 20.sp, modifier = Modifier.clickable {
                if (!store.permit("voice")) addMsg(ChatMsg("assistant", "Microphone & voice is off in your permissions checklist.", "device"))
                else if (listening) stopListening()
                else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) audioPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                else startListening(true)
            }.padding(6.dp))
            Text("\u27A4", color = Color(t.accent), fontSize = 22.sp, modifier = Modifier.clickable { sendMessage(input) }.padding(6.dp))
        }
    }

    if (showSessions) {
        AlertDialog(onDismissRequest = { showSessions = false }, title = { Text("chats", color = Color(t.accent)) }, text = {
            Column {
                Text("+ new chat", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { messages.clear(); sessionId = ""; store.lastSession = ""; showSessions = false }.padding(6.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                    items(sessions) { s ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.second.take(54), color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f).clickable { loadSession(s.first); showSessions = false })
                            Text("x", color = Color(t.accent2), fontSize = 14.sp, modifier = Modifier.clickable {
                                scope.launch { try { withContext(Dispatchers.IO) { Api.call("session_delete", JSONObject().put("session_id", s.first).put("account_id", store.accountId)) } } catch (e: Exception) { } }
                                sessions = sessions.filter { it.first != s.first }
                            }.padding(6.dp))
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { showSessions = false }) { Text("close", color = Color(t.accent)) } })
    }

    val p = pending
    if (p != null) {
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("permission", color = Color(t.accent)) }, text = { Text(p.second, color = Color(t.text)) },
            confirmButton = {
                Row {
                    TextButton(onClick = { pending = null; executeAction(p.third) }) { Text("allow once", color = Color(t.accent)) }
                    TextButton(onClick = { store.setAutoAllow(p.first, true); pending = null; executeAction(p.third) }) { Text("always allow", color = Color(t.accent2)) }
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("cancel", color = Color(t.text).copy(alpha = 0.6f)) } })
    }
}

fun runMintCmd(ctx: Context, store: Store, scope: kotlinx.coroutines.CoroutineScope, messages: MutableList<ChatMsg>, cmd: String) {
    val token = store.ghToken
    if (token.isBlank()) { messages.add(ChatMsg("assistant", "connect a GitHub token in Connectors first (classic token with repo + workflow scope).", "mint")); return }
    messages.add(ChatMsg("assistant", "running in Linux Mint (cloud): " + cmd, "mint"))
    scope.launch {
        try {
            val rid = "m" + System.currentTimeMillis()
            withContext(Dispatchers.IO) { Gh.dispatchMint(token, cmd, rid) }
            var out: JSONObject? = null
            for (i in 0..40) {
                delay(3000)
                out = withContext(Dispatchers.IO) { Gh.mintResult(token, rid) }
                if (out != null) break
            }
            if (out == null) messages.add(ChatMsg("assistant", "mint run queued but slow \u2014 try again in a minute or check Actions on GitHub.", "mint"))
            else {
                val exit = out.optInt("exit", -1)
                val o = out.optString("output", "")
                messages.add(ChatMsg("assistant", "```bash\n" + o.takeLast(4000).replace("```", "'''") + "\n```", "mint \u00b7 exit " + exit))
            }
        } catch (e: Exception) { messages.add(ChatMsg("assistant", "mint failed: " + (e.message ?: ""), "mint")) }
    }
}

@Composable
fun OnboardingScreen(store: Store, t: NovaTheme, onDone: () -> Unit) {
    var qs by remember { mutableIntStateOf(store.quietStart) }
    var qe by remember { mutableIntStateOf(store.quietEnd) }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        Text(if (IS_NOVEX) "Novex" else "Nova", color = Color(t.accent), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(if (IS_NOVEX) "Nova's older brother. Own model + heavy models, coding, vision, memory, proactive, themes." else "A small ai built from scratch. Chat, voice, code, device actions, themes, proactive.", color = Color(t.text), fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
        Text("set your quiet hours (no proactive notifications then)", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            Text("start ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qs = (qs + 23) % 24 }.padding(6.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qs), color = Color(t.text), fontWeight = FontWeight.Bold); Text("+", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qs = (qs + 1) % 24 }.padding(6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            Text("end ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qe = (qe + 23) % 24 }.padding(6.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qe), color = Color(t.text), fontWeight = FontWeight.Bold); Text("+", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qe = (qe + 1) % 24 }.padding(6.dp))
        }
        Text("default theme: " + DEFAULT_THEME_NAME + ". you can change it in Themes later.", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        Text("abilities start enabled for chat, voice and device basics; tick more in Settings > Permissions. nothing acts without asking unless you allow it.", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp)
        Button(onClick = { store.quietStart = qs; store.quietEnd = qe; if (store.themeCode.isBlank()) store.applyTheme(Themes.defaultTheme()); onDone() }, modifier = Modifier.padding(top = 18.dp)) { Text("start", color = Color(t.bg)) }
    }
}

@Composable
fun SettingsScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ctx = LocalContext.current
    var wake by remember { mutableStateOf(store.wakeOn) }
    var speak by remember { mutableStateOf(store.autoSpeak) }
    var qs by remember { mutableIntStateOf(store.quietStart) }
    var qe by remember { mutableIntStateOf(store.quietEnd) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { WakeService.start(ctx); wake = true; store.wakeOn = true }
    }
    fun row(label: String, action: () -> Unit) { Text(label, color = Color(t.text), fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { action() }.padding(vertical = 10.dp)) }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(12.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("< back", color = Color(t.accent), modifier = Modifier.clickable { onBack() }.padding(6.dp)); Text("settings", color = Color(t.accent), fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        row("Profile & memory (facts, persona)") { onNavigate("memory") }
        row("Import from another AI") { onNavigate("import") }
        row("Themes & theme editor") { onNavigate("themes") }
        row("Voice picker") { onNavigate("voice") }
        row("Permissions checklist") { onNavigate("permissions") }
        row("Connectors (GitHub, notifications, links)") { onNavigate("connectors") }
        row("Notes & reminders") { onNavigate("notes") }
        row("Browser (in-app, readable)") { onNavigate("browser") }
        row("Linux Mint terminal (cloud)") { onNavigate("terminal") }
        row("Screen control panel") { onNavigate("screencontrol") }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("Wake word \"" + wakeWords().first() + "\"", color = Color(t.text), modifier = Modifier.weight(1f))
            Switch(checked = wake, onCheckedChange = { on ->
                if (on) {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) { WakeService.start(ctx); wake = true; store.wakeOn = true }
                    else audioPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                } else { WakeService.stop(ctx); wake = false; store.wakeOn = false }
            })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("Speak replies aloud", color = Color(t.text), modifier = Modifier.weight(1f))
            Switch(checked = speak, onCheckedChange = { speak = it; store.autoSpeak = it })
        }
        Text("quiet hours (proactive notifications are held)", color = Color(t.accent2), fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("start ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qs = (qs + 23) % 24; store.quietStart = qs }.padding(5.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qs), color = Color(t.text)); Text("+", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qs = (qs + 1) % 24; store.quietStart = qs }.padding(5.dp))
            Text("  end ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qe = (qe + 23) % 24; store.quietEnd = qe }.padding(5.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qe), color = Color(t.text)); Text("+", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qe = (qe + 1) % 24; store.quietEnd = qe }.padding(5.dp))
        }
        row("Backup: copy state to clipboard") {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("nova backup", store.exportJson()))
            status = "backup copied (also kept in app-private .nova/state.json)"
        }
        row("Restore from clipboard") {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val txt = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                store.importJson(txt); status = "restored"
            } catch (e: Exception) { status = "restore failed: " + (e.message ?: "bad json") }
        }
        row("Test server") {
            scope.launch {
                status = "checking\u2026"
                status = try {
                    val r = withContext(Dispatchers.IO) { Api.call("ping") }
                    "server ok \u00b7 model " + r.optString("model") + " \u00b7 loaded=" + r.optBoolean("model_loaded") + " \u00b7 params=" + r.optInt("params") + " \u00b7 heavy=" + r.optBoolean("has_heavy_key") + " \u00b7 whatsapp=" + r.optBoolean("whatsapp_ready")
                } catch (e: Exception) { "server error: " + (e.message ?: "") }
            }
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        Text("About", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
        Text(if (IS_NOVEX) "Novex 1.0 (" + BuildConfig.APPLICATION_ID + "). Own from-scratch model + free OpenRouter fallback, vision, images, memory, proactive, Mint cloud shell." else "Nova 1.0 (" + BuildConfig.APPLICATION_ID + "). Own from-scratch model only (nova-v0, 636k params), built by Ace.", color = Color(t.text).copy(alpha = 0.8f), fontSize = 12.sp)
        Text("account: " + store.accountId + " (shared between Nova and Novex)", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

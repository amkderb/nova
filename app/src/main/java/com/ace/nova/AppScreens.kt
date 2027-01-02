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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.key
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
        BackgroundSyncWorker.schedule(this)
        if (store.backgroundWork) BackgroundWork.start(this)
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

data class ChatSession(val id: String, val title: String, val updatedAt: String)

fun chatDayLabel(iso: String): String {
    return try {
        val d = java.time.OffsetDateTime.parse(iso).toLocalDate()
        val today = java.time.LocalDate.now()
        when {
            d == today -> "Today"
            d == today.minusDays(1) -> "Yesterday"
            else -> "Earlier"
        }
    } catch (e: Exception) { "Earlier" }
}

@Composable
fun AppRoot(activity: MainActivity, store: Store, tts: TtsManager) {
    var tick by remember { mutableIntStateOf(0) }
    var scr by remember { mutableStateOf(if (store.onboarded) "chat" else "onboard") }
    val t = remember(tick) { store.theme() }
    val bump: () -> Unit = { tick++ }
    MaterialTheme(colorScheme = colorSchemeFor(t)) {
        Surface(modifier = Modifier.fillMaxSize().background(Color(t.bg))) {
            Box(modifier = Modifier.fillMaxSize().background(Color(t.bg))) {
                when (scr) {
                    "onboard" -> OnboardingScreen(store, tts, t) { store.onboarded = true; bump(); scr = "chat" }
                    "chat" -> key(store.accountId, tick) { ChatScreen(activity, store, tts, t, bump) { scr = it } }
                    "settings" -> SettingsScreen(store, t, { scr = "chat" }, { scr = it; bump() })
                    "memory" -> MemoryScreen(store, t, { scr = "settings" }, bump)
                    "import" -> ImportScreen(store, t, { scr = "settings" }, bump)
                    "themes" -> ThemesScreen(store, t, { scr = "settings" }, bump)
                    "voice" -> VoiceScreen(store, tts, t, { scr = "settings" })
                    "permissions" -> PermissionsScreen(store, t, { scr = "settings" }, bump)
                    "connectors" -> ConnectorsHub(store, t) { scr = "settings" }
                    "notes" -> NotesScreen(store, t, { scr = "settings" })
                    "browser" -> BrowserScreen(store, t, { scr = "settings" })
                    "terminal" -> TerminalScreen(store, t, { scr = "settings" })
                    "screencontrol" -> ScreenControlScreen(store, t, { scr = "settings" })
                    "messages" -> MessagesScreen(store, t) { scr = "settings" }
                    "tasks" -> TaskRunnerScreen(store, t) { scr = "settings" }
                    "mintdesktop" -> MintDesktopScreen(store, t) { scr = "settings" }
                    "accounts" -> AccountsScreen(store, t, { scr = "settings" }, { bump(); scr = "chat" })
                    "model" -> ModelConfigScreen(store, t, { scr = "settings" }, bump)
                    "debug" -> DebugScreen(store, t, { scr = "settings" })
                    else -> key(store.accountId, tick) { ChatScreen(activity, store, tts, t, bump) { scr = it } }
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
        "screen_scroll" -> "scroll " + act.optString("direction", "down")
        "screen_screenshot" -> "take a screenshot"
        "ui_flow" -> "run " + (act.optJSONArray("steps")?.length() ?: 0) + " screen steps"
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
    var drawerOpen by remember { mutableStateOf(false) }
    var sessions by remember { mutableStateOf(listOf<ChatSession>()) }
    var renameTarget by remember { mutableStateOf<ChatSession?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showAttach by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Triple<String, String, JSONObject>?>(null) }
    var attach by remember { mutableStateOf(listOf<Attachment>()) }
    var coding by remember { mutableStateOf(store.coding) }
    var web by remember { mutableStateOf(store.web) }
    val voice = remember { VoiceInput(ctx) }
    val listState = rememberLazyListState()
    var roleLabel by remember { mutableStateOf(store.prefs.getString("role_label", if (IS_NOVEX) "novex" else "nova") ?: "user") }
    var lastModel by remember { mutableStateOf("") }
    var lastViaHeavy by remember { mutableStateOf(false) }
    var connectPrompt by remember { mutableStateOf("") }

    fun addMsg(m: ChatMsg) { messages.add(m) }

    // every executed device/phone/cloud action is logged: locally (ring buffer of 40) and on the server action_log
    fun logAction(type: String, detail: String, ok: Boolean) {
        try {
            val arr = JSONArray(store.prefs.getString("action_log", "[]") ?: "[]")
            val next = JSONArray()
            next.put(JSONObject().put("t", System.currentTimeMillis()).put("type", type).put("detail", detail.take(160)).put("ok", ok).put("model", lastModel))
            for (i in 0 until Math.min(arr.length(), 40)) next.put(arr.get(i))
            store.prefs.edit().putString("action_log", next.toString()).apply()
        } catch (e: Exception) { }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Api.call("action_log", JSONObject().put("account_id", store.accountId).put("act", type).put("detail", detail.take(300)).put("ok", ok).put("model", lastModel)) }
            } catch (e: Exception) { }
        }
    }

    fun executeAction(act: JSONObject) {
        val type = act.optString("type")
        if (type == "mint") { logAction("mint", act.optString("command", ""), true); runMintCmd(ctx, store, scope, messages, act.optString("command", "")); return }
        if (type == "image") {
            scope.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Api.call("image", JSONObject().put("prompt", act.optString("prompt"))) }
                    logAction("image", act.optString("prompt"), true)
                    addMsg(ChatMsg("assistant", "here's your image", "image", emptyList(), listOf(r.optString("image_url"))))
                } catch (e: Exception) { addMsg(ChatMsg("assistant", "image failed: " + (e.message ?: ""), "error")) }
            }
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) { DeviceActions.execute(ctx, store, act) }
            logAction(type, res, !res.startsWith("failed"))
            addMsg(ChatMsg("assistant", res, "device"))
            try {
                if (type == "note") withContext(Dispatchers.IO) { Api.call("notes_add", JSONObject().put("account_id", store.accountId).put("text", act.optString("text")).put("kind", "note")) }
                if (type == "reminder") {
                    val at = DeviceActions.resolveTime(act)
                    val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(at))
                    withContext(Dispatchers.IO) { Api.call("notes_add", JSONObject().put("account_id", store.accountId).put("text", act.optString("text")).put("kind", "reminder").put("due_at", iso)) }
                }
            } catch (e: Exception) { }
        }
    }

    fun requestAction(ability: String, act: JSONObject, fromModel: Boolean) {
        if (!store.permit(ability)) {
            addMsg(ChatMsg("assistant", Commands.abilityLabel(ability) + " is turned off in your permissions checklist. Turn it on in Settings > Permissions and ask again.", "device"))
            return
        }
        // "always allow" only skips the confirm for direct commands and for a heavy model's structured action, never for the own model
        val auto = store.autoAllowed(ability) && (!fromModel || lastViaHeavy)
        if (auto || act.optString("type") == "note") { executeAction(act); return }
        pending = Triple(ability, "Want me to " + describeAction(act) + "?", act)
    }

    fun sendMessage(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        val conn = Connectors.known(text)
        if (conn != null) {
            addMsg(ChatMsg("user", text))
            connectPrompt = conn
            addMsg(ChatMsg("assistant", "tap Connect " + Connectors.label(conn) + " below and it opens that connector's screen (token or login goes there).", "connector"))
            return
        }
        connectPrompt = ""
        addMsg(ChatMsg("user", text))
        input = ""
        partial = ""
        busy = true
        scope.launch {
            val cmd = Commands.parse(text)
            if (cmd != null) { requestAction(cmd.first, cmd.second, false); busy = false; return@launch }
            try {
                val body = JSONObject().put("account_id", store.accountId).put("message", text).put("coding", coding).put("web", web && store.permit("web")).put("local_time", Api.nowIso())
                if (sessionId.isNotBlank()) body.put("session_id", sessionId)
                try {
                    if (store.screenWatch && !store.screenWatchPaused) {
                        val sc = ScreenWatch.digest(store)
                        if (sc.isNotBlank()) body.put("screen_context", sc)
                    }
                    val smc = MessageCenter.smsDigest(store)
                    if (smc.isNotBlank()) body.put("sms_context", smc)
                    val wac = MessageCenter.whatsappDigest(store)
                    if (wac.isNotBlank()) body.put("whatsapp_context", wac)
                } catch (e: Exception) { }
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
                val note = r.optString("note", "")
                val via = r.optString("via", "")
                val ownLabel = if (IS_NOVEX) "novex-v0" else "nova-v1"
                lastModel = model
                lastViaHeavy = via == "heavy" || (model.isNotBlank() && model != ownLabel)
                store.prefs.edit().putBoolean("is_owner", r.optBoolean("owner", false)).putBoolean("is_dev", r.optBoolean("dev", false)).putString("role_label", r.optString("role", "user")).apply()
                roleLabel = if (IS_NOVEX) (if (lastViaHeavy) "heavy \u00b7 " + r.optString("role", "user") else "own \u00b7 " + r.optString("role", "user")) else r.optString("role", "user")
                // action safety, client side: if the reply came from the own model (actions_allowed=false) no action is ever run
                val actionsAllowed = r.optBoolean("actions_allowed", model != ownLabel) && model != ownLabel
                val acts = r.optJSONArray("actions")
                if (acts != null && actionsAllowed) {
                    for (i in 0 until acts.length()) {
                        val a = acts.optJSONObject(i) ?: continue
                        val ability = when (a.optString("type")) { "mint" -> "mint"; "image" -> "images"; "screen_read", "screen_tap_text", "screen_type", "screen_back", "screen_home", "screen_scroll", "screen_screenshot", "ui_flow" -> "screen"; else -> "device" }
                        requestAction(ability, a, true)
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
                val out = ArrayList<ChatSession>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(ChatSession(o.optString("id"), o.optString("title", "New chat"), o.optString("updated_at", "")))
                }
                sessions = out
            } catch (e: Exception) { sessions = listOf() }
        }
    }
    fun startNewChat() { messages.clear(); sessionId = ""; store.lastSession = ""; drawerOpen = false }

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
                    attach = attach + Attachment("image", "image", mime, "", Base64.encodeToString(bytes, Base64.NO_WRAP))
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

    LaunchedEffect(messages.size, busy) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    fun openUrl(u: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { } }

    Box(modifier = Modifier.fillMaxSize().background(Color(t.bg))) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            // ---- clean top bar: menu, app name + model/tier label, mode toggles ----
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2630", color = Color(t.accent), fontSize = 22.sp, modifier = Modifier.clickable { fetchSessions(); drawerOpen = true }.padding(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (IS_NOVEX) "Novex" else "Nova", color = Color(t.text), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        (if (BuildConfig.MODEL_TIER.isNotBlank()) BuildConfig.MODEL_TIER + " \u00b7 " else "") + (if (lastModel.isNotBlank()) lastModel else roleLabel),
                        color = Color(t.accent2), fontSize = 11.sp, maxLines = 1
                    )
                }
                if (store.screenWatch) Text(if (store.screenWatchPaused) "paused" else "watch", color = if (store.screenWatchPaused) Color(t.text).copy(alpha = 0.55f) else Color(t.accent2), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 3.dp))
                Text("code", color = if (coding) Color(t.accent) else Color(t.text).copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.clickable { coding = !coding; store.coding = coding }.padding(5.dp))
                Text("web", color = if (web) Color(t.accent) else Color(t.text).copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.clickable { web = !web; store.web = web }.padding(5.dp))
            }
            // ---- chat bubbles ----
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)) {
                if (messages.isEmpty()) item {
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (IS_NOVEX) "Novex" else "Nova", color = Color(t.accent), fontWeight = FontWeight.Bold, fontSize = 26.sp)
                        Text("ask me anything", color = Color(t.text).copy(alpha = 0.5f), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                items(messages) { m -> MessageBubble(m, t) { openUrl(it) } }
                if (listening) item { Text("listening\u2026 " + partial, color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
                if (busy) item { Text("thinking\u2026", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
                if (connectPrompt.isNotBlank()) item {
                    val k = connectPrompt
                    Column(modifier = Modifier.padding(8.dp)) {
                        Button(onClick = { ConnectorGate.focus = k; connectPrompt = ""; onNavigate("connectors") }) { Text("Connect " + Connectors.label(k), color = Color(t.bg)) }
                    }
                }
            }
            if (attach.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (a in attach) Text("[" + a.kind + " " + a.name.take(18) + "]", color = Color(t.accent2), fontSize = 11.sp)
                    Text("clear", color = Color(t.accent), fontSize = 11.sp, modifier = Modifier.clickable { attach = listOf() })
                }
            }
            // ---- input bar: attach / type / voice / send ----
            Surface(color = Color(t.panel), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                    if (IS_NOVEX) {
                        Text("\uD83D\uDCCE", color = Color(t.accent2), fontSize = 18.sp, modifier = Modifier.clickable { showAttach = true }.padding(8.dp))
                    }
                    OutlinedTextField(
                        value = if (listening && partial.isNotBlank()) partial else input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        placeholder = { Text("Message " + (if (IS_NOVEX) "Novex" else "Nova") + "\u2026", color = Color(t.text).copy(alpha = 0.4f)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            cursorColor = Color(t.accent), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)
                        )
                    )
                    Text(if (listening) "\u25A0" else "\uD83C\uDFA4", fontSize = 18.sp, color = Color(t.accent2), modifier = Modifier.clickable {
                        if (!store.permit("voice")) addMsg(ChatMsg("assistant", "Microphone & voice is off in your permissions checklist.", "device"))
                        else if (listening) stopListening()
                        else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) audioPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                        else startListening(true)
                    }.padding(8.dp))
                    Surface(color = Color(t.accent), shape = RoundedCornerShape(50), modifier = Modifier.padding(bottom = 3.dp).clickable { sendMessage(input) }) {
                        Text("\u27A4", color = Color(t.bg), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp))
                    }
                }
            }
        }

        // ---- sliding left sidebar (ChatGPT style) ----
        val drawerX = animateDpAsState(targetValue = if (drawerOpen) 0.dp else (-304).dp, label = "sidebar")
        if (drawerOpen) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { drawerOpen = false })
        }
        Surface(color = Color(t.surface), shadowElevation = 8.dp, modifier = Modifier.width(300.dp).fillMaxHeight().offset(x = drawerX.value)) {
            Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(10.dp)) {
                Surface(color = Color(t.accent), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { startNewChat() }) {
                    Text("+  New chat", color = Color(t.bg), fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(12.dp))
                }
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                    for (group in listOf("Today", "Yesterday", "Earlier")) {
                        val gs = sessions.filter { chatDayLabel(it.updatedAt) == group }
                        if (gs.isNotEmpty()) {
                            item(key = "day_" + group) { Text(group, color = Color(t.accent2), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
                            items(gs, key = { it.id }) { s ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.title.ifBlank { "New chat" }.take(48), color = if (s.id == sessionId) Color(t.accent) else Color(t.text), fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f).clickable { loadSession(s.id); drawerOpen = false }.padding(vertical = 7.dp))
                                    Text("\u270E", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.clickable { renameTarget = s; renameText = s.title }.padding(6.dp))
                                    Text("\u2715", color = Color(t.text).copy(alpha = 0.55f), fontSize = 13.sp, modifier = Modifier.clickable {
                                        scope.launch { try { withContext(Dispatchers.IO) { Api.call("session_delete", JSONObject().put("session_id", s.id).put("account_id", store.accountId)) } } catch (e: Exception) { } }
                                        sessions = sessions.filter { it.id != s.id }
                                        if (sessionId == s.id) startNewChat()
                                    }.padding(6.dp))
                                }
                            }
                        }
                    }
                    if (sessions.isEmpty()) item { Text("no chats yet", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp)) }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color(t.accent), shape = RoundedCornerShape(50), modifier = Modifier.clickable { drawerOpen = false; onNavigate("memory") }) {
                        Text(store.accountId.take(1).uppercase(), color = Color(t.bg), fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(store.accountId, color = Color(t.text), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(roleLabel, color = Color(t.text).copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
                    }
                }
                Text("\u2699  Settings", color = Color(t.text), fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { drawerOpen = false; onNavigate("settings") }.padding(vertical = 7.dp))
                Text("\u25C9  Profile & memory", color = Color(t.text), fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { drawerOpen = false; onNavigate("memory") }.padding(vertical = 7.dp))
            }
        }
    }

    if (renameTarget != null) {
        val rt = renameTarget!!
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("rename chat", color = Color(t.accent)) }, text = {
            OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(t.accent), unfocusedBorderColor = Color(t.accent).copy(alpha = 0.35f), cursorColor = Color(t.accent), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)))
        }, confirmButton = {
            TextButton(onClick = {
                val title = renameText.trim().ifBlank { "New chat" }
                scope.launch { try { withContext(Dispatchers.IO) { Api.call("session_rename", JSONObject().put("session_id", rt.id).put("title", title).put("account_id", store.accountId)) } } catch (e: Exception) { } }
                sessions = sessions.map { if (it.id == rt.id) ChatSession(it.id, title, it.updatedAt) else it }
                renameTarget = null
            }) { Text("save", color = Color(t.accent)) }
        }, dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("cancel", color = Color(t.text).copy(alpha = 0.6f)) } })
    }

    if (showAttach) {
        AlertDialog(onDismissRequest = { showAttach = false }, title = { Text("attach", color = Color(t.accent)) }, text = { Text("pick what to attach to your message", color = Color(t.text)) },
            confirmButton = {
                Row {
                    TextButton(onClick = { showAttach = false; imgPicker.launch("image/*") }) { Text("image", color = Color(t.accent)) }
                    TextButton(onClick = { showAttach = false; docPicker.launch("text/*") }) { Text("document", color = Color(t.accent2)) }
                }
            },
            dismissButton = { TextButton(onClick = { showAttach = false }) { Text("cancel", color = Color(t.text).copy(alpha = 0.6f)) } })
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
    val low = cmd.trim().lowercase()
    val buildApk = low == "apk" || low.startsWith("build apk") || low.startsWith("build the apk") || low.startsWith("apk ") || low.startsWith("apk-") || low.startsWith("apk:")
    messages.add(ChatMsg("assistant", if (buildApk) "starting an APK build in the Linux Mint cloud (Nova + Novex). it takes a few minutes." else "running in Linux Mint (cloud): " + cmd, "mint"))
    scope.launch {
        try {
            val rid = "m" + System.currentTimeMillis()
            withContext(Dispatchers.IO) { if (buildApk) GhApk.dispatch(token, rid) else Gh.dispatchMint(token, cmd, rid) }
            var out: JSONObject? = null
            val tries = if (buildApk) 240 else 40
            val step = if (buildApk) 5000L else 3000L
            for (i in 0..tries) {
                delay(step)
                out = withContext(Dispatchers.IO) { Gh.mintResult(token, rid) }
                if (out != null) break
            }
            if (out == null) {
                messages.add(ChatMsg("assistant", if (buildApk) "the APK build is still running \u2014 it lands on the mint-latest release when done." else "mint run queued but slow \u2014 try again in a minute or check Actions on GitHub.", "mint"))
            } else if (buildApk) {
                val exit = out.optInt("exit", -1)
                if (exit == 0) {
                    val links = ArrayList<Pair<String, String>>()
                    val arr = out.optJSONArray("apks")
                    if (arr != null) for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        links.add(Pair(o.optString("name") + "  \u00b7  " + o.optString("size_mb") + " MB  \u00b7  sha256 " + o.optString("sha256").take(16) + "\u2026", o.optString("url")))
                    }
                    val mine = links.filter { it.first.startsWith(if (IS_NOVEX) "novex" else "nova") }
                    messages.add(ChatMsg("assistant", "built the full APKs \u2014 tap a file to download and install it", "mint \u00b7 exit 0", links = if (mine.isNotEmpty()) mine else links))
                } else {
                    val o = out.optString("output", "")
                    messages.add(ChatMsg("assistant", "the APK build failed\n```bash\n" + o.takeLast(3000).replace("```", "'''") + "\n```", "mint \u00b7 exit " + exit))
                }
            } else {
                val exit = out.optInt("exit", -1)
                val o = out.optString("output", "")
                messages.add(ChatMsg("assistant", "```bash\n" + o.takeLast(4000).replace("```", "'''") + "\n```", "mint \u00b7 exit " + exit))
            }
        } catch (e: Exception) { messages.add(ChatMsg("assistant", "mint failed: " + (e.message ?: ""), "mint")) }
    }
}

@Composable
fun OnboardChip(label: String, selected: Boolean, t: NovaTheme, onPick: () -> Unit) {
    Text((if (selected) "\u2713 " else "  ") + label, color = if (selected) Color(t.accent) else Color(t.text), fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.fillMaxWidth().clickable { onPick() }.padding(vertical = 6.dp))
}

@Composable
fun OnboardingScreen(store: Store, tts: TtsManager, t: NovaTheme, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var callsign by remember { mutableStateOf(store.prefs.getString("ob_callsign", "") ?: "") }
    var yourName by remember { mutableStateOf(store.prefs.getString("ob_name", "") ?: "") }
    var language by remember { mutableStateOf(store.prefs.getString("ob_language", "English") ?: "English") }
    var mainUse by remember { mutableStateOf(store.prefs.getString("ob_main_use", "") ?: "") }
    var interests by remember { mutableStateOf(store.prefs.getString("ob_interests", "") ?: "") }
    var project by remember { mutableStateOf(store.prefs.getString("ob_project", "") ?: "") }
    var voiceName by remember { mutableStateOf(store.voiceName) }
    var voiceIdx by remember { mutableIntStateOf(0) }
    var pitchPick by remember { mutableStateOf(store.pitch) }
    var ratePick by remember { mutableStateOf(store.rate) }
    var themePick by remember { mutableStateOf(store.themeCode.ifBlank { Themes.encode(Themes.defaultTheme()) }) }
    var qs by remember { mutableIntStateOf(store.quietStart) }
    var qe by remember { mutableIntStateOf(store.quietEnd) }
    var chatty by remember { mutableStateOf(store.prefs.getString("ob_chattiness", "balanced") ?: "balanced") }
    var humour by remember { mutableStateOf(store.prefs.getString("ob_humour", "dry") ?: "dry") }
    var saving by remember { mutableStateOf(false) }
    val total = 11
    val titles = listOf("callsign", "name", "language", "main use", "interests", "current project", "voice", "theme", "quiet hours", "chattiness", "humour")
    val voicePresets = listOf(Triple("deep and calm (default)", DEFAULT_PITCH, DEFAULT_RATE), Triple("balanced", 1.0f, 1.0f), Triple("bright", 1.18f, 1.05f))
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(t.accent), unfocusedBorderColor = Color(t.accent).copy(alpha = 0.35f),
        cursorColor = Color(t.accent), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)
    )

    fun finish() {
        if (saving) return
        saving = true
        store.quietStart = qs; store.quietEnd = qe
        store.pitch = pitchPick; store.rate = ratePick
        store.voiceName = voiceName
        store.applyTheme(Themes.decode(themePick) ?: Themes.defaultTheme())
        tts.applyConfig()
        val facts = ArrayList<String>()
        if (callsign.isNotBlank()) facts.add("call me " + callsign.trim())
        if (yourName.isNotBlank()) facts.add("my name is " + yourName.trim())
        if (language.isNotBlank()) facts.add("prefers replies in " + language.trim())
        if (mainUse.isNotBlank()) facts.add("mainly uses this assistant for " + mainUse.trim())
        if (interests.isNotBlank()) facts.add("interests: " + interests.trim())
        if (project.isNotBlank()) facts.add("current project: " + project.trim())
        val merged = (store.factsList() + facts).distinct()
        val persona = (when (chatty) { "short" -> "keeps answers short"; "chatty" -> "likes longer, chatty answers"; else -> "balanced answer length" }) + ", " + (when (humour) { "none" -> "straight answers, no jokes"; "playful" -> "playful humour is welcome"; else -> "dry, light humour is welcome" })
        val instr = ArrayList<String>()
        if (callsign.isNotBlank()) instr.add("Address the user as " + callsign.trim() + ".")
        if (language.isNotBlank()) instr.add("Reply in " + language.trim() + ".")
        instr.add("Quiet hours " + String.format(java.util.Locale.US, "%02d:00", qs) + " to " + String.format(java.util.Locale.US, "%02d:00", qe) + " (no proactive messages then).")
        val instructions = instr.joinToString(" ")
        store.setFacts(merged); store.persona = persona; store.instructions = instructions
        store.prefs.edit()
            .putString("ob_callsign", callsign.trim()).putString("ob_name", yourName.trim())
            .putString("ob_language", language.trim()).putString("ob_main_use", mainUse.trim())
            .putString("ob_interests", interests.trim()).putString("ob_project", project.trim())
            .putString("ob_chattiness", chatty).putString("ob_humour", humour).putString("ob_theme", themePick)
            .apply()
        store.mirror()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Api.call("profile_save", JSONObject().put("account_id", store.accountId).put("facts", JSONArray(merged)).put("persona", persona).put("instructions", instructions))
                }
            } catch (e: Exception) { }
            saving = false
            onDone()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        Text(if (IS_NOVEX) "Novex" else "Nova", color = Color(t.accent), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("question " + (step + 1) + " of " + total + " \u00b7 " + titles[step], color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        when (step) {
            0 -> {
                Text("what should it call you?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("a callsign: Ace, boss, sir, your name, anything.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                OutlinedTextField(value = callsign, onValueChange = { callsign = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("e.g. Ace", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            1 -> {
                Text("what's your name?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("real name or nickname, whatever you want it to know.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                OutlinedTextField(value = yourName, onValueChange = { yourName = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("your name", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            2 -> {
                Text("which language should it reply in?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OnboardChip("English", language.trim().equals("English", true), t) { language = "English" }
                OnboardChip("\u0627\u0644\u0639\u0631\u0628\u064a\u0629", language.trim() == "\u0627\u0644\u0639\u0631\u0628\u064a\u0629", t) { language = "\u0627\u0644\u0639\u0631\u0628\u064a\u0629" }
                OutlinedTextField(value = language, onValueChange = { language = it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, placeholder = { Text("or type another language", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            3 -> {
                Text("what will you mostly use it for?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = mainUse, onValueChange = { mainUse = it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, placeholder = { Text("study, code, daily stuff, writing...", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            4 -> {
                Text("what are you into?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = interests, onValueChange = { interests = it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, placeholder = { Text("football, games, making apps...", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            5 -> {
                Text("what are you working on right now?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = project, onValueChange = { project = it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, placeholder = { Text("a school project, an app, nothing yet", color = Color(t.text).copy(alpha = 0.4f)) }, colors = fieldColors)
            }
            6 -> {
                Text("pick a voice", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                for (i in 0 until voicePresets.size) {
                    OnboardChip(voicePresets[i].first, voiceIdx == i, t) {
                        voiceIdx = i; pitchPick = voicePresets[i].second; ratePick = voicePresets[i].third
                        store.pitch = pitchPick; store.rate = ratePick; tts.applyConfig()
                    }
                }
                val vs = tts.voices()
                if (vs.isNotEmpty()) {
                    Text("or a voice from this phone", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    for (v in vs.take(6)) {
                        OnboardChip(v.name + "  (" + v.locale + ")", voiceName == v.name, t) {
                            voiceName = v.name; voiceIdx = 3; store.voiceName = v.name; tts.applyConfig(); tts.preview("hey, this is " + (if (IS_NOVEX) "novex" else "nova") + ".")
                        }
                    }
                }
                Button(onClick = { tts.preview(if (IS_NOVEX) "hey. it's novex. calmer, older brother energy." else "hey. it's nova. wanna hear what this voice sounds like?") }, modifier = Modifier.padding(top = 6.dp)) { Text("test voice", color = Color(t.bg)) }
            }
            7 -> {
                Text("pick a theme", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                for (p in Themes.presets) {
                    OnboardChip(p.name + (if (p.name == DEFAULT_THEME_NAME) "  (default)" else ""), themePick == Themes.encode(p), t) { themePick = Themes.encode(p) }
                }
            }
            8 -> {
                Text("set your quiet hours", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("no proactive notifications then.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    Text("start ", color = Color(t.text))
                    Text("-", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qs = (qs + 23) % 24 }.padding(6.dp))
                    Text(String.format(java.util.Locale.US, "%02d:00", qs), color = Color(t.text), fontWeight = FontWeight.Bold)
                    Text("+", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qs = (qs + 1) % 24 }.padding(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    Text("end ", color = Color(t.text))
                    Text("-", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qe = (qe + 23) % 24 }.padding(6.dp))
                    Text(String.format(java.util.Locale.US, "%02d:00", qe), color = Color(t.text), fontWeight = FontWeight.Bold)
                    Text("+", color = Color(t.accent), fontSize = 20.sp, modifier = Modifier.clickable { qe = (qe + 1) % 24 }.padding(6.dp))
                }
            }
            9 -> {
                Text("how much should it say?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OnboardChip("short and to the point", chatty == "short", t) { chatty = "short" }
                OnboardChip("balanced", chatty == "balanced", t) { chatty = "balanced" }
                OnboardChip("chatty, longer answers", chatty == "chatty", t) { chatty = "chatty" }
            }
            10 -> {
                Text("what about humour?", color = Color(t.text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OnboardChip("none, keep it straight", humour == "none", t) { humour = "none" }
                OnboardChip("dry and light", humour == "dry", t) { humour = "dry" }
                OnboardChip("playful, jokes welcome", humour == "playful", t) { humour = "playful" }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 && !saving) TextButton(onClick = { step-- }) { Text("back", color = Color(t.accent2)) }
            if (step < total - 1) {
                Button(onClick = { step++ }, modifier = Modifier.padding(start = 8.dp)) { Text("next", color = Color(t.bg)) }
            } else {
                Button(onClick = { finish() }, enabled = !saving, modifier = Modifier.padding(start = 8.dp)) { Text(if (saving) "saving\u2026" else "start", color = Color(t.bg)) }
            }
        }
        Text("abilities start on for chat, voice and device basics. everything else is in Settings > Permissions, nothing acts without asking unless you allow it.", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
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
    var watch by remember { mutableStateOf(store.screenWatch) }
    var watchPaused by remember { mutableStateOf(store.screenWatchPaused) }
    var bgWork by remember { mutableStateOf(store.backgroundWork) }
    val scope = rememberCoroutineScope()
    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { WakeService.start(ctx); wake = true; store.wakeOn = true }
    }
    @Composable fun Row2(label: String, action: () -> Unit) {
        Text(label, color = Color(t.text), fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { action() }.padding(vertical = 10.dp))
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(12.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("< back", color = Color(t.accent), modifier = Modifier.clickable { onBack() }.padding(6.dp)); Text("settings", color = Color(t.accent), fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        Row2("Accounts (login, switch, same memory on any phone)") { onNavigate("accounts") }
        Row2("Profile & memory (facts, persona)") { onNavigate("memory") }
        Row2("Import from another AI") { onNavigate("import") }
        Row2("Themes & theme editor") { onNavigate("themes") }
        Row2("Voice picker") { onNavigate("voice") }
        Row2("Permissions checklist") { onNavigate("permissions") }
        Row2("Connectors (GitHub, notifications, links)") { onNavigate("connectors") }
        Row2("Notes & reminders") { onNavigate("notes") }
        Row2("Browser (in-app, readable)") { onNavigate("browser") }
        Row2("Linux Mint terminal (cloud)") { onNavigate("terminal") }
        Row2("Screen control panel") { onNavigate("screencontrol") }
        Row2("Messages context (full SMS + WhatsApp)") { onNavigate("messages") }
        Row2("Device task runner (multi-step tasks)") { onNavigate("tasks") }
        Row2("Mint desktop (VNC viewer + key buttons)") { onNavigate("mintdesktop") }
        Row2("Model & fallback (own model, heavy chain)") { onNavigate("model") }
        if (store.prefs.getBoolean("is_dev", false)) Row2("Debug (server state, logs, action log)") { onNavigate("debug") }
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
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Screen watch", color = Color(t.text))
                Text(if (!ScreenControl.enabled(ctx)) "needs the accessibility service on" else if (watchPaused) "paused" else if (watch) "on - reads real screen changes, skips password fields" else "off", color = Color(t.accent2), fontSize = 10.sp)
            }
            Switch(checked = watch, onCheckedChange = { on ->
                watch = on
                store.screenWatch = on
                if (!on) { watchPaused = false; store.screenWatchPaused = false }
                ScreenWatch.updateIndicator(ctx, store)
                if (on && !ScreenControl.enabled(ctx)) status = "turn on the accessibility service for screen watch"
            })
        }
        if (watch) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("Pause screen watch", color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(checked = watchPaused, onCheckedChange = { p -> watchPaused = p; store.screenWatchPaused = p; ScreenWatch.updateIndicator(ctx, store) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Background work", color = Color(t.text))
                Text(if (bgWork) "on - screen watch, message sync and queued tasks keep going with the screen off or locked" else "off", color = Color(t.accent2), fontSize = 10.sp)
            }
            Switch(checked = bgWork, onCheckedChange = { on ->
                bgWork = on
                BackgroundWork.setEnabled(ctx, store, on)
                status = if (on) "background work on" else "background work off"
            })
        }
        Text("quiet hours (proactive notifications are held)", color = Color(t.accent2), fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("start ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qs = (qs + 23) % 24; store.quietStart = qs }.padding(5.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qs), color = Color(t.text)); Text("+", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qs = (qs + 1) % 24; store.quietStart = qs }.padding(5.dp))
            Text("  end ", color = Color(t.text)); Text("-", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qe = (qe + 23) % 24; store.quietEnd = qe }.padding(5.dp)); Text(String.format(java.util.Locale.US, "%02d:00", qe), color = Color(t.text)); Text("+", color = Color(t.accent), fontSize = 18.sp, modifier = Modifier.clickable { qe = (qe + 1) % 24; store.quietEnd = qe }.padding(5.dp))
        }
        Row2("Backup: copy state to clipboard") {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("nova backup", store.exportJson()))
            status = "backup copied (also kept in app-private .nova/state.json)"
        }
        Row2("Restore from clipboard") {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val txt = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                store.importJson(txt); status = "restored"
            } catch (e: Exception) { status = "restore failed: " + (e.message ?: "bad json") }
        }
        Row2("Test server") {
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
        Text(if (IS_NOVEX) "Novex 1.5 (" + BuildConfig.APPLICATION_ID + ") \u00b7 tier " + BuildConfig.MODEL_TIER + ". Own from-scratch tier model + free heavy fallback chain, vision, images, memory, distillation, Mint cloud shell." else "Nova 1.5 (" + BuildConfig.APPLICATION_ID + ") \u00b7 tier " + BuildConfig.MODEL_TIER + ". Own from-scratch tier model, built by Ace.", color = Color(t.text).copy(alpha = 0.8f), fontSize = 12.sp)
        Text("account: " + store.accountId + " (shared between Nova and Novex)", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

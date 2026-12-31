package com.ace.nova

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun BackBar(title: String, t: NovaTheme, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("< back", color = Color(t.accent), modifier = Modifier.clickable { onBack() }.padding(6.dp))
        Text(title, color = Color(t.accent), fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun NovaField(value: String, onChange: (String) -> Unit, t: NovaTheme, hint: String = "", single: Boolean = false, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(), singleLine = single, placeholder = { Text(hint, color = Color(t.text).copy(alpha = 0.4f)) },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(t.accent), unfocusedBorderColor = Color(t.accent).copy(alpha = 0.3f), cursorColor = Color(t.accent), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)))
}

@Composable
fun MemoryScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var facts by remember { mutableStateOf(store.factsList()) }
    var newFact by remember { mutableStateOf("") }
    var persona by remember { mutableStateOf(store.persona) }
    var instr by remember { mutableStateOf(store.instructions) }
    var status by remember { mutableStateOf("") }
    fun save() {
        store.setFacts(facts); store.persona = persona; store.instructions = instr
        scope.launch {
            status = "saving\u2026"
            try {
                withContext(Dispatchers.IO) { Api.call("profile_save", JSONObject().put("account_id", store.accountId).put("facts", JSONArray(facts)).put("persona", persona).put("instructions", instr)) }
                status = "saved (shared with both apps and all your devices)"; onChanged()
            } catch (e: Exception) { status = "saved locally; server: " + (e.message ?: "") }
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("profile & memory", t, onBack)
        Text("facts about you (" + facts.size + ")\npasted from another AI or added by hand; used in every chat", color = Color(t.accent2), fontSize = 12.sp)
        for (f in facts) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(f, color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("x", color = Color(t.accent2), modifier = Modifier.clickable { facts = facts - f }.padding(6.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(newFact, { newFact = it }, t, "add a fact", modifier = Modifier.weight(1f))
            Text("add", color = Color(t.accent), modifier = Modifier.clickable { if (newFact.isNotBlank()) { facts = facts + newFact.trim(); newFact = "" } }.padding(8.dp))
        }
        Text("persona (how you want it to talk)", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        NovaField(persona, { persona = it }, t, "e.g. short, dry, informal")
        Text("extra instructions", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        NovaField(instr, { instr = it }, t, "e.g. answer in Arabic")
        Button(onClick = { save() }, modifier = Modifier.padding(top = 10.dp)) { Text("save", color = Color(t.bg)) }
        TextButton(onClick = {
            scope.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Api.call("training_export", JSONObject().put("account_id", store.accountId)) }
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("training", r.optString("corpus")))
                    status = "copied " + r.optInt("pairs") + " chat pairs as training data (<|endoftext|> format)"
                } catch (e: Exception) { status = "export failed: " + (e.message ?: "") }
            }
        }) { Text("export chats as training data", color = Color(t.accent2)) }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp)
    }
}

@Composable
fun ImportScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pasted by remember { mutableStateOf("") }
    var parsedFacts by remember { mutableStateOf(listOf<String>()) }
    var persona by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("import from another AI", t, onBack)
        Text("1. copy this prompt, paste it into your main AI (ChatGPT, Gemini, Claude, anything), then paste its reply back here.", color = Color(t.text), fontSize = 13.sp)
        Text(IMPORT_PROMPT, color = Color(t.text).copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Color(t.panel), RoundedCornerShape(8.dp)).padding(8.dp))
        Button(onClick = {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("import prompt", IMPORT_PROMPT))
            status = "prompt copied"
        }) { Text("copy prompt", color = Color(t.bg)) }
        Text("2. paste its reply", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        NovaField(pasted, { pasted = it }, t, "paste the AI's answer here")
        Button(onClick = {
            if (pasted.isBlank()) { status = "paste a reply first"; return@Button }
            status = "parsing\u2026"
            scope.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Api.call("import_parse", JSONObject().put("text", pasted)) }
                    val arr = r.optJSONArray("facts") ?: JSONArray()
                    val fl = ArrayList<String>()
                    for (i in 0 until arr.length()) fl.add(arr.optString(i))
                    parsedFacts = fl
                    persona = r.optString("persona", "")
                    status = "found " + fl.size + " facts"
                } catch (e: Exception) { status = "parse failed: " + (e.message ?: "") }
            }
        }, modifier = Modifier.padding(top = 6.dp)) { Text("parse", color = Color(t.bg)) }
        if (parsedFacts.isNotEmpty()) {
            Text("3. preview (" + parsedFacts.size + " facts)", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            for (f in parsedFacts) Text("- " + f, color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 1.dp))
            if (persona.isNotBlank()) Text("persona: " + persona, color = Color(t.text), fontSize = 12.sp)
            Button(onClick = {
                val merged = (store.factsList() + parsedFacts).distinct()
                store.setFacts(merged)
                if (persona.isNotBlank()) store.persona = persona
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { Api.call("profile_save", JSONObject().put("account_id", store.accountId).put("facts", JSONArray(merged)).put("persona", store.persona).put("instructions", store.instructions)) }
                        status = "saved to memory"; onChanged()
                    } catch (e: Exception) { status = "saved locally; server: " + (e.message ?: "") }
                }
            }, modifier = Modifier.padding(top = 6.dp)) { Text("save to memory", color = Color(t.bg)) }
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun ThemesScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onThemeChanged: () -> Unit) {
    val ctx = LocalContext.current
    var importCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var custom by remember { mutableIntStateOf(0) }
    if (editing) { ThemeEditorScreen(store, ThemeEditorBase(t), onBack = { editing = false }, onSaved = { onThemeChanged(); editing = false }) ; return }
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("themes", t, onBack)
        Text("current: " + t.name + "  (" + Themes.encode(t) + ")", color = Color(t.accent2), fontSize = 11.sp)
        Text("presets", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        for (p in Themes.presets) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { store.applyTheme(p); onThemeChanged() }.padding(vertical = 5.dp)) {
                Column(modifier = Modifier.size(26.dp).background(Color(p.accent), RoundedCornerShape(5.dp))) { }
                Text("  " + p.name + (if (p.name == DEFAULT_THEME_NAME) "  (default)" else ""), color = Color(t.text), fontSize = 14.sp)
            }
        }
        Text("my themes", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        val list = store.customList()
        if (list.isEmpty()) Text("none yet", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        for (c in list) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(modifier = Modifier.size(22.dp).background(Color(c.accent), RoundedCornerShape(5.dp))) { }
                Text("  " + c.name, color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f).clickable { store.applyTheme(c); onThemeChanged() })
                Text("copy", color = Color(t.accent2), fontSize = 11.sp, modifier = Modifier.clickable { cm.setPrimaryClip(ClipData.newPlainText("theme", Themes.encode(c))); status = "code copied" }.padding(5.dp))
                Text("del", color = Color(t.accent2), fontSize = 11.sp, modifier = Modifier.clickable { store.deleteCustom(c.name); custom++ }.padding(5.dp))
            }
        }
        Row(modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = { editing = true }) { Text("new theme", color = Color(t.bg)) }
            TextButton(onClick = { cm.setPrimaryClip(ClipData.newPlainText("theme", Themes.encode(t))); status = "current theme code copied" }) { Text("copy current code", color = Color(t.accent2)) }
        }
        Text("import code", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        NovaField(importCode, { importCode = it }, t, "NOVATHEME1|name|Dark|...|1", single = true)
        Button(onClick = {
            val dec = Themes.decode(importCode)
            if (dec == null) { status = "invalid or cut code \u2014 nothing loaded" } else { store.saveCustom(dec); store.applyTheme(dec); status = "imported " + dec.name; onThemeChanged() }
        }, modifier = Modifier.padding(top = 6.dp)) { Text("import", color = Color(t.bg)) }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Text("hint: a theme code always starts NOVATHEME1| and ends |1. presets: jinwoo, suho, cha hae in, baek, mace, minecart tnt, axe and shield, sword, nova.", color = Color(t.text).copy(alpha = 0.5f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

fun ThemeEditorBase(t: NovaTheme): NovaTheme = t

@Composable
fun ThemeEditorScreen(store: Store, base: NovaTheme, onBack: () -> Unit, onSaved: () -> Unit) {
    val t = store.theme()
    var name by remember { mutableStateOf(base.name + " copy") }
    var dark by remember { mutableStateOf(base.dark) }
    var bg by remember { mutableIntStateOf(base.bg) }
    var surface by remember { mutableIntStateOf(base.surface) }
    var panel by remember { mutableIntStateOf(base.panel) }
    var accent by remember { mutableIntStateOf(base.accent) }
    var accent2 by remember { mutableIntStateOf(base.accent2) }
    var textc by remember { mutableIntStateOf(base.text) }
    val draft = NovaTheme(name.ifBlank { "custom" }, dark, bg, surface, panel, accent, accent2, textc)
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("theme editor", t, onBack)
        NovaField(name, { name = it }, t, "theme name", single = true)
        Row(verticalAlignment = Alignment.CenterVertically) { Text("dark", color = Color(t.text)); Switch(checked = dark, onCheckedChange = { dark = it }) }
        ColorEdit("background", bg, t) { bg = it }
        ColorEdit("surface", surface, t) { surface = it }
        ColorEdit("panel/code", panel, t) { panel = it }
        ColorEdit("accent", accent, t) { accent = it }
        ColorEdit("accent 2", accent2, t) { accent2 = it }
        ColorEdit("text", textc, t) { textc = it }
        if (Themes.accentIsHardToSee(draft)) Text("warning: accent is hard to see on the background (low contrast)", color = Color(0xFFFFB000), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        Row(modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = { store.saveCustom(draft); store.applyTheme(draft); onSaved() }) { Text("save & apply", color = Color(t.bg)) }
            TextButton(onClick = { store.applyTheme(NovaTheme(draft.name, draft.dark, draft.bg, draft.surface, draft.panel, draft.accent, draft.accent2, draft.text)); onSaved() }) { Text("apply without saving", color = Color(t.accent2)) }
        }
        Text("code: " + Themes.encode(draft), color = Color(t.accent2), fontSize = 10.sp)
    }
}

@Composable
fun ColorEdit(label: String, value: Int, t: NovaTheme, onChange: (Int) -> Unit) {
    var hex by remember(value) { mutableStateOf(Themes.hex(value)) }
    val r = (value shr 16) and 0xFF; val g = (value shr 8) and 0xFF; val b = value and 0xFF
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color(t.text), fontSize = 12.sp, modifier = Modifier.size(width = 86.dp, height = 24.dp))
            Column(modifier = Modifier.size(22.dp).background(Color(value), RoundedCornerShape(4.dp))) { }
            OutlinedTextField(value = hex, onValueChange = {
                hex = it
                Themes.parseHex(it)?.let { c -> onChange(c) }
            }, modifier = Modifier.padding(start = 6.dp).weight(1f), singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(t.accent), unfocusedBorderColor = Color(t.accent).copy(alpha = 0.3f), focusedTextColor = Color(t.text), unfocusedTextColor = Color(t.text)))
        }
        Slider(value = r.toFloat(), onValueChange = { onChange((it.toInt() shl 16) or (g shl 8) or b) }, valueRange = 0f..255f)
        Slider(value = g.toFloat(), onValueChange = { onChange((r shl 16) or (it.toInt() shl 8) or b) }, valueRange = 0f..255f)
        Slider(value = b.toFloat(), onValueChange = { onChange((r shl 16) or (g shl 8) or it.toInt()) }, valueRange = 0f..255f)
    }
}

@Composable
fun VoiceScreen(store: Store, tts: TtsManager, t: NovaTheme, onBack: () -> Unit) {
    var pitch by remember { mutableStateOf(store.pitch) }
    var rate by remember { mutableStateOf(store.rate) }
    var tick by remember { mutableIntStateOf(0) }
    val voices = remember(tick) { tts.voices() }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("voice picker", t, onBack)
        Text("selected: " + store.voiceName.ifBlank { "auto (deep/calm default)" }, color = Color(t.accent2), fontSize = 12.sp)
        Row {
            Button(onClick = { tts.preview(if (IS_NOVEX) "hey. it's novex. calmer, older brother energy. ready when you are." else "hey. it's nova. wanna see what this voice sounds like?") }) { Text("test voice", color = Color(t.bg)) }
            TextButton(onClick = { store.voiceName = ""; store.pitch = DEFAULT_PITCH; store.rate = DEFAULT_RATE; pitch = DEFAULT_PITCH; rate = DEFAULT_RATE; tts.applyConfig() }) { Text("reset default", color = Color(t.accent2)) }
        }
        Text("pitch " + String.format(java.util.Locale.US, "%.2f", pitch), color = Color(t.text), fontSize = 12.sp)
        Slider(value = pitch, onValueChange = { pitch = it; store.pitch = it; tts.applyConfig() }, valueRange = 0.5f..1.5f)
        Text("speed " + String.format(java.util.Locale.US, "%.2f", rate), color = Color(t.text), fontSize = 12.sp)
        Slider(value = rate, onValueChange = { rate = it; store.rate = it; tts.applyConfig() }, valueRange = 0.6f..1.5f)
        if (voices.isEmpty()) Text("no TTS voices reported by this phone yet (engine may still be loading, or none installed)", color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp)
        for (v in voices) {
            val sel = v.name == store.voiceName
            Text((if (sel) "\u2713 " else "  ") + v.name + "  (" + v.locale + ")", color = if (sel) Color(t.accent) else Color(t.text), fontSize = 12.sp, modifier = Modifier.fillMaxWidth().clickable { store.voiceName = v.name; tts.setVoice(v); tick++ }.padding(vertical = 5.dp))
        }
    }
}

@Composable
fun PermissionsScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val keys = listOf("device", "web", "voice", "notifications_read", "screen", "browser", "mint", "proactive", "files", "images")
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("permissions checklist", t, onBack)
        Text("tick what " + (if (IS_NOVEX) "Novex" else "Nova") + " is allowed to do. it still asks before acting unless you tap always allow.", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp)
        for (k in keys) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(Commands.abilityLabel(k), color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(checked = remember(tick) { store.permit(k) }, onCheckedChange = { store.setPermit(k, it); tick++; onChanged() })
            }
        }
        TextButton(onClick = { try { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { } }) { Text("open accessibility settings (for screen control)", color = Color(t.accent2)) }
        TextButton(onClick = { try { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (e: Exception) { } }) { Text("open notification access (to read WhatsApp/Gmail notifications)", color = Color(t.accent2)) }
    }
}

@Composable
fun ConnectorsScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(store.ghToken) }
    var status by remember { mutableStateOf("") }
    var notifTick by remember { mutableIntStateOf(0) }
    fun openUrl(u: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { } }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("connectors", t, onBack)
        Text("GitHub (read repos/notifications, Mint shell)", color = Color(t.accent), fontWeight = FontWeight.Bold)
        NovaField(token, { token = it }, t, "paste a GitHub token (classic, repo + workflow)", single = true)
        Row {
            Button(onClick = { store.ghToken = token.trim(); status = "saved" }) { Text("save", color = Color(t.bg)) }
            TextButton(onClick = {
                val tk = token.trim(); if (tk.isBlank()) { status = "paste a token first"; return@TextButton }
                status = "checking\u2026"
                scope.launch {
                    try {
                        val u = withContext(Dispatchers.IO) { Gh.api("GET", "https://api.github.com/user", tk) }
                        val login = JSONObject(u).optString("login")
                        val n = withContext(Dispatchers.IO) { Gh.api("GET", "https://api.github.com/notifications", tk) }
                        val arr = JSONArray(n)
                        val sb = StringBuilder()
                        for (i in 0 until Math.min(arr.length(), 5)) { val o = arr.optJSONObject(i) ?: continue; sb.append("\n- " + (o.optJSONObject("subject")?.optString("title") ?: "notification")) }
                        status = "connected as " + login + ", " + arr.length() + " unread" + sb
                    } catch (e: Exception) { status = "failed: " + (e.message ?: "") }
                }
            }) { Text("test", color = Color(t.accent2)) }
        }
        Text(status, color = Color(t.accent2), fontSize = 12.sp)
        Text("Notification access (reads WhatsApp/Gmail/other app notifications)", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        TextButton(onClick = { try { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (e: Exception) { } }) { Text("open notification access settings", color = Color(t.accent2)) }
        val arr = try { JSONArray(store.notifications) } catch (e: Exception) { JSONArray() }
        Text("recent captured: " + arr.length(), color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp)
        for (i in 0 until Math.min(arr.length(), 8)) {
            val o = arr.optJSONObject(i) ?: continue
            Text("[" + o.optString("app") + "] " + o.optString("title").take(28) + ": " + o.optString("text").take(60), color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(vertical = 1.dp))
        }
        TextButton(onClick = {
            val sb = StringBuilder("notifications:\n")
            for (i in 0 until Math.min(arr.length(), 20)) { val o = arr.optJSONObject(i) ?: continue; sb.append("[" + o.optString("app") + "] " + o.optString("title") + ": " + o.optString("text") + "\n") }
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("notifications", sb.toString()))
            status = "copied notifications digest \u2014 paste it in chat"
        }) { Text("copy notifications digest", color = Color(t.accent2)) }
        Text("quick links", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        for (p in listOf("Gmail" to "https://mail.google.com", "WhatsApp" to "https://web.whatsapp.com", "Google Drive" to "https://drive.google.com", "GitHub" to "https://github.com/amkderb")) {
            Text(p.first + "  \u2192", color = Color(t.accent2), fontSize = 13.sp, modifier = Modifier.clickable { openUrl(p.second) }.padding(vertical = 4.dp))
        }
        Text("Gmail/WhatsApp full OAuth connectors need your own app credentials; for now notification access reads their notifications and the links open them.", color = Color(t.text).copy(alpha = 0.5f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun NotesScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var rem by remember { mutableStateOf(listOf<Pair<String, Long>>()) }
    var status by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        try {
            val r = withContext(Dispatchers.IO) { Api.call("notes_list", JSONObject().put("account_id", store.accountId)) }
            val arr = r.optJSONArray("notes") ?: JSONArray()
            val n = ArrayList<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("done")) continue
                if (o.optString("kind") == "note") n.add(Pair(o.optString("id"), o.optString("text")))
            }
            notes = n
        } catch (e: Exception) { status = "couldn't load notes: " + (e.message ?: "") }
        try {
            val arr = JSONArray(store.reminders)
            val l = ArrayList<Pair<String, Long>>()
            for (i in 0 until arr.length()) { val o = arr.optJSONObject(i) ?: continue; l.add(Pair(o.optString("text"), o.optLong("at"))) }
            rem = l
        } catch (e: Exception) { }
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("notes & reminders", t, onBack)
        Text("reminders on this phone", color = Color(t.accent), fontWeight = FontWeight.Bold)
        val f = java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.US)
        for (r in rem) Text("- " + r.first + "  @ " + f.format(java.util.Date(r.second)), color = Color(t.text), fontSize = 13.sp)
        if (rem.isEmpty()) Text("none", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        Text("notes", color = Color(t.accent), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        for (n in notes) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("- " + n.second, color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("done", color = Color(t.accent2), fontSize = 11.sp, modifier = Modifier.clickable {
                    notes = notes.filter { it.first != n.first }
                    scope.launch { try { withContext(Dispatchers.IO) { Api.call("notes_done", JSONObject().put("id", n.first).put("account_id", store.accountId)) } } catch (e: Exception) { } }
                }.padding(6.dp))
            }
        }
        if (notes.isEmpty()) Text("none", color = Color(t.text).copy(alpha = 0.5f), fontSize = 12.sp)
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp)
    }
}

@Composable
fun BrowserScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("https://duckduckgo.com") }
    var input by remember { mutableStateOf("https://duckduckgo.com") }
    var wv by remember { mutableStateOf<WebView?>(null) }
    var pageText by remember { mutableStateOf("") }
    var tapText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(8.dp)) {
        BackBar("browser", t, onBack)
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(input, { input = it }, t, "https://\u2026", single = true, modifier = Modifier.weight(1f))
            Text("go", color = Color(t.accent), modifier = Modifier.clickable {
                if (!store.permit("browser")) { status = "browser ability is off in permissions" } else {
                    val u = if (input.startsWith("http")) input else "https://" + input
                    url = u; wv?.loadUrl(u)
                }
            }.padding(6.dp))
        }
        Row {
            Text("back", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.clickable { wv?.goBack() }.padding(5.dp))
            Text("refresh", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.clickable { wv?.reload() }.padding(5.dp))
            Text("read page", color = Color(t.accent), fontSize = 12.sp, modifier = Modifier.clickable {
                if (!store.permit("browser")) { status = "browser ability is off in permissions"; return@clickable }
                wv?.evaluateJavascript("(function(){return document.body ? document.body.innerText : ''})()") { v ->
                    val s = try { JSONObject("{\"v\":$v}").optString("v") } catch (e: Exception) { v }
                    pageText = s.take(6000)
                    status = "page read (" + pageText.length + " chars) \u2014 copied to clipboard, paste in chat"
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("page", "web page " + url + ":\n" + pageText))
                }
            }.padding(5.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(tapText, { tapText = it }, t, "text to tap on page", single = true, modifier = Modifier.weight(1f))
            Text("tap", color = Color(t.accent), modifier = Modifier.clickable {
                if (!store.permit("browser")) { status = "browser ability is off in permissions"; return@clickable }
                val q = tapText.replace("'", "\\'").replace("\\", "\\\\")
                wv?.evaluateJavascript("(function(){var q='" + q + "'.toLowerCase();var els=document.querySelectorAll('a,button,input,[role=button]');for(var i=0;i<els.length;i++){var e=els[i];var t=(e.innerText||e.value||e.getAttribute('aria-label')||'').toLowerCase();if(t.indexOf(q)>=0){e.click();return 'clicked';}}return 'not found';})()") { v -> status = "tap: " + v }
            }.padding(6.dp))
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 11.sp)
        AndroidView(factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = WebViewClient()
                loadUrl(url)
                wv = this
            }
        }, modifier = Modifier.fillMaxWidth().weight(1f), update = { }
        )
    }
}

@Composable
fun TerminalScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var cmd by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("Linux Mint cloud shell (GitHub Actions container, ephemeral). Needs GitHub token in Connectors.\nExamples: apt-get update && apt-get install -y cowsay && cowsay hi\npip install requests && python3 -c \"import requests; print(requests.__version__)\"\nls -la /  ·  npm install -g ...") }
    var running by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp)) {
        BackBar("linux mint terminal", t, onBack)
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(cmd, { cmd = it }, t, "command to run in Mint", single = true, modifier = Modifier.weight(1f))
            Button(onClick = {
                if (running) return@Button
                if (!store.permit("mint")) { out = "Linux Mint shell is off in your permissions checklist."; return@Button }
                val token = store.ghToken
                if (token.isBlank()) { out = "no GitHub token \u2014 add one in Connectors."; return@Button }
                if (cmd.isBlank()) return@Button
                running = true; out = "starting Mint container\u2026 (up to ~60s)"
                scope.launch {
                    try {
                        val rid = "t" + System.currentTimeMillis()
                        withContext(Dispatchers.IO) { Gh.dispatchMint(token, cmd, rid) }
                        var res: JSONObject? = null
                        for (i in 0..40) { delay(3000); res = withContext(Dispatchers.IO) { Gh.mintResult(token, rid) }; if (res != null) break }
                        out = if (res == null) "timed out waiting for the runner \u2014 check Actions on GitHub" else "exit " + res.optInt("exit") + "\n" + res.optString("output", "")
                    } catch (e: Exception) { out = "failed: " + (e.message ?: "") }
                    running = false
                }
            }.padding(start = 6.dp)) { Text("run", color = Color(t.bg)) }
        }
        Text(out, color = Color(t.text), fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState()))
    }
}

@Composable
fun ScreenControlScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var out by remember { mutableStateOf("") }
    var tapText by remember { mutableStateOf("") }
    var typeText by remember { mutableStateOf("") }
    val on = remember(tick) { ScreenControl.enabled(ctx) }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("screen control", t, onBack)
        Text(if (on) "accessibility service: ON" else "accessibility service: OFF \u2014 enable it in settings first", color = if (on) Color(t.accent) else Color(0xFFFFB000), fontSize = 13.sp)
        TextButton(onClick = { try { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { } }) { Text("open accessibility settings", color = Color(t.accent2)) }
        Text("this is an accessibility screen-control panel, not a virtual machine: it reads and taps the phone's own screen when allowed.", color = Color(t.text).copy(alpha = 0.55f), fontSize = 11.sp)
        Row {
            Button(onClick = { if (!store.permit("screen")) out = "screen control is off in permissions checklist" else out = ScreenControl.readScreen(); tick++ }) { Text("read screen", color = Color(t.bg)) }
            TextButton(onClick = { if (store.permit("screen")) out = ScreenControl.back() }) { Text("back", color = Color(t.accent2)) }
            TextButton(onClick = { if (store.permit("screen")) out = ScreenControl.home() }) { Text("home", color = Color(t.accent2)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(tapText, { tapText = it }, t, "text to tap", single = true, modifier = Modifier.weight(1f))
            Text("tap", color = Color(t.accent), modifier = Modifier.clickable { if (store.permit("screen")) out = ScreenControl.tapText(tapText) }.padding(6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NovaField(typeText, { typeText = it }, t, "text to type", single = true, modifier = Modifier.weight(1f))
            Text("type", color = Color(t.accent), modifier = Modifier.clickable { if (store.permit("screen")) out = ScreenControl.typeText(typeText) }.padding(6.dp))
        }
        Text(out, color = Color(t.text), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun AccountsScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("login") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var accountsJson by remember { mutableStateOf(store.prefs.getString("accounts_json", "[]") ?: "[]") }
    fun accounts(): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        out.add(Triple(store.accountId, store.prefs.getString("account_name", "ace (this device)") ?: "", ""))
        try {
            val arr = JSONArray(accountsJson)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (out.none { it.first == id }) out.add(Triple(id, o.optString("username"), o.optString("email")))
            }
        } catch (e: Exception) { }
        return out
    }
    fun rememberAccount(id: String, username: String, email: String) {
        val arr = try { JSONArray(accountsJson) } catch (e: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("id", id).put("username", username).put("email", email))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) next.put(o)
        }
        accountsJson = next.toString()
        store.prefs.edit().putString("accounts_json", accountsJson).apply()
    }
    fun switchTo(id: String, name: String) {
        store.accountId = id
        store.prefs.edit().putString("account_name", name).apply()
        store.facts = "[]"; store.persona = ""; store.instructions = ""; store.lastSession = ""
        status = "switched to " + name + " \u2014 memory loads from the server"; onChanged()
    }
    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("accounts", t, onBack)
        Text("accounts on this device (each has its own memory and chats)", color = Color(t.accent2), fontSize = 12.sp)
        for (a in accounts()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text((if (a.first == store.accountId) "\u2713 " else "  ") + a.second + (if (a.third.isNotBlank()) "  <" + a.third + ">" else ""), color = if (a.first == store.accountId) Color(t.accent) else Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f).clickable { switchTo(a.first, a.second) })
            }
        }
        Text("sign in or create an account (same account on any phone restores your memory; same login for the future web version)", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        Row {
            for (m in listOf("login", "register", "email code")) TextButton(onClick = { mode = m }) { Text(m, color = if (mode == m) Color(t.accent) else Color(t.accent2)) }
        }
        if (mode != "email code") {
            NovaField(username, { username = it }, t, "username or email", single = true)
            NovaField(password, { password = it }, t, "password", single = true)
            Button(onClick = {
                status = "working\u2026"
                scope.launch {
                    try {
                        val body = JSONObject().put("username", username.trim()).put("email", if (username.contains("@")) username.trim() else email.trim()).put("password", password)
                        val action = if (mode == "register") "auth_register" else "auth_login"
                        val r = withContext(Dispatchers.IO) { Api.call(action, body) }
                        val id = r.optString("account_id"); val un = r.optString("username"); val em = r.optString("email")
                        rememberAccount(id, un, em)
                        switchTo(id, un)
                    } catch (e: Exception) { status = e.message ?: "failed" }
                }
            }, modifier = Modifier.padding(top = 6.dp)) { Text(mode, color = Color(t.bg)) }
        } else {
            NovaField(email, { email = it }, t, "email", single = true)
            Button(onClick = {
                status = "sending\u2026"
                scope.launch {
                    try { withContext(Dispatchers.IO) { Api.call("auth_code_request", JSONObject().put("email", email.trim())) }; status = "code sent \u2014 check your email" } catch (e: Exception) { status = e.message ?: "failed" }
                }
            }) { Text("send code", color = Color(t.bg)) }
            NovaField(code, { code = it }, t, "6-digit code", single = true)
            Button(onClick = {
                status = "checking\u2026"
                scope.launch {
                    try {
                        val r = withContext(Dispatchers.IO) { Api.call("auth_code_verify", JSONObject().put("email", email.trim()).put("code", code.trim())) }
                        val id = r.optString("account_id"); val un = r.optString("username")
                        rememberAccount(id, un, r.optString("email")); switchTo(id, un)
                    } catch (e: Exception) { status = e.message ?: "failed" }
                }
            }) { Text("verify & sign in", color = Color(t.bg)) }
        }
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

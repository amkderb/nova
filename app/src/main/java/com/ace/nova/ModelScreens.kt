package com.ace.nova

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun ModelConfigScreen(store: Store, t: NovaTheme, onBack: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("") }
    var models by remember { mutableStateOf("") }
    var own by remember { mutableStateOf("") }
    var avail by remember { mutableStateOf("") }
    var xai by remember { mutableStateOf("") }
    var canEdit by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busyWords by remember { mutableStateOf(false) }
    var wordsStatus by remember { mutableStateOf("") }

    fun load() {
        status = "loading\u2026"
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Api.call("config_get", JSONObject().put("account_id", store.accountId)) }
                mode = r.optString("mode", "")
                own = r.optString("own_model", "")
                canEdit = r.optBoolean("can_edit", false)
                val ma = r.optJSONArray("models")
                val ml = ArrayList<String>()
                if (ma != null) for (i in 0 until ma.length()) ml.add(ma.optString(i))
                val aa = r.optJSONArray("available")
                val al = ArrayList<String>()
                if (aa != null) for (i in 0 until aa.length()) al.add(aa.optString(i))
                models = if (ml.isNotEmpty()) ml.joinToString(", ") else al.joinToString(", ")
                avail = "free heavy models: " + al.joinToString(", ")
                val xa = r.optJSONArray("xai")
                val xl = ArrayList<String>()
                if (xa != null) for (i in 0 until xa.length()) xl.add(xa.optString(i))
                xai = "tried first for coding, reasoning, planning and phone tasks: " + xl.joinToString(", ")
                status = ""
            } catch (e: Exception) { status = "couldn't load config: " + (e.message ?: "") }
        }
    }
    LaunchedEffect(Unit) { load() }

    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("model & fallback", t, onBack)
        Text("own model: " + own, color = Color(t.accent2), fontSize = 12.sp)
        Text("mode: own = this app's own model only. heavy = free heavy models, own model as fallback.", color = Color(t.text).copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (mode == "own") "\u2713 own" else "  own", color = if (mode == "own") Color(t.accent) else Color(t.text), fontWeight = if (mode == "own") FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable(enabled = canEdit) { mode = "own" }.padding(8.dp))
            Text(if (mode == "heavy") "\u2713 heavy" else "  heavy", color = if (mode == "heavy") Color(t.accent) else Color(t.text), fontWeight = if (mode == "heavy") FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable(enabled = canEdit) { mode = "heavy" }.padding(8.dp))
        }
        Text("fallback chain (model ids in order, comma separated)", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        NovaField(models, { models = it }, t, "vendor/model:free, ...")
        Button(onClick = {
            if (!canEdit) { status = "only the owner or a dev can change this (send /whoami in chat to see your role)"; return@Button }
            status = "saving\u2026"
            scope.launch {
                try {
                    val body = JSONObject().put("account_id", store.accountId).put("mode", mode).put("models", models)
                    withContext(Dispatchers.IO) { Api.call("config_set", body) }
                    status = "saved \u00b7 mode " + mode
                    onChanged()
                    load()
                } catch (e: Exception) { status = e.message ?: "failed" }
            }
        }, modifier = Modifier.padding(top = 8.dp)) { Text("save", color = Color(t.bg)) }
        if (avail.isNotBlank()) Text(avail, color = Color(t.text).copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        if (xai.isNotBlank()) Text(xai, color = Color(t.text).copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Text("shared vocabulary (learned from the heavy models, shared by both apps and all accounts, used for spelling and training)", color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
        Button(onClick = {
            if (busyWords) return@Button
            busyWords = true
            wordsStatus = "asking the heavy model for up to 300 words\u2026"
            scope.launch {
                try {
                    val r = withContext(Dispatchers.IO) { Api.call("learn_words", JSONObject().put("account_id", store.accountId).put("count", 300)) }
                    wordsStatus = "learned " + r.optInt("added") + " words from " + r.optString("model") + " \u00b7 shared vocabulary now " + r.optInt("total") + " words"
                } catch (e: Exception) { wordsStatus = "couldn't learn words: " + (e.message ?: "") }
                busyWords = false
            }
        }, modifier = Modifier.padding(top = 6.dp)) { Text(if (busyWords) "learning\u2026" else "learn 300 new words", color = Color(t.bg)) }
        if (wordsStatus.isNotBlank()) Text(wordsStatus, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Text("in chat you can also send: /model own \u00b7 /model heavy \u00b7 /fallback \u00b7 /learnwords \u00b7 /vocab \u00b7 /whoami \u00b7 /help", color = Color(t.text).copy(alpha = 0.5f), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
fun DebugScreen(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var out by remember { mutableStateOf("loading\u2026") }
    var logs by remember { mutableStateOf("") }
    var acts by remember { mutableStateOf("") }

    fun refresh() {
        out = "loading\u2026"
        scope.launch {
            val sb = StringBuilder()
            try {
                val p = withContext(Dispatchers.IO) { Api.call("ping", JSONObject().put("account_id", store.accountId)) }
                sb.append("edition=" + p.optString("edition") + " v" + p.optString("version") + "\n")
                sb.append("model=" + p.optString("model") + " loaded=" + p.optBoolean("model_loaded") + " params=" + p.optInt("params") + "\n")
                sb.append("mode=" + p.optString("mode") + " role=" + p.optString("role") + " owner=" + p.optBoolean("owner") + " dev=" + p.optBoolean("dev") + "\n")
                sb.append("heavy key=" + p.optBoolean("has_heavy_key") + " hf token=" + p.optBoolean("has_hf_token") + "\n")
                if (p.optString("model_error").isNotBlank()) sb.append("model error: " + p.optString("model_error") + "\n")
            } catch (e: Exception) { sb.append("ping failed: " + (e.message ?: "") + "\n") }
            try {
                val r = withContext(Dispatchers.IO) { Api.call("debug_state", JSONObject().put("account_id", store.accountId)) }
                val st = r.optJSONObject("state")
                if (st != null) {
                    sb.append("\nstate:\n")
                    val keys = st.keys()
                    while (keys.hasNext()) { val k = keys.next(); sb.append(k + ": " + st.opt(k).toString() + "\n") }
                } else sb.append("no state returned\n")
            } catch (e: Exception) { sb.append("debug_state failed: " + (e.message ?: "") + "\n") }
            out = sb.toString()
            try {
                val r2 = withContext(Dispatchers.IO) { Api.call("debug_logs", JSONObject().put("account_id", store.accountId).put("limit", 20)) }
                val arr = r2.optJSONArray("logs") ?: JSONArray()
                val ls = StringBuilder()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    ls.append(o.optString("created_at").take(19).replace("T", " ") + " \u00b7 " + o.optString("action") + " \u00b7 " + o.optString("model") + " \u00b7 ok=" + o.optBoolean("ok") + " \u00b7 " + o.optInt("ms") + "ms \u00b7 " + o.optString("note") + "\n")
                }
                logs = if (ls.isEmpty()) "no debug logs yet" else ls.toString()
            } catch (e: Exception) { logs = "debug_logs failed: " + (e.message ?: "") }
            try {
                val r3 = withContext(Dispatchers.IO) { Api.call("action_log", JSONObject().put("account_id", store.accountId).put("list", true)) }
                val arr3 = r3.optJSONArray("actions") ?: JSONArray()
                val asb = StringBuilder()
                for (i in 0 until arr3.length()) {
                    val o = arr3.optJSONObject(i) ?: continue
                    asb.append(o.optString("created_at").take(19).replace("T", " ") + " \u00b7 " + o.optString("action") + " \u00b7 ok=" + o.optBoolean("ok") + " \u00b7 " + o.optString("detail") + "\n")
                }
                acts = if (asb.isEmpty()) "no actions logged yet" else asb.toString()
            } catch (e: Exception) { acts = "action_log failed: " + (e.message ?: "") }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("debug (dev)", t, onBack)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { refresh() }) { Text("refresh", color = Color(t.bg)) }
            TextButton(onClick = { out = ""; logs = ""; acts = "" }) { Text("clear", color = Color(t.accent2)) }
        }
        Text(out, color = Color(t.text), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Text("\nrecent debug log:\n" + logs, color = Color(t.text), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("\nrecent actions:\n" + acts, color = Color(t.text), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        val local = try { JSONArray(store.prefs.getString("action_log", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        val lsb = StringBuilder("\nlocal action log (" + local.length() + "):\n")
        for (i in 0 until Math.min(local.length(), 10)) {
            val o = local.optJSONObject(i) ?: continue
            lsb.append(o.optString("type") + " \u00b7 ok=" + o.optBoolean("ok") + " \u00b7 " + o.optString("detail") + "\n")
        }
        Text(lsb.toString(), color = Color(t.text), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text("\nlocal: account=" + store.accountId + " session=" + store.lastSession + " facts=" + store.factsList().size + " memory saved: this app only", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
    }
}

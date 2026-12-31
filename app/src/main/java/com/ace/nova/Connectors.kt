package com.ace.nova

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object ConnectorGate { var focus: String = "" }

object Connectors {
    val kinds = listOf(
        Triple("github", "GitHub", "personal token: repos, issues, notifications"),
        Triple("gmail", "Gmail", "app password over IMAP; OAuth needs your own client id"),
        Triple("whatsapp", "WhatsApp", "deep links, notification read, auto-send via accessibility"),
        Triple("sms", "SMS", "read and send texts (Android permissions)"),
        Triple("drive", "Google Drive", "list files with a token, or your own OAuth client id"),
        Triple("supabase", "Supabase", "URL + anon key: test your own project"),
        Triple("calendar", "Calendar (this phone)", "read upcoming events (READ_CALENDAR)"),
        Triple("contacts", "Contacts (this phone)", "names and numbers (READ_CONTACTS)")
    )
    fun label(k: String): String = kinds.firstOrNull { it.first == k }?.second ?: k
    fun hint(k: String): String = kinds.firstOrNull { it.first == k }?.third ?: ""
    private val verbs = Regex("\\b(connect|link|add|setup|set up|sign in|login|log in)\\b")
    fun known(text: String): String? {
        val m = text.lowercase()
        if (!verbs.containsMatchIn(m)) return null
        for ((k, _, _) in kinds) {
            val keys = when (k) {
                "gmail" -> listOf("gmail", "google mail", "email", "mail")
                "sms" -> listOf("sms", "text messages")
                else -> listOf(k)
            }
            if (keys.any { m.contains(it) }) return k
        }
        return null
    }

    // ---- GitHub ----
    fun ghRepos(token: String): List<String> {
        val t = Gh.api("GET", "https://api.github.com/user/repos?sort=updated&per_page=8", token)
        val arr = JSONArray(t)
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(o.optString("full_name") + (if (o.optBoolean("private")) " (private)" else ""))
        }
        return out
    }
    fun ghIssues(token: String): List<String> {
        val t = Gh.api("GET", "https://api.github.com/issues?per_page=8&filter=all", token)
        val arr = JSONArray(t)
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add("#" + o.optInt("number") + " " + o.optString("title").take(60) + (if (o.optString("state") == "open") " (open)" else " (closed)"))
        }
        return out
    }
    fun ghNotifications(token: String): List<String> {
        val t = Gh.api("GET", "https://api.github.com/notifications", token)
        val arr = JSONArray(t)
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add((o.optJSONObject("subject")?.optString("title") ?: "notification"))
        }
        return out
    }

    // ---- Gmail over IMAP with an app password (no OAuth client needed) ----
    fun imapLatest(user: String, pass: String, limit: Int = 5): List<String> {
        val sock = SSLSocketFactory.getDefault().createSocket("imap.gmail.com", 993) as SSLSocket
        sock.soTimeout = 15000
        val r = sock.inputStream.bufferedReader(Charsets.UTF_8)
        val w = sock.outputStream.bufferedWriter(Charsets.UTF_8)
        fun rd(tag: String): MutableList<String> {
            val lines = ArrayList<String>()
            while (true) {
                val l = r.readLine() ?: break
                lines.add(l)
                if (l.startsWith(tag)) break
            }
            return lines
        }
        try {
            r.readLine()
            w.write("a1 LOGIN \"" + user + "\" \"" + pass + "\"\r\n"); w.flush(); rd("a1")
            w.write("a2 SELECT INBOX\r\n"); w.flush(); rd("a2")
            w.write("a3 SEARCH ALL\r\n"); w.flush()
            val s = rd("a3").firstOrNull { it.startsWith("* SEARCH") } ?: ""
            val ids = s.removePrefix("* SEARCH").trim().split(" ").filter { it.isNotBlank() }.takeLast(limit)
            val out = ArrayList<String>()
            for (id in ids) {
                w.write("a4 FETCH " + id + " (BODY[HEADER.FIELDS (FROM SUBJECT DATE)])\r\n"); w.flush()
                val ls = rd("a4")
                val sb = StringBuilder()
                for (l in ls) {
                    if (l.startsWith("Subject:") || l.startsWith("From:") || l.startsWith("Date:")) sb.append(l.trim()).append(" | ")
                }
                if (sb.isNotEmpty()) out.add(sb.toString())
            }
            w.write("a9 LOGOUT\r\n"); w.flush()
            return out
        } finally {
            try { sock.close() } catch (e: Exception) { }
        }
    }

    // ---- WhatsApp: deep link with the text pre-filled, or auto-send through accessibility ----
    fun waOpen(ctx: Context, phone: String, text: String): String {
        val digits = phone.filter { it.isDigit() }
        if (digits.isBlank()) return "failed: no number"
        val uri = Uri.parse("https://wa.me/" + digits + (if (text.isNotBlank()) "?text=" + URLEncoder.encode(text, "UTF-8") else ""))
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "opened WhatsApp chat with " + digits
        } catch (e: Exception) { "failed: " + (e.message ?: "") }
    }

    // ---- SMS ----
    fun smsSend(ctx: Context, number: String, text: String): String {
        return try {
            val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            sm.sendTextMessage(number, null, text, null, null)
            "sms sent to " + number
        } catch (e: Exception) { "failed: " + (e.message ?: "") }
    }
    fun smsInbox(ctx: Context, limit: Int = 5): List<String> {
        val out = ArrayList<String>()
        val c = ctx.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY), null, null, Telephony.Sms.DATE + " DESC")
        c?.use { while (it.moveToNext() && out.size < limit) out.add(it.getString(0) + ": " + (it.getString(1) ?: "").take(80)) }
        return out
    }

    // ---- Google Drive (token from your own OAuth client id, or a pasted access token) ----
    fun driveList(token: String): List<String> {
        val u = URL("https://www.googleapis.com/drive/v3/files?pageSize=8&fields=files(name,mimeType)")
        val c = u.openConnection() as HttpURLConnection
        c.setRequestProperty("Authorization", "Bearer " + token)
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) throw RuntimeException("Drive HTTP " + code + ": " + txt.take(120))
        val arr = JSONObject(txt).optJSONArray("files") ?: JSONArray()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(o.optString("name") + "  (" + o.optString("mimeType").substringAfterLast("/") + ")")
        }
        return out
    }

    // ---- Supabase: ping your own project with URL + anon key ----
    fun sbPing(url: String, anon: String): String {
        val base = url.trimEnd('/')
        val c = URL(base + "/rest/v1/").openConnection() as HttpURLConnection
        c.setRequestProperty("apikey", anon)
        c.setRequestProperty("Authorization", "Bearer " + anon)
        val code = c.responseCode
        c.disconnect()
        return "supabase status " + code
    }

    // ---- phone calendar & contacts ----
    fun calNext(ctx: Context, limit: Int = 5): List<String> {
        val out = ArrayList<String>()
        val now = System.currentTimeMillis()
        val c = ctx.contentResolver.query(CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART), CalendarContract.Events.DTSTART + " >= ?", arrayOf(now.toString()), CalendarContract.Events.DTSTART + " ASC")
        c?.use { while (it.moveToNext() && out.size < limit) out.add(it.getString(0) + " @ " + it.getLong(1)) }
        return out
    }
    fun contacts(ctx: Context, limit: Int = 8): List<String> {
        val out = ArrayList<String>()
        val c = ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")
        c?.use { while (it.moveToNext() && out.size < limit) out.add((it.getString(0) ?: "") + ": " + (it.getString(1) ?: "")) }
        return out
    }
}

@Composable
fun ConnectorsHub(store: Store, t: NovaTheme, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(ConnectorGate.focus.ifBlank { "" }) }
    var status by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var f1 by remember { mutableStateOf("") }
    var f2 by remember { mutableStateOf("") }
    var f3 by remember { mutableStateOf("") }
    val prefs = store.prefs

    fun loadFields(k: String) {
        status = ""; lines = listOf()
        when (k) {
            "github" -> { f1 = store.ghToken; f2 = ""; f3 = "" }
            "gmail" -> { f1 = prefs.getString("gmail_user", "") ?: ""; f2 = prefs.getString("gmail_pass", "") ?: ""; f3 = "" }
            "whatsapp" -> { f1 = prefs.getString("wa_last", "") ?: ""; f2 = ""; f3 = "" }
            "sms" -> { f1 = prefs.getString("sms_number", "") ?: ""; f2 = ""; f3 = "" }
            "drive" -> { f1 = prefs.getString("drive_token", "") ?: ""; f2 = prefs.getString("drive_client_id", "") ?: ""; f3 = "" }
            "supabase" -> { f1 = prefs.getString("sb_url", "") ?: ""; f2 = prefs.getString("sb_anon", "") ?: ""; f3 = "" }
            else -> { f1 = ""; f2 = ""; f3 = "" }
        }
    }
    LaunchedEffect(open) { ConnectorGate.focus = ""; if (open.isNotBlank()) loadFields(open) }

    Column(modifier = Modifier.fillMaxSize().background(Color(t.bg)).systemBarsPadding().padding(10.dp).verticalScroll(rememberScrollState())) {
        BackBar("connectors", t, onBack)
        Text("real connectors. each one has its own connect button and is gated by Settings > Permissions.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 12.sp)
        for ((k, name, hint) in Connectors.kinds) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(name, color = Color(t.accent), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(hint, color = Color(t.text).copy(alpha = 0.55f), fontSize = 11.sp)
                }
                Button(onClick = { open = k; loadFields(k) }) { Text(if (open == k) "open" else "connect", color = Color(t.bg)) }
            }
            if (open == k) {
                Column(modifier = Modifier.fillMaxWidth().background(Color(t.panel)).padding(8.dp)) {
                    if (k == "github") {
                        Text("personal token (classic, repo + workflow)", color = Color(t.accent2), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "ghp_...", single = true)
                        Button(onClick = { store.ghToken = f1.trim(); status = "token saved" }) { Text("save & connect", color = Color(t.bg)) }
                        Row {
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.ghRepos(f1.trim()) }; lines = r; status = "repos: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("repos", color = Color(t.accent2)) }
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.ghIssues(f1.trim()) }; lines = r; status = "issues: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("issues", color = Color(t.accent2)) }
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.ghNotifications(f1.trim()) }; lines = r; status = "notifications: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("notif", color = Color(t.accent2)) }
                        }
                    }
                    if (k == "gmail") {
                        Text("Gmail over IMAP with an app password (Google account > Security > App passwords). Full OAuth sign-in needs your own Google OAuth client id.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "you@gmail.com", single = true)
                        NovaField(f2, { f2 = it }, t, "16-char app password", single = true)
                        Button(onClick = {
                            prefs.edit().putString("gmail_user", f1.trim()).putString("gmail_pass", f2.trim()).apply()
                            status = "checking inbox\u2026"
                            scope.launch {
                                try { val r = withContext(Dispatchers.IO) { Connectors.imapLatest(f1.trim(), f2.trim(), 5) }; lines = r; status = "connected, latest " + r.size + " subjects" }
                                catch (e: Exception) { status = "failed: " + (e.message ?: "") }
                            }
                        }) { Text("connect", color = Color(t.bg)) }
                    }
                    if (k == "whatsapp") {
                        Text("send a WhatsApp message: open the chat with the text filled in (wa.me deep link), or auto-send it through screen control (needs the accessibility service ON).", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "phone with country code, e.g. 201234567890", single = true)
                        NovaField(f2, { f2 = it }, t, "message text")
                        Row {
                            Button(onClick = {
                                prefs.edit().putString("wa_last", f1.trim()).apply()
                                val r = Connectors.waOpen(ctx, f1.trim(), f2.trim()); status = r
                            }) { Text("open chat", color = Color(t.bg)) }
                            TextButton(onClick = {
                                prefs.edit().putString("wa_last", f1.trim()).apply()
                                val r = Connectors.waOpen(ctx, f1.trim(), f2.trim())
                                status = r + (if (ScreenControl.enabled(ctx)) " \u2014 send tapped" else " \u2014 turn on accessibility + screen control to auto-send")
                                if (ScreenControl.enabled(ctx)) { try { ScreenControl.tapText("send") } catch (e: Exception) { } }
                            }) { Text("auto-send", color = Color(t.accent2)) }
                        }
                    }
                    if (k == "sms") {
                        Text("sends texts with Android SEND_SMS and reads the inbox with READ_SMS (granted on first use).", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "number", single = true)
                        NovaField(f2, { f2 = it }, t, "message")
                        Row {
                            Button(onClick = {
                                prefs.edit().putString("sms_number", f1.trim()).apply()
                                status = Connectors.smsSend(ctx, f1.trim(), f2.trim())
                            }) { Text("send sms", color = Color(t.bg)) }
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.smsInbox(ctx, 5) }; lines = r; status = "recent sms: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("read inbox", color = Color(t.accent2)) }
                        }
                    }
                    if (k == "drive") {
                        Text("Google Drive sign-in needs your own OAuth client id (Google Cloud Console). You can also paste a Drive access token here to test listing files.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "Drive access token (ya29...)", single = true)
                        NovaField(f2, { f2 = it }, t, "OAuth client id (saved for later)", single = true)
                        Row {
                            Button(onClick = { prefs.edit().putString("drive_token", f1.trim()).putString("drive_client_id", f2.trim()).apply(); status = "saved" }) { Text("save", color = Color(t.bg)) }
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.driveList(f1.trim()) }; lines = r; status = "files: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("list files", color = Color(t.accent2)) }
                        }
                    }
                    if (k == "supabase") {
                        Text("your own Supabase project: paste the project URL and anon key.", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        NovaField(f1, { f1 = it }, t, "https://xxxx.supabase.co", single = true)
                        NovaField(f2, { f2 = it }, t, "anon key", single = true)
                        Row {
                            Button(onClick = { prefs.edit().putString("sb_url", f1.trim()).putString("sb_anon", f2.trim()).apply(); status = "saved" }) { Text("save", color = Color(t.bg)) }
                            TextButton(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.sbPing(f1.trim(), f2.trim()) }; status = r } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("test", color = Color(t.accent2)) }
                        }
                    }
                    if (k == "calendar") {
                        Text("reads upcoming events from this phone's calendar (READ_CALENDAR).", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        Button(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.calNext(ctx, 5) }; lines = r; status = "events: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("connect & read", color = Color(t.bg)) }
                    }
                    if (k == "contacts") {
                        Text("reads names and numbers from this phone (READ_CONTACTS).", color = Color(t.text).copy(alpha = 0.6f), fontSize = 11.sp)
                        Button(onClick = { scope.launch { try { val r = withContext(Dispatchers.IO) { Connectors.contacts(ctx, 8) }; lines = r; status = "contacts: " + r.size } catch (e: Exception) { status = "failed: " + (e.message ?: "") } } }) { Text("connect & read", color = Color(t.bg)) }
                    }
                    if (status.isNotBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    for (l in lines) Text("- " + l, color = Color(t.text), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        if (status.isNotBlank() && open.isBlank()) Text(status, color = Color(t.accent2), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

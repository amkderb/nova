package com.ace.nova

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

val IS_NOVEX: Boolean = BuildConfig.EDITION == "novex"
fun wakeWords(): List<String> = if (IS_NOVEX) listOf("novex", "nova") else listOf("nova")
val DEFAULT_THEME_NAME: String = if (IS_NOVEX) "jinwoo" else "suho"
val DEFAULT_PITCH: Float = if (IS_NOVEX) 0.82f else 0.92f
val DEFAULT_RATE: Float = if (IS_NOVEX) 0.94f else 1.0f

const val SUPABASE_BASE = "https://wwomsattpwhyddvweutj.supabase.co"
const val SUPABASE_ANON = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Ind3b21zYXR0cHdoeWRkdndldXRqIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTcyNzMzNTQsImV4cCI6MjExMjg0OTM1NH0.mueDye9X5kfTfr4zJKzukoFoJgzoJZ2NBXBa6E8AATQ"

const val IMPORT_PROMPT = "I'm moving you into a new assistant app. Please write everything you know about me as a single JSON object, no extra text, exactly in this shape:\n{\"facts\": [\"short fact about me, one per item\", ...], \"persona\": \"how I like my assistant to talk (tone, length, style)\"}\nInclude: my name, age, where I live, school or work, family, friends, projects, hobbies, likes and dislikes, routines, and preferences for how my assistant should talk. Only include things you actually know. Keep each fact short."

data class NovaTheme(
    val name: String,
    val dark: Boolean,
    val bg: Int,
    val surface: Int,
    val panel: Int,
    val accent: Int,
    val accent2: Int,
    val text: Int
)

object Themes {
    val presets: List<NovaTheme> = listOf(
        NovaTheme("nova", true, 0xFF070A12.toInt(), 0xFF101624.toInt(), 0xFF0B1020.toInt(), 0xFF6C7BFF.toInt(), 0xFF00E5FF.toInt(), 0xFFEAF0FF.toInt()),
        NovaTheme("jinwoo", true, 0xFF05070D.toInt(), 0xFF0C1322.toInt(), 0xFF081018.toInt(), 0xFF35D6FF.toInt(), 0xFF7B3FF2.toInt(), 0xFFE9F6FF.toInt()),
        NovaTheme("suho", true, 0xFF06101A.toInt(), 0xFF0C1B2A.toInt(), 0xFF08131F.toInt(), 0xFF6FE3FF.toInt(), 0xFFB9F3FF.toInt(), 0xFFEAF8FF.toInt()),
        NovaTheme("cha hae in", true, 0xFF0E0709.toInt(), 0xFF1B0D12.toInt(), 0xFF150A0E.toInt(), 0xFFFF4D6D.toInt(), 0xFFFFC2CC.toInt(), 0xFFFFEEF2.toInt()),
        NovaTheme("baek", true, 0xFF0C0A05.toInt(), 0xFF1B160C.toInt(), 0xFF141009.toInt(), 0xFFFFC857.toInt(), 0xFFFFE08A.toInt(), 0xFFFFF7E6.toInt()),
        NovaTheme("mace", true, 0xFF0A0C10.toInt(), 0xFF141A22.toInt(), 0xFF0E1218.toInt(), 0xFF8FA3BF.toInt(), 0xFFFFD166.toInt(), 0xFFF2F5FA.toInt()),
        NovaTheme("minecart tnt", true, 0xFF120A08.toInt(), 0xFF1F110D.toInt(), 0xFF160C09.toInt(), 0xFFFF6B35.toInt(), 0xFFFFC300.toInt(), 0xFFFFF1E8.toInt()),
        NovaTheme("axe and shield", true, 0xFF0C0F0A.toInt(), 0xFF161C12.toInt(), 0xFF10150D.toInt(), 0xFF9CCC65.toInt(), 0xFFD7A86E.toInt(), 0xFFF3F8EE.toInt()),
        NovaTheme("sword", true, 0xFF0A0F12.toInt(), 0xFF132027.toInt(), 0xFF0D161B.toInt(), 0xFF4DD0E1.toInt(), 0xFFB388FF.toInt(), 0xFFEFFBFF.toInt())
    )
    fun byName(n: String): NovaTheme? = presets.firstOrNull { it.name.equals(n, true) }
    fun defaultTheme(): NovaTheme = byName(DEFAULT_THEME_NAME) ?: presets[0]
    fun hex(c: Int): String = String.format(Locale.US, "%08X", c)
    fun parseHex(s: String): Int? {
        val t = s.trim().removePrefix("#")
        return try {
            when (t.length) {
                8 -> t.toLong(16).toInt()
                6 -> (0xFF000000L or t.toLong(16)).toInt()
                else -> null
            }
        } catch (e: Exception) { null }
    }
    fun encode(t: NovaTheme): String = "NOVATHEME1|" + t.name + "|" + (if (t.dark) "Dark" else "Light") + "|" +
        hex(t.bg) + "|" + hex(t.surface) + "|" + hex(t.panel) + "|" + hex(t.accent) + "|" + hex(t.accent2) + "|" + hex(t.text) + "|1"
    fun decode(code: String): NovaTheme? {
        val p = code.trim().split("|")
        if (p.size != 11 || p[0] != "NOVATHEME1" || p[10] != "1") return null
        if (p[1].isBlank()) return null
        val bg = parseHex(p[3]) ?: return null
        val surface = parseHex(p[4]) ?: return null
        val panel = parseHex(p[5]) ?: return null
        val accent = parseHex(p[6]) ?: return null
        val accent2 = parseHex(p[7]) ?: return null
        val text = parseHex(p[8]) ?: return null
        return NovaTheme(p[1].trim(), p[2] != "Light", bg, surface, panel, accent, accent2, text)
    }
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
    }
    fun contrast(a: Int, b: Int): Double {
        val l1 = luminance(a); val l2 = luminance(b)
        val hi = Math.max(l1, l2); val lo = Math.min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }
    fun accentIsHardToSee(t: NovaTheme): Boolean = contrast(t.accent, t.bg) < 3.0
}

class Store(val ctx: Context) {
    val prefs = ctx.getSharedPreferences("nova_prefs", Context.MODE_PRIVATE)
    val hiddenDir = File(ctx.filesDir, ".nova").also { it.mkdirs() }
    val hiddenFile = File(hiddenDir, "state.json")

    init {
        if (prefs.getAll().isEmpty() && hiddenFile.exists()) {
            try { importJson(hiddenFile.readText()) } catch (e: Exception) { }
        }
        mirror()
    }

    var accountId: String
        get() = prefs.getString("account", "ace") ?: "ace"
        set(v) { prefs.edit().putString("account", v.ifBlank { "ace" }).apply(); mirror() }
    var themeCode: String
        get() = prefs.getString("theme_code", "") ?: ""
        set(v) { prefs.edit().putString("theme_code", v).apply(); mirror() }
    var customThemes: String
        get() = prefs.getString("custom_themes", "[]") ?: "[]"
        set(v) { prefs.edit().putString("custom_themes", v).apply(); mirror() }
    var voiceName: String
        get() = prefs.getString("voice", "") ?: ""
        set(v) { prefs.edit().putString("voice", v).apply(); mirror() }
    var pitch: Float
        get() = prefs.getFloat("pitch", DEFAULT_PITCH)
        set(v) { prefs.edit().putFloat("pitch", v).apply(); mirror() }
    var rate: Float
        get() = prefs.getFloat("rate", DEFAULT_RATE)
        set(v) { prefs.edit().putFloat("rate", v).apply(); mirror() }
    var autoSpeak: Boolean
        get() = prefs.getBoolean("auto_speak", true)
        set(v) { prefs.edit().putBoolean("auto_speak", v).apply(); mirror() }
    var coding: Boolean
        get() = prefs.getBoolean("coding", false)
        set(v) { prefs.edit().putBoolean("coding", v).apply(); mirror() }
    var web: Boolean
        get() = prefs.getBoolean("web", false)
        set(v) { prefs.edit().putBoolean("web", v).apply(); mirror() }
    var wakeOn: Boolean
        get() = prefs.getBoolean("wake", false)
        set(v) { prefs.edit().putBoolean("wake", v).apply(); mirror() }
    var quietStart: Int
        get() = prefs.getInt("quiet_start", 22)
        set(v) { prefs.edit().putInt("quiet_start", v).apply(); mirror() }
    var quietEnd: Int
        get() = prefs.getInt("quiet_end", 6)
        set(v) { prefs.edit().putInt("quiet_end", v).apply(); mirror() }
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) { prefs.edit().putBoolean("onboarded", v).apply(); mirror() }
    var perms: String
        get() = prefs.getString("perms", "{}") ?: "{}"
        set(v) { prefs.edit().putString("perms", v).apply(); mirror() }
    var autoAllow: String
        get() = prefs.getString("auto_allow", "{}") ?: "{}"
        set(v) { prefs.edit().putString("auto_allow", v).apply(); mirror() }
    var ghToken: String
        get() = prefs.getString("gh_token", "") ?: ""
        set(v) { prefs.edit().putString("gh_token", v).apply(); mirror() }
    var lastProactive: String
        get() = prefs.getString("last_proactive", "") ?: ""
        set(v) { prefs.edit().putString("last_proactive", v).apply(); mirror() }
    var lastSession: String
        get() = prefs.getString("last_session", "") ?: ""
        set(v) { prefs.edit().putString("last_session", v).apply(); mirror() }
    var facts: String
        get() = prefs.getString("facts", "[]") ?: "[]"
        set(v) { prefs.edit().putString("facts", v).apply(); mirror() }
    var persona: String
        get() = prefs.getString("persona", "") ?: ""
        set(v) { prefs.edit().putString("persona", v).apply(); mirror() }
    var instructions: String
        get() = prefs.getString("instructions", "") ?: ""
        set(v) { prefs.edit().putString("instructions", v).apply(); mirror() }
    var reminders: String
        get() = prefs.getString("reminders", "[]") ?: "[]"
        set(v) { prefs.edit().putString("reminders", v).apply(); mirror() }
    var notifications: String
        get() = prefs.getString("recent_notifs", "[]") ?: "[]"
        set(v) { prefs.edit().putString("recent_notifs", v).apply(); mirror() }

    fun theme(): NovaTheme {
        Themes.decode(themeCode)?.let { return it }
        return Themes.defaultTheme()
    }
    fun applyTheme(t: NovaTheme) { themeCode = Themes.encode(t) }
    fun customList(): List<NovaTheme> {
        val out = ArrayList<NovaTheme>()
        try {
            val arr = JSONArray(customThemes)
            for (i in 0 until arr.length()) Themes.decode(arr.optString(i))?.let { out.add(it) }
        } catch (e: Exception) { }
        return out
    }
    fun saveCustom(t: NovaTheme) {
        val list = customList().filter { it.name != t.name }.toMutableList()
        list.add(t)
        val arr = JSONArray()
        for (x in list) arr.put(Themes.encode(x))
        customThemes = arr.toString()
    }
    fun deleteCustom(name: String) {
        val arr = JSONArray()
        for (x in customList()) if (x.name != name) arr.put(Themes.encode(x))
        customThemes = arr.toString()
    }
    fun permit(key: String): Boolean {
        return try { JSONObject(perms).optBoolean(key, defaultPermit(key)) } catch (e: Exception) { defaultPermit(key) }
    }
    private fun defaultPermit(key: String): Boolean = key == "chat" || key == "voice" || key == "device"
    fun setPermit(key: String, v: Boolean) {
        val o = try { JSONObject(perms) } catch (e: Exception) { JSONObject() }
        o.put(key, v); perms = o.toString()
    }
    fun autoAllowed(key: String): Boolean {
        return try { JSONObject(autoAllow).optBoolean(key, false) } catch (e: Exception) { false }
    }
    fun setAutoAllow(key: String, v: Boolean) {
        val o = try { JSONObject(autoAllow) } catch (e: Exception) { JSONObject() }
        o.put(key, v); autoAllow = o.toString()
    }
    fun factsList(): List<String> {
        val out = ArrayList<String>()
        try { val a = JSONArray(facts); for (i in 0 until a.length()) out.add(a.optString(i)) } catch (e: Exception) { }
        return out
    }
    fun setFacts(list: List<String>) { facts = JSONArray(list).toString() }
    fun addReminder(text: String, atMillis: Long): String {
        val arr = try { JSONArray(reminders) } catch (e: Exception) { JSONArray() }
        val id = System.currentTimeMillis().toString()
        arr.put(JSONObject().put("id", id).put("text", text).put("at", atMillis))
        reminders = arr.toString()
        return id
    }
    fun addNotificationLine(app: String, title: String, text: String) {
        val arr = try { JSONArray(notifications) } catch (e: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("app", app).put("title", title).put("text", text).put("at", System.currentTimeMillis()))
        for (i in 0 until Math.min(arr.length(), 24)) next.put(arr.get(i))
        notifications = next.toString()
    }
    fun mirror() {
        try {
            val o = JSONObject()
            for ((k, v) in prefs.all) o.put(k, v)
            hiddenFile.writeText(o.toString())
        } catch (e: Exception) { }
    }
    fun exportJson(): String {
        val o = JSONObject()
        for ((k, v) in prefs.all) o.put(k, v)
        return o.toString(2)
    }
    fun importJson(text: String) {
        val o = JSONObject(text)
        val ed = prefs.edit()
        for (k in o.keys()) {
            val v = o.get(k)
            when (v) {
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
                else -> ed.putString(k, v.toString())
            }
        }
        ed.apply(); mirror()
    }
}

object Api {
    fun call(action: String, body: JSONObject = JSONObject()): JSONObject {
        val url = URL(SUPABASE_BASE + "/functions/v1/" + BuildConfig.FUNCTION_NAME)
        val c = url.openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 20000
        c.readTimeout = 150000
        c.setRequestProperty("apikey", SUPABASE_ANON)
        c.setRequestProperty("Authorization", "Bearer " + SUPABASE_ANON)
        c.setRequestProperty("Content-Type", "application/json")
        c.doOutput = true
        val payload = JSONObject(body.toString())
        payload.put("action", action)
        OutputStreamWriter(c.outputStream, "UTF-8").use { it.write(payload.toString()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        val j = try { JSONObject(text) } catch (e: Exception) { throw RuntimeException("HTTP " + code + ": " + text.take(160)) }
        if (j.has("error")) throw RuntimeException(j.optString("error"))
        return j
    }

    fun nowIso(): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date())
    }
}

object Gh {
    fun api(method: String, url: String, token: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("Authorization", "Bearer " + token)
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "NovaApp")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(c.outputStream, "UTF-8").use { it.write(body) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) throw RuntimeException("GitHub HTTP " + code + ": " + text.take(140))
        return text
    }
    fun dispatchMint(token: String, command: String, runId: String) {
        val b = JSONObject().put("ref", "main").put("inputs", JSONObject().put("command", command).put("run_id", runId))
        api("POST", "https://api.github.com/repos/amkderb/nova/actions/workflows/mint-shell.yml/dispatches", token, b.toString())
    }
    fun mintResult(token: String, runId: String): JSONObject? {
        return try {
            val text = api("GET", "https://api.github.com/repos/amkderb/nova/contents/runs/" + runId + ".json?ref=mint-shell", token)
            val content = JSONObject(text).optString("content").replace("\n", "")
            val json = String(Base64.decode(content, Base64.DEFAULT))
            JSONObject(json)
        } catch (e: Exception) { null }
    }
}

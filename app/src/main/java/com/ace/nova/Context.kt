package com.ace.nova

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject

object ScreenWatch {
    @Volatile var currentPackage: String = ""
    @Volatile var currentApp: String = ""
    @Volatile var currentTitle: String = ""
    @Volatile var currentText: String = ""
    @Volatile var lastAt: Long = 0L
    @Volatile var lastFingerprint: String = ""
    private const val MIN_INTERVAL_MS = 2500L
    private const val MAX_ITEMS = 12

    fun onEvent(service: NovaAccessibilityService, event: AccessibilityEvent?) {
        try {
            if (event == null) return
            val ctx = service.applicationContext
            val store = Store(ctx)
            if (!store.screenWatch || store.screenWatchPaused) return
            val pkg = event.packageName?.toString() ?: return
            if (pkg == ctx.packageName) return
            val now = System.currentTimeMillis()
            if (now - lastAt < MIN_INTERVAL_MS) return
            val root = service.rootInActiveWindow ?: return
            val pane = if (android.os.Build.VERSION.SDK_INT >= 28) root.paneTitle?.toString() ?: "" else ""
            val title = pane.ifBlank {
                event.text?.joinToString(" ")?.trim().orEmpty()
            }.ifBlank { event.className?.toString()?.substringAfterLast('.') ?: "" }
            val sb = StringBuilder()
            collect(root, sb, 0)
            val text = sb.toString().trim().take(1200)
            val fp = pkg + "|" + title + "|" + text.hashCode()
            if (fp == lastFingerprint) return
            lastFingerprint = fp
            lastAt = now
            currentPackage = pkg
            currentTitle = title
            currentText = text
            currentApp = appLabel(ctx, pkg)
            saveSnapshot(store, currentApp, pkg, title, text, now)
            updateIndicator(ctx, store)
        } catch (e: Exception) { }
    }

    private fun collect(n: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (n == null || depth > 30 || out.length > 1300) return
        if (n.isPassword) return
        val t = n.text?.toString()?.trim().orEmpty()
        val d = n.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (android.os.Build.VERSION.SDK_INT >= 26) n.hintText?.toString()?.trim().orEmpty() else ""
        val line = when {
            t.isNotEmpty() -> t
            d.isNotEmpty() -> "[" + d + "]"
            hint.isNotEmpty() -> "(" + hint + ")"
            else -> ""
        }
        if (line.isNotEmpty() && n.isVisibleToUser) out.append(line).append("\n")
        for (i in 0 until n.childCount) collect(n.getChild(i), out, depth + 1)
    }

    fun appLabel(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun saveSnapshot(store: Store, app: String, pkg: String, title: String, text: String, at: Long) {
        val arr = try { JSONArray(store.screenContext) } catch (e: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("at", at).put("app", app).put("package", pkg).put("title", title.take(120)).put("text", text.take(800)))
        for (i in 0 until Math.min(arr.length(), MAX_ITEMS - 1)) next.put(arr.get(i))
        store.screenContext = next.toString()
    }

    fun updateIndicator(ctx: Context, store: Store) {
        try {
            Notify.ensureChannels(ctx)
            if (!store.screenWatch) { cancelIndicator(ctx); return }
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val pi = android.app.PendingIntent.getActivity(ctx, 5150, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val text = when {
                store.screenWatchPaused -> "Paused - not reading the screen"
                currentApp.isNotBlank() -> "Watching: " + currentApp + (if (currentTitle.isNotBlank()) " - " + currentTitle else "")
                else -> "On - waiting for a screen change"
            }
            val n = NotificationCompat.Builder(ctx, Notify.CH_WATCH)
                .setSmallIcon(R.drawable.ic_stat_nova)
                .setContentTitle(if (store.screenWatchPaused) "Screen watch paused" else "Screen watch on")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            nm.notify(5150, n)
        } catch (e: Exception) { }
    }

    fun cancelIndicator(ctx: Context) {
        try { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(5150) } catch (e: Exception) { }
    }

    fun digest(store: Store, maxItems: Int = 3): String {
        val arr = try { JSONArray(store.screenContext) } catch (e: Exception) { JSONArray() }
        val sb = StringBuilder()
        for (i in 0 until Math.min(arr.length(), maxItems)) {
            val o = arr.optJSONObject(i) ?: continue
            sb.append("- [").append(o.optString("app")).append("] ")
            if (o.optString("title").isNotBlank()) sb.append(o.optString("title")).append(": ")
            sb.append(o.optString("text").replace("\n", " | ").take(300)).append("\n")
        }
        return sb.toString().trim()
    }
}

object MessageCenter {
    private const val MAX_SMS = 200
    private const val MAX_WA = 80
    private const val MAX_EXPORT = 300

    fun syncSms(ctx: Context, store: Store): Int {
        val out = ArrayList<JSONObject>()
        try {
            val proj = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE)
            val c = ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, proj, null, null, Telephony.Sms.DATE + " DESC")
            c?.use {
                while (it.moveToNext() && out.size < MAX_SMS) {
                    val type = it.getInt(4)
                    if (type != Telephony.Sms.MESSAGE_TYPE_INBOX && type != Telephony.Sms.MESSAGE_TYPE_SENT) continue
                    out.add(JSONObject()
                        .put("id", it.getLong(0))
                        .put("address", it.getString(1) ?: "")
                        .put("body", (it.getString(2) ?: "").take(300))
                        .put("date", it.getLong(3))
                        .put("dir", if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) "in" else "out"))
                }
            }
        } catch (e: Exception) { return -1 }
        val arr = JSONArray()
        for (o in out) arr.put(o)
        store.smsContext = arr.toString()
        return out.size
    }

    fun addSms(store: Store, address: String, body: String, dir: String, date: Long) {
        val arr = try { JSONArray(store.smsContext) } catch (e: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("id", date).put("address", address).put("body", body.take(300)).put("date", date).put("dir", dir))
        for (i in 0 until Math.min(arr.length(), MAX_SMS - 1)) next.put(arr.get(i))
        store.smsContext = next.toString()
    }

    fun addWhatsApp(store: Store, app: String, title: String, text: String, chatTitle: String) {
        try {
            val cleanText = text.replace("\u200e", "").trim()
            var sender = title.trim()
            var chat = chatTitle.trim().ifBlank { title.trim() }
            var body = cleanText
            val m = Regex("^(.{1,48}?):\\s+(.+)$", RegexOption.DOT_MATCHES_ALL).find(cleanText)
            if (m != null) {
                sender = m.groupValues[1].trim()
                body = m.groupValues[2].trim()
            }
            val arr = try { JSONArray(store.waNotifications) } catch (e: Exception) { JSONArray() }
            val next = JSONArray()
            next.put(JSONObject().put("at", System.currentTimeMillis()).put("app", app).put("chat", chat.take(80)).put("from", sender.take(80)).put("text", body.take(400)))
            for (i in 0 until Math.min(arr.length(), MAX_WA - 1)) next.put(arr.get(i))
            store.waNotifications = next.toString()
        } catch (e: Exception) { }
    }

    fun parseExport(raw: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val lines = raw.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val re = Regex("^\\[?([0-9]{1,2}[/.][0-9]{1,2}[/.][0-9]{2,4}),?\\s+([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?\\s*[APap]?[Mm]?)\\]?\\s*(?:[-\u2013\u2014]\\s*)?([^:]{1,60}):\\s?(.*)$")
        var current: JSONObject? = null
        for (line in lines) {
            val l = line.replace("\u200e", "").replace("\u200f", "")
            val m = re.find(l)
            if (m != null) {
                val o = JSONObject().put("date", m.groupValues[1] + " " + m.groupValues[2]).put("from", m.groupValues[3].trim()).put("text", m.groupValues[4].trim())
                out.add(o)
                current = o
            } else if (current != null && l.isNotBlank() && !l.contains("end-to-end encrypted") && !l.contains("created group")) {
                val prev = current.optString("text")
                if (prev.length < 380) current.put("text", (prev + "\n" + l.trim()).take(400))
            }
        }
        return out
    }

    fun importExport(store: Store, raw: String): Int {
        val parsed = parseExport(raw)
        val arr = JSONArray()
        val start = Math.max(0, parsed.size - MAX_EXPORT)
        for (i in start until parsed.size) arr.put(parsed[i])
        store.waExport = arr.toString()
        return parsed.size
    }

    fun smsDigest(store: Store, maxItems: Int = 15): String {
        val arr = try { JSONArray(store.smsContext) } catch (e: Exception) { JSONArray() }
        val sb = StringBuilder()
        for (i in 0 until Math.min(arr.length(), maxItems)) {
            val o = arr.optJSONObject(i) ?: continue
            sb.append("- ").append(o.optString("dir", "in")).append(" ").append(o.optString("address")).append(": ").append(o.optString("body").replace("\n", " ").take(200)).append("\n")
        }
        return sb.toString().trim()
    }

    fun whatsappDigest(store: Store, maxItems: Int = 15): String {
        val sb = StringBuilder()
        val arr = try { JSONArray(store.waNotifications) } catch (e: Exception) { JSONArray() }
        for (i in 0 until Math.min(arr.length(), maxItems)) {
            val o = arr.optJSONObject(i) ?: continue
            sb.append("- [").append(o.optString("chat")).append("] ").append(o.optString("from")).append(": ").append(o.optString("text").replace("\n", " ").take(200)).append("\n")
        }
        val ex = try { JSONArray(store.waExport) } catch (e: Exception) { JSONArray() }
        if (ex.length() > 0) {
            sb.append("exported chat (old):\n")
            val start = Math.max(0, ex.length() - maxItems)
            for (i in start until ex.length()) {
                val o = ex.optJSONObject(i) ?: continue
                sb.append("- ").append(o.optString("date")).append(" ").append(o.optString("from")).append(": ").append(o.optString("text").replace("\n", " ").take(200)).append("\n")
            }
        }
        return sb.toString().trim()
    }

    fun smsCount(store: Store): Int = try { JSONArray(store.smsContext).length() } catch (e: Exception) { 0 }
    fun waCount(store: Store): Int = try { JSONArray(store.waNotifications).length() + JSONArray(store.waExport).length() } catch (e: Exception) { 0 }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        try {
            if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
            val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (msgs == null || msgs.isEmpty()) return
            val store = Store(ctx.applicationContext)
            val from = msgs[0].originatingAddress ?: ""
            val body = msgs.joinToString("") { it.messageBody ?: "" }
            MessageCenter.addSms(store, from, body, "in", System.currentTimeMillis())
        } catch (e: Exception) { }
    }
}

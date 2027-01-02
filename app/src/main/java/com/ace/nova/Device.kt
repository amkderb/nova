package com.ace.nova

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

object Notify {
    const val CH_PROACTIVE = "nova_proactive"
    const val CH_REMINDERS = "nova_reminders"
    const val CH_WAKE = "nova_wake"
    const val CH_WATCH = "nova_watch"
    const val CH_BG = "nova_background"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_PROACTIVE, "Proactive messages", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_WAKE, "Wake word listener", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_WATCH, "Screen watch", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_BG, "Background work", NotificationManager.IMPORTANCE_LOW))
    }

    fun show(ctx: Context, id: Int, channel: String, title: String, text: String) {
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
    }
}

fun isQuietHours(store: Store, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
    val s = store.quietStart; val e = store.quietEnd
    if (s == e) return false
    return if (s < e) hour in s until e else (hour >= s || hour < e)
}

object ReminderScheduler {
    fun schedule(ctx: Context, store: Store, id: String, text: String, at: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val i = Intent(ctx, ReminderReceiver::class.java).putExtra("text", text).putExtra("id", id)
        val pi = PendingIntent.getBroadcast(ctx, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }
    fun rescheduleAll(ctx: Context, store: Store) {
        try {
            val arr = JSONArray(store.reminders)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val at = o.optLong("at")
                if (at > now) schedule(ctx, store, o.optString("id"), o.optString("text"), at)
            }
        } catch (e: Exception) { }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: return
        Notify.show(ctx, intent.getStringExtra("id")?.hashCode() ?: 7777, Notify.CH_REMINDERS, if (IS_NOVEX) "Novex reminder" else "Nova reminder", text)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val store = Store(ctx.applicationContext)
        ReminderScheduler.rescheduleAll(ctx, store)
        ProactiveWorker.schedule(ctx)
        BackgroundSyncWorker.schedule(ctx)
        if (store.backgroundWork) BackgroundWork.start(ctx)
    }
}

class ProactiveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.permit("proactive")) return Result.success()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (isQuietHours(store, hour)) return Result.success()
        return try {
            val body = JSONObject()
                .put("account_id", store.accountId)
                .put("local_time", Api.nowIso())
                .put("local_hour", hour)
            val r = withContext(Dispatchers.IO) { Api.call("proactive", body) }
            val msg = r.optString("message", "")
            if (msg.isNotBlank() && r.opt("message") != null && !r.isNull("message")) {
                val id = r.optString("id", "")
                if (id != store.lastProactive) {
                    store.lastProactive = id
                    Notify.show(applicationContext, 4242, Notify.CH_PROACTIVE, if (IS_NOVEX) "Novex" else "Nova", msg)
                }
            }
            Result.success()
        } catch (e: Exception) { Result.success() }
    }
    companion object {
        fun schedule(ctx: Context) {
            try {
                val req = PeriodicWorkRequestBuilder<ProactiveWorker>(1, TimeUnit.HOURS).build()
                WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("nova_proactive", ExistingPeriodicWorkPolicy.UPDATE, req)
            } catch (e: Exception) { }
        }
    }
}

object ScreenControl {
    @Volatile var service: NovaAccessibilityService? = null
    fun enabled(ctx: Context): Boolean {
        val flat = android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services") ?: return false
        return flat.contains(ctx.packageName + "/" + NovaAccessibilityService::class.java.name) || flat.contains(".NovaAccessibilityService")
    }
    fun readScreen(): String {
        val s = service ?: return "screen control is off. enable it in Settings > Accessibility first."
        val root = s.rootInActiveWindow ?: return "no active window"
        val out = StringBuilder()
        collect(root, out, 0)
        return if (out.isEmpty()) "(no text on screen)" else out.toString().take(4000)
    }
    private fun collect(n: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (n == null || depth > 30 || out.length > 3800) return
        if (n.isPassword) return
        val t = n.text?.toString()?.trim().orEmpty()
        val d = n.contentDescription?.toString()?.trim().orEmpty()
        if (t.isNotEmpty()) out.append(t).append("\n")
        else if (d.isNotEmpty()) out.append("[").append(d).append("]\n")
        for (i in 0 until n.childCount) collect(n.getChild(i), out, depth + 1)
    }
    fun tapText(target: String): String {
        val s = service ?: return "screen control is off"
        val root = s.rootInActiveWindow ?: return "no active window"
        val n = findNode(root, target.lowercase())
            ?: return "couldn't find \"$target\" on screen"
        if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "tapped $target"
        var p = n.parent
        while (p != null) {
            if (p.isClickable && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "tapped $target"
            p = p.parent
        }
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        return tapXY((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)
    }
    private fun findNode(n: AccessibilityNodeInfo, q: String): AccessibilityNodeInfo? {
        val t = (n.text?.toString() ?: "").lowercase()
        val d = (n.contentDescription?.toString() ?: "").lowercase()
        if (t.contains(q) || d.contains(q)) return n
        for (i in 0 until n.childCount) findNode(n.getChild(i), q)?.let { return it }
        return null
    }
    fun tapXY(x: Float, y: Float): String {
        val s = service ?: return "screen control is off"
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        s.dispatchGesture(g, null, null)
        return "tapped at $x,$y"
    }
    fun typeText(text: String): String {
        val s = service ?: return "screen control is off"
        val root = s.rootInActiveWindow ?: return "no active window"
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focus ?: firstEditable(root)
        if (target == null) return "no text field focused"
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "typed" else "couldn't type"
    }
    private fun firstEditable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isEditable) return n
        for (i in 0 until n.childCount) firstEditable(n.getChild(i))?.let { return it }
        return null
    }
    fun back(): String { service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); return "back" }
    fun home(): String { service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); return "home" }
    fun scroll(direction: String): String {
        val s = service ?: return "screen control is off"
        val dm = s.resources.displayMetrics
        val x = dm.widthPixels / 2f
        val h = dm.heightPixels.toFloat()
        val up = direction.lowercase() == "up"
        val sy = if (up) h * 0.3f else h * 0.75f
        val ey = if (up) h * 0.75f else h * 0.3f
        val path = Path().apply { moveTo(x, sy); lineTo(x, ey) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build()
        s.dispatchGesture(g, null, null)
        return "scrolled $direction"
    }
}

class NovaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); ScreenControl.service = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        ScreenWatch.onEvent(this, event)
    }
    override fun onInterrupt() { }
    override fun onDestroy() { if (ScreenControl.service === this) ScreenControl.service = null; super.onDestroy() }
}

class NovaNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName) return
            val ex = sbn.notification.extras
            val title = ex.getCharSequence("android.title")?.toString() ?: return
            val text = ex.getCharSequence("android.text")?.toString() ?: ""
            val app = try { val pm = packageManager; pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() } catch (e: Exception) { sbn.packageName }
            val store = Store(applicationContext)
            store.addNotificationLine(app, title, text)
            if (sbn.packageName == "com.whatsapp" || sbn.packageName == "com.whatsapp.w4b") {
                val conv = ex.getCharSequence("android.conversationTitle")?.toString() ?: ""
                MessageCenter.addWhatsApp(store, app, title, text, conv)
            }
        } catch (e: Exception) { }
    }
}

object DeviceActions {
    fun execute(ctx: Context, store: Store, act: JSONObject): String {
        return try {
            when (act.optString("type")) {
                "alarm" -> {
                    val i = Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, act.optInt("hour", 7))
                        .putExtra(AlarmClock.EXTRA_MINUTES, act.optInt("minute", 0))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, act.optString("label", "alarm"))
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i)
                    "alarm set for " + String.format(Locale.US, "%02d:%02d", act.optInt("hour", 7), act.optInt("minute", 0))
                }
                "timer" -> {
                    val secs = act.optInt("seconds", 300)
                    val i = Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, secs)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, act.optString("label", "timer"))
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i)
                    "timer set for " + (if (secs >= 60) "${secs / 60} min" else "$secs sec")
                }
                "reminder" -> {
                    val whenAt = resolveTime(act)
                    val text = act.optString("text", "reminder")
                    val id = store.addReminder(text, whenAt)
                    ReminderScheduler.schedule(ctx, store, id, text, whenAt)
                    val f = SimpleDateFormat("EEE HH:mm", Locale.US)
                    "reminder set: $text at " + f.format(whenAt)
                }
                "note" -> {
                    val text = act.optString("text", "")
                    "note saved: $text"
                }
                "open_app" -> openApp(ctx, act.optString("name", ""))
                "screen_read" -> ScreenControl.readScreen()
                "screen_tap_text" -> ScreenControl.tapText(act.optString("text", ""))
                "screen_tap_xy" -> ScreenControl.tapXY(act.optDouble("x", 0.0).toFloat(), act.optDouble("y", 0.0).toFloat())
                "screen_type" -> ScreenControl.typeText(act.optString("text", ""))
                "screen_back" -> ScreenControl.back()
                "screen_home" -> ScreenControl.home()
                "screen_scroll" -> ScreenControl.scroll(act.optString("direction", "down"))
                else -> "unknown action"
            }
        } catch (e: Exception) { "failed: " + (e.message ?: "error") }
    }

    fun resolveTime(act: JSONObject): Long {
        val now = System.currentTimeMillis()
        if (act.has("in_minutes")) return now + (act.optInt("in_minutes", 10).coerceAtLeast(1)) * 60000L
        val at = act.optString("at", "")
        if (at.isBlank()) return now + 10 * 60000L
        try {
            if (Regex("^\\d{1,2}:\\d{2}$").matches(at)) {
                val p = at.split(":")
                val cal = Calendar.getInstance()
                cal.set(Calendar.HOUR_OF_DAY, p[0].toInt()); cal.set(Calendar.MINUTE, p[1].toInt()); cal.set(Calendar.SECOND, 0)
                if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
                return cal.timeInMillis
            }
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            val d = f.parse(at.take(19))
            if (d != null) return d.time
        } catch (e: Exception) { }
        return now + 10 * 60000L
    }

    fun openApp(ctx: Context, rawName: String): String {
        val name = rawName.lowercase().trim()
        val map = mapOf(
            "whatsapp" to "com.whatsapp", "youtube" to "com.google.android.youtube", "chrome" to "com.android.chrome",
            "settings" to "com.android.settings", "clock" to "com.android.deskclock", "camera" to "com.android.camera2",
            "gallery" to "com.android.gallery3d", "phone" to "com.android.dialer", "calculator" to "com.android.calculator2",
            "telegram" to "org.telegram.messenger", "instagram" to "com.instagram.android", "x" to "com.twitter.android",
            "gmail" to "com.google.android.gm", "files" to "com.android.documentsui"
        )
        val pkg = map[name]
        if (pkg != null) {
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return "opening $name" }
        }
        try {
            val pm = ctx.packageManager
            val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            for (ri in list) {
                val label = ri.loadLabel(pm).toString().lowercase()
                if (label.contains(name) || name.contains(label)) {
                    val i = pm.getLaunchIntentForPackage(ri.activityInfo.packageName)
                    if (i != null) { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return "opening " + ri.loadLabel(pm) }
                }
            }
        } catch (e: Exception) { }
        return "couldn't find an app called $name"
    }
}

object Commands {
    // Returns (ability, action) if the text is a direct device/assistant command.
    fun parse(text: String): Pair<String, JSONObject>? {
        val t = text.trim()
        val l = t.lowercase()
        fun rx(p: String): MatchResult? = Regex(p, RegexOption.IGNORE_CASE).find(t)
        rx("^open\\s+(.+)$")?.let { return Pair("device", JSONObject().put("type", "open_app").put("name", it.groupValues[1].trim())) }
        rx("^(?:note|save note)[:\\s]+(.+)$")?.let { return Pair("device", JSONObject().put("type", "note").put("text", it.groupValues[1].trim())) }
        rx("^set (?:an? )?alarm (?:for )?(?:at )?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?")?.let {
            var h = it.groupValues[1].toInt(); val m = it.groupValues[2].toIntOrNull() ?: 0
            val ap = it.groupValues[3].lowercase()
            if (ap == "pm" && h < 12) h += 12
            if (ap == "am" && h == 12) h = 0
            return Pair("device", JSONObject().put("type", "alarm").put("hour", h).put("minute", m).put("label", "alarm"))
        }
        rx("^timer (?:for )?(\\d+)\\s*(sec|seconds|secs|min|minutes|mins|hour|hours)")?.let {
            var n = it.groupValues[1].toInt(); val u = it.groupValues[2].lowercase()
            if (u.startsWith("min")) n *= 60 else if (u.startsWith("hour")) n *= 3600
            return Pair("device", JSONObject().put("type", "timer").put("seconds", n).put("label", "timer"))
        }
        rx("^remind me in (\\d+)\\s*(minutes|mins|min|hours|hours|seconds)?\\s*(?:to|about)?\\s*(.*)$")?.let {
            var n = it.groupValues[1].toInt(); val u = it.groupValues[2].lowercase()
            if (u.startsWith("hour")) n *= 60
            val what = it.groupValues[3].trim().ifBlank { "reminder" }
            return Pair("device", JSONObject().put("type", "reminder").put("text", what).put("in_minutes", n))
        }
        if (l == "read screen" || l == "what's on my screen" || l == "whats on my screen") return Pair("screen", JSONObject().put("type", "screen_read"))
        rx("^tap\\s+(.+)$")?.let { return Pair("screen", JSONObject().put("type", "screen_tap_text").put("text", it.groupValues[1].trim())) }
        rx("^type\\s+(.+)$")?.let { return Pair("screen", JSONObject().put("type", "screen_type").put("text", it.groupValues[1].trim())) }
        if (l == "back" || l == "go back") return Pair("screen", JSONObject().put("type", "screen_back"))
        if (l == "home" || l == "go home") return Pair("screen", JSONObject().put("type", "screen_home"))
        rx("^(?:mint:|/mint\\s+)(.+)$")?.let { return Pair("mint", JSONObject().put("type", "mint").put("command", it.groupValues[1].trim())) }
        if (IS_NOVEX) rx("^(?:draw|/image|image)\\s+(.+)$")?.let { return Pair("images", JSONObject().put("type", "image").put("prompt", it.groupValues[1].trim())) }
        return null
    }
    fun abilityLabel(key: String): String = when (key) {
        "device" -> "Device actions (alarms, timers, reminders, notes, open apps)"
        "web" -> "Web search"
        "voice" -> "Microphone & voice"
        "notifications_read" -> "Read notifications (WhatsApp, Gmail, other apps)"
        "screen" -> "Screen control (accessibility)"
        "browser" -> "Browser page reading"
        "mint" -> "Linux Mint shell (cloud)"
        "proactive" -> "Proactive notifications"
        "files" -> "Files & documents"
        "images" -> "Image generation & vision"
        else -> key
    }
}

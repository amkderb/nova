package com.ace.nova

import android.app.KeyguardManager
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class TaskStep(
    val title: String,
    val kind: String,
    val detail: String = "",
    val action: JSONObject = JSONObject(),
    val destructive: Boolean = false,
    val waitMs: Long = 0L
)

object DeviceTaskRunner {
    private val queueLock = Mutex()

    fun plan(task: String, treeUri: String): List<TaskStep> {
        val t = task.trim()
        val l = t.lowercase()
        val steps = ArrayList<TaskStep>()
        if (l.contains("sort") && (l.contains("file") || l.contains("folder") || l.contains("subject"))) {
            if (treeUri.isBlank()) {
                steps.add(TaskStep("Pick a folder first with the folder picker - I only touch folders you pick", "need_folder"))
                return steps
            }
            steps.add(TaskStep("Scan the picked folder", "sort", "list files", JSONObject().put("op", "scan").put("tree", treeUri)))
            steps.add(TaskStep("Create subject folders", "sort", "Math, English, Science, Arabic, Religion, Social, French, ICT and type folders", JSONObject().put("op", "folders").put("tree", treeUri)))
            steps.add(TaskStep("Move matching files into their subject folders", "sort", "moves only inside the picked folder", JSONObject().put("op", "move").put("tree", treeUri)))
            steps.add(TaskStep("Check what is left at the top", "sort", "summary", JSONObject().put("op", "summary").put("tree", treeUri)))
            return steps
        }
        val clauses = t.split(Regex("\\s+then\\s+|;|\n", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotBlank() }
        for (clause in clauses) {
            val c = clause.trim().trim('.').trim()
            val cl = c.lowercase()
            val tapM = Regex("^tap\\s+(.+)$", RegexOption.IGNORE_CASE).find(c)
            val typeM = Regex("^type\\s+(.+)$", RegexOption.IGNORE_CASE).find(c)
            val openM = Regex("^open\\s+(.+)$", RegexOption.IGNORE_CASE).find(c)
            val waitM = Regex("^wait\\s+(\\d+)\\s*(sec|seconds|s)?$", RegexOption.IGNORE_CASE).find(cl)
            val scrollM = Regex("^scroll\\s+(up|down)$", RegexOption.IGNORE_CASE).find(cl)
            when {
                cl == "back" || cl == "go back" -> steps.add(TaskStep("Press back", "screen", action = JSONObject().put("type", "screen_back")))
                cl == "home" || cl == "go home" -> steps.add(TaskStep("Go home", "screen", action = JSONObject().put("type", "screen_home")))
                cl == "read screen" -> steps.add(TaskStep("Read the screen", "screen", action = JSONObject().put("type", "screen_read")))
                waitM != null -> {
                    val n = waitM.groupValues[1].toIntOrNull() ?: 2
                    steps.add(TaskStep("Wait $n seconds", "wait", waitMs = n * 1000L))
                }
                scrollM != null -> {
                    val dir = scrollM.groupValues[1].lowercase()
                    steps.add(TaskStep("Scroll $dir", "screen", action = JSONObject().put("type", "screen_scroll").put("direction", dir)))
                }
                openM != null -> {
                    val name = openM.groupValues[1].trim()
                    steps.add(TaskStep("Open $name", "device", action = JSONObject().put("type", "open_app").put("name", name)))
                }
                tapM != null -> {
                    val target = tapM.groupValues[1].trim()
                    val bad = listOf("send", "delete", "remove", "pay", "buy", "order", "confirm", "publish", "post", "call", "block").any { target.lowercase().contains(it) }
                    steps.add(TaskStep("Tap \"$target\"", "screen", if (bad) "asks before tapping this" else "", JSONObject().put("type", "screen_tap_text").put("text", target), destructive = bad))
                }
                typeM != null -> {
                    val text = typeM.groupValues[1].trim()
                    steps.add(TaskStep("Type \"$text\"", "screen", action = JSONObject().put("type", "screen_type").put("text", text)))
                }
                else -> {
                    val parsed = Commands.parse(c)
                    if (parsed != null) {
                        val kind = if (parsed.first == "screen") "screen" else "device"
                        steps.add(TaskStep(describeAction(parsed.second), kind, action = parsed.second))
                    } else {
                        steps.add(TaskStep("Can't plan: \"$c\"", "unsupported", "supported: open X, tap X, type X, back, home, wait N, scroll up/down, or sort my files"))
                    }
                }
            }
        }
        if (steps.isEmpty()) steps.add(TaskStep("Type a task first", "unsupported"))
        return steps
    }

    suspend fun executeStep(ctx: Context, store: Store, step: TaskStep, onProgress: (String) -> Unit = {}): String {
        return when (step.kind) {
            "wait" -> { delay(step.waitMs); "waited" }
            "sort" -> withContext(Dispatchers.IO) { sortOp(ctx, step.action, onProgress) }
            "screen", "device" -> DeviceActions.execute(ctx, store, step.action)
            else -> "skipped"
        }
    }

    private fun classify(name: String): String {
        val n = name.lowercase()
        val map = listOf(
            "Math" to listOf("math", "maths", "algebra", "geometry", "calc"),
            "English" to listOf("english", "essay", "grammar", "reading", "writing"),
            "Science" to listOf("science", "bio", "chem", "physics", "phys"),
            "Arabic" to listOf("arabic", "arab"),
            "Religion" to listOf("religion", "quran", "islam"),
            "Social" to listOf("social", "history", "geo"),
            "French" to listOf("french", "francais"),
            "ICT" to listOf("ict", "computer", "code", "program", "python", "scratch", "kotlin")
        )
        for ((sub, keys) in map) if (keys.any { n.contains(it) }) return sub
        return when (name.substringAfterLast('.', "").lowercase()) {
            "pdf", "doc", "docx", "txt", "pptx", "xlsx" -> "Documents"
            "jpg", "jpeg", "png", "gif", "webp" -> "Pictures"
            "mp4", "mkv", "mov" -> "Videos"
            "mp3", "wav", "m4a" -> "Audio"
            "zip", "rar", "7z" -> "Archives"
            "apk" -> "Apps"
            "kt", "java", "py", "js", "html", "css", "json", "xml" -> "ICT"
            else -> "Other"
        }
    }

    private fun sortOp(ctx: Context, action: JSONObject, onProgress: (String) -> Unit): String {
        val tree = action.optString("tree")
        val op = action.optString("op")
        val root = try { DocumentFile.fromTreeUri(ctx, Uri.parse(tree)) } catch (e: Exception) { null }
        if (root == null || !root.exists() || !root.canWrite()) return "can't open that folder (pick it again with the folder picker)"
        val files = root.listFiles().toList()
        val dirs = files.filter { it.isDirectory }.associateBy { it.name ?: "" }
        fun ensureDir(name: String): DocumentFile? = dirs[name] ?: try { root.createDirectory(name) } catch (e: Exception) { null }
        return when (op) {
            "scan" -> {
                val n = files.count { it.isFile }
                onProgress("found $n files in " + (root.name ?: "folder"))
                "$n files, ${dirs.size} folders"
            }
            "folders" -> {
                val subjects = files.filter { it.isFile }.map { classify(it.name ?: "") }.distinct()
                var made = 0
                for (s in subjects) if (!dirs.containsKey(s)) { try { if (root.createDirectory(s) != null) made++ } catch (e: Exception) { } }
                onProgress("created $made subject folders")
                "created $made folders"
            }
            "move" -> {
                var moved = 0
                var skipped = 0
                val currentDirs = HashMap(dirs)
                for (f in files) {
                    if (!f.isFile) continue
                    val name = f.name ?: continue
                    val sub = classify(name)
                    val target = currentDirs[sub] ?: try { root.createDirectory(sub) } catch (e: Exception) { null }
                    if (target == null) { skipped++; continue }
                    currentDirs[sub] = target
                    try {
                        val res = DocumentsContract.moveDocument(ctx.contentResolver, f.uri, root.uri, target.uri)
                        if (res != null) { moved++; onProgress("moved $name -> $sub") } else { skipped++; onProgress("skipped $name") }
                    } catch (e: Exception) { skipped++; onProgress("skipped $name (" + (e.message ?: "couldn't move") + ")") }
                }
                "$moved moved, $skipped skipped"
            }
            else -> {
                val left = root.listFiles().count { it.isFile }
                onProgress("$left files still at the top level")
                "done"
            }
        }
    }

    suspend fun runQueued(ctx: Context) {
        queueLock.withLock {
            val store = Store(ctx)
            val arr = try { JSONArray(store.taskQueue) } catch (e: Exception) { JSONArray() }
            if (arr.length() == 0) return
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val locked = km?.isDeviceLocked == true
            val remaining = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text")
                val tree = o.optString("tree")
                val steps = plan(text, tree)
                if (steps.isEmpty() || steps.any { it.kind == "need_folder" || it.kind == "unsupported" }) { remaining.put(o); continue }
                val lines = ArrayList<String>()
                for (s in steps) {
                    if (s.destructive) { lines.add("skipped (needs your ok): " + s.title); continue }
                    if (s.kind == "screen" && locked) { lines.add("skipped while locked: " + s.title); continue }
                    val r = executeStep(ctx, store, s) { lines.add(it) }
                    lines.add(s.title + ": " + r)
                }
                Notify.show(ctx, 6200 + i, Notify.CH_PROACTIVE, "Background task done", text.take(60) + "\n" + lines.joinToString("\n").take(800))
            }
            store.taskQueue = remaining.toString()
        }
    }

    fun enqueue(ctx: Context, store: Store, text: String, tree: String) {
        val arr = try { JSONArray(store.taskQueue) } catch (e: Exception) { JSONArray() }
        arr.put(JSONObject().put("id", System.currentTimeMillis()).put("text", text).put("tree", tree).put("at", System.currentTimeMillis()))
        store.taskQueue = arr.toString()
    }
    fun queueCount(store: Store): Int = try { JSONArray(store.taskQueue).length() } catch (e: Exception) { 0 }
    fun clearQueue(store: Store) { store.taskQueue = "[]" }
}

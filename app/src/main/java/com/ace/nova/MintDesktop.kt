package com.ace.nova

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class MintButton(val label: String, val key: String)

object MintKeys {
    fun send(keysUrl: String, token: String, key: String): String {
        if (keysUrl.isBlank()) return "no Mint desktop running"
        return try {
            val c = URL(keysUrl.trimEnd('/') + "/key").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("X-Mint-Token", token)
            OutputStreamWriter(c.outputStream, "UTF-8").use { it.write(JSONObject().put("key", key).toString()) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            if (code in 200..299) "sent $key" else "failed ($code): " + txt.take(100)
        } catch (e: Exception) { "failed: " + (e.message ?: "no connection") }
    }

    fun defaultButtons(): List<MintButton> = listOf(
        MintButton("W", "w"), MintButton("A", "a"), MintButton("S", "s"), MintButton("D", "d"),
        MintButton("Space", "space"), MintButton("Shift", "Shift_L"),
        MintButton("Esc", "Escape"), MintButton("Tab", "Tab"), MintButton("Enter", "Return"),
        MintButton("Up", "Up"), MintButton("Down", "Down"), MintButton("Left", "Left"), MintButton("Right", "Right")
    )

    fun load(store: Store): List<MintButton> {
        val raw = store.mintButtons
        if (raw.isBlank()) return defaultButtons()
        val out = ArrayList<MintButton>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label").trim()
                val key = o.optString("key").trim()
                if (label.isNotBlank() && key.isNotBlank()) out.add(MintButton(label, key))
            }
        } catch (e: Exception) { }
        return if (out.isEmpty()) defaultButtons() else out
    }

    fun save(store: Store, list: List<MintButton>) {
        val arr = JSONArray()
        for (b in list) arr.put(JSONObject().put("label", b.label).put("key", b.key))
        store.mintButtons = arr.toString()
    }
}

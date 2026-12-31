package com.ace.nova

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.core.app.NotificationCompat
import java.util.Locale

class TtsManager(private val ctx: Context, private val store: Store) {
    private var tts: TextToSpeech? = null
    var ready = false
        private set

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) applyConfig()
        }
    }

    fun applyConfig() {
        val t = tts ?: return
        try {
            t.setPitch(store.pitch)
            t.setSpeechRate(store.rate)
            val name = store.voiceName
            val list = t.voices?.toList() ?: emptyList()
            if (name.isNotBlank()) {
                list.firstOrNull { it.name == name }?.let { t.voice = it }
            } else {
                list.filter { it.locale.language == "en" }.maxByOrNull { score(it) }?.let { t.voice = it }
                t.setPitch(store.pitch); t.setSpeechRate(store.rate)
            }
        } catch (e: Exception) { }
    }

    private fun score(v: Voice): Int {
        var s = 0
        if (v.locale.country == "US" || v.locale.country == "GB") s += 5
        if (v.quality >= Voice.QUALITY_HIGH) s += 3
        val n = v.name.lowercase()
        if (n.contains("gb") || n.contains("us")) s += 1
        if (n.contains("local")) s += 2
        return s
    }

    fun voices(): List<Voice> = try { tts?.voices?.filter { it.locale.language == "en" }?.sortedBy { it.name } ?: emptyList() } catch (e: Exception) { emptyList() }

    fun setVoice(v: Voice) {
        try { tts?.voice = v; store.voiceName = v.name; applyConfig() } catch (e: Exception) { }
    }

    fun speak(text: String) {
        if (!ready) return
        try {
            tts?.setPitch(store.pitch); tts?.setSpeechRate(store.rate)
            tts?.speak(clean(text), TextToSpeech.QUEUE_FLUSH, null, "nova")
        } catch (e: Exception) { }
    }

    fun preview(sample: String) = speak(sample)
    fun stop() { try { tts?.stop() } catch (e: Exception) { } }
    fun shutdown() { try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { } }
    private fun clean(s: String): String {
        var t = s.replace(Regex("```[\\s\\S]*?```"), " code block ")
        t = t.replace(Regex("https?://\\S+"), " a link ")
        return t.take(1200)
    }
}

class VoiceInput(private val ctx: Context) {
    interface Callbacks {
        fun onPartial(t: String)
        fun onResult(t: String)
        fun onError(msg: String)
        fun onEnd()
    }
    private var rec: SpeechRecognizer? = null
    private var cb: Callbacks? = null

    fun available(): Boolean = try { SpeechRecognizer.isRecognitionAvailable(ctx) } catch (e: Exception) { false }

    fun start(callbacks: Callbacks) {
        cb = callbacks
        if (!available()) { callbacks.onError("no speech recognition service on this phone"); return }
        stop()
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            rec = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { }
                override fun onBeginningOfSpeech() { }
                override fun onRmsChanged(rmsdB: Float) { }
                override fun onBufferReceived(buffer: ByteArray?) { }
                override fun onEndOfSpeech() { }
                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "didn't catch that"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no speech heard"
                        SpeechRecognizer.ERROR_AUDIO -> "microphone error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "microphone permission is needed"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "recognizer needs network"
                        else -> "speech error ($error)"
                    }
                    cb?.onEnd(); cb?.onError(msg)
                }
                override fun onResults(results: Bundle?) {
                    val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                    cb?.onEnd()
                    if (t.isNotBlank()) cb?.onResult(t)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    cb?.onPartial(t)
                }
                override fun onEvent(eventType: Int, params: Bundle?) { }
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                try { putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) } catch (e: Exception) { }
            }
            r.startListening(i)
        } catch (e: Exception) { callbacks.onError("couldn't start listening") }
    }

    fun stop() {
        try { rec?.stopListening(); rec?.destroy() } catch (e: Exception) { }
        rec = null
    }
}

class WakeService : Service() {
    private lateinit var rec: SpeechRecognizer
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var recReady = false

    private val restart = Runnable { if (active && !paused) startListening() }

    override fun onCreate() {
        super.onCreate()
        Notify.ensureChannels(this)
        val n = NotificationCompat.Builder(this, Notify.CH_WAKE)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle(if (IS_NOVEX) "Novex is listening" else "Nova is listening")
            .setContentText("say \"" + wakeWords().first() + "\" to wake it up")
            .setOngoing(true)
            .build()
        startForeground(9911, n)
        running = true
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Notify.show(this, 9912, Notify.CH_PROACTIVE, "Wake word unavailable", "no speech recognition service on this phone")
            stopSelf()
            return
        }
        rec = SpeechRecognizer.createSpeechRecognizer(this)
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { recReady = true }
            override fun onBeginningOfSpeech() { }
            override fun onRmsChanged(rmsdB: Float) { }
            override fun onBufferReceived(buffer: ByteArray?) { }
            override fun onEndOfSpeech() { }
            override fun onError(error: Int) { scheduleRestart() }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList()
                if (checkWake(t)) return
                scheduleRestart()
            }
            override fun onPartialResults(partial: Bundle?) {
                val t = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
                checkWake(t)
            }
            override fun onEvent(eventType: Int, params: Bundle?) { }
        })
        active = true
        handler.postDelayed(restart, 400)
    }

    private fun checkWake(texts: List<String>): Boolean {
        for (raw in texts) {
            val t = raw.lowercase()
            for (w in wakeWords()) {
                if (t.contains(w)) {
                    active = false
                    try { rec.cancel() } catch (e: Exception) { }
                    val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    i.putExtra("wake", true)
                    val idx = t.indexOf(w) + w.length
                    val rest = raw.substring(Math.min(idx, raw.length)).trim().trimStart(',', '.', ':', ' ')
                    if (rest.length > 2) i.putExtra("wake_text", rest)
                    startActivity(i)
                    handler.postDelayed({ if (active) startListening() }, 2500)
                    return true
                }
            }
        }
        return false
    }

    private fun scheduleRestart() {
        handler.removeCallbacks(restart)
        if (active) handler.postDelayed(restart, 1200)
    }

    private fun startListening() {
        if (!active || paused) return
        try {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                try { putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) } catch (e: Exception) { }
            }
            rec.startListening(i)
        } catch (e: Exception) { scheduleRestart() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        active = false; running = false
        handler.removeCallbacksAndMessages(null)
        try { rec.destroy() } catch (e: Exception) { }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile var paused = false
        @Volatile var running = false
        fun start(ctx: Context) {
            val i = Intent(ctx, WakeService::class.java)
            try { ctx.startForegroundService(i) } catch (e: Exception) { ctx.startService(i) }
        }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, WakeService::class.java)) } catch (e: Exception) { } }
    }
}

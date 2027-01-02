package com.ace.nova

// New settings and context buffers kept in the same prefs (and mirrored state.json).
var Store.screenWatch: Boolean
    get() = prefs.getBoolean("screen_watch", false)
    set(v) { prefs.edit().putBoolean("screen_watch", v).apply(); mirror() }
var Store.screenWatchPaused: Boolean
    get() = prefs.getBoolean("screen_watch_paused", false)
    set(v) { prefs.edit().putBoolean("screen_watch_paused", v).apply(); mirror() }
var Store.backgroundWork: Boolean
    get() = prefs.getBoolean("background_work", false)
    set(v) { prefs.edit().putBoolean("background_work", v).apply(); mirror() }
var Store.screenContext: String
    get() = prefs.getString("screen_context", "[]") ?: "[]"
    set(v) { prefs.edit().putString("screen_context", v).apply(); mirror() }
var Store.smsContext: String
    get() = prefs.getString("sms_context", "[]") ?: "[]"
    set(v) { prefs.edit().putString("sms_context", v).apply(); mirror() }
var Store.waNotifications: String
    get() = prefs.getString("wa_notifications", "[]") ?: "[]"
    set(v) { prefs.edit().putString("wa_notifications", v).apply(); mirror() }
var Store.waExport: String
    get() = prefs.getString("wa_export", "[]") ?: "[]"
    set(v) { prefs.edit().putString("wa_export", v).apply(); mirror() }
var Store.taskQueue: String
    get() = prefs.getString("task_queue", "[]") ?: "[]"
    set(v) { prefs.edit().putString("task_queue", v).apply(); mirror() }
var Store.mintVncUrl: String
    get() = prefs.getString("mint_vnc_url", "") ?: ""
    set(v) { prefs.edit().putString("mint_vnc_url", v).apply(); mirror() }
var Store.mintKeysUrl: String
    get() = prefs.getString("mint_keys_url", "") ?: ""
    set(v) { prefs.edit().putString("mint_keys_url", v).apply(); mirror() }
var Store.mintKeyToken: String
    get() = prefs.getString("mint_key_token", "") ?: ""
    set(v) { prefs.edit().putString("mint_key_token", v).apply(); mirror() }
var Store.mintButtons: String
    get() = prefs.getString("mint_buttons", "") ?: ""
    set(v) { prefs.edit().putString("mint_buttons", v).apply(); mirror() }
var Store.mintDesktopRun: String
    get() = prefs.getString("mint_desktop_run", "") ?: ""
    set(v) { prefs.edit().putString("mint_desktop_run", v).apply(); mirror() }

import sys
p = "app/src/main/java/com/ace/nova/AppScreens.kt"
s = open(p, encoding="utf-8").read()

def rep(old, new, count=1):
    global s
    n = s.count(old)
    if n != count:
        print("FAILED patch: expected", count, "got", n, "for:", old[:100])
        sys.exit(1)
    s = s.replace(old, new)

old = "        ProactiveWorker.schedule(this)\n        handleIntent(intent)"
new = "        ProactiveWorker.schedule(this)\n        BackgroundSyncWorker.schedule(this)\n        if (store.backgroundWork) BackgroundWork.start(this)\n        handleIntent(intent)"
rep(old, new)

old = '                    "screencontrol" -> ScreenControlScreen(store, t, { scr = "settings" })\n'
new = old + '                    "messages" -> MessagesScreen(store, t) { scr = "settings" }\n                    "tasks" -> TaskRunnerScreen(store, t) { scr = "settings" }\n                    "mintdesktop" -> MintDesktopScreen(store, t) { scr = "settings" }\n'
rep(old, new)

old = '                Text("code", color = if (coding) Color(t.accent) else Color(t.text).copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.clickable { coding = !coding; store.coding = coding }.padding(5.dp))\n'
new = '                if (store.screenWatch) Text(if (store.screenWatchPaused) "paused" else "watch", color = if (store.screenWatchPaused) Color(t.text).copy(alpha = 0.55f) else Color(t.accent2), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 3.dp))\n' + old
rep(old, new)

old = '                if (sessionId.isNotBlank()) body.put("session_id", sessionId)\n                if (IS_NOVEX && attach.isNotEmpty()) {'
new = '                if (sessionId.isNotBlank()) body.put("session_id", sessionId)\n                try {\n                    if (store.screenWatch && !store.screenWatchPaused) {\n                        val sc = ScreenWatch.digest(store)\n                        if (sc.isNotBlank()) body.put("screen_context", sc)\n                    }\n                    val smc = MessageCenter.smsDigest(store)\n                    if (smc.isNotBlank()) body.put("sms_context", smc)\n                    val wac = MessageCenter.whatsappDigest(store)\n                    if (wac.isNotBlank()) body.put("whatsapp_context", wac)\n                } catch (e: Exception) { }\n                if (IS_NOVEX && attach.isNotEmpty()) {'
rep(old, new)

old = '    var status by remember { mutableStateOf("") }\n    val scope = rememberCoroutineScope()\n    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->'
new = '    var status by remember { mutableStateOf("") }\n    var watch by remember { mutableStateOf(store.screenWatch) }\n    var watchPaused by remember { mutableStateOf(store.screenWatchPaused) }\n    var bgWork by remember { mutableStateOf(store.backgroundWork) }\n    val scope = rememberCoroutineScope()\n    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->'
rep(old, new)

old = '        Row2("Screen control panel") { onNavigate("screencontrol") }\n'
new = old + '        Row2("Messages context (full SMS + WhatsApp)") { onNavigate("messages") }\n        Row2("Device task runner (multi-step tasks)") { onNavigate("tasks") }\n        Row2("Mint desktop (VNC viewer + key buttons)") { onNavigate("mintdesktop") }\n'
rep(old, new)

old = '''        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("Speak replies aloud", color = Color(t.text), modifier = Modifier.weight(1f))
            Switch(checked = speak, onCheckedChange = { speak = it; store.autoSpeak = it })
        }
'''
new = old + '''        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Screen watch", color = Color(t.text))
                Text(if (!ScreenControl.enabled(ctx)) "needs the accessibility service on" else if (watchPaused) "paused" else if (watch) "on - reads real screen changes, skips password fields" else "off", color = Color(t.accent2), fontSize = 10.sp)
            }
            Switch(checked = watch, onCheckedChange = { on ->
                watch = on
                store.screenWatch = on
                if (!on) { watchPaused = false; store.screenWatchPaused = false }
                ScreenWatch.updateIndicator(ctx, store)
                if (on && !ScreenControl.enabled(ctx)) status = "turn on the accessibility service for screen watch"
            })
        }
        if (watch) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("Pause screen watch", color = Color(t.text), fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(checked = watchPaused, onCheckedChange = { p -> watchPaused = p; store.screenWatchPaused = p; ScreenWatch.updateIndicator(ctx, store) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Background work", color = Color(t.text))
                Text(if (bgWork) "on - screen watch, message sync and queued tasks keep going with the screen off or locked" else "off", color = Color(t.accent2), fontSize = 10.sp)
            }
            Switch(checked = bgWork, onCheckedChange = { on ->
                bgWork = on
                BackgroundWork.setEnabled(ctx, store, on)
                status = if (on) "background work on" else "background work off"
            })
        }
'''
rep(old, new)

rep('"Novex 1.3 ("', '"Novex 1.5 ("')
rep('"Nova 1.3 ("', '"Nova 1.5 ("')

open(p, "w", encoding="utf-8").write(s)
print("AppScreens.kt patched")

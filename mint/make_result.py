import json, os, sys

mode = sys.argv[1]
rid = os.environ.get("RUN_ID", "")
if mode == "command":
    code = int(open("/tmp/cmd_code.txt").read().strip() or "1")
    out = open("/tmp/cmd_out.txt", errors="replace").read()[-12000:]
    res = {"id": rid, "command": os.environ.get("CMD", ""), "exit": code, "output": out}
elif mode == "desktop_started":
    res = {"id": rid, "command": "desktop", "exit": 0, "output": "desktop started",
           "vnc_url": os.environ.get("VNC_URL", ""), "keys_url": os.environ.get("KEYS_URL", ""),
           "key_token": os.environ.get("KEY_TOKEN", "")}
elif mode == "desktop_failed":
    log = open("/tmp/desktop.log", errors="replace").read()[-4000:] if os.path.exists("/tmp/desktop.log") else "no log"
    res = {"id": rid, "command": "desktop", "exit": 1, "output": log}
elif mode == "desktop_ended":
    res = {"id": rid, "command": "desktop", "exit": 0, "output": "desktop session ended, saving state"}
else:
    res = {"id": rid, "output": "unknown mode"}
print(json.dumps(res))

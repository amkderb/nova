import json, os, subprocess, urllib.request

token = os.environ["GH_TOKEN"]
repo = os.environ["REPO"]
for pat in ["cloudflar[d]", "websockif[y]", "x11vn[c]", "Xvf[b]", "brave-browse[r]", "key_serve[r].py"]:
    subprocess.run(["pkill", "-f", pat], check=False)
subprocess.run(["sleep", "1"])
subprocess.run(["bash", "-c", "cd / && tar --ignore-failed-read --warning=no-file-changed --exclude='root/.cache' --exclude='root/.gradle/caches' --exclude='root/.gradle/daemon' --exclude='root/.config/BraveSoftware/Brave-Browser/*/Cache' --exclude='root/.mint/tmp' -czf /tmp/home.tar.gz root"], check=False)
if not os.path.exists("/tmp/home.tar.gz"):
    subprocess.run(["bash", "-c", "tar --ignore-failed-read -czf /tmp/home.tar.gz -C / root"], check=False)
print(subprocess.run(["ls", "-lh", "/tmp/home.tar.gz"], capture_output=True, text=True).stdout)
api = "https://api.github.com/repos/" + repo

def req(method, url, data=None, raw=None, ctype="application/json"):
    body = raw if raw is not None else (json.dumps(data).encode() if data is not None else None)
    r = urllib.request.Request(url, data=body, method=method, headers={"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json", "Content-Type": ctype})
    try:
        with urllib.request.urlopen(r, timeout=600) as resp:
            t = resp.read().decode()
            try:
                return resp.status, json.loads(t)
            except Exception:
                return resp.status, {"text": t}
    except Exception as e:
        return 0, {"error": str(e)}

st, rel = req("GET", api + "/releases/tags/mint-state")
if st != 200:
    st, rel = req("POST", api + "/releases", {"tag_name": "mint-state", "name": "Mint saved home state", "body": "Saved home folder for the persistent Mint machine (apps, browser profile, WhatsApp Web session, dev setup).", "prerelease": True})
for a in rel.get("assets", []):
    if a.get("name") == "home.tar.gz":
        req("DELETE", api + "/releases/assets/" + str(a["id"]))
upload = rel.get("upload_url", "").split("{")[0]
if upload and os.path.exists("/tmp/home.tar.gz"):
    data = open("/tmp/home.tar.gz", "rb").read()
    st, out = req("POST", upload + "?name=home.tar.gz", raw=data, ctype="application/gzip")
    print("uploaded state:", st)

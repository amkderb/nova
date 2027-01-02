import json, os, subprocess, urllib.request

token = os.environ["GH_TOKEN"]
repo = os.environ["REPO"]
url = "https://api.github.com/repos/" + repo + "/releases/tags/mint-state"
r = urllib.request.Request(url, headers={"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json"})
try:
    with urllib.request.urlopen(r, timeout=60) as resp:
        d = json.loads(resp.read().decode())
    asset = next((a for a in d.get("assets", []) if a.get("name") == "home.tar.gz"), None)
    if asset:
        print("loading saved Mint home state")
        r2 = urllib.request.Request(asset["url"], headers={"Authorization": "Bearer " + token, "Accept": "application/octet-stream"})
        with urllib.request.urlopen(r2, timeout=600) as resp2, open("/tmp/home.tar.gz", "wb") as f:
            while True:
                chunk = resp2.read(1024 * 1024)
                if not chunk:
                    break
                f.write(chunk)
        subprocess.run(["tar", "-xzf", "/tmp/home.tar.gz", "-C", "/"], check=False)
        os.remove("/tmp/home.tar.gz")
        print("state loaded")
    else:
        print("no saved state asset yet, first run")
except Exception as e:
    print("no saved state yet:", str(e)[:120])

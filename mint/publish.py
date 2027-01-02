import base64, json, os, sys, urllib.request

def req(method, url, data=None):
    r = urllib.request.Request(url, data=json.dumps(data).encode() if data is not None else None, method=method,
        headers={"Authorization": "Bearer " + os.environ["GH_TOKEN"], "Accept": "application/vnd.github+json", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(r, timeout=60) as resp:
            return resp.status, json.loads(resp.read().decode() or "{}")
    except Exception as e:
        return 0, {"error": str(e)}

def main():
    run_id = sys.argv[1]
    path = sys.argv[2]
    repo = os.environ["REPO"]
    api = "https://api.github.com/repos/" + repo
    res = json.load(open(path))
    st, ref = req("GET", api + "/git/ref/heads/mint-shell")
    if st != 200:
        st2, main = req("GET", api + "/git/ref/heads/main")
        req("POST", api + "/git/refs", {"ref": "refs/heads/mint-shell", "sha": main["object"]["sha"]})
    p = "runs/" + run_id + ".json"
    content = base64.b64encode(json.dumps(res).encode()).decode()
    st, cur = req("GET", api + "/contents/" + p + "?ref=mint-shell")
    body = {"message": "mint run " + run_id, "content": content, "branch": "mint-shell"}
    if st == 200 and "sha" in cur:
        body["sha"] = cur["sha"]
    req("PUT", api + "/contents/" + p, body)

main()

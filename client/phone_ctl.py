#!/usr/bin/env python3
"""IzmiliDive client — Muse drives Ahmed's phone through the relay.
Config: IZMILI_RELAY + IZMILI_TOKEN env vars, or ~/.config/izmilidive.json {"relay": "...", "token": "..."}
Usage: phone_ctl.py ping | shot [out.jpg] [--region l,t,r,b] [--if-changed]
       | tree | model | diff | waitchange [timeout_ms]
       | tap X Y [--confirm] | swipe X1 Y1 X2 Y2 [ms]
       | type "text" | open <package> | back | home | recents
v13: model/diff/waitchange read the live screen model (no screenshot);
shot --region crops, --if-changed returns "unchanged" instead of an image
when the region hash matches the last shot. tap/type replies include a
"change" diff from the screen model, so no verification screenshot is needed.
"""
import base64, json, os, sys, time, urllib.request

def config():
    relay, token = os.environ.get("IZMILI_RELAY"), os.environ.get("IZMILI_TOKEN")
    if not relay or not token:
        p = os.path.expanduser("~/.config/izmilidive.json")
        if os.path.exists(p):
            d = json.load(open(p)); relay = relay or d.get("relay"); token = token or d.get("token")
    if not relay or not token:
        sys.exit("missing IZMILI_RELAY / IZMILI_TOKEN (env or ~/.config/izmilidive.json)")
    return relay.rstrip("/"), token

def req(method, path, body=None):
    relay, token = config()
    import subprocess
    for attempt in range(5):
        cmd = ["curl", "-s", "-m", "30", "-X", method, "-H", f"x-izmili-token: {token}",
               "-H", "Content-Type: application/json"]
        if body is not None: cmd += ["-d", json.dumps(body)]
        cmd.append(relay + path)
        out = subprocess.run(cmd, capture_output=True, text=True)
        if out.returncode == 0 and out.stdout.strip():
            try: return json.loads(out.stdout)
            except Exception: pass
        time.sleep(0.3)
    sys.exit("relay unreachable after retries")

def run_daemon(type_, args=None, confirm=False, wait=120):
    """Fast path: persistent WebSocket via local daemon. Returns None to fall back."""
    import socket as _s
    try:
        with _s.create_connection(("127.0.0.1",17654),timeout=2) as sock:
            sock.settimeout(wait+10)
            sock.sendall((json.dumps({"type":type_,"args":args or {},"confirm":confirm,
                                       "timeout_ms":wait*1000})+"\n").encode())
            buf=b""
            while not buf.endswith(b"\n"):
                chunk=sock.recv(65536)
                if not chunk: break
                buf+=chunk
        res=json.loads(buf.decode())
    except Exception:
        return None
    if res.get("offline") or res.get("type")=="_offline":
        return None
    if not res.get("ok"):
        # a real phone-side error (not connectivity): surface it
        if res.get("error") and "hub not connected" not in res["error"] and "timeout" not in res["error"]:
            sys.exit(f"phone error: {res['error']}")
        return None
    return res.get("data") or {}


def run(type_, args=None, confirm=False, wait=120):
    fast = run_daemon(type_, args, confirm, wait)
    if fast is not None:
        return fast
    cmd = req("POST", "/cmd", {"type": type_, "args": args or {}, "confirm": confirm})
    cid = cmd["id"]; t0 = time.time()
    while time.time() - t0 < wait:
        time.sleep(0.3)
        res = req("GET", f"/result?id={cid}")
        if res.get("status") == "done":
            r = res.get("result") or {}
            if not r.get("ok"):
                sys.exit(f"phone error: {r.get('error')}")
            return r.get("data") or {}
        if res.get("status") in ("expired", "not_found"):
            sys.exit(f"command {res['status']} — is the phone service running?")
    sys.exit("timeout waiting for phone")

def main():
    a = sys.argv[1:]
    if not a: sys.exit(__doc__)
    cmd, confirm = a[0], "--confirm" in a
    a = [x for x in a if x != "--confirm"]
    if cmd == "ping": print(json.dumps(run("ping"), ensure_ascii=False))
    elif cmd == "shot":
        args = {}
        if "--region" in a:
            i=a.index("--region"); args["region"]=[int(x) for x in a[i+1].split(",")]; a=a[:i]+a[i+2:]
        if "--if-changed" in a:
            args["if_changed"]=True; a=[x for x in a if x!="--if-changed"]
        d = run("screenshot", args); out = a[1] if len(a) > 1 else "shot.jpg"
        if d.get("unchanged"):
            print(f"unchanged hash={d.get('hash')} region={d.get('region')} — no image sent")
        else:
            open(out, "wb").write(base64.b64decode(d["jpeg_base64"]))
            print(f"{out} {d['width']}x{d['height']} (screen {d['screen_width']}x{d['screen_height']}) hash={d.get('hash')}")
    elif cmd == "tree": print(json.dumps(run("tree")["tree"], ensure_ascii=False, indent=1))
    elif cmd == "model": print(json.dumps(run("model"), ensure_ascii=False, indent=1))
    elif cmd == "diff": print(json.dumps(run("diff"), ensure_ascii=False, indent=1))
    elif cmd == "waitchange":
        print(json.dumps(run("wait_change", {"timeout_ms": int(a[1]) if len(a)>1 else 15000},
                             wait=(int(a[1])//1000+30) if len(a)>1 else 60), ensure_ascii=False, indent=1))
    elif cmd == "tap": print(run("tap", {"x": int(a[1]), "y": int(a[2])}, confirm))
    elif cmd == "swipe":
        print(run("swipe", {"x1": int(a[1]), "y1": int(a[2]), "x2": int(a[3]), "y2": int(a[4]),
                            "ms": int(a[5]) if len(a) > 5 else 300}))
    elif cmd == "type": print(run("type", {"text": a[1]}))
    elif cmd == "selectall": print(run("select_all"))
    elif cmd == "open": print(run("open", {"package": a[1]}))
    elif cmd in ("back", "home", "recents"): print(run(cmd))
    elif cmd == "taptext": print(run("tap_text", {"text": a[1]}, confirm))
    elif cmd == "waittext": print(run("wait_text", {"text": a[1], "timeout_ms": int(a[2]) if len(a)>2 else 15000}))
    elif cmd == "batch":
        # batch '<json list of steps>' [--shot out.jpg]
        shot_out = None
        if "--shot" in a:
            i=a.index("--shot"); shot_out=a[i+1]; a=a[:i]+a[i+2:]
        steps=json.loads(a[1])
        d=run("batch", {"steps": steps, "shot": bool(shot_out)}, wait=180)
        shot=d.pop("shot", None)
        print(json.dumps(d, ensure_ascii=False))
        if shot and shot_out:
            open(shot_out,"wb").write(base64.b64decode(shot["jpeg_base64"]))
            print(f"{shot_out} {shot['width']}x{shot['height']} (screen {shot['screen_width']}x{shot['screen_height']})")
    else: sys.exit(f"unknown command {cmd}")

if __name__ == "__main__":
    main()

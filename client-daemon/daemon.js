// IzmiliDive Muse-side daemon: holds a persistent WebSocket to the hub
// (through the VM egress proxy) and serves phone_ctl over localhost TCP.
// Config: ~/.config/izmilidive.json {hub: "wss://.../ws", token: "..."}
const fs = require("fs");
const os = require("os");
const net = require("net");
const WebSocket = require("ws");
const { HttpsProxyAgent } = require("https-proxy-agent");

const cfg = JSON.parse(fs.readFileSync(os.homedir() + "/.config/izmilidive.json", "utf8"));
const HUB = cfg.hub;
const TOKEN = cfg.token;
const PORT = 17654;
if (!HUB || !TOKEN) { console.error("missing hub/token in config"); process.exit(1); }

let ws = null;
let wsOpen = false;
let phoneOnline = false;
const pending = new Map(); // id -> {resolve, timer}
let seq = 0;

function connect() {
  const proxy = process.env.https_proxy || process.env.HTTPS_PROXY;
  const agent = proxy ? new HttpsProxyAgent(proxy) : undefined;
  ws = new WebSocket(HUB + "?role=muse", {
    agent,
    headers: { "x-izmili-token": TOKEN },
    handshakeTimeout: 20000,
  });
  ws.on("open", () => {
    wsOpen = true;
    console.log(new Date().toISOString(), "hub connected");
    ws.send(JSON.stringify({ type: "_who" }));
  });
  ws.on("message", (data) => {
    const text = data.toString();
    if (text === "pong") return;
    let msg;
    try { msg = JSON.parse(text); } catch (e) { return; }
    if (msg.type === "_hello") {
      phoneOnline = !!(msg.peers && msg.peers.phone);
      console.log("hello, phone online:", phoneOnline);
      return;
    }
    if (msg.type === "_peer" && msg.role === "phone") {
      phoneOnline = !!msg.online;
      console.log("phone online:", phoneOnline);
      return;
    }
    if (msg.id && pending.has(msg.id)) {
      const p = pending.get(msg.id);
      pending.delete(msg.id);
      clearTimeout(p.timer);
      p.resolve(msg);
    }
  });
  ws.on("close", () => {
    wsOpen = false; phoneOnline = false;
    console.log(new Date().toISOString(), "hub closed, reconnecting in 3s");
    setTimeout(connect, 3000);
  });
  ws.on("error", (e) => {
    console.log("hub error:", e.message);
    try { ws.close(); } catch (_) {}
  });
}

// heartbeat
setInterval(() => { if (wsOpen && ws) { try { ws.send("ping"); } catch (e) {} } }, 25000);

function sendCommand(cmd, timeoutMs) {
  return new Promise((resolve) => {
    if (!wsOpen) return resolve({ ok: false, error: "hub not connected", offline: true });
    const id = "c" + Date.now() + "-" + (++seq);
    const timer = setTimeout(() => {
      pending.delete(id);
      resolve({ ok: false, error: "timeout waiting for phone", offline: !phoneOnline });
    }, timeoutMs || 120000);
    pending.set(id, { resolve, timer });
    ws.send(JSON.stringify({ id, type: cmd.type, args: cmd.args || {}, confirm: !!cmd.confirm }));
  });
}

const server = net.createServer((sock) => {
  let buf = "";
  sock.on("data", async (chunk) => {
    buf += chunk.toString();
    let idx;
    while ((idx = buf.indexOf("\n")) >= 0) {
      const line = buf.slice(0, idx); buf = buf.slice(idx + 1);
      if (!line.trim()) continue;
      let req;
      try { req = JSON.parse(line); } catch (e) {
        sock.write(JSON.stringify({ ok: false, error: "bad json" }) + "\n"); continue;
      }
      if (req.type === "_status") {
        sock.write(JSON.stringify({ ok: true, hub: wsOpen, phone: phoneOnline }) + "\n");
        continue;
      }
      const res = await sendCommand(req, req.timeout_ms);
      sock.write(JSON.stringify(res) + "\n");
    }
  });
  sock.on("error", () => {});
});
server.listen(PORT, "127.0.0.1", () => console.log("daemon listening on 127.0.0.1:" + PORT));
connect();

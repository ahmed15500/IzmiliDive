// IzmiliDive hub — Cloudflare Worker + Durable Object.
// Phone and Muse both hold a persistent WebSocket here; messages are
// forwarded instantly between the two roles. Auth: shared secret header.
// ChatGPT bridge: POST /api/command with a separate, limited CHAT_TOKEN
// forwards one command to the phone and waits for its result. Commands
// carrying confirm=true (send/pay/delete) are refused for chat.
const CHAT_TYPES = new Set(["ping","shot","screenshot","tree","tap","swipe",
  "type","open","back","home","recents","tap_text","wait_text","wait","batch"]);
const CORS = { "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type" };
const json = (obj, status = 200) => new Response(JSON.stringify(obj),
  { status, headers: { "Content-Type": "application/json", ...CORS } });

function hasConfirm(v) {
  if (!v || typeof v !== "object") return false;
  if (v.confirm === true) return true;
  return Object.values(v).some(hasConfirm);
}

export class Hub {
  constructor(state, env) { this.state = state; this.env = env; this.pending = new Map(); }

  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/command") return this.command(request);
    const role = url.searchParams.get("role");
    if (role !== "phone" && role !== "muse")
      return new Response("role required", { status: 400 });
    if (request.headers.get("Upgrade") !== "websocket")
      return new Response("websocket required", { status: 426 });
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.state.acceptWebSocket(server, [role]);
    const peers = this.peers();
    setTimeout(() => { try { server.send(JSON.stringify({ type: "_hello", role, peers })); } catch(e){} }, 50);
    setTimeout(() => this.broadcast({ type: "_peer", role, online: true }, role), 60);
    return new Response(null, { status: 101, webSocket: client });
  }

  async command(request) {
    const { type, args } = await request.json();
    const phones = this.state.getWebSockets("phone");
    if (!phones.length) return json({ ok: false, error: "phone offline" }, 503);
    const id = "chat-" + crypto.randomUUID();
    const result = new Promise((resolve) => {
      const timer = setTimeout(() => { this.pending.delete(id); resolve(null); }, 25000);
      this.pending.set(id, (msg) => { clearTimeout(timer); resolve(msg); });
    });
    const payload = JSON.stringify({ id, type, args: args || {}, confirm: false });
    let sent = 0;
    for (const ws of phones) { try { ws.send(payload); sent++; } catch (e) {} }
    if (!sent) { this.pending.delete(id); return json({ ok: false, error: "phone offline" }, 503); }
    const msg = await result;
    if (!msg) return json({ ok: false, error: "timeout waiting for phone (25s)" }, 504);
    return json(msg);
  }

  peers() {
    const out = {};
    for (const ws of this.state.getWebSockets()) {
      const tags = this.state.getTags(ws);
      if (tags.length) out[tags[0]] = (out[tags[0]] || 0) + 1;
    }
    return out;
  }

  broadcast(obj, exceptRole) {
    const msg = JSON.stringify(obj);
    for (const ws of this.state.getWebSockets()) {
      const tags = this.state.getTags(ws);
      if (tags[0] === exceptRole) continue;
      try { ws.send(msg); } catch (e) {}
    }
  }

  async webSocketMessage(ws, message) {
    if (message === "ping") { try { ws.send("pong"); } catch (e) {} return; }
    // Chat bridge results: resolve the waiting HTTP request, don't forward.
    try {
      const parsed = JSON.parse(message);
      if (parsed && typeof parsed.id === "string" && this.pending.has(parsed.id)) {
        const resolve = this.pending.get(parsed.id);
        this.pending.delete(parsed.id);
        resolve(parsed);
        return;
      }
    } catch (e) {}
    const tags = this.state.getTags(ws);
    const from = tags[0];
    const to = from === "phone" ? "muse" : "phone";
    let delivered = 0;
    for (const peer of this.state.getWebSockets(to)) {
      try { peer.send(message); delivered++; } catch (e) {}
    }
    if (delivered === 0) {
      try {
        const parsed = JSON.parse(message);
        if (parsed && parsed.id)
          ws.send(JSON.stringify({ type: "_offline", id: parsed.id, role: to }));
      } catch (e) {}
    }
  }

  async webSocketClose(ws) {
    const tags = this.state.getTags(ws);
    if (tags.length) this.broadcast({ type: "_peer", role: tags[0], online: false }, tags[0]);
  }
  async webSocketError(ws) { return this.webSocketClose(ws); }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: CORS });
    if (url.pathname === "/health" || url.pathname === "/api/health")
      return json({ ok: true, service: "izmilidive-hub" });
    if (url.pathname === "/api/command") {
      if (request.method !== "POST") return json({ ok: false, error: "POST required" }, 405);
      const auth = request.headers.get("Authorization") || "";
      if (!env.CHAT_TOKEN || auth !== "Bearer " + env.CHAT_TOKEN)
        return json({ ok: false, error: "unauthorized" }, 401);
      let body;
      try { body = await request.json(); } catch (e) {
        return json({ ok: false, error: "invalid JSON body" }, 400);
      }
      if (!body || !CHAT_TYPES.has(body.type))
        return json({ ok: false, error: "command type not allowed for chat" }, 403);
      if (hasConfirm(body))
        return json({ ok: false, error: "confirm=true is not allowed for chat (send/pay/delete need Ahmed)" }, 403);
      const type = body.type === "shot" ? "screenshot" : body.type;
      const id = env.HUB.idFromName("main");
      return env.HUB.get(id).fetch(new Request("https://hub/command", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ type, args: body.args || {} }),
      }));
    }
    if (url.pathname !== "/ws") return new Response("not found", { status: 404 });
    const token = request.headers.get("x-izmili-token") || url.searchParams.get("token");
    if (!env.IZMILI_TOKEN || token !== env.IZMILI_TOKEN)
      return new Response("unauthorized", { status: 401 });
    const id = env.HUB.idFromName("main");
    return env.HUB.get(id).fetch(request);
  },
};

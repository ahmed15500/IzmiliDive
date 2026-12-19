// IzmiliDive hub — Cloudflare Worker + Durable Object.
// Phone and Muse both hold a persistent WebSocket here; messages are
// forwarded instantly between the two roles. Auth: shared secret header.
export class Hub {
  constructor(state, env) { this.state = state; this.env = env; }

  async fetch(request) {
    const url = new URL(request.url);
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
    const tags = this.state.getTags(ws);
    const from = tags[0];
    const to = from === "phone" ? "muse" : "phone";
    let delivered = 0;
    for (const peer of this.state.getWebSockets(to)) {
      try { peer.send(message); delivered++; } catch (e) {}
    }
    if (delivered === 0) {
      // tell sender the other side is offline so it can fall back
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
    if (url.pathname === "/health")
      return new Response(JSON.stringify({ ok: true, service: "izmilidive-hub" }),
        { headers: { "Content-Type": "application/json" } });
    if (url.pathname !== "/ws") return new Response("not found", { status: 404 });
    const token = request.headers.get("x-izmili-token") || url.searchParams.get("token");
    if (!env.IZMILI_TOKEN || token !== env.IZMILI_TOKEN)
      return new Response("unauthorized", { status: 401 });
    const id = env.HUB.idFromName("main");
    return env.HUB.get(id).fetch(request);
  },
};

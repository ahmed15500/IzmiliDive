// IzmiliDive hub — Cloudflare Worker + Durable Object.
// Phone and Muse both hold a persistent WebSocket here; messages are
// forwarded instantly between the two roles. Auth: shared secret header.
// ChatGPT bridge: POST /api/command with a separate, limited CHAT_TOKEN
// forwards one command to the phone and waits for its result. Commands
// carrying confirm=true (send/pay/delete) are refused for chat.
// MCP: POST /mcp (Streamable HTTP) with OAuth 2.1 (see below) exposes the
// same phone_command tool to ChatGPT as a custom MCP server.
const CHAT_TYPES = new Set(["ping","shot","screenshot","shot_if_changed","tree",
  "model","diff","wait_change","tap","swipe",
  "type","open","back","home","recents","tap_text","wait_text","wait","batch"]);
const CORS = { "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type, Mcp-Session-Id, MCP-Protocol-Version",
  "Access-Control-Expose-Headers": "Mcp-Session-Id, WWW-Authenticate" };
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

// ---- MCP (Streamable HTTP) + OAuth 2.1 for ChatGPT custom MCP server ----
// ChatGPT's plugin UI accepts OAuth or no auth only, so /mcp is protected
// by a tiny OAuth server on this Worker: Ahmed authorizes by typing the
// chat secret once; access tokens are HMAC-signed with a key derived from
// CHAT_TOKEN (stateless, 30-day expiry, refresh supported).
const b64url = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)))
  .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64urlStr = (str) => b64url(new TextEncoder().encode(str));
function b64urlDecode(str) {
  str = str.replace(/-/g, "+").replace(/_/g, "/");
  while (str.length % 4) str += "=";
  return Uint8Array.from(atob(str), (c) => c.charCodeAt(0));
}
async function hmacKey(env) {
  const digest = await crypto.subtle.digest("SHA-256",
    new TextEncoder().encode("izmili-oauth:" + env.CHAT_TOKEN));
  return crypto.subtle.importKey("raw", digest,
    { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
}
async function signToken(env, payload) {
  const body = b64urlStr(JSON.stringify(payload));
  const sig = await crypto.subtle.sign("HMAC", await hmacKey(env),
    new TextEncoder().encode(body));
  return body + "." + b64url(sig);
}
async function verifyToken(env, token, typ) {
  if (!token || !env.CHAT_TOKEN) return null;
  const [body, sig] = token.split(".");
  if (!body || !sig) return null;
  let ok = false;
  try {
    ok = await crypto.subtle.verify("HMAC", await hmacKey(env),
      b64urlDecode(sig), new TextEncoder().encode(body));
  } catch (e) { return null; }
  if (!ok) return null;
  let payload;
  try { payload = JSON.parse(new TextDecoder().decode(b64urlDecode(body))); }
  catch (e) { return null; }
  if (payload.typ !== typ || !payload.exp || payload.exp < Date.now() / 1000)
    return null;
  return payload;
}
const nowSec = () => Math.floor(Date.now() / 1000);

async function issueTokens(env, clientId, scope) {
  const access = await signToken(env,
    { typ: "access", cid: clientId, scope: scope || "", exp: nowSec() + 30 * 86400 });
  const refresh = await signToken(env,
    { typ: "refresh", cid: clientId, scope: scope || "", exp: nowSec() + 90 * 86400 });
  return { access_token: access, token_type: "Bearer", expires_in: 30 * 86400,
    refresh_token: refresh, scope: scope || "" };
}

function authorizePage(params, error) {
  const esc = (v) => String(v || "").replace(/&/g, "&amp;").replace(/"/g, "&quot;")
    .replace(/</g, "&lt;");
  const hidden = ["response_type", "client_id", "redirect_uri", "state", "scope",
    "code_challenge", "code_challenge_method"]
    .map((k) => `<input type="hidden" name="${k}" value="${esc(params.get(k))}">`).join("");
  const html = `<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>IzmiliDive — تفويض</title>
<style>body{font-family:sans-serif;background:#0a1038;color:#fff;display:flex;
justify-content:center;padding:40px 16px}.card{background:#1b2566;border-radius:16px;
padding:28px;max-width:420px;width:100%}h1{font-size:20px}p{color:#bcd}
input[type=password]{width:100%;padding:12px;border-radius:10px;border:1px solid #2dd4bf;
background:#0a1038;color:#fff;box-sizing:border-box;margin:12px 0}
button{width:100%;padding:12px;border:0;border-radius:10px;background:#2dd4bf;
color:#06231f;font-weight:bold;font-size:16px}.err{color:#fda4af}</style></head>
<body><div class="card"><h1>تفويض التحكم في التليفون</h1>
<p>ChatGPT بيطلب يتحكم في تليفونك عبر IzmiliDive (فتح تطبيقات، لمس، كتابة،
لقطات شاشة — من غير إرسال أو دفع أو حذف). دخّل سر الشات للتأكيد إنك أحمد.</p>
${error ? `<p class="err">${esc(error)}</p>` : ""}
<form method="POST" action="/authorize">${hidden}
<input type="password" name="secret" autocomplete="current-password"
 placeholder="سر الشات" required autofocus>
<button type="submit">تفويض</button></form></div></body></html>`;
  return new Response(html, { status: error ? 401 : 200,
    headers: { "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store" } });
}

async function handleAuthorize(request, env, url) {
  const params = request.method === "POST"
    ? new URLSearchParams(await request.text()) : url.searchParams;
  if (params.get("response_type") !== "code" || !params.get("redirect_uri") ||
      !params.get("code_challenge") ||
      (params.get("code_challenge_method") || "S256") !== "S256")
    return json({ error: "invalid_request",
      error_description: "response_type=code, redirect_uri and PKCE S256 required" }, 400);
  if (request.method === "GET") return authorizePage(params, null);
  if (!env.CHAT_TOKEN || params.get("secret") !== env.CHAT_TOKEN)
    return authorizePage(params, "السر غلط، جرّب تاني.");
  const code = await signToken(env, { typ: "code", cid: params.get("client_id") || "",
    ru: params.get("redirect_uri"), cc: params.get("code_challenge"),
    scope: params.get("scope") || "", exp: nowSec() + 300 });
  const target = new URL(params.get("redirect_uri"));
  target.searchParams.set("code", code);
  if (params.get("state")) target.searchParams.set("state", params.get("state"));
  return Response.redirect(target.toString(), 302);
}

async function handleToken(request, env) {
  const params = new URLSearchParams(await request.text());
  const grant = params.get("grant_type");
  if (grant === "authorization_code") {
    const payload = await verifyToken(env, params.get("code"), "code");
    if (!payload) return json({ error: "invalid_grant" }, 400);
    if (params.get("redirect_uri") && params.get("redirect_uri") !== payload.ru)
      return json({ error: "invalid_grant", error_description: "redirect_uri mismatch" }, 400);
    const verifier = params.get("code_verifier") || "";
    const digest = await crypto.subtle.digest("SHA-256",
      new TextEncoder().encode(verifier));
    if (b64url(digest) !== payload.cc)
      return json({ error: "invalid_grant", error_description: "PKCE verification failed" }, 400);
    return json(await issueTokens(env, payload.cid, payload.scope));
  }
  if (grant === "refresh_token") {
    const payload = await verifyToken(env, params.get("refresh_token"), "refresh");
    if (!payload) return json({ error: "invalid_grant" }, 400);
    return json(await issueTokens(env, payload.cid, payload.scope));
  }
  return json({ error: "unsupported_grant_type" }, 400);
}

const PHONE_TOOL = {
  name: "phone_command",
  description: "Run one command on Ahmed's Android phone through IzmiliDive and " +
    "return its result. Screen must be on and unlocked; the floating stop " +
    "button freezes everything. Send/pay/delete confirmations are not allowed: " +
    "type text but leave sending to Ahmed. Start with ping, take a shot before " +
    "tapping, and verify with a shot after important steps. Screenshot is " +
    "720px wide; multiply image coordinates by 1.5 for screen taps (1080x2400). " +
    "Known packages: WhatsApp com.whatsapp, Messenger com.facebook.orca, " +
    "Facebook com.facebook.katana, Brave com.brave.browser, " +
    "Word com.microsoft.office.word, eFootball jp.konami.pesam.",
  inputSchema: {
    type: "object",
    properties: {
      type: { type: "string",
        enum: ["ping", "shot", "shot_if_changed", "tree", "model", "diff",
          "wait_change", "tap", "swipe", "type", "open", "back",
          "home", "recents", "tap_text", "wait_text", "wait", "batch"],
        description: "ping=check phone responds. shot=screenshot image. " +
          "tree=accessibility UI tree with element bounds. model=live screen " +
          "model (prefer over shot). diff=what changed since last model/diff. " +
          "wait_change args {timeout_ms} waits for a real screen change. " +
          "shot args {region:[l,t,r,b], if_changed:true} crops / skips image " +
          "when unchanged. tap/type replies include a change diff. " +
          "tap args {x,y} real " +
          "screen pixels. swipe args {x1,y1,x2,y2,ms}. type args {text}. " +
          "open args {package}. tap_text args {text}. " +
          "wait_text args {text,timeout_ms}. wait args {ms}. " +
          "batch args {steps:[{type,args}...], shot:true}." },
      args: { type: "object", additionalProperties: true,
        description: "Command arguments as described per type." },
    },
    required: ["type"],
  },
};

async function runPhoneCommand(env, body) {
  if (!body || !CHAT_TYPES.has(body.type))
    return { status: 403, result: { ok: false, error: "command type not allowed for chat" } };
  if (hasConfirm(body))
    return { status: 403, result: { ok: false,
      error: "confirm=true is not allowed for chat (send/pay/delete need Ahmed)" } };
  const type = body.type === "shot" ? "screenshot" : body.type;
  const id = env.HUB.idFromName("main");
  const resp = await env.HUB.get(id).fetch(new Request("https://hub/command", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ type, args: body.args || {} }),
  }));
  let result;
  try { result = await resp.json(); }
  catch (e) { result = { ok: false, error: "bad hub response" }; }
  return { status: resp.status, result };
}

async function handleMcp(request, env, url) {
  const auth = request.headers.get("Authorization") || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!(await verifyToken(env, token, "access"))) {
    return new Response(JSON.stringify({ jsonrpc: "2.0", id: null,
      error: { code: -32001, message: "unauthorized" } }), { status: 401,
      headers: { "Content-Type": "application/json", ...CORS,
        "WWW-Authenticate": `Bearer resource_metadata="${url.origin}/.well-known/oauth-protected-resource"` } });
  }
  if (request.method === "GET")
    return new Response(null, { status: 405, headers: CORS });
  let rpc;
  try { rpc = await request.json(); }
  catch (e) {
    return json({ jsonrpc: "2.0", id: null,
      error: { code: -32700, message: "parse error" } }, 400);
  }
  const handleOne = async (msg) => {
    const { id, method, params } = msg || {};
    const reply = (result) => ({ jsonrpc: "2.0", id, result });
    const fail = (code, message) => ({ jsonrpc: "2.0", id, error: { code, message } });
    if (typeof method === "string" && method.startsWith("notifications/")) return null;
    switch (method) {
      case "initialize":
        return reply({ protocolVersion: (params && params.protocolVersion) || "2025-03-26",
          capabilities: { tools: {} },
          serverInfo: { name: "IzmiliDive", version: "1.0.0" } });
      case "ping": return reply({});
      case "tools/list": return reply({ tools: [PHONE_TOOL] });
      case "tools/call": {
        if (!params || params.name !== "phone_command")
          return fail(-32602, "unknown tool");
        const { result } = await runPhoneCommand(env, params.arguments || {});
        const data = result && result.data;
        const img = data && (data.jpeg_base64 || data.base64 || data.image);
        if (result && result.ok && img) {
          const { jpeg_base64, base64, image, ...rest } = data;
          return reply({ content: [
            { type: "image", data: img, mimeType: "image/jpeg" },
            { type: "text", text: JSON.stringify({ ok: true, ...rest }) },
          ], isError: false });
        }
        return reply({ content: [{ type: "text", text: JSON.stringify(result) }],
          isError: !(result && result.ok) });
      }
      default: return fail(-32601, "method not found: " + method);
    }
  };
  if (Array.isArray(rpc)) {
    const out = [];
    for (const msg of rpc) { const r = await handleOne(msg); if (r) out.push(r); }
    if (!out.length) return new Response(null, { status: 202, headers: CORS });
    return json(out);
  }
  const out = await handleOne(rpc);
  if (!out) return new Response(null, { status: 202, headers: CORS });
  const headers = { "Content-Type": "application/json", ...CORS };
  if (rpc.method === "initialize") headers["Mcp-Session-Id"] = crypto.randomUUID();
  return new Response(JSON.stringify(out), { headers });
}


export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: CORS });
    if (url.pathname === "/health" || url.pathname === "/api/health")
      return json({ ok: true, service: "izmilidive-hub" });
    if (url.pathname === "/.well-known/oauth-authorization-server")
      return json({ issuer: url.origin,
        authorization_endpoint: url.origin + "/authorize",
        token_endpoint: url.origin + "/token",
        registration_endpoint: url.origin + "/register",
        response_types_supported: ["code"],
        grant_types_supported: ["authorization_code", "refresh_token"],
        code_challenge_methods_supported: ["S256"],
        token_endpoint_auth_methods_supported: ["none"] });
    if (url.pathname === "/.well-known/oauth-protected-resource")
      return json({ resource: url.origin + "/mcp",
        authorization_servers: [url.origin],
        bearer_methods_supported: ["header"] });
    if (url.pathname === "/register" && request.method === "POST") {
      let body = {};
      try { body = await request.json(); } catch (e) {}
      return json({ client_id: crypto.randomUUID(),
        client_id_issued_at: nowSec(),
        redirect_uris: body.redirect_uris || [],
        token_endpoint_auth_method: "none",
        grant_types: ["authorization_code", "refresh_token"],
        response_types: ["code"] }, 201);
    }
    if (url.pathname === "/authorize") return handleAuthorize(request, env, url);
    if (url.pathname === "/token" && request.method === "POST")
      return handleToken(request, env);
    if (url.pathname === "/mcp") return handleMcp(request, env, url);
    if (url.pathname === "/api/command") {
      if (request.method !== "POST") return json({ ok: false, error: "POST required" }, 405);
      const auth = request.headers.get("Authorization") || "";
      if (!env.CHAT_TOKEN || auth !== "Bearer " + env.CHAT_TOKEN)
        return json({ ok: false, error: "unauthorized" }, 401);
      let body;
      try { body = await request.json(); } catch (e) {
        return json({ ok: false, error: "invalid JSON body" }, 400);
      }
      const { status, result } = await runPhoneCommand(env, body);
      return json(result, status);
    }
    if (url.pathname !== "/ws") return new Response("not found", { status: 404 });
    const token = request.headers.get("x-izmili-token") || url.searchParams.get("token");
    if (!env.IZMILI_TOKEN || token !== env.IZMILI_TOKEN)
      return new Response("unauthorized", { status: 401 });
    const id = env.HUB.idFromName("main");
    return env.HUB.get(id).fetch(request);
  },
};

// IzmiliDive relay — Supabase Edge Function.
// Auth: shared secret in x-izmili-token header, compared to IZMILI_TOKEN secret.
// Routes: POST /cmd (Muse) | GET /poll (phone) | POST /result (phone) | GET /result?id= (Muse)
import { createClient } from "supabase";

const supabase = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
);
const TOKEN = Deno.env.get("IZMILI_TOKEN") ?? "";

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status, headers: { "Content-Type": "application/json" },
  });
}

Deno.serve(async (req) => {
  if (!TOKEN || req.headers.get("x-izmili-token") !== TOKEN) {
    return json({ error: "unauthorized" }, 401);
  }
  const url = new URL(req.url);
  const path = url.pathname.replace(/.*izmilidive-relay/, "") || "/";

  // expire stale pending commands (180s)
  await supabase.from("izmili_commands").update({ status: "expired" })
    .eq("status", "pending")
    .lt("created_at", new Date(Date.now() - 180_000).toISOString());

  if (req.method === "POST" && path === "/cmd") {
    const b = await req.json().catch(() => ({}));
    if (!b.type) return json({ error: "type required" }, 400);
    const { data, error } = await supabase.from("izmili_commands")
      .insert({ type: b.type, args: b.args ?? {}, confirm: !!b.confirm })
      .select("id").single();
    if (error) return json({ error: error.message }, 500);
    return json({ id: data.id });
  }
  if (req.method === "GET" && path === "/poll") {
    const { data } = await supabase.from("izmili_commands")
      .select("id,type,args,confirm").eq("status", "pending")
      .order("created_at", { ascending: true }).limit(1);
    if (!data || data.length === 0) return json({ command: null });
    const cmd = data[0];
    const { data: claimed } = await supabase.from("izmili_commands")
      .update({ status: "running" }).eq("id", cmd.id).eq("status", "pending").select("id");
    if (!claimed || claimed.length === 0) return json({ command: null });
    return json({ command: cmd });
  }
  if (req.method === "POST" && path === "/result") {
    const b = await req.json().catch(() => ({}));
    if (!b.id) return json({ error: "id required" }, 400);
    const { error } = await supabase.from("izmili_commands")
      .update({ status: "done", result: b, done_at: new Date().toISOString() })
      .eq("id", b.id);
    if (error) return json({ error: error.message }, 500);
    // keep last 50 done rows
    const { data: old } = await supabase.from("izmili_commands")
      .select("id").eq("status", "done").order("done_at", { ascending: false }).range(50, 500);
    if (old && old.length) {
      await supabase.from("izmili_commands").delete().in("id", old.map((r) => r.id));
    }
    return json({ ok: true });
  }
  if (req.method === "GET" && path === "/result") {
    const id = url.searchParams.get("id");
    if (!id) return json({ error: "id required" }, 400);
    const { data } = await supabase.from("izmili_commands")
      .select("status,result").eq("id", id).maybeSingle();
    if (!data) return json({ status: "not_found" });
    return json(data);
  }
  return json({ error: "not found", path }, 404);
});

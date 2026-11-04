// Sends the queued alerts that are due (the database holds them back for the 30 s viewer delay).
// Called every 30 s by pg_cron with the project's anon key. It only ever sends alerts that are already due,
// so it is safe to call repeatedly.
// Secret needed: FCM_SERVICE_ACCOUNT (the Firebase service-account JSON). SUPABASE_URL / SUPABASE_SERVICE_ROLE_KEY are built in.
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const sa = JSON.parse(Deno.env.get("FCM_SERVICE_ACCOUNT") ?? "{}");
const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);

const b64 = (data: ArrayBuffer | string) => {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : new Uint8Array(data);
  let s = ""; bytes.forEach((b) => (s += String.fromCharCode(b)));
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

let cached: { token: string; exp: number } | null = null;
async function accessToken(): Promise<string> {
  if (cached && cached.exp > Date.now() + 60_000) return cached.token;
  const now = Math.floor(Date.now() / 1000);
  const header = b64(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64(JSON.stringify({
    iss: sa.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600,
  }));
  const pem = (sa.private_key as string).replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const key = await crypto.subtle.importKey(
    "pkcs8", Uint8Array.from(atob(pem), (c) => c.charCodeAt(0)),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${header}.${claims}.${b64(sig)}`,
    }),
  });
  const j = await res.json();
  if (!j.access_token) throw new Error("Google auth failed: " + JSON.stringify(j));
  cached = { token: j.access_token, exp: Date.now() + (j.expires_in ?? 3600) * 1000 };
  return cached.token;
}

// Data-only message: the app builds the notification itself, so it looks the same in every app state.
async function send(token: string, a: { match_id: string; title: string; body: string }, bearer: string) {
  const res = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
    method: "POST",
    headers: { Authorization: `Bearer ${bearer}`, "Content-Type": "application/json" },
    body: JSON.stringify({
      message: {
        token, data: { matchId: a.match_id ?? "", title: a.title, body: a.body },
        android: { priority: "HIGH" },
      },
    }),
  });
  if (res.ok) return "ok";
  const text = await res.text();
  return /UNREGISTERED|NOT_FOUND|INVALID_ARGUMENT/.test(text) ? "dead" : "error";
}

Deno.serve(async () => {
  if (!sa.private_key) return new Response("FCM_SERVICE_ACCOUNT is not set", { status: 500 });
  const { data, error } = await db.rpc("claim_push", { p_limit: 20 });
  if (error) return new Response(error.message, { status: 500 });
  const alerts = (data ?? []) as { id: number; match_id: string; title: string; body: string; tokens: string[] }[];
  if (!alerts.length) return new Response("nothing due");

  const bearer = await accessToken();
  const dead = new Set<string>(); const done: number[] = []; let sent = 0, failed = 0;
  for (const a of alerts) {
    const results = await Promise.all(a.tokens.map((t) => send(t, a, bearer).then((r) => [t, r] as const)));
    for (const [t, r] of results) { if (r === "ok") sent++; else { failed++; if (r === "dead") dead.add(t); } }
    done.push(a.id);   // an alert is never retried: a late goal alert is worse than a missed one
  }
  await db.rpc("finish_push", { p_ids: done, p_dead_tokens: [...dead] });
  return new Response(JSON.stringify({ alerts: alerts.length, sent, failed, removed: dead.size }));
});

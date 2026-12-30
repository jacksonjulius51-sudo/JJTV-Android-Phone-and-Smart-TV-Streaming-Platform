export interface Env {
  DB: D1Database;
  ADMIN_BOOTSTRAP_SECRET?: string;
  ADMIN_API_TOKEN?: string;
  ALLOWED_ORIGIN?: string;
  FLUTTERWAVE_SECRET_KEY?: string;
  FLUTTERWAVE_WEBHOOK_HASH?: string;
}

type ChannelInput = {
  name: string; category: string; streamUrl: string;
  logoUrl?: string | null; language?: string | null; country?: string | null;
};

const SESSION_SECONDS = 12 * 60 * 60;
const PBKDF2_ITERATIONS = 210000;
const encoder = new TextEncoder();

const json = (data: unknown, status = 200, origin = "null") =>
  new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": origin,
      "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
      "access-control-allow-headers": "Content-Type,Authorization",
      "vary": "Origin",
    },
  });

function b64url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function fromB64url(value: string): Uint8Array {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((value.length + 3) % 4);
  return Uint8Array.from(atob(padded), c => c.charCodeAt(0));
}
async function sha256(value: string): Promise<string> {
  return b64url(new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(value))));
}
async function passwordHash(password: string, salt: Uint8Array): Promise<string> {
  const key = await crypto.subtle.importKey("raw", encoder.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: PBKDF2_ITERATIONS, hash: "SHA-256" }, key, 256
  );
  return b64url(new Uint8Array(bits));
}
function constantTimeEqual(a: string, b: string): boolean {
  const length = Math.max(a.length, b.length);
  let diff = a.length ^ b.length;
  for (let i = 0; i < length; i++) diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  return diff === 0;
}
function validHttpUrl(value: unknown, optional = false): value is string | null | undefined {
  if (optional && (value === undefined || value === null || value === "")) return true;
  if (typeof value !== "string" || value.length > 2048) return false;
  try { const u = new URL(value); return (u.protocol === "https:" || u.protocol === "http:") && !!u.hostname; }
  catch { return false; }
}
function cleanText(value: unknown, max = 120): value is string {
  return typeof value === "string" && value.trim().length > 0 && value.trim().length <= max;
}
async function audit(env: Env, action: string, channelId: number | null, details: unknown, adminId?: number) {
  await env.DB.prepare(
    "INSERT INTO admin_audit_log (action, channel_id, details, admin_user_id) VALUES (?, ?, ?, ?)"
  ).bind(action, channelId, JSON.stringify(details ?? {}), adminId ?? null).run();
}
type AdminIdentity = { id: number; email: string; role: string };
async function authenticatedAdmin(request: Request, env: Env): Promise<AdminIdentity | null> {
  const token = (request.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!token || token.length < 32 || token.length > 256) return null;
  const tokenHash = await sha256(token);
  const row = await env.DB.prepare(
    `SELECT u.id, u.email, u.role
     FROM admin_sessions s JOIN admin_users u ON u.id = s.admin_user_id
     WHERE s.token_hash = ? AND s.expires_at > ? AND u.is_active = 1 LIMIT 1`
  ).bind(tokenHash, Math.floor(Date.now() / 1000)).first<AdminIdentity>();
  return row ?? null;
}
function channelKey(value: string): string {
  return value.toLowerCase().replace(/[^a-z0-9]+/g, "");
}

function isTanzaniaChannel(name: string, country: string, source: string): boolean {
  const identity = (name + " " + country + " " + source).toLowerCase();
  return /\b(tz|tza|tanzania|united republic of tanzania)\b/.test(identity) ||
    /\b(tbc\s*[12]?|itv\s*tanzania|azam\s*tv|clouds\s*tv|wasafi\s*tv|star\s*tv\s*tanzania|mwananchi\s*tv|dodoma\s*tv)\b/.test(identity) ||
    /\/(countries|channels)\/tz\.m3u/i.test(source);
}

function parsePlaylist(text: string, sourceUrl: string) {
  const result: Array<Record<string, unknown>> = [];
  let meta = "";
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (line.startsWith("#EXTINF")) {
      meta = line;
      continue;
    }
    if (!line || line.startsWith("#") || !meta) continue;
    let stream: URL;
    try { stream = new URL(line, sourceUrl); } catch { meta = ""; continue; }
    if (!["http:", "https:"].includes(stream.protocol) ||
        /(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com)$/i.test(stream.hostname)) {
      meta = "";
      continue;
    }
    const name = meta.substring(meta.lastIndexOf(",") + 1).trim();
    const attrs = Object.fromEntries(
      [...meta.matchAll(/([\w-]+)="([^"]*)"/g)].map(match => [match[1].toLowerCase(), match[2]])
    );
    const country = String(attrs["tvg-country"] || "");
    const channelId = String(attrs["tvg-id"] || "");
    const qualityText = (name + " " + channelId).toUpperCase();
    const explicitResolution = qualityText.match(/\b(2160|1080|720|576|540|480|360|240|144)P\b/);
    const hdQuality = explicitResolution
      ? Number(explicitResolution[1]) >= 720
      : /\b(4K|UHD|FULL HD|HD)\b/.test(qualityText);
    const excludedStatus = /\[(GEO-BLOCKED|NOT 24\/7)\]/i.test(name);
    if (name && hdQuality && !excludedStatus && !isTanzaniaChannel(name, country, sourceUrl)) {
      result.push({
        name: name.replace(/\s*\((4K|2160P|1080P|720P|HD)\)\s*$/i, "").trim(),
        category: String(attrs["group-title"] || "General"),
        streamUrl: stream.toString(),
        logoUrl: String(attrs["tvg-logo"] || ""),
        country,
        sourceName: "IPTV-org public playlist",
        sourceUrl,
        quality: (qualityText.match(/\b(4K|UHD|2160P|1080P|720P|FULL HD|HD)\b/)?.[0] || "HD"),
        channelId,
        alternateStreamUrls: [],
      });
    }
    meta = "";
  }
  return result;
}

async function getPublicFallbackChannels(): Promise<Array<Record<string, unknown>>> {
  const playlists = [
    "https://iptv-org.github.io/iptv/regions/afr.m3u",
    "https://iptv-org.github.io/iptv/categories/news.m3u",
    "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "https://iptv-org.github.io/iptv/categories/sports.m3u",
    "https://iptv-org.github.io/iptv/categories/music.m3u",
  ];
  const responses = await Promise.allSettled(playlists.map(async source => {
    const response = await fetch(source, {
      headers: { "user-agent": "JJTV-API/1.0", "accept": "audio/x-mpegurl, application/vnd.apple.mpegurl, */*" },
      cf: { cacheTtl: 300, cacheEverything: true },
    });
    if (!response.ok) throw new Error("Playlist HTTP " + response.status);
    return parsePlaylist(await response.text(), source);
  }));
  const channels = new Map<string, Record<string, unknown>>();
  for (const response of responses) {
    if (response.status !== "fulfilled") continue;
    for (const channel of response.value) {
      const key = channelKey(String(channel.name || ""));
      if (!key) continue;
      const previous = channels.get(key);
      if (!previous) channels.set(key, channel);
      else {
        const sameId = previous.channelId && channel.channelId && previous.channelId === channel.channelId;
        const sameCountry = previous.country && channel.country &&
          String(previous.country).toLowerCase() === String(channel.country).toLowerCase();
        if (!previous.channelId || !channel.channelId || sameId || sameCountry) {
          const backups = [...new Set([
            ...((previous.alternateStreamUrls as string[]) || []),
            String(channel.streamUrl || ""),
            ...((channel.alternateStreamUrls as string[]) || []),
          ].filter(streamUrl => streamUrl && streamUrl !== previous.streamUrl))];
          previous.alternateStreamUrls = backups;
        }
      }
    }
  }
  return [...channels.values()];
}


function validEmail(value: unknown): value is string {
  return typeof value === "string" && value.length <= 254 &&
    /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim());
}
function validPassword(value: unknown): value is string {
  return typeof value === "string" && value.length >= 12 && value.length <= 128;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const origin = env.ALLOWED_ORIGIN || "null";
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, {
      headers: {
        "access-control-allow-origin": origin,
        "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
        "access-control-allow-headers": "Content-Type,Authorization",
        "access-control-max-age": "86400", "vary": "Origin",
      },
    });

    try {
      if (url.pathname === "/api/health" && request.method === "GET") {
        await env.DB.prepare("SELECT 1").first();
        return json({ service: "JJTV API", status: "ok" }, 200, origin);
      }
      if (url.pathname === "/api/channels" && request.method === "GET") {
        const { results } = await env.DB.prepare(
          "SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl, language, country FROM channels WHERE is_active = 1 ORDER BY display_order, name"
        ).all();
        const saved = (results ?? []) as Array<Record<string, unknown>>;
        // Preserve the latest main-branch public catalogue fallback while exposing saved admin entries.
        const publicChannels = await getPublicFallbackChannels();
        const merged = new Map<string, Record<string, unknown>>();
        for (const channel of publicChannels) merged.set(channelKey(String(channel.name || "")), channel);
        for (const channel of saved) {
          const key = channelKey(String(channel.name || ""));
          if (key) merged.set(key, { ...channel, alternateStreamUrls: [] });
        }
        return json({
          channels: [...merged.values()],
          catalogueSource: saved.length ? "cloud-d1+public-playlists" : "public-playlists-fallback",
          savedChannelCount: saved.length,
          publicPlaylistChannelCount: publicChannels.length,
        }, 200, origin);
      }

      if (url.pathname === "/api/admin/bootstrap" && request.method === "POST") {
        const body = await request.json() as { email?: string; password?: string; bootstrapSecret?: string };
        if (typeof body.bootstrapSecret !== "string" ||
            !env.ADMIN_BOOTSTRAP_SECRET || env.ADMIN_BOOTSTRAP_SECRET.length < 32 ||
            !constantTimeEqual(body.bootstrapSecret, env.ADMIN_BOOTSTRAP_SECRET)) {
          return json({ error: "Unauthorized" }, 401, origin);
        }
        if (!validEmail(body.email) || !validPassword(body.password)) {
          return json({ error: "Valid email and a password of at least 12 characters are required" }, 400, origin);
        }
        const count = await env.DB.prepare("SELECT COUNT(*) AS count FROM admin_users").first<{count:number}>();
        if ((count?.count ?? 0) > 0) return json({ error: "Initial administrator is already configured" }, 409, origin);
        const salt = crypto.getRandomValues(new Uint8Array(16));
        const hash = await passwordHash(body.password, salt);
        const result = await env.DB.prepare(
          "INSERT INTO admin_users (email, password_hash, password_salt, role) VALUES (?, ?, ?, 'owner') RETURNING id"
        ).bind(body.email.trim().toLowerCase(), hash, b64url(salt)).first<{id:number}>();
        await audit(env, "admin.bootstrap_completed", null, { email: body.email.trim().toLowerCase() }, result?.id);
        return json({ created: true, adminId: result?.id, role: "owner" }, 201, origin);
      }

      if (url.pathname === "/api/admin/login" && request.method === "POST") {
        const body = await request.json() as { email?: string; password?: string };
        if (!validEmail(body.email) || typeof body.password !== "string" || body.password.length > 128) {
          return json({ error: "Invalid email or password" }, 400, origin);
        }
        const email = body.email.trim().toLowerCase();
        const recent = await env.DB.prepare(
          "SELECT COUNT(*) AS count FROM admin_login_attempts WHERE email = ? AND attempted_at > ?"
        ).bind(email, Math.floor(Date.now()/1000)-900).first<{count:number}>();
        if ((recent?.count ?? 0) >= 5) return json({ error: "Too many attempts. Try again in 15 minutes." }, 429, origin);
        await env.DB.prepare("INSERT INTO admin_login_attempts (email, attempted_at) VALUES (?, ?)").bind(email, Math.floor(Date.now()/1000)).run();
        const user = await env.DB.prepare(
          "SELECT id, email, password_hash AS passwordHash, password_salt AS passwordSalt, role FROM admin_users WHERE email = ? AND is_active = 1 LIMIT 1"
        ).bind(email).first<{id:number;email:string;passwordHash:string;passwordSalt:string;role:string}>();
        if (!user) return json({ error: "Invalid email or password" }, 401, origin);
        const expected = await passwordHash(body.password, fromB64url(user.passwordSalt));
        if (!constantTimeEqual(expected, user.passwordHash)) return json({ error: "Invalid email or password" }, 401, origin);
        const rawToken = b64url(crypto.getRandomValues(new Uint8Array(32)));
        const expiresAt = Math.floor(Date.now()/1000) + SESSION_SECONDS;
        await env.DB.prepare("INSERT INTO admin_sessions (admin_user_id, token_hash, expires_at) VALUES (?, ?, ?)")
          .bind(user.id, await sha256(rawToken), expiresAt).run();
        await env.DB.prepare("UPDATE admin_users SET last_login_at = CURRENT_TIMESTAMP WHERE id = ?").bind(user.id).run();
        await audit(env, "admin.login", null, {}, user.id);
        return json({ token: rawToken, tokenType: "Bearer", expiresAt, admin: { id:user.id, email:user.email, role:user.role } }, 200, origin);
      }


      if (url.pathname === "/api/subscription-plans" && request.method === "GET") {
        const { results } = await env.DB.prepare(
          "SELECT id, code, name, description, amount_minor AS amount, currency, interval_unit AS intervalUnit, interval_count AS intervalCount FROM subscription_plans WHERE is_active = 1 ORDER BY amount_minor"
        ).all();
        return json({ plans: results ?? [] }, 200, origin);
      }

      if (url.pathname === "/api/payments/flutterwave/webhook" && request.method === "POST") {
        if (!env.FLUTTERWAVE_SECRET_KEY || !env.FLUTTERWAVE_WEBHOOK_HASH ||
            !constantTimeEqual(request.headers.get("verif-hash") ?? "", env.FLUTTERWAVE_WEBHOOK_HASH)) {
          return json({ error: "Unauthorized webhook" }, 401, origin);
        }
        const event = await request.json() as { event?: string; data?: { id?: number|string; tx_ref?: string } };
        const transactionId = event.data?.id;
        const txRef = event.data?.tx_ref;
        if (!transactionId || !cleanText(txRef, 120)) return json({ received: true, ignored: true }, 200, origin);
        const eventKey = String(transactionId) + ":" + String(event.event ?? "unknown");
        const payloadHash = await sha256(JSON.stringify(event));
        const already = await env.DB.prepare(
          "SELECT id FROM payment_webhook_events WHERE provider='flutterwave' AND event_key=?"
        ).bind(eventKey).first<{id:number}>();
        if (already) return json({ received: true, duplicate: true }, 200, origin);

        const verificationResponse = await fetch("https://api.flutterwave.com/v3/transactions/" + encodeURIComponent(String(transactionId)) + "/verify", {
          headers: { "Authorization": "Bearer " + env.FLUTTERWAVE_SECRET_KEY, "Accept": "application/json" }
        });
        if (!verificationResponse.ok) return json({ error: "Payment verification unavailable" }, 502, origin);
        const verification = await verificationResponse.json() as {
          status?: string; data?: { id?: number; tx_ref?: string; status?: string; amount?: number;
            currency?: string; customer?: { email?: string } };
        };
        const tx = verification.data;
        if (verification.status !== "success" || !tx || tx.status !== "successful" || tx.tx_ref !== txRef) {
          await env.DB.prepare(
            "INSERT OR IGNORE INTO payment_webhook_events (provider,event_key,event_type,payload_hash,processed_at) VALUES ('flutterwave',?,?,?,?)"
          ).bind(eventKey, event.event ?? "unverified", payloadHash, Math.floor(Date.now()/1000)).run();
          return json({ received: true, verified: false }, 200, origin);
        }
        const payment = await env.DB.prepare(
          "SELECT id, plan_id AS planId, customer_ref AS customerRef, customer_email AS customerEmail, amount_minor AS amount, currency, status FROM payment_transactions WHERE tx_ref=?"
        ).bind(txRef).first<{id:number;planId:number;customerRef:string;customerEmail:string;amount:number;currency:string;status:string}>();
        if (!payment || payment.status !== "pending" ||
            !Number.isFinite(Number(tx.amount)) ||
            Math.round(Number(tx.amount) * (["USD","EUR"].includes(payment.currency) ? 100 : 1)) !== payment.amount ||
            tx.currency !== payment.currency ||
            !tx.customer?.email ||
            tx.customer.email.toLowerCase() !== payment.customerEmail.toLowerCase() ||
            String(tx.id ?? "") !== String(transactionId)) {
          return json({ received: true, verified: false }, 200, origin);
        }
        const plan = await env.DB.prepare(
          "SELECT interval_unit AS intervalUnit, interval_count AS intervalCount FROM subscription_plans WHERE id=?"
        ).bind(payment.planId).first<{intervalUnit:string;intervalCount:number}>();
        if (!plan) return json({ received: true, verified: false }, 200, origin);
        const now = Math.floor(Date.now()/1000);
        const unitSeconds: Record<string, number> = { day:86400, week:604800, month:2592000, year:31536000 };
        const expiresAt = now + (unitSeconds[plan.intervalUnit] ?? 2592000) * plan.intervalCount;
        const existingSub = await env.DB.prepare(
          "SELECT id FROM subscriptions WHERE customer_ref=? AND plan_id=? AND status IN ('pending','active','past_due') ORDER BY id DESC LIMIT 1"
        ).bind(payment.customerRef, payment.planId).first<{id:number}>();
        let subscriptionId = existingSub?.id;
        if (subscriptionId) {
          await env.DB.prepare("UPDATE subscriptions SET status='active', starts_at=COALESCE(starts_at,?), expires_at=?, updated_at=CURRENT_TIMESTAMP WHERE id=?")
            .bind(now, expiresAt, subscriptionId).run();
        } else {
          const created = await env.DB.prepare(
            "INSERT INTO subscriptions (customer_ref,customer_email,plan_id,status,starts_at,expires_at) VALUES (?,?,?,'active',?,?) RETURNING id"
          ).bind(payment.customerRef, payment.customerEmail, payment.planId, now, expiresAt).first<{id:number}>();
          subscriptionId = created?.id;
        }
        await env.DB.prepare(
          "UPDATE payment_transactions SET subscription_id=?,status='successful',provider_transaction_id=?,verified_at=?,raw_verified_payload=NULL,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='pending'"
        ).bind(subscriptionId ?? null, String(tx.id ?? transactionId), now, JSON.stringify(tx), payment.id).run();
        await env.DB.prepare(
          "INSERT OR IGNORE INTO payment_webhook_events (provider,event_key,event_type,payload_hash,processed_at) VALUES ('flutterwave',?,?,?,?)"
        ).bind(eventKey, event.event ?? "charge.completed", payloadHash, now).run();
        await env.DB.prepare(
          "INSERT INTO subscription_audit_log (subscription_id,payment_transaction_id,action,details) VALUES (?,?,?,?)"
        ).bind(subscriptionId ?? null, payment.id, "payment.verified", JSON.stringify({ provider:"flutterwave", txRef })).run();
        return json({ received: true, verified: true }, 200, origin);
      }

      if (url.pathname === "/api/payments/flutterwave/checkout" && request.method === "POST") {
        if (!env.FLUTTERWAVE_SECRET_KEY) return json({ error: "Card payments are not configured yet" }, 503, origin);
        const body = await request.json() as { planId?: number; customerRef?: string; email?: string; name?: string };
        if (!Number.isSafeInteger(body.planId) || !cleanText(body.customerRef, 128) ||
            !validEmail(body.email) || (body.name !== undefined && !cleanText(body.name, 120))) {
          return json({ error: "planId, customerRef and valid email are required" }, 400, origin);
        }
        const plan = await env.DB.prepare(
          "SELECT id, name, amount_minor AS amount, currency, provider_plan_id AS providerPlanId FROM subscription_plans WHERE id=? AND is_active=1"
        ).bind(body.planId).first<{id:number;name:string;amount:number;currency:string;providerPlanId:string|null}>();
        if (!plan || plan.amount <= 0 || !["UGX","KES","TZS","USD","EUR"].includes(plan.currency)) return json({ error: "Subscription plan unavailable or currency unsupported" }, 404, origin);
        const txRef = "JJTV-" + crypto.randomUUID();
        const customerName = body.name?.trim() ?? "";
        const createdSub = await env.DB.prepare(
          "INSERT INTO subscriptions (customer_ref,customer_email,customer_name,plan_id,status) VALUES (?,?,?,?,'pending') RETURNING id"
        ).bind(body.customerRef.trim(), body.email.trim().toLowerCase(), customerName || null, plan.id).first<{id:number}>();
        await env.DB.prepare(
          "INSERT INTO payment_transactions (subscription_id,plan_id,customer_ref,customer_email,tx_ref,amount_minor,currency,status) VALUES (?,?,?,?,?,?,?,'pending')"
        ).bind(createdSub?.id ?? null, plan.id, body.customerRef.trim(), body.email.trim().toLowerCase(), txRef, plan.amount, plan.currency).run();
        const payload: Record<string, unknown> = {
          tx_ref: txRef, amount: plan.amount / (["USD","EUR"].includes(plan.currency) ? 100 : 1), currency: plan.currency,
          redirect_url: new URL("/payment-result", request.url).toString(),
          customer: { email: body.email.trim().toLowerCase(), name: customerName },
          customizations: { title: "JJTV Subscription", description: plan.name },
          meta: { customer_ref: body.customerRef.trim(), plan_id: plan.id }
        };
        if (plan.providerPlanId && /^\d+$/.test(plan.providerPlanId)) payload.payment_plan = Number(plan.providerPlanId);
        const response = await fetch("https://api.flutterwave.com/v3/payments", {
          method: "POST",
          headers: { "Authorization": "Bearer " + env.FLUTTERWAVE_SECRET_KEY, "Content-Type": "application/json", "Accept": "application/json" },
          body: JSON.stringify(payload)
        });
        const checkout = await response.json() as { status?: string; message?: string; data?: { link?: string } };
        if (!response.ok || checkout.status !== "success" || !checkout.data?.link) {
          await env.DB.prepare("UPDATE payment_transactions SET status='failed',updated_at=CURRENT_TIMESTAMP WHERE tx_ref=?").bind(txRef).run();
          await env.DB.prepare("UPDATE subscriptions SET status='cancelled',updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(createdSub?.id ?? 0).run();
          return json({ error: "Unable to create card checkout" }, 502, origin);
        }
        await env.DB.prepare("UPDATE payment_transactions SET checkout_url=? WHERE tx_ref=?").bind(checkout.data.link, txRef).run();
        return json({ checkoutUrl: checkout.data.link, txRef, provider: "flutterwave" }, 200, origin);
      }

      if (url.pathname.startsWith("/api/admin/")) {
        const admin = await authenticatedAdmin(request, env);
        if (!admin) return json({ error: "Unauthorized" }, 401, origin);

        if (url.pathname === "/api/admin/logout" && request.method === "POST") {
          const token = (request.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "");
          await env.DB.prepare("DELETE FROM admin_sessions WHERE token_hash = ?").bind(await sha256(token)).run();
          await audit(env, "admin.logout", null, {}, admin.id);
          return json({ loggedOut: true }, 200, origin);
        }

        if (url.pathname === "/api/admin/me" && request.method === "GET") {
          return json({ admin }, 200, origin);
        }

        if (url.pathname === "/api/admin/channels/reorder" && request.method === "POST") {
          if (admin.role !== "owner" && admin.role !== "admin") return json({error:"Owner or admin role required"},403,origin);
          const body = await request.json() as {orderIds?:number[]};
          if (!Array.isArray(body.orderIds) || body.orderIds.length > 1000 ||
              body.orderIds.some(id => !Number.isSafeInteger(id) || id <= 0) ||
              new Set(body.orderIds).size !== body.orderIds.length) return json({error:"orderIds must be a unique list of valid channel IDs"},400,origin);
          for (let i=0;i<body.orderIds.length;i++) {
            await env.DB.prepare("UPDATE channels SET display_order=?,updated_at=CURRENT_TIMESTAMP WHERE id=?")
              .bind(i+1,body.orderIds[i]).run();
          }
          await audit(env,"channels.reordered",null,{count:body.orderIds.length},admin.id);
          return json({reordered:true,count:body.orderIds.length},200,origin);
        }

        if (url.pathname === "/api/admin/channels") {
          const canEdit = admin.role === "owner" || admin.role === "admin" || admin.role === "editor";
          const canManageActivation = admin.role === "owner" || admin.role === "admin";
          if (request.method !== "GET" && !canEdit) return json({ error: "Forbidden" }, 403, origin);
          if ((request.method === "PATCH" || request.method === "DELETE") && !canManageActivation)
            return json({ error: "Activation changes require admin or owner role" }, 403, origin);
          if (request.method === "GET") {
            const status = url.searchParams.get("status");
            const where = status === "active" ? "WHERE is_active = 1" : status === "inactive" ? "WHERE is_active = 0" : "";
            const { results } = await env.DB.prepare(
              `SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl,
                      language, country, is_active AS isActive, created_at AS createdAt,
                      updated_at AS updatedAt, display_order AS displayOrder FROM channels ${where} ORDER BY display_order, name LIMIT 1000`
            ).all();
            return json({ channels: results ?? [] }, 200, origin);
          }
          if (request.method === "POST") {
            const body = await request.json() as Partial<ChannelInput>;
            if (!cleanText(body.name,120) || !cleanText(body.category,80) ||
                !validHttpUrl(body.streamUrl) || !validHttpUrl(body.logoUrl,true))
              return json({ error:"Valid name, category and HTTP(S) streamUrl are required" },400,origin);
            const name=body.name.trim();
            const duplicate=await env.DB.prepare("SELECT id FROM channels WHERE lower(name)=lower(?) LIMIT 1").bind(name).first<{id:number}>();
            if (duplicate) return json({error:"A channel with this name already exists",existingId:duplicate.id},409,origin);
            const result=await env.DB.prepare(
              "INSERT INTO channels (name,category,stream_url,logo_url,language,country,is_active,display_order) VALUES (?,?,?,?,?,?,0,(SELECT COALESCE(MAX(display_order),0)+1 FROM channels)) RETURNING id"
            ).bind(name,body.category.trim(),body.streamUrl,body.logoUrl||null,body.language?.trim()||null,body.country?.trim()||null).first<{id:number}>();
            await audit(env,"channel.created_inactive",result?.id??null,{name},admin.id);
            return json({id:result?.id,created:true,isActive:false},201,origin);
          }
          if (request.method === "PUT") {
            const body=await request.json() as Partial<ChannelInput>&{id?:number};
            if (!Number.isInteger(body.id)||!cleanText(body.name,120)||!cleanText(body.category,80)||
                !validHttpUrl(body.streamUrl)||!validHttpUrl(body.logoUrl,true))
              return json({error:"id, name, category and valid HTTP(S) streamUrl are required"},400,origin);
            const duplicate=await env.DB.prepare("SELECT id FROM channels WHERE lower(name)=lower(?) AND id<>? LIMIT 1")
              .bind(body.name.trim(),body.id).first<{id:number}>();
            if(duplicate)return json({error:"Another channel already uses this name"},409,origin);
            const result=await env.DB.prepare(
              "UPDATE channels SET name=?,category=?,stream_url=?,logo_url=?,language=?,country=?,updated_at=CURRENT_TIMESTAMP WHERE id=?"
            ).bind(body.name.trim(),body.category.trim(),body.streamUrl,body.logoUrl||null,body.language?.trim()||null,body.country?.trim()||null,body.id).run();
            if(!result.meta.changes)return json({error:"Channel not found"},404,origin);
            await audit(env,"channel.updated",body.id,{name:body.name.trim()},admin.id);
            return json({updated:true},200,origin);
          }
          if (request.method === "PATCH") {
            const body=await request.json() as {id?:number;isActive?:boolean};
            if(!Number.isInteger(body.id)||typeof body.isActive!=="boolean")return json({error:"Numeric id and boolean isActive required"},400,origin);
            const result=await env.DB.prepare("UPDATE channels SET is_active=?,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(body.isActive?1:0,body.id).run();
            if(!result.meta.changes)return json({error:"Channel not found"},404,origin);
            await audit(env,body.isActive?"channel.activated":"channel.deactivated",body.id,{},admin.id);
            return json({updated:true,isActive:body.isActive},200,origin);
          }
          if (request.method === "DELETE") {
            const id=Number(url.searchParams.get("id"));
            if(!Number.isSafeInteger(id)||id<=0)return json({error:"Valid channel id required"},400,origin);
            const result=await env.DB.prepare("UPDATE channels SET is_active=0,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(id).run();
            if(!result.meta.changes)return json({error:"Channel not found"},404,origin);
            await audit(env,"channel.deactivated",id,{via:"delete"},admin.id);
            return json({deactivated:true},200,origin);
          }
        }


        if (url.pathname === "/api/admin/subscription-plans/reorder" && request.method === "POST") {
          if (admin.role !== "owner" && admin.role !== "admin") return json({error:"Owner or admin role required"},403,origin);
          const body = await request.json() as {orderIds?:number[]};
          if (!Array.isArray(body.orderIds) || body.orderIds.length > 500 ||
              body.orderIds.some(id => !Number.isSafeInteger(id) || id <= 0) ||
              new Set(body.orderIds).size !== body.orderIds.length) return json({error:"orderIds must be a unique list of valid plan IDs"},400,origin);
          for (let i=0;i<body.orderIds.length;i++) {
            await env.DB.prepare("UPDATE subscription_plans SET display_order=?,updated_at=CURRENT_TIMESTAMP,updated_by=? WHERE id=?")
              .bind(i+1,admin.id,body.orderIds[i]).run();
          }
          await env.DB.prepare("INSERT INTO subscription_audit_log (actor_admin_id,action,details) VALUES (?,?,?)")
            .bind(admin.id,"plans.reordered",JSON.stringify({count:body.orderIds.length})).run();
          return json({reordered:true,count:body.orderIds.length},200,origin);
        }

        if (url.pathname === "/api/admin/subscription-plans") {
          const canManage = admin.role === "owner" || admin.role === "admin";
          if (request.method !== "GET" && !canManage) return json({ error: "Owner or admin role required" }, 403, origin);
          if (request.method === "GET") {
            const { results } = await env.DB.prepare(
              "SELECT p.id,p.code,p.name,p.description,p.amount_minor AS amount,p.currency,p.interval_unit AS intervalUnit,p.interval_count AS intervalCount,p.is_active AS isActive,p.provider_plan_id AS providerPlanId,p.display_order AS displayOrder,(SELECT COUNT(*) FROM subscription_plan_channels pc WHERE pc.plan_id=p.id) AS channelCount FROM subscription_plans p ORDER BY p.display_order,p.amount_minor"
            ).all();
            return json({ plans: results ?? [] }, 200, origin);
          }
          if (request.method === "POST") {
            const body = await request.json() as {code?:string;name?:string;description?:string;amount?:number;currency?:string;intervalUnit?:string;intervalCount?:number;channelIds?:number[];providerPlanId?:string|null;isActive?:boolean};
            if (!cleanText(body.code,40) || !/^[a-z0-9-]+$/.test(body.code) || !cleanText(body.name,100) ||
                !Number.isSafeInteger(body.amount) || (body.amount ?? 0) < 0 ||
                !["day","week","month","year"].includes(body.intervalUnit ?? "") ||
                !Number.isSafeInteger(body.intervalCount) || (body.intervalCount ?? 0) < 1 || (body.intervalCount ?? 0) > 365 ||
                (body.currency !== undefined && !["UGX","KES","TZS","USD","EUR"].includes(body.currency))) {
              return json({ error: "Invalid plan fields" }, 400, origin);
            }
            const result = await env.DB.prepare(
              "INSERT INTO subscription_plans (code,name,description,amount_minor,currency,interval_unit,interval_count,provider_plan_id,is_active,created_by,updated_by,display_order) VALUES (?,?,?,?,?,?,?,?,?,?,?,(SELECT COALESCE(MAX(display_order),0)+1 FROM subscription_plans)) RETURNING id"
            ).bind(body.code,body.name.trim(),body.description?.trim()||null,body.amount,body.currency||"TZS",body.intervalUnit,body.intervalCount,body.providerPlanId||null,body.isActive?1:0,admin.id,admin.id).first<{id:number}>();
            for (const channelId of (body.channelIds ?? [])) {
              if (!Number.isSafeInteger(channelId) || channelId <= 0) continue;
              await env.DB.prepare("INSERT OR IGNORE INTO subscription_plan_channels (plan_id,channel_id) SELECT ?,id FROM channels WHERE id=?")
                .bind(result?.id ?? 0,channelId).run();
            }
            await env.DB.prepare("INSERT INTO subscription_audit_log (actor_admin_id,action,details) VALUES (?,?,?)")
              .bind(admin.id,"plan.created",JSON.stringify({planId:result?.id,code:body.code})).run();
            return json({ created:true, id:result?.id },201,origin);
          }
          if (request.method === "PUT") {
            const body = await request.json() as {id?:number;name?:string;description?:string;amount?:number;currency?:string;intervalUnit?:string;intervalCount?:number;channelIds?:number[];providerPlanId?:string|null;isActive?:boolean};
            if (!Number.isSafeInteger(body.id) || !cleanText(body.name,100) || !Number.isSafeInteger(body.amount) ||
                (body.amount ?? -1) < 0 || !["day","week","month","year"].includes(body.intervalUnit ?? "") ||
                !Number.isSafeInteger(body.intervalCount) || (body.intervalCount ?? 0) < 1 ||
                (body.currency !== undefined && !/^[A-Z]{3}$/.test(body.currency))) return json({error:"Invalid plan fields"},400,origin);
            const updated = await env.DB.prepare(
              "UPDATE subscription_plans SET name=?,description=?,amount_minor=?,currency=?,interval_unit=?,interval_count=?,provider_plan_id=?,is_active=?,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE id=?"
            ).bind(body.name.trim(),body.description?.trim()||null,body.amount,body.currency||"TZS",body.intervalUnit,body.intervalCount,body.providerPlanId||null,body.isActive?1:0,admin.id,body.id).run();
            if (!updated.meta.changes) return json({error:"Plan not found"},404,origin);
            if (Array.isArray(body.channelIds)) {
              await env.DB.prepare("DELETE FROM subscription_plan_channels WHERE plan_id=?").bind(body.id).run();
              for (const channelId of body.channelIds) {
                if (!Number.isSafeInteger(channelId) || channelId <= 0) continue;
                await env.DB.prepare("INSERT OR IGNORE INTO subscription_plan_channels (plan_id,channel_id) SELECT ?,id FROM channels WHERE id=?")
                  .bind(body.id,channelId).run();
              }
            }
            await env.DB.prepare("INSERT INTO subscription_audit_log (actor_admin_id,action,details) VALUES (?,?,?)")
              .bind(admin.id,"plan.updated",JSON.stringify({planId:body.id})).run();
            return json({updated:true},200,origin);
          }
        }

        if (url.pathname === "/api/admin/subscriptions" && request.method === "GET") {
          if (admin.role === "viewer") {
            const {results}=await env.DB.prepare("SELECT s.id,s.customer_email AS customerEmail,s.status,s.starts_at AS startsAt,s.expires_at AS expiresAt,p.name AS planName,p.amount_minor AS amount,p.currency FROM subscriptions s JOIN subscription_plans p ON p.id=s.plan_id ORDER BY s.id DESC LIMIT 500").all();
            return json({subscriptions:results??[]},200,origin);
          }
          const {results}=await env.DB.prepare("SELECT s.id,s.customer_ref AS customerRef,s.customer_email AS customerEmail,s.customer_name AS customerName,s.status,s.starts_at AS startsAt,s.expires_at AS expiresAt,p.name AS planName,p.amount_minor AS amount,p.currency FROM subscriptions s JOIN subscription_plans p ON p.id=s.plan_id ORDER BY s.id DESC LIMIT 500").all();
          return json({subscriptions:results??[]},200,origin);
        }
        if (url.pathname === "/api/admin/subscriptions" && request.method === "PATCH") {
          if (admin.role !== "owner" && admin.role !== "admin") return json({error:"Owner or admin role required"},403,origin);
          const body=await request.json() as {id?:number;status?:string;extendDays?:number};
          if (!Number.isSafeInteger(body.id) || !["active","suspended","cancelled"].includes(body.status ?? "") ||
              (body.extendDays !== undefined && (!Number.isSafeInteger(body.extendDays)||body.extendDays<1||body.extendDays>3650))) {
            return json({error:"Invalid subscription update"},400,origin);
          }
          const current=await env.DB.prepare("SELECT expires_at AS expiresAt FROM subscriptions WHERE id=?").bind(body.id).first<{expiresAt:number|null}>();
          if (!current) return json({error:"Subscription not found"},404,origin);
          const newExpiry=body.extendDays ? Math.max(current.expiresAt ?? Math.floor(Date.now()/1000),Math.floor(Date.now()/1000))+body.extendDays*86400 : current.expiresAt;
          await env.DB.prepare("UPDATE subscriptions SET status=?,expires_at=?,updated_at=CURRENT_TIMESTAMP WHERE id=?")
            .bind(body.status,newExpiry,body.id).run();
          await env.DB.prepare("INSERT INTO subscription_audit_log (subscription_id,actor_admin_id,action,details) VALUES (?,?,?,?)")
            .bind(body.id,admin.id,"subscription.admin_update",JSON.stringify({status:body.status,extendDays:body.extendDays??null})).run();
          return json({updated:true,expiresAt:newExpiry},200,origin);
        }

        if (url.pathname === "/api/admin/audit" && request.method === "GET") {
          const {results}=await env.DB.prepare(
            "SELECT id,action,channel_id AS channelId,details,created_at AS createdAt FROM admin_audit_log ORDER BY id DESC LIMIT 200"
          ).all();
          return json({events:results??[]},200,origin);
        }
      }
      return json({error:"Not found"},404,origin);
    } catch {
      return json({error:"Internal server error"},500,origin);
    }
  },
};

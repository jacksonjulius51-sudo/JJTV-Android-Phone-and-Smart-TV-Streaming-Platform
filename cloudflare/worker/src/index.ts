export interface Env {
  DB: D1Database;
  ADMIN_BOOTSTRAP_SECRET: string;
  ALLOWED_ORIGIN?: string;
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
          "SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl, language, country FROM channels WHERE is_active = 1 ORDER BY name"
        ).all();
        return json({ channels: results ?? [] }, 200, origin);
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
                      updated_at AS updatedAt FROM channels ${where} ORDER BY name LIMIT 1000`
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
              "INSERT INTO channels (name,category,stream_url,logo_url,language,country,is_active) VALUES (?,?,?,?,?,?,0) RETURNING id"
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

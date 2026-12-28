export interface AdminAuthEnv {
  DB: D1Database;
  ADMIN_JWT_SECRET?: string;
  ADMIN_BOOTSTRAP_TOKEN?: string;
}

type AdminClaims = {
  sub: number;
  email: string;
  role: "super_admin" | "admin" | "support" | "catalogue_manager";
  exp: number;
};

const encoder = new TextEncoder();

function toBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function fromBase64Url(value: string): Uint8Array {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - normalized.length % 4) % 4);
  return Uint8Array.from(atob(padded), character => character.charCodeAt(0));
}

async function hmacKey(secret: string): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]
  );
}

async function signToken(claims: AdminClaims, secret: string): Promise<string> {
  const header = toBase64Url(encoder.encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const payload = toBase64Url(encoder.encode(JSON.stringify(claims)));
  const input = header + "." + payload;
  const signature = await crypto.subtle.sign("HMAC", await hmacKey(secret), encoder.encode(input));
  return input + "." + toBase64Url(new Uint8Array(signature));
}

async function verifyToken(token: string, secret: string): Promise<AdminClaims | null> {
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const input = parts[0] + "." + parts[1];
    const valid = await crypto.subtle.verify(
      "HMAC", await hmacKey(secret), fromBase64Url(parts[2]), encoder.encode(input)
    );
    if (!valid) return null;
    const header = JSON.parse(new TextDecoder().decode(fromBase64Url(parts[0])));
    const claims = JSON.parse(new TextDecoder().decode(fromBase64Url(parts[1]))) as AdminClaims;
    if (header.alg !== "HS256" || header.typ !== "JWT" ||
        !Number.isInteger(claims.sub) || !claims.email ||
        !["super_admin", "admin", "support", "catalogue_manager"].includes(claims.role) ||
        !Number.isFinite(claims.exp) || claims.exp <= Math.floor(Date.now() / 1000)) return null;
    return claims;
  } catch {
    return null;
  }
}

async function passwordHash(password: string, salt: Uint8Array): Promise<string> {
  const material = await crypto.subtle.importKey("raw", encoder.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 210000, hash: "SHA-256" }, material, 256
  );
  return toBase64Url(new Uint8Array(bits));
}

async function equalSecret(left: string, right: string): Promise<boolean> {
  const [a, b] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(left)),
    crypto.subtle.digest("SHA-256", encoder.encode(right)),
  ]);
  const aa = new Uint8Array(a);
  const bb = new Uint8Array(b);
  let difference = 0;
  for (let index = 0; index < aa.length; index++) difference |= aa[index] ^ bb[index];
  return difference === 0;
}

export async function bootstrapAdmin(request: Request, env: AdminAuthEnv): Promise<Response> {
  if (!env.ADMIN_BOOTSTRAP_TOKEN || env.ADMIN_BOOTSTRAP_TOKEN.length < 32) {
    return Response.json({ error: "Admin bootstrap is not configured" }, { status: 503 });
  }
  const supplied = request.headers.get("x-admin-bootstrap-token") || "";
  if (!(await equalSecret(supplied, env.ADMIN_BOOTSTRAP_TOKEN))) {
    return Response.json({ error: "Unauthorized" }, { status: 401 });
  }

  let body: { email?: string; password?: string; displayName?: string };
  try { body = await request.json() as typeof body; } catch {
    return Response.json({ error: "Invalid JSON body" }, { status: 400 });
  }
  const email = String(body.email || "").trim().toLowerCase();
  const password = String(body.password || "");
  const displayName = String(body.displayName || "").trim();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ||
      password.length < 12 || password.length > 128 || !displayName || displayName.length > 80) {
    return Response.json({ error: "Provide a valid email, display name and a 12–128 character password" }, { status: 400 });
  }

  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await passwordHash(password, salt);
  const result = await env.DB.prepare(
    "INSERT INTO admin_users (email, display_name, password_hash, password_salt, role, is_active) " +
    "SELECT ?, ?, ?, ?, 'super_admin', 1 WHERE NOT EXISTS (SELECT 1 FROM admin_users) RETURNING id"
  ).bind(email, displayName, hash, toBase64Url(salt)).first<{ id: number }>();
  if (!result) return Response.json({ error: "Bootstrap already completed" }, { status: 409 });
  return Response.json({ created: true, adminId: result.id, role: "super_admin" }, { status: 201 });
}

export async function loginAdmin(request: Request, env: AdminAuthEnv): Promise<Response> {
  if (!env.ADMIN_JWT_SECRET || env.ADMIN_JWT_SECRET.length < 32) {
    return Response.json({ error: "Admin authentication is not configured" }, { status: 503 });
  }
  let body: { email?: string; password?: string };
  try { body = await request.json() as typeof body; } catch {
    return Response.json({ error: "Invalid JSON body" }, { status: 400 });
  }
  const email = String(body.email || "").trim().toLowerCase();
  const password = String(body.password || "");
  if (!email || !password || email.length > 254 || password.length > 128) {
    return Response.json({ error: "Email and password are required" }, { status: 400 });
  }

  const user = await env.DB.prepare(
    "SELECT id, email, display_name, password_hash, password_salt, role, is_active " +
    "FROM admin_users WHERE email = ? LIMIT 1"
  ).bind(email).first<{
    id: number; email: string; display_name: string; password_hash: string;
    password_salt: string; role: AdminClaims["role"]; is_active: number;
  }>();
  if (!user || user.is_active !== 1) {
    return Response.json({ error: "Invalid email or password" }, { status: 401 });
  }
  const matches = await passwordHash(password, fromBase64Url(user.password_salt));
  if (!(await equalSecret(matches, user.password_hash))) {
    return Response.json({ error: "Invalid email or password" }, { status: 401 });
  }

  const now = Math.floor(Date.now() / 1000);
  const expiresAt = now + 30 * 60;
  const token = await signToken({
    sub: user.id, email: user.email, role: user.role, exp: expiresAt
  }, env.ADMIN_JWT_SECRET);
  await env.DB.prepare(
    "UPDATE admin_users SET last_login_at = CURRENT_TIMESTAMP WHERE id = ?"
  ).bind(user.id).run();
  return Response.json({
    accessToken: token,
    tokenType: "Bearer",
    expiresIn: 1800,
    admin: { id: user.id, email: user.email, displayName: user.display_name, role: user.role }
  }, { headers: { "cache-control": "no-store" } });
}

export async function authenticateAdmin(request: Request, env: AdminAuthEnv): Promise<AdminClaims | null> {
  if (!env.ADMIN_JWT_SECRET || env.ADMIN_JWT_SECRET.length < 32) return null;
  const authorization = request.headers.get("authorization") || "";
  if (!authorization.startsWith("Bearer ")) return null;
  const claims = await verifyToken(authorization.slice(7), env.ADMIN_JWT_SECRET);
  if (!claims) return null;
  const user = await env.DB.prepare(
    "SELECT id FROM admin_users WHERE id = ? AND is_active = 1"
  ).bind(claims.sub).first<{ id: number }>();
  return user ? claims : null;
}

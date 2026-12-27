export interface Env {
  DB: D1Database;
  ADMIN_API_TOKEN: string;
  ALLOWED_ORIGIN?: string;
}

type ChannelInput = {
  name: string;
  category: string;
  streamUrl: string;
  logoUrl?: string | null;
  language?: string | null;
  country?: string | null;
};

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

function validHttpUrl(value: unknown, optional = false): value is string | null | undefined {
  if (optional && (value === undefined || value === null || value === "")) return true;
  if (typeof value !== "string" || value.length > 2048) return false;
  try {
    const url = new URL(value);
    return (url.protocol === "https:" || url.protocol === "http:") && !!url.hostname;
  } catch {
    return false;
  }
}

function cleanText(value: unknown, max = 120): value is string {
  return typeof value === "string" && value.trim().length > 0 && value.trim().length <= max;
}

function isAdmin(request: Request, env: Env): boolean {
  const supplied = request.headers.get("authorization") ?? "";
  return typeof env.ADMIN_API_TOKEN === "string" &&
    env.ADMIN_API_TOKEN.length >= 32 &&
    supplied === `Bearer ${env.ADMIN_API_TOKEN}`;
}

async function audit(env: Env, action: string, channelId: number | null, details: unknown) {
  await env.DB.prepare(
    "INSERT INTO admin_audit_log (action, channel_id, details) VALUES (?, ?, ?)"
  ).bind(action, channelId, JSON.stringify(details ?? {})).run();
}

function adminGuard(request: Request, env: Env, origin: string): Response | null {
  return isAdmin(request, env) ? null : json({ error: "Unauthorized" }, 401, origin);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const origin = env.ALLOWED_ORIGIN || "null";
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "access-control-allow-origin": origin,
          "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
          "access-control-allow-headers": "Content-Type,Authorization",
          "access-control-max-age": "86400",
          "vary": "Origin",
        },
      });
    }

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

      if (url.pathname === "/api/admin/channels") {
        const denied = adminGuard(request, env, origin);
        if (denied) return denied;

        if (request.method === "GET") {
          const status = url.searchParams.get("status");
          const where = status === "active" ? "WHERE is_active = 1"
            : status === "inactive" ? "WHERE is_active = 0" : "";
          const { results } = await env.DB.prepare(
            `SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl,
                    language, country, is_active AS isActive, created_at AS createdAt,
                    updated_at AS updatedAt
             FROM channels ${where} ORDER BY name LIMIT 1000`
          ).all();
          return json({ channels: results ?? [] }, 200, origin);
        }

        if (request.method === "POST") {
          const body = await request.json() as Partial<ChannelInput>;
          if (!cleanText(body.name, 120) || !cleanText(body.category, 80) ||
              !validHttpUrl(body.streamUrl) || !validHttpUrl(body.logoUrl, true)) {
            return json({ error: "Valid name, category and HTTP(S) streamUrl are required; logoUrl must be HTTP(S) when supplied" }, 400, origin);
          }
          const name = body.name.trim();
          const duplicate = await env.DB.prepare(
            "SELECT id FROM channels WHERE lower(name) = lower(?) LIMIT 1"
          ).bind(name).first<{ id: number }>();
          if (duplicate) return json({ error: "A channel with this name already exists", existingId: duplicate.id }, 409, origin);

          const result = await env.DB.prepare(
            "INSERT INTO channels (name, category, stream_url, logo_url, language, country, is_active) VALUES (?, ?, ?, ?, ?, ?, 0) RETURNING id"
          ).bind(name, body.category.trim(), body.streamUrl, body.logoUrl || null,
            body.language?.trim() || null, body.country?.trim() || null
          ).first<{ id: number }>();
          await audit(env, "channel.created_inactive", result?.id ?? null, { name });
          return json({ id: result?.id, created: true, isActive: false }, 201, origin);
        }

        if (request.method === "PUT") {
          const body = await request.json() as Partial<ChannelInput> & { id?: number };
          if (!Number.isInteger(body.id) || !cleanText(body.name, 120) ||
              !cleanText(body.category, 80) || !validHttpUrl(body.streamUrl) ||
              !validHttpUrl(body.logoUrl, true)) {
            return json({ error: "id, name, category and valid HTTP(S) streamUrl are required" }, 400, origin);
          }
          const duplicate = await env.DB.prepare(
            "SELECT id FROM channels WHERE lower(name) = lower(?) AND id <> ? LIMIT 1"
          ).bind(body.name.trim(), body.id).first<{ id: number }>();
          if (duplicate) return json({ error: "Another channel already uses this name" }, 409, origin);

          const result = await env.DB.prepare(
            "UPDATE channels SET name = ?, category = ?, stream_url = ?, logo_url = ?, language = ?, country = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?"
          ).bind(body.name.trim(), body.category.trim(), body.streamUrl, body.logoUrl || null,
            body.language?.trim() || null, body.country?.trim() || null, body.id
          ).run();
          if (!result.meta.changes) return json({ error: "Channel not found" }, 404, origin);
          await audit(env, "channel.updated", body.id, { name: body.name.trim() });
          return json({ updated: true }, 200, origin);
        }

        if (request.method === "PATCH") {
          const body = await request.json() as { id?: number; isActive?: boolean };
          if (!Number.isInteger(body.id) || typeof body.isActive !== "boolean") {
            return json({ error: "A numeric id and boolean isActive are required" }, 400, origin);
          }
          const result = await env.DB.prepare(
            "UPDATE channels SET is_active = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?"
          ).bind(body.isActive ? 1 : 0, body.id).run();
          if (!result.meta.changes) return json({ error: "Channel not found" }, 404, origin);
          await audit(env, body.isActive ? "channel.activated" : "channel.deactivated", body.id, {});
          return json({ updated: true, isActive: body.isActive }, 200, origin);
        }

        if (request.method === "DELETE") {
          const id = Number(url.searchParams.get("id"));
          if (!Number.isSafeInteger(id) || id <= 0) return json({ error: "A valid channel id is required" }, 400, origin);
          const result = await env.DB.prepare(
            "UPDATE channels SET is_active = 0, updated_at = CURRENT_TIMESTAMP WHERE id = ?"
          ).bind(id).run();
          if (!result.meta.changes) return json({ error: "Channel not found" }, 404, origin);
          await audit(env, "channel.deactivated", id, { via: "delete" });
          return json({ deactivated: true }, 200, origin);
        }
      }

      if (url.pathname === "/api/admin/audit" && request.method === "GET") {
        const denied = adminGuard(request, env, origin);
        if (denied) return denied;
        const { results } = await env.DB.prepare(
          "SELECT id, action, channel_id AS channelId, details, created_at AS createdAt FROM admin_audit_log ORDER BY id DESC LIMIT 200"
        ).all();
        return json({ events: results ?? [] }, 200, origin);
      }

      return json({ error: "Not found" }, 404, origin);
    } catch {
      return json({ error: "Internal server error" }, 500, origin);
    }
  },
};

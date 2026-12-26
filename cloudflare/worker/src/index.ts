export interface Env {
  DB: D1Database;
  ADMIN_API_TOKEN: string;
  ALLOWED_ORIGIN?: string;
}

type ChannelInput = {
  name: string;
  category: string;
  streamUrl: string;
  logoUrl?: string;
  language?: string;
  isActive?: boolean;
};

const json = (data: unknown, status = 200, origin = "*") =>
  new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": origin,
      "access-control-allow-methods": "GET,POST,PATCH,OPTIONS",
      "access-control-allow-headers": "Content-Type,Authorization",
      "vary": "Origin",
    },
  });

function validHttpUrl(value: unknown): value is string {
  if (typeof value !== "string") return false;
  try {
    const url = new URL(value);
    return url.protocol === "https:" || url.protocol === "http:";
  } catch {
    return false;
  }
}

function isAdmin(request: Request, env: Env): boolean {
  const supplied = request.headers.get("authorization") ?? "";
  return supplied === `Bearer ${env.ADMIN_API_TOKEN}` && env.ADMIN_API_TOKEN.length >= 32;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const origin = env.ALLOWED_ORIGIN || "*";
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "access-control-allow-origin": origin,
          "access-control-allow-methods": "GET,POST,PATCH,OPTIONS",
          "access-control-allow-headers": "Content-Type,Authorization",
          "access-control-max-age": "86400",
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
          "SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl, language FROM channels WHERE is_active = 1 ORDER BY name"
        ).all();
        return json({ channels: results ?? [] }, 200, origin);
      }

      if (url.pathname === "/api/admin/channels" && request.method === "POST") {
        if (!isAdmin(request, env)) return json({ error: "Unauthorized" }, 401, origin);
        const body = await request.json() as Partial<ChannelInput>;
        if (!body.name?.trim() || !body.category?.trim() || !validHttpUrl(body.streamUrl)) {
          return json({ error: "name, category and a valid HTTP(S) streamUrl are required" }, 400, origin);
        }
        const result = await env.DB.prepare(
          "INSERT INTO channels (name, category, stream_url, logo_url, language, is_active) VALUES (?, ?, ?, ?, ?, ?) RETURNING id"
        ).bind(
          body.name.trim(), body.category.trim(), body.streamUrl,
          body.logoUrl ?? null, body.language ?? null, body.isActive === false ? 0 : 1
        ).first<{ id: number }>();
        return json({ id: result?.id, created: true }, 201, origin);
      }

      if (url.pathname === "/api/admin/channels" && request.method === "PATCH") {
        if (!isAdmin(request, env)) return json({ error: "Unauthorized" }, 401, origin);
        const body = await request.json() as { id?: number; isActive?: boolean };
        if (!Number.isInteger(body.id) || typeof body.isActive !== "boolean") {
          return json({ error: "A numeric id and boolean isActive are required" }, 400, origin);
        }
        const result = await env.DB.prepare(
          "UPDATE channels SET is_active = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?"
        ).bind(body.isActive ? 1 : 0, body.id).run();
        return json({ updated: result.meta.changes > 0 }, 200, origin);
      }

      return json({ error: "Not found" }, 404, origin);
    } catch {
      return json({ error: "Internal server error" }, 500, origin);
    }
  },
};

import { authenticateAdmin, bootstrapAdmin, loginAdmin } from "./admin-auth";
import { handleAdminManagement } from "./admin-management";

export interface Env {
  DB: D1Database;
  ADMIN_JWT_SECRET?: string;
  ADMIN_BOOTSTRAP_TOKEN?: string;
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
      "access-control-allow-headers": "Content-Type,Authorization,X-Admin-Bootstrap-Token",
      "vary": "Origin",
    },
  });

function withCors(response: Response, origin: string): Response {
  const headers = new Headers(response.headers);
  headers.set("access-control-allow-origin", origin);
  headers.set("access-control-allow-methods", "GET,POST,PATCH,OPTIONS");
  headers.set("access-control-allow-headers", "Content-Type,Authorization,X-Admin-Bootstrap-Token");
  headers.set("vary", "Origin");
  return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
}

function validHttpUrl(value: unknown): value is string {
  if (typeof value !== "string") return false;
  try {
    const url = new URL(value);
    return url.protocol === "https:" || url.protocol === "http:";
  } catch {
    return false;
  }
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

async function isAdmin(request: Request, env: Env) {
  return authenticateAdmin(request, env);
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
          "access-control-allow-headers": "Content-Type,Authorization,X-Admin-Bootstrap-Token",
          "access-control-max-age": "86400",
        },
      });
    }

    try {
      const adminManagement = await handleAdminManagement(request, env);
      if (adminManagement) return withCors(adminManagement, origin);

      if (url.pathname === "/api/health" && request.method === "GET") {
        await env.DB.prepare("SELECT 1").first();
        return json({ service: "JJTV API", status: "ok" }, 200, origin);
      }

      if (url.pathname === "/api/admin/auth/bootstrap" && request.method === "POST") {
        return withCors(await bootstrapAdmin(request, env), origin);
      }

      if (url.pathname === "/api/admin/auth/login" && request.method === "POST") {
        return withCors(await loginAdmin(request, env), origin);
      }

      if (url.pathname === "/api/admin/auth/me" && request.method === "GET") {
        const admin = await isAdmin(request, env);
        if (!admin) return json({ error: "Unauthorized" }, 401, origin);
        return json({ admin: { id: admin.sub, email: admin.email, role: admin.role }, expiresAt: admin.exp }, 200, origin);
      }

      if (url.pathname === "/api/channels" && request.method === "GET") {
        const { results } = await env.DB.prepare(
          "SELECT id, name, category, stream_url AS streamUrl, logo_url AS logoUrl, language FROM channels WHERE is_active = 1 ORDER BY sort_order, name"
        ).all();
        const saved = (results ?? []) as Array<Record<string, unknown>>;
        // A fresh/empty D1 database must not make the whole viewer appear empty.
        // Fall back to the live public playlist catalogues; retain saved admin entries.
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

      if (url.pathname === "/api/admin/channels" && request.method === "POST") {
        const admin = await isAdmin(request, env);
        if (!admin) return json({ error: "Unauthorized" }, 401, origin);
        if (!["super_admin", "admin", "catalogue_manager"].includes(admin.role)) {
          return json({ error: "Forbidden" }, 403, origin);
        }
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
        const admin = await isAdmin(request, env);
        if (!admin) return json({ error: "Unauthorized" }, 401, origin);
        if (!["super_admin", "admin", "catalogue_manager"].includes(admin.role)) {
          return json({ error: "Forbidden" }, 403, origin);
        }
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

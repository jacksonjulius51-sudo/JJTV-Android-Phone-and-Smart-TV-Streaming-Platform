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

function inferCategory(name: string): string {
  const value = name.toLowerCase();
  if (/news|world|cnn|bbc|al.?jazeera|france.?24|euronews|sky.?news/.test(value)) return "News";
  if (/sport|football|soccer|bein|espn|dazn|eurosport|wwe|fight/.test(value)) return "Sports";
  if (/music|mtv|vevo|radio|hits|dance|jazz/.test(value)) return "Music";
  if (/movie|cinema|film|hbo|cinemax|studio|action|drama/.test(value)) return "Movies";
  if (/kids|junior|cartoon|disney|nick(elodeon)?/.test(value)) return "Kids";
  return "General";
}

function hasExplicitHdHint(value: string): boolean {
  return /(?:2160|1080|720)p|4k|uhd|full[-_ ]?hd/i.test(value);
}

async function getFamelackChannels(): Promise<Array<Record<string, unknown>>> {
  const source = "https://raw.githubusercontent.com/famelack/famelack-data/main/tv/categories/all.json";
  try {
    const response = await fetch(source, {
      headers: { "user-agent": "JJTV-API/1.4", "accept": "application/json" },
      cf: { cacheTtl: 900, cacheEverything: true },
      signal: AbortSignal.timeout(12000),
    });
    if (!response.ok) return [];
    const records = await response.json() as Array<Record<string, unknown>>;
    const imported: Array<Record<string, unknown>> = [];
    for (const item of records) {
      const name = typeof item.name === "string" ? item.name.trim() : "";
      const country = typeof item.country === "string" ? item.country : "";
      if (!name || item.isGeoBlocked === true || isTanzaniaChannel(name, country, source)) continue;
      const sources = item.sources && typeof item.sources === "object"
        ? (item.sources as Record<string, unknown>) : {};
      const streams = Array.isArray(sources.streams) ? sources.streams : [];
      const valid = [...new Set(streams.filter((value): value is string =>
        typeof value === "string" && validHttpUrl(value) &&
        hasExplicitHdHint(value) &&
        !/(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com)$/i.test(new URL(value).hostname)
      ))];
      if (!valid.length) continue;
      const languages = Array.isArray(item.languages)
        ? item.languages.filter((value): value is string => typeof value === "string")
        : [];
      imported.push({
        name,
        category: inferCategory(name),
        streamUrl: valid[0],
        alternateStreamUrls: valid.slice(1),
        logoUrl: "",
        country,
        language: languages[0] || "",
        sourceName: "Famelack public catalogue",
        sourceUrl: source,
        quality: "HD (explicit source hint)",
        channelId: String(item.nanoid || ""),
      });
    }
    return imported;
  } catch {
    return [];
  }
}

async function fetchPlaylistWithMirror(source: string): Promise<Array<Record<string, unknown>>> {
  const mirror = source.replace(
    "https://iptv-org.github.io/iptv/",
    "https://raw.githubusercontent.com/iptv-org/iptv/master/",
  );
  for (const candidate of [...new Set([source, mirror])]) {
    try {
      const response = await fetch(candidate, {
        headers: {
          "user-agent": "JJTV-API/1.3",
          "accept": "audio/x-mpegurl, application/vnd.apple.mpegurl, */*",
        },
        cf: { cacheTtl: 900, cacheEverything: true },
        signal: AbortSignal.timeout(18000),
      });
      if (!response.ok) continue;
      const parsed = parsePlaylist(await response.text(), candidate);
      if (parsed.length) return parsed;
    } catch {
      // Try the raw-content mirror before treating this playlist as unavailable.
    }
  }
  return [];
}

async function getPublicFallbackChannels(): Promise<Array<Record<string, unknown>>> {
  const playlists = [
    "https://iptv-org.github.io/iptv/regions/afr.m3u",
    "https://iptv-org.github.io/iptv/categories/news.m3u",
    "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "https://iptv-org.github.io/iptv/categories/sports.m3u",
    "https://iptv-org.github.io/iptv/categories/music.m3u",
  ];
  const responses = await Promise.allSettled(playlists.map(source => fetchPlaylistWithMirror(source)));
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
  // Import eligible Famelack entries independently, not only as backups for
  // IPTV-org names. Merge exact-name matches to avoid duplicate channel cards.
  const famelackChannels = await getFamelackChannels();
  for (const channel of famelackChannels) {
    const key = channelKey(String(channel.name || ""));
    if (!key) continue;
    const existing = channels.get(key);
    if (!existing) {
      channels.set(key, channel);
      continue;
    }
    const candidates = [
      ...((existing.alternateStreamUrls as string[]) || []),
      String(channel.streamUrl || ""),
      ...((channel.alternateStreamUrls as string[]) || []),
    ].filter(value => value && value !== existing.streamUrl);
    existing.alternateStreamUrls = [...new Set(candidates)];
    if (!existing.logoUrl && channel.logoUrl) existing.logoUrl = channel.logoUrl;
  }
  return [...channels.values()];
}

const CATALOGUE_CACHE_ID = 1;
const CATALOGUE_REFRESH_MS = 6 * 60 * 60 * 1000;

async function readCachedCatalogue(env: Env): Promise<{ channels: Array<Record<string, unknown>>; refreshedAt: number } | null> {
  const row = await env.DB.prepare(
    "SELECT payload, refreshed_at FROM catalogue_cache WHERE id = ?"
  ).bind(CATALOGUE_CACHE_ID).first<{ payload: string; refreshed_at: string }>();
  if (!row?.payload) return null;
  try {
    const channels = JSON.parse(row.payload) as Array<Record<string, unknown>>;
    const refreshedAt = Date.parse(row.refreshed_at);
    if (!Array.isArray(channels) || !Number.isFinite(refreshedAt)) return null;
    return { channels, refreshedAt };
  } catch {
    return null;
  }
}

async function writeCachedCatalogue(env: Env, channels: Array<Record<string, unknown>>): Promise<void> {
  if (!channels.length) return;
  await env.DB.prepare(
    "INSERT INTO catalogue_cache (id, payload, refreshed_at) VALUES (?, ?, CURRENT_TIMESTAMP) " +
    "ON CONFLICT(id) DO UPDATE SET payload = excluded.payload, refreshed_at = CURRENT_TIMESTAMP"
  ).bind(CATALOGUE_CACHE_ID, JSON.stringify(channels)).run();
}

async function refreshAndCacheCatalogue(env: Env): Promise<number> {
  const channels = await getPublicFallbackChannels();
  if (channels.length) await writeCachedCatalogue(env, channels);
  return channels.length;
}

function isAdmin(request: Request, env: Env): boolean {
  const supplied = request.headers.get("authorization") ?? "";
  return supplied === `Bearer ${env.ADMIN_API_TOKEN}` && env.ADMIN_API_TOKEN.length >= 32;
}

export default {
  async scheduled(_controller: ScheduledController, env: Env, _ctx: ExecutionContext): Promise<void> {
    try {
      await refreshAndCacheCatalogue(env);
    } catch {
      // Scheduled refresh failures must not destroy the last successful snapshot.
    }
  },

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
        const saved = (results ?? []) as Array<Record<string, unknown>>;
        // Refresh at most every six hours. If an upstream source is temporarily
        // unavailable, keep serving the last successful catalogue instead of
        // replacing it with an empty response.
        const cached = await readCachedCatalogue(env);
        let publicChannels = cached?.channels ?? [];
        let catalogueRefreshedAt = cached?.refreshedAt ?? null;
        if (!cached || Date.now() - cached.refreshedAt >= CATALOGUE_REFRESH_MS) {
          try {
            const refreshed = await refreshAndCacheCatalogue(env);
            if (refreshed > 0) {
              const latest = await readCachedCatalogue(env);
              publicChannels = latest?.channels ?? publicChannels;
              catalogueRefreshedAt = latest?.refreshedAt ?? catalogueRefreshedAt;
            }
          } catch {
            // Keep the previous successful snapshot when upstream feeds fail.
          }
        }
        const merged = new Map<string, Record<string, unknown>>();
        for (const channel of publicChannels) merged.set(channelKey(String(channel.name || "")), channel);
        for (const channel of saved) {
          const key = channelKey(String(channel.name || ""));
          if (key) {
            const existing = merged.get(key);
            merged.set(key, {
              ...channel,
              alternateStreamUrls: [
                ...new Set([
                  ...((existing?.alternateStreamUrls as string[]) || []),
                  ...((channel.alternateStreamUrls as string[]) || []),
                ].filter(value => value && value !== channel.streamUrl)),
              ],
            });
          }
        }
        return json({
          channels: [...merged.values()],
          catalogueSource: saved.length ? "cloud-d1+public-playlists" : "public-playlists-fallback",
          savedChannelCount: saved.length,
          publicPlaylistChannelCount: publicChannels.length,
          catalogueRefreshedAt: catalogueRefreshedAt ? new Date(catalogueRefreshedAt).toISOString() : null,
          refreshIntervalHours: 6,
          sources: ["IPTV-org", "Famelack"],
        }, 200, origin);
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

#!/usr/bin/env python3
"""Read-only JJTV public-playlist stream audit.

Fetches the same public playlists currently imported by the Android app, then
uses ffprobe to classify each unique entry. It never modifies source playlists
or attempts to bypass authentication, geo-blocking, DRM, or other access controls.
Signed URL query strings are redacted from the report.
"""
from __future__ import annotations

import concurrent.futures
import csv
import json
import os
import re
import subprocess
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit, urlunsplit
from urllib.request import Request, urlopen

PLAYLISTS = [
    "https://iptv-org.github.io/iptv/countries/tz.m3u",
    "https://iptv-org.github.io/iptv/regions/afr.m3u",
    "https://iptv-org.github.io/iptv/categories/news.m3u",
    "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "https://iptv-org.github.io/iptv/categories/sports.m3u",
    "https://iptv-org.github.io/iptv/categories/music.m3u",
]
MAX_CHANNELS = int(os.getenv("MAX_CHANNELS", "3000"))
WORKERS = int(os.getenv("AUDIT_WORKERS", "16"))
PROBE_TIMEOUT = int(os.getenv("PROBE_TIMEOUT", "20"))
USER_AGENT = "JJTV-Stream-Audit/1.0 (read-only diagnostics)"


def redact_url(value: str) -> str:
    p = urlsplit(value)
    return urlunsplit((p.scheme, p.netloc, p.path, "", ""))


def parse_playlist(body: str, source: str) -> list[dict]:
    found = []
    pending = None
    for raw in body.splitlines():
        line = raw.strip()
        if line.startswith("#EXTINF"):
            meta, _, display = line.partition(",")
            attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', meta))
            pending = {
                "name": (display or attrs.get("tvg-name") or "Unknown").strip(),
                "group": attrs.get("group-title", ""),
                "country": attrs.get("tvg-country", ""),
                "logo": attrs.get("tvg-logo", ""),
                "playlist": source,
            }
        elif line and not line.startswith("#") and pending:
            if line.lower().startswith(("http://", "https://")):
                pending["url"] = line
                found.append(pending)
            pending = None
    return found


def load_entries() -> tuple[list[dict], list[dict]]:
    entries, errors = [], []
    for playlist in PLAYLISTS:
        try:
            req = Request(playlist, headers={"User-Agent": USER_AGENT, "Accept": "*/*"})
            with urlopen(req, timeout=25) as response:
                body = response.read().decode("utf-8", errors="replace")
            entries.extend(parse_playlist(body, playlist))
        except HTTPError as exc:
            errors.append({"playlist": playlist, "error": f"HTTP_{exc.code}"})
        except (URLError, TimeoutError, OSError) as exc:
            errors.append({"playlist": playlist, "error": type(exc).__name__})
    # Mirror app behaviour: keep first entry for a normalised channel name.
    unique = {}
    for item in entries:
        key = re.sub(r"[^a-z0-9]+", "", item["name"].lower())
        if key and key not in unique:
            unique[key] = item
    return list(unique.values())[:MAX_CHANNELS], errors


def classify(entry: dict) -> dict:
    url = entry["url"]
    safe_url = redact_url(url)
    command = [
        "ffprobe", "-v", "error", "-rw_timeout", "12000000",
        "-analyzeduration", "4000000", "-probesize", "4000000",
        "-read_intervals", "%+5",
        "-show_entries", "stream=codec_type,codec_name,width,height,profile,pix_fmt",
        "-of", "json", url,
    ]
    started = time.time()
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=PROBE_TIMEOUT)
        elapsed = round(time.time() - started, 2)
        try:
            data = json.loads(result.stdout or "{}")
        except json.JSONDecodeError:
            data = {}
        streams = data.get("streams", [])
        video = next((s for s in streams if s.get("codec_type") == "video"), None)
        audio = next((s for s in streams if s.get("codec_type") == "audio"), None)
        if result.returncode == 0 and video and audio:
            status = "AUDIO_VIDEO_OK"
        elif result.returncode == 0 and audio and not video:
            status = "AUDIO_ONLY_NO_VIDEO_TRACK"
        elif result.returncode == 0 and video and not audio:
            status = "VIDEO_ONLY_NO_AUDIO_TRACK"
        elif result.returncode == 0:
            status = "NO_MEDIA_TRACKS_DETECTED"
        else:
            err = (result.stderr or "").lower()
            if "403 forbidden" in err or "http error 403" in err:
                status = "HTTP_403_FORBIDDEN"
            elif "401 unauthorized" in err or "http error 401" in err:
                status = "HTTP_401_UNAUTHORIZED"
            elif "404 not found" in err or "http error 404" in err:
                status = "HTTP_404_NOT_FOUND"
            elif "429" in err:
                status = "HTTP_429_RATE_LIMITED"
            elif "timed out" in err or "timeout" in err:
                status = "PROBE_TIMEOUT_OR_STALLED"
            elif "invalid data found" in err or "could not find codec parameters" in err:
                status = "INVALID_OR_UNRECOGNISED_MEDIA"
            else:
                status = "PROBE_FAILED"
        error = (result.stderr or "").strip().replace(url, safe_url)[:700]
        return {
            **{k: entry.get(k, "") for k in ("name", "group", "country", "playlist")},
            "stream_url_redacted": safe_url,
            "status": status,
            "video_codec": (video or {}).get("codec_name", ""),
            "width": (video or {}).get("width", ""),
            "height": (video or {}).get("height", ""),
            "audio_codec": (audio or {}).get("codec_name", ""),
            "elapsed_seconds": elapsed,
            "error": error,
        }
    except subprocess.TimeoutExpired:
        return {
            **{k: entry.get(k, "") for k in ("name", "group", "country", "playlist")},
            "stream_url_redacted": safe_url, "status": "PROBE_TIMEOUT",
            "video_codec": "", "width": "", "height": "", "audio_codec": "",
            "elapsed_seconds": round(time.time() - started, 2), "error": "ffprobe exceeded timeout",
        }


def main() -> int:
    entries, playlist_errors = load_entries()
    if not entries:
        print("No channel entries could be loaded from the configured public playlists.", file=sys.stderr)
        print(json.dumps({"playlist_errors": playlist_errors}, indent=2))
        return 2

    print(f"Loaded {len(entries)} unique public playlist entries; probing with {WORKERS} workers.")
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as pool:
        futures = [pool.submit(classify, entry) for entry in entries]
        for index, future in enumerate(concurrent.futures.as_completed(futures), 1):
            try:
                results.append(future.result())
            except Exception as exc:
                results.append({"name": "UNKNOWN", "status": "AUDIT_EXCEPTION", "error": type(exc).__name__})
            if index % 50 == 0 or index == len(futures):
                print(f"Probed {index}/{len(futures)}")

    results.sort(key=lambda r: (r.get("name", "").lower(), r.get("status", "")))
    fields = ["name", "group", "country", "playlist", "stream_url_redacted", "status",
              "video_codec", "width", "height", "audio_codec", "elapsed_seconds", "error"]
    with open("jjtv-stream-audit.csv", "w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        writer.writerows(results)

    summary = {
        "total_unique_channels_probed": len(results),
        "playlist_fetch_errors": playlist_errors,
        "status_counts": {},
        "trace_channels": [r for r in results if "trace" in r.get("name", "").lower()],
        "mbc_channels": [r for r in results if re.search(r"\bmbc\b", r.get("name", ""), re.I)],
        "bein_channels": [r for r in results if "bein" in r.get("name", "").lower()],
        "notes": [
            "A successful HTTP/ffprobe probe is a point-in-time result, not a guarantee of continuous playback.",
            "403/401 results are reported, not bypassed. No DRM, authentication, or geo-restriction circumvention is attempted.",
            "Playlist entries are third-party sources and are not certified or endorsed by JJTV.",
            "URLs are redacted to remove query strings and fragments.",
        ],
    }
    for row in results:
        status = row.get("status", "UNKNOWN")
        summary["status_counts"][status] = summary["status_counts"].get(status, 0) + 1
    with open("jjtv-stream-audit-summary.json", "w", encoding="utf-8") as handle:
        json.dump(summary, handle, indent=2)
    print(json.dumps({k: v for k, v in summary.items() if k not in ("trace_channels", "mbc_channels", "bein_channels")}, indent=2))
    print("Wrote jjtv-stream-audit.csv and jjtv-stream-audit-summary.json")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

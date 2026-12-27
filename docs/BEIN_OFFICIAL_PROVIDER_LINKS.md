# Official beIN SPORTS provider destinations

These are official viewing destinations, not direct media-stream URLs. JJTV must open them externally and must not pass their pages to ExoPlayer as HLS/DASH streams.

| Region | Service | URL | Access |
|---|---|---|---|
| United States | beIN SPORTS CONNECT | https://connect.beinsports.com/us/ | Subscription / eligible provider authentication |
| Canada | beIN SPORTS CONNECT | https://connect.beinsports.com/ca/ | Subscription / eligible provider authentication |
| US & Canada | beIN SPORTS XTRA | https://www.beinsportsxtra.com/en/beinsportsxtra | Free channel; availability depends on listed distributors |

## Integration rules

- Keep these as external-provider actions, not `streamUrl` or `alternateStreamUrls`.
- Do not scrape, proxy, decrypt, or extract session/manifest URLs from provider websites or apps.
- Do not label beIN SPORTS CONNECT as beIN SPORTS English 1/2/3 linear feeds. It provides the North American beIN SPORTS service lineup, which is distinct from the MENA English 1/2/3 lineup.
- Do not mark any channel as playable merely because its provider page opens.
- Preserve JJTV's existing original APK baseline and the current beIN English 1 autoplay preference.
- XTRA is a separate free 24/7 channel; it is not a replacement for beIN SPORTS English 1/2/3.

## Verification references

- beIN's official US/Canada access instructions: https://faq.beincontent.com/hc/en-us/articles/26244002893203-How-do-I-access-content-on-the-beIN-SPORTS-CONNECT-website-or-apps
- beIN's official XTRA distributor list: https://www.beinsportsxtra.com/en/beinsportsxtra/where-to-find-us
- beIN Media Group North America distribution overview: https://www.beinmediagroup.com/subsidiary/bein-sports-north-america/

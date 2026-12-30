# JJTV Cloudflare API

This is the initial Cloudflare Workers + D1 backend scaffold for JJTV. It is intentionally separate from HI5TZ Radio.

## Routes

- GET /api/health — checks Worker and D1 connectivity.
- GET /api/channels — returns active admin entries merged with the cached public HD catalogue from IPTV-org and eligible independent Famelack imports.
- Scheduled refresh — imports IPTV-org Africa/news/movies/sports/music playlists every six hours, with raw-GitHub mirrors when GitHub Pages is unavailable.
- Famelack — independently imports eligible non-geo-blocked channels as well as alternate streams for exact-name matches. Only direct HTTP(S) streams with an explicit 720p/1080p/2160p/4K/UHD hint are admitted; YouTube and Tanzania entries are excluded. Famelack records do not provide logos in the current feed, so the API leaves those logos blank rather than inventing them.
- POST /api/admin/channels — adds a channel; requires a Bearer admin secret.
- PATCH /api/admin/channels — toggles a channel's active state; requires a Bearer admin secret.

Only add streams that JJTV is authorised to distribute.

## Cloudflare setup

1. Create a Cloudflare account and open Workers & Pages.
2. Create a D1 database named jjtv-production.
3. Replace the placeholder database_id in wrangler.toml with the D1 database ID.
4. Apply migrations from this directory with `npx wrangler d1 migrations apply jjtv-production --remote --config wrangler.toml`. Migration 0002 creates the durable catalogue snapshot table.
5. Create a Worker secret named ADMIN_API_TOKEN with a random value of at least 32 characters. Never commit this value.
6. Deploy the Worker with Wrangler or connect the GitHub repository in the Cloudflare dashboard and set the Worker root directory to `cloudflare/worker`.
7. Set ALLOWED_ORIGIN to the exact trusted web origin before enabling browser-based admin access.

## Important

The Worker keeps the last successful catalogue snapshot in D1. A failed upstream refresh does not replace it with an empty catalogue. The six-hour cron is configured in wrangler.toml. Admin token authentication is a bootstrap mechanism; before public production use, replace it with individual admin accounts and managed authentication.

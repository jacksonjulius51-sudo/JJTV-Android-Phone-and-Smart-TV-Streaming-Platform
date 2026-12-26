# JJTV Cloudflare API

This is the initial Cloudflare Workers + D1 backend scaffold for JJTV. It is intentionally separate from HI5TZ Radio.

## Routes

- GET /api/health — checks Worker and D1 connectivity.
- GET /api/channels — returns active catalogue entries.
- POST /api/admin/channels — adds a channel; requires a Bearer admin secret.
- PATCH /api/admin/channels — toggles a channel's active state; requires a Bearer admin secret.

Only add streams that JJTV is authorised to distribute.

## Cloudflare setup

1. Create a Cloudflare account and open Workers & Pages.
2. Create a D1 database named jjtv-production.
3. Replace the placeholder database_id in wrangler.toml with the D1 database ID.
4. From this directory, run `npx wrangler d1 execute jjtv-production --remote --file= schema.sql` (remove the space after `file=` when entering the command), or apply the schema through the D1 console.
5. Create a Worker secret named ADMIN_API_TOKEN with a random value of at least 32 characters. Never commit this value.
6. Deploy the Worker with Wrangler or connect the GitHub repository in the Cloudflare dashboard and set the Worker root directory to `cloudflare/worker`.
7. Set ALLOWED_ORIGIN to the exact trusted web origin before enabling browser-based admin access.

## Important

This scaffold is not deployed yet. The Android app has not yet been wired to this API, and no production channel catalogue or stream URLs are included. Admin token authentication is a bootstrap mechanism; before public production use, replace it with individual admin accounts and managed authentication.

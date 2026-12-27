# JJTV Cloudflare API

Cloudflare Workers + D1 API shared by JJTV Viewer and the separate JJTV Admin app.

## Public Viewer API
- `GET /api/health` — checks Worker and D1 connectivity.
- `GET /api/channels` — returns active catalogue entries only.

## Individual administrator authentication (Phase 2B)

- `POST /api/admin/bootstrap` — creates the first owner account once. Requires `ADMIN_BOOTSTRAP_SECRET`, email and password (minimum 12 characters). The bootstrap secret must be generated and stored as a Cloudflare Worker secret; never commit it or place it in an APK.
- `POST /api/admin/login` — verifies an administrator password using PBKDF2-HMAC-SHA256 (210,000 iterations), creates a random opaque session token, and returns it once.
- `GET /api/admin/me` — returns the authenticated account.
- `POST /api/admin/logout` — revokes the current session.
- Sessions expire after 12 hours. Only a SHA-256 hash of the session token is stored in D1.
- Login attempts are limited to five attempts per email in a 15-minute window.

Roles:
- `owner` and `admin`: full channel administration.
- `editor`: list, create and edit channel records; cannot activate/deactivate.
- `viewer`: read-only.
- New channel records are always inactive until separately activated by an owner/admin.

## Protected catalogue routes
All require `Authorization: Bearer <session-token>`:
- `GET /api/admin/channels` — list; optional `?status=active` or `?status=inactive`.
- `POST /api/admin/channels` — create inactive channel.
- `PUT /api/admin/channels` — edit channel details.
- `PATCH /api/admin/channels` — activate/deactivate (admin/owner only).
- `DELETE /api/admin/channels?id=123` — soft-deactivate only (admin/owner only).
- `GET /api/admin/audit` — latest 200 administrative actions.

## Database migrations

Apply migrations in order to an existing D1 database, exactly once each:
```bash
npx wrangler d1 execute jjtv-production --remote --file=migrations/0002_admin_catalogue_audit.sql
npx wrangler d1 execute jjtv-production --remote --file=migrations/0003_admin_identity_sessions.sql
```
For a fresh database, apply `schema.sql`.

Migration 0002 adds the country field and audit table. Migration 0003 adds admin accounts, revocable sessions, login throttling and audit actor references. These migrations do not delete or activate existing channel records.

## Cloudflare configuration

1. Confirm the D1 database binding and ID in `wrangler.toml`.
2. Set a high-entropy `ADMIN_BOOTSTRAP_SECRET` as a Worker secret (at least 32 characters).
3. Keep `ALLOWED_ORIGIN = "null"` until a specific trusted browser origin is configured. Native Android networking does not use browser CORS.
4. Apply migrations and deploy only after explicit production approval.
5. Call the bootstrap endpoint once over HTTPS, then securely store the owner password. The bootstrap endpoint permanently closes after the first admin account exists.

## Security and release status

The backend code is not deployed by this change. No D1 migration has been run. The Android Admin app must not contain a bootstrap secret or server-side API key. The app should hold the short-lived session token only in memory until Android Keystore-backed secure persistence is implemented. The current Admin UI is still a Phase 1 preview and is not yet wired to these endpoints.

Only add streams JJTV is authorized to distribute. Stream checks must not bypass authentication, geo-restrictions, DRM, or broadcaster access controls.

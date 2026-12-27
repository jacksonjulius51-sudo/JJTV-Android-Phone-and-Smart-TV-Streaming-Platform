# JJTV Cloudflare API

Cloudflare Workers + D1 API for JJTV Viewer and the separate JJTV Admin application.

## Public Viewer API

- `GET /api/health` — checks Worker and D1 connectivity.
- `GET /api/channels` — returns active catalogue entries only.

## Protected Admin API (Phase 2A)

All `/api/admin/*` routes require an HTTPS Bearer token matching the Worker secret `ADMIN_API_TOKEN` (minimum 32 characters). Never place this token in source code, a committed config file, or a Viewer APK.

- `GET /api/admin/channels` — list all channels; optional `?status=active` or `?status=inactive`.
- `POST /api/admin/channels` — create a channel as **inactive**. Activation is always a separate action.
- `PUT /api/admin/channels` — update channel metadata and stream/logo URLs.
- `PATCH /api/admin/channels` — explicitly activate or deactivate by numeric ID.
- `DELETE /api/admin/channels?id=123` — safe deactivation (soft delete; no record is destroyed).
- `GET /api/admin/audit` — latest 200 administrative actions.

Validation includes HTTP(S)-only stream/logo URLs, required names/categories, duplicate-name checks and bounded input lengths. New channels default to inactive. Public Viewer responses never expose inactive records.

## Phase 2A database migration

For an existing D1 database, apply the additive migration exactly once:

```bash
npx wrangler d1 execute jjtv-production --remote --file=migrations/0002_admin_catalogue_audit.sql
```

The migration adds a nullable country field and an audit table; it does not delete or activate existing channel records.

For a fresh database, apply the complete schema:

```bash
npx wrangler d1 execute jjtv-production --remote --file=schema.sql
```

## Cloudflare setup

1. Confirm the D1 database binding and ID in `wrangler.toml`.
2. Set a random `ADMIN_API_TOKEN` as a Worker secret (at least 32 characters); do not commit it.
3. Set `ALLOWED_ORIGIN` to the exact trusted browser origin. The default is `null`, not wildcard access.
4. Run local tests/build, apply the migration, and deploy only after explicit production approval.

## Security boundary and next step

Phase 2A hardens the catalogue API but the shared Bearer token is a bootstrap/admin API credential, not individual user authentication. Do not embed it in the Android APK. Phase 2B must add individual administrator identities, password/session management or a managed identity provider, role checks, and a native Admin sign-in flow before the Android app is connected to protected routes.

Only add stream sources JJTV is authorized to distribute. Stream checks must not bypass authentication, geo-restrictions, DRM, or broadcaster access controls.

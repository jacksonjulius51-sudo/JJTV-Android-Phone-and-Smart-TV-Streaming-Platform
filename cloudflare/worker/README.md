# JJTV Cloudflare API

This is the JJTV Cloudflare Workers + D1 API. It is separate from HI5TZ Radio and from the Android Viewer application.

## Routes

- `GET /api/health` — checks Worker and D1 connectivity.
- `GET /api/channels` — returns active catalogue entries.
- `POST /api/admin/auth/bootstrap` — creates the first super-admin account only; requires the one-time bootstrap secret in `X-Admin-Bootstrap-Token`.
- `POST /api/admin/auth/login` — verifies an individual admin email and password and returns a short-lived (30-minute) signed bearer token.
- `GET /api/admin/auth/me` — validates the bearer token and returns the current admin identity and role.
- `POST /api/admin/channels` — adds a channel; requires a valid admin bearer token and an authorised role.
- `PATCH /api/admin/channels` — toggles a channel's active state; requires a valid admin bearer token and an authorised role.

## Authentication foundation

Admin accounts are stored in D1 in the `admin_users` table. Passwords are PBKDF2-HMAC-SHA-256 hashes with per-user random salts (210,000 iterations); plaintext passwords are never stored. Login tokens are HMAC-SHA-256 signed, expire after 30 minutes, and are checked against the active user record on each protected request.

Supported roles are `super_admin`, `admin`, `support`, and `catalogue_manager`. The current channel create/update routes allow `super_admin`, `admin`, and `catalogue_manager`; support-only accounts cannot mutate the catalogue.

### Required Worker secrets

Configure these as Cloudflare Worker secrets, never in source control or the APK:

- `ADMIN_JWT_SECRET` — a randomly generated secret of at least 32 characters used to sign tokens.
- `ADMIN_BOOTSTRAP_TOKEN` — a randomly generated, one-time provisioning secret of at least 32 characters. It is only used to create the first super-admin account. The endpoint refuses to create another account once any admin exists.

Do not reuse the old `ADMIN_API_TOKEN`. The API now expects individual signed bearer tokens.

### Initial setup

1. Apply the existing D1 schema if this is a new database.
2. Apply the new migration: `npx wrangler d1 execute jjtv-production --remote --file=migrations/0002_admin_auth.sql`.
3. Set `ADMIN_JWT_SECRET` and `ADMIN_BOOTSTRAP_TOKEN` using `npx wrangler secret put` from this directory.
4. Deploy the Worker only after reviewing the environment and migration target.
5. Call `POST /api/admin/auth/bootstrap` once with JSON `{ "email": "...", "displayName": "...", "password": "..." }` and the bootstrap header. Use a unique password of at least 12 characters.
6. Remove/rotate the bootstrap secret after the first account is created. The endpoint also checks that the admin table is empty and will refuse a second bootstrap.

## Security and rollout notes

- The bootstrap endpoint is intended for a controlled first-time setup, not routine account creation.
- Tokens expire after 30 minutes. A refresh/revocation/session-management flow is not included yet.
- Login throttling, password reset, MFA, admin invitation/role-management endpoints, and immutable audit logging remain follow-up security work before public production use.
- Set `ALLOWED_ORIGIN` to the exact trusted origin when browser-based access is used. Do not leave wildcard CORS for a public browser admin deployment.
- Never commit secrets, passwords, access tokens, or production user data.
- Only add streams that JJTV is authorised to distribute.

## Android integration status

The backend authentication routes are now defined, but the Android Admin UI has not yet been connected to a configured production API URL. Do not assume the Admin app can log in until the Worker secrets and D1 migration are configured and the service is deployed and tested.


## Channel and subscription management (Phase 2)

See [ADMIN-MANAGEMENT.md](./ADMIN-MANAGEMENT.md) for the API contract. Apply migration `0003_channel_subscription_management.sql` before enabling the new routes. The endpoints support channel CRUD/soft removal/reordering and subscription plan CRUD/soft deactivation/reordering/channel assignments. The Android management screens remain a separate integration task; do not treat these backend endpoints as deployed.

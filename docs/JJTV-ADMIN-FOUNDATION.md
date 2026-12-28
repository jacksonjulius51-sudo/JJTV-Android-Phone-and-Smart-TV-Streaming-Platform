# JJTV Admin — Foundation

This is a separate Android application module, not a screen inside JJTV Viewer.

- Gradle module: `:admin`
- Android application ID: `com.jjtv.admin`
- Display name: JJTV Admin
- Viewer module remains `:app` with application ID `com.jjtv.stream`.
- Admin visual direction: dark premium surfaces with blue and gold accents.

## Control-centre sections

- Dashboard overview
- Channel catalogue and stream-health review
- Subscription plans, trials and renewals
- Payments, refunds and provider status
- Multicurrency settings and regional pricing
- User and device access management
- Notifications and announcements
- Business reports and analytics
- Staff permissions, security and audit history
- System settings, maintenance mode and backup controls

## Phase 1 authentication foundation

- Admin has its own sign-in screen and does not accept Viewer credentials.
- Admin login calls `POST /api/admin/auth/login` over HTTPS.
- API URL can be supplied with Gradle property `jjtvAdminApiBaseUrl`; otherwise it can be entered on the sign-in screen.
- The Android client keeps the returned 30-minute bearer token in memory only; it does not write passwords or tokens to source control or persistent local storage.
- Worker-side individual accounts use PBKDF2-HMAC-SHA-256 password hashes with unique random salts.
- Worker-side access tokens use HMAC-SHA-256 signatures and expire after 30 minutes.
- First super-admin provisioning is gated by the `ADMIN_BOOTSTRAP_TOKEN` Worker secret and only succeeds while the admin table is empty.
- Channel write routes now require an active authenticated admin with an allowed role.
- D1 migration: `cloudflare/worker/migrations/0002_admin_auth.sql`.

## Setup required before login can work

The backend code is not live merely because it is in GitHub. Before Admin sign-in can succeed, an operator must apply the D1 migration, set `ADMIN_JWT_SECRET` and `ADMIN_BOOTSTRAP_TOKEN` as Cloudflare Worker secrets, configure a precise allowed origin if browser access is enabled, deploy the Worker, and provision the first administrator using the documented bootstrap route. Do not put any of these secrets in the Android project or APK.

## Remaining security and integration work

Login throttling, password reset, MFA, admin invitation and role-management endpoints, token refresh/revocation, secure token persistence, immutable audit logging, and API wiring for the remaining Admin modules are not included in this phase. They must be completed and tested before public production use. Dashboard values remain placeholders.

The Viewer module and original Viewer APK are not modified by this feature branch.

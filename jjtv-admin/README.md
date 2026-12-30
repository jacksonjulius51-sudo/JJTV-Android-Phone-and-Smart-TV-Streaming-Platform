# JJTV Admin Control

A separate Android application for JJTV administrators. It remains isolated under `jjtv-admin/` and does not modify the JJTV Viewer module.

## Identity and design
- Application ID: `com.jjtv.admin`
- Version: 1.1.0 (Phase 2 integration candidate)
- Android phones and Android TV
- Jetpack Compose, D-pad focusable navigation, JJTV gold/blue/dark visual identity

## Phase 2 integration candidate
- HTTPS administrator sign-in against the JJTV Worker API.
- Individual account session held in memory only; signing out revokes it server-side.
- Channel list from the protected API.
- Add channel with inactive-by-default behavior.
- Activate/deactivate controls shown only for owner/admin roles.
- Role authorization is enforced again by the Worker; UI visibility is not a security boundary.

## Important deployment prerequisites
This candidate is not production-ready until the Worker is deployed and the D1 migrations have been applied in order. Configure the Cloudflare Worker secret `ADMIN_BOOTSTRAP_SECRET` (random, at least 32 characters), then create the first owner account once through `POST /api/admin/bootstrap`. Never place the bootstrap secret or a server API key in this APK.

The API hostname is currently configured in `AdminApi.kt` as `https://jjtv-api.jacksonjulius51.workers.dev`. Verify that this hostname serves the Phase 2B Worker before using sign-in. If it still serves the old version or is unavailable, sign-in will fail safely.

The session token is intentionally memory-only. Closing the process requires signing in again; secure persistent session storage can be added later using Android Keystore-backed storage.

## Build
Requires JDK 17 and Gradle 8.9:
```bash
gradle -p jjtv-admin :app:assembleDebug :app:testDebugUnitTest
``

## Protected boundaries
- No Viewer source or APK is changed by the Admin module.
- No production Worker deployment or D1 migration is performed by the Android build.
- New catalogue records are inactive until explicitly approved by an owner/admin.
- Only stream sources JJTV is authorized to distribute may be entered. No bypass of DRM, geo-restrictions, or access controls is implemented.

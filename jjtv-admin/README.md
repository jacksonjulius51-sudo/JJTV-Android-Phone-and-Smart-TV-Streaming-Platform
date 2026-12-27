# JJTV Admin Control

A separate Android application foundation for JJTV administrators. This project is intentionally isolated under `jjtv-admin/` and does not modify the existing JJTV Viewer module.

## Identity

- Application ID: `com.jjtv.admin`
- App label: JJTV Admin
- Version: 1.0.0 (foundation)
- Platforms: Android phones and Android TV
- UI: Jetpack Compose, responsive layouts, Android TV Leanback launcher entry
- Visual identity: dark interface with JJTV blue and gold accents

## Current Phase 1 scope

- Separate Gradle Android project
- Separate application identity and manifest
- Phone-first touch layout with responsive large-screen navigation
- Android TV launcher support and focusable Compose controls for D-pad navigation
- Administrator sign-in screen shell
- Read-only dashboard and navigation preview
- No credentials are transmitted or stored
- No backend calls or live administrative mutations

## Important security status

Authentication is deliberately disabled until a secure backend is implemented. The dashboard preview is local and read-only. Do not use this foundation to administer a live service yet.

## Build

Requires JDK 17 and Gradle 8.9.

From this directory:

```bash
gradle :app:assembleDebug
```

APK output:

`app/build/outputs/apk/debug/app-debug.apk`

## Next phases

1. Secure authentication, session handling, and server-side role-based authorization.
2. Shared JJTV backend/API design and protected admin endpoints.
3. Channel catalogue and category administration.
4. Stream health, EPG, user controls, analytics, announcements, audit logs, and monitoring.
5. Phone and Android TV device testing, then signed release.

The existing Viewer app and its package `com.jjtv.stream` remain separate.

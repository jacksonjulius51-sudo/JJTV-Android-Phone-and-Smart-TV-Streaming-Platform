# JJTV — Android Phone & Smart TV Streaming Platform

JJTV is an Android-first streaming app foundation designed for phones and Android TV devices. The visual direction is cinematic navy/blue with gold accents.

## Current status
This is the initial application scaffold. It includes a Jetpack Compose interface, phone/TV-friendly navigation, sample catalogue metadata, and a GitHub Actions debug-build workflow.

**Not yet included:** 990+ verified playable channels, licensed stream URLs, a production backend, admin authentication, remote catalogue management, or a signed release APK. Those require verified content/provider access and deployment credentials. Sample catalogue entries are placeholders and do not represent live channels.

## Build
Requires JDK 17 and Gradle 8.9.

```bash
gradle :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Add authorised streams
Populate the catalogue from a backend/API containing streams you own or are authorised to distribute. Do not commit private keys, passwords, or signed production credentials.

## Roadmap
1. Verify Android phone and Android TV builds.
2. Add a secure remote catalogue API and admin authentication.
3. Add authorised HLS/DASH playback with error handling.
4. Add favourites, search, categories, and TV remote focus states.
5. Add CI tests, signing configuration, and release artifacts.

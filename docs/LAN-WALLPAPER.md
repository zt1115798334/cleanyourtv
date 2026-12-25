# LAN wallpaper server

This fork-only feature adds a LAN manifest synchronizer to the existing wallpaper player. It does not change debloat lists, package-disabling scripts, restore logic, ad-removal behaviour, or theme tooling.

## Server contract (verified against tv-wallpaper-server)

The client reads `GET /wallpapers.json`. The current server writes:

```json
{
  "version": 1,
  "items": [
    { "file": "image.jpg", "hash": "0123abcd", "size": 123456 }
  ]
}
```

- `version` must be `1`.
- `items` is an array; each item uses `file`, `hash` (first 8 lowercase hex characters of MD5), and `size` (bytes).
- Image bytes are fetched from `GET /wallpapers/{URL-encoded file}`.
- The implementation intentionally does not use `/api/wallpapers`, `/api/tv/random`, or any admin-token endpoint.

## Configure on the TV

1. Open Home and hold OK on **Settings**; choose **Launcher settings**.
2. Select **LAN wallpaper server**.
3. Enter the server root, for example `http://192.168.1.10:8080` (do not add `/wallpapers.json`).
4. Set manifest refresh minutes (default 30; allowed 5–1440).
5. Set wallpaper rotation minutes (default 30; allowed 1–1440).
6. Save. The first sync runs in the background. Existing theme wallpapers remain available; LAN images join the same rotation.
7. To return to theme-local wallpapers, clear the address or choose **Clear server and cache**.

The TV never stores or sends `ADMIN_TOKEN`. The server's public read-only manifest and image routes are used. When a LAN server is configured, its collection can be shown even if the current theme has `"wallpaper": false`; clearing the server returns to the theme's own setting.

## Sync, cache and resilience

- The manifest is polled only while Home is visible; the default interval is 30 minutes.
- The cache lives in the app's private internal files directory (`files/lan-wallpapers`) and survives app restarts and network outages.
- A file is downloaded only when its manifest hash differs from the last successfully synced hash, or its cached file is missing/has the wrong byte length.
- Downloaded content must match the manifest byte length, the server's 8-character MD5 prefix, and a JPEG/PNG/WebP signature before it replaces the previous cache file.
- A fully processed manifest is committed atomically at the metadata level; failed requests leave the previous manifest state and cached pictures in place.
- After a successful manifest sync, files no longer listed are removed from the LAN-only cache. Theme files are never deleted.
- Offline, malformed, unsupported, or unreachable servers are logged and ignored; the last cache continues to rotate. With no server configured, the existing theme wallpaper behaviour is unchanged.
- Limits: 100 manifest entries, 10 MiB per image, 250 MiB total cache. The existing WallpaperPlayer still downsamples to the TV display size, uses RGB_565 by default, rejects decoded images above its existing pixel ceiling, and releases the current bitmap under memory pressure.

## LAN address and transport

The client accepts HTTP or HTTPS only when the hostname resolves exclusively to private IPv4 addresses (RFC1918), or a `.local` name resolving to private IPv4. Redirects are rejected. This is intentionally a LAN feature, not a public image downloader. Android's INTERNET permission and cleartext HTTP allowance are declared because common self-hosted LAN services use plain HTTP; the client-side private-address restriction is the guardrail for that allowance.

## Source changes

- `launcher/app/src/main/java/com/gathin/tvhome/LanWallpaperSync.java` (new): manifest parsing, private-LAN validation, bounded downloads, hash checks, incremental deletion and offline cache.
- `WallpaperPlayer.java`: merges the private LAN cache into the existing theme collection and preserves the existing decode/rotation/memory path.
- `MainActivity.java`: starts polling on Home resume, applies refreshed cache files, and pauses polling when Home is hidden.
- `LauncherSettingsActivity.java` and `activity_launcher_settings.xml`: add the TV-side settings row and editor.
- `AndroidManifest.xml`: add INTERNET and allow cleartext HTTP for the LAN server.
- `values/strings.xml` and `values-zh-rCN/strings.xml`: settings text, including Simplified Chinese.
- This document records the fork-only behaviour and operational limits.

Only the new synchronizer is a standalone implementation module. Existing upstream files receive narrow entry points and settings UI changes; no theme format, ad/debloat code, or restore script is modified.

## Build

From the repository root:

```bash
cd launcher
./gradlew assembleRelease
```

The APK is written to `launcher/app/build/outputs/apk/release/app-release.apk`. For an alternate firmware package id, retain the upstream property:

```bash
./gradlew assembleRelease -PlauncherApplicationId=com.gathin.tvhome
```

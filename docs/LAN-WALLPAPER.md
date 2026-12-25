# LAN wallpaper server

## Verified server contract
The paired `tv-wallpaper-server` emits `GET /wallpapers.json` with `version: 1` and `items` entries containing `file`, `hash` (first 8 lowercase hex chars of MD5), and `size` (bytes). Image bytes are served at `GET /wallpapers/{URL-encoded file}`. The client never calls admin endpoints or sends `ADMIN_TOKEN`.

## TV setup
Open Home > hold OK on Settings > Launcher settings > **局域网壁纸服务器**.
- Server root: e.g. `http://192.168.1.10:8080` (do not append `/wallpapers.json`).
- Manifest refresh: default 30 minutes; 5–1440 minutes.
- Rotation: default 30 minutes; 1–1440 minutes.
- LRU cache count: default 8; configurable 5–10 images.
- Cache size: default 128 MiB; configurable 32–512 MiB.
The dialog displays cache usage and provides **清理缓存**. **恢复本地壁纸** clears the server URL and LAN cache, restoring the theme-local wallpaper behaviour.

## Runtime/cache design
- Manifest metadata is polled in the background only while Home is visible and persisted locally for offline startup.
- Manifest refresh does not bulk-download pictures. It updates metadata and removes cached files no longer listed.
- All manifest entries are lightweight file handles. The selected image is downloaded only when needed on the decoder worker; the next candidate is prefetched asynchronously and then used for the next rotation.
- Cache is LRU, default 8 images and 128 MiB, configurable within the ranges above. Current and preloaded images are touched as recently used; older images are evicted automatically.
- Download validation checks HTTP status, manifest byte length, MD5 prefix and JPEG/PNG/WebP signature. A temporary file is renamed into place only after validation.
- Network failure preserves the currently displayed bitmap; failed images are skipped and the next candidate is tried. Existing cached files remain usable offline.
- Image decoding reads bounds first and uses the existing display-resolution sampling/cover scaling, RGB_565 default, pixel ceiling and bitmap release path.
- Limits: 100 manifest entries; 10 MiB per image; 5–10 cached images; 32–512 MiB total cache.
- HTTP(S) server addresses must resolve exclusively to private IPv4 addresses. Redirects are rejected. INTERNET permission and cleartext HTTP support are declared for LAN servers.

## Source changes
- `LanWallpaperSync.java` (new): manifest metadata, lazy fetch, hash/size/signature validation, LRU cache, prefetch and cleanup.
- `WallpaperPlayer.java`: manifest entries, lazy download on decode and next-image prefetch; existing TV-sized decode path retained.
- `MainActivity.java`: polling lifecycle integration.
- `LauncherSettingsActivity.java` and `activity_launcher_settings.xml`: address, intervals, cache limits, usage and cleanup controls.
- `AndroidManifest.xml`: INTERNET and cleartext HTTP.
- English/Chinese strings and this document.
No debloat, ad-removal, restore, or unrelated code is changed.

## Build
```bash
cd launcher
./gradlew assembleRelease
```
Windows PowerShell: `cd launcher; .\gradlew.bat assembleRelease`.
APK: `launcher/app/build/outputs/apk/release/app-release.apk`.
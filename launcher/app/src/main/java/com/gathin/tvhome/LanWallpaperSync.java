package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Incremental, LAN-only manifest sync. The cache is private to the app and survives offline starts. */
final class LanWallpaperSync {
    static final String PREFS = "lan_wallpaper";
    static final String URL_KEY = "server_url";
    static final String POLL_KEY = "poll_minutes";
    static final String ROTATION_KEY = "rotation_minutes";
    static final String CACHE_COUNT_KEY = "cache_count";
    static final String CACHE_MB_KEY = "cache_mb";
    private static final String MANIFEST_KEY = "manifest";
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_ITEMS = 100;
    private static final int DEFAULT_CACHE_COUNT = 8, MIN_CACHE_COUNT = 5, MAX_CACHE_COUNT = 10;
    private static final int DEFAULT_CACHE_MB = 64, MIN_CACHE_MB = 32, MAX_CACHE_MB = 100;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ScheduledExecutorService scheduler;
    private static final java.util.concurrent.ExecutorService preloader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "lan-wallpaper-prefetch"); t.setDaemon(true); return t; });

    interface Listener { void onUpdated(List<File> files); }

    private LanWallpaperSync() {}

    static synchronized void start(Context context, Listener listener) {
        Context app = context.getApplicationContext();
        List<File> cached = rotationFiles(app);
        if (listener != null) listener.onUpdated(cached);
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String base = prefs.getString(URL_KEY, "").trim();
        if (base.isEmpty()) return;
        if (scheduler != null) scheduler.shutdownNow();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lan-wallpaper-sync");
            t.setDaemon(true);
            return t;
        });
        long minutes = Math.max(5, Math.min(1440, prefs.getInt(POLL_KEY, 30)));
        Runnable task = () -> {
            try {
                List<File> files = sync(app, base);
                if (listener != null) MAIN.post(() -> listener.onUpdated(files));
            } catch (Exception e) {
                Log.w("TvHome.LanWallpaper", "LAN wallpaper sync failed; keeping cached images", e);
            }
        };
        scheduler.execute(task);
        scheduler.scheduleWithFixedDelay(task, minutes, minutes, TimeUnit.MINUTES);
    }

    static synchronized void stop() {
        if (scheduler != null) scheduler.shutdownNow();
        scheduler = null;
    }

    /** Manifest entries are lightweight handles; image bytes are fetched only when selected or prefetched. */
    static List<File> rotationFiles(Context context) {
        File dir = cacheDir(context); SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try { JSONArray items = new JSONObject(prefs.getString(MANIFEST_KEY, "{}")).optJSONArray("items");
            if (items != null) { List<File> result = new ArrayList<>();
                for (int i = 0; i < items.length(); i++) { JSONObject item = items.optJSONObject(i);
                    if (item != null) { String name = item.optString("cache", ""); if (name.isEmpty()) name = item.optString("file", ""); if (safeName(name) && isImage(name)) result.add(new File(dir, "lan_" + name)); } }
                return result; }
        } catch (Exception e) { Log.w("TvHome.LanWallpaper", "Cannot read saved manifest", e); }
        return cachedFiles(context);
    }

    static List<File> cachedFiles(Context context) {
        File[] list = cacheDir(context).listFiles((d, n) -> isCacheImage(n) && new File(d, n).length() > 0);
        List<File> result = new ArrayList<>(); if (list != null) { java.util.Arrays.sort(list, (x, y) -> x.getName().compareToIgnoreCase(y.getName())); java.util.Collections.addAll(result, list); } return result;
    }

    static void prefetch(Context context, File file) {
        if (file == null || !isLanFile(context, file)) return; Context app = context.getApplicationContext();
        preloader.execute(() -> { try { ensureCached(app, file); } catch (Exception e) { Log.w("TvHome.LanWallpaper", "Wallpaper prefetch failed: " + file.getName(), e); } });
    }

    /** Called only by WallpaperPlayer background decoder thread. */
    static synchronized boolean ensureCached(Context context, File file) throws Exception {
        if (!isLanFile(context, file)) return file != null && file.isFile();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); String name = file.getName().substring(4);
        JSONArray items = new JSONObject(prefs.getString(MANIFEST_KEY, "{}")).optJSONArray("items"); JSONObject selected = null;
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && name.equals(cacheName(item))) { selected = item; break; }
        }
        if (selected == null) return file.isFile(); long size = selected.optLong("size", -1); String hash = selected.optString("hash", "");
        if (size < 1 || size > MAX_IMAGE_BYTES || !hash.matches("(?i)[0-9a-f]{8}")) return false;
        if (file.isFile() && file.length() == size && md5Prefix(file).equalsIgnoreCase(hash)) { file.setLastModified(System.currentTimeMillis()); return true; }
        String base = prefs.getString(URL_KEY, "").trim(); if (base.isEmpty()) return file.isFile();
        URL manifestUrl = LanWallpaperUrls.manifestUrl(base);
        URL imageUrl;
        if (selected.has("cache")) {
            imageUrl = LanWallpaperUrls.imageUrl(manifestUrl, selected.optString("file", ""));
        } else {
            String encoded = URLEncoder.encode(selected.optString("file", ""), StandardCharsets.UTF_8.name()).replace("+", "%20");
            imageUrl = new URL(LanWallpaperUrls.rootUrl(manifestUrl), "/wallpapers/" + encoded);
        }
        download(imageUrl, file, size, hash); file.setLastModified(System.currentTimeMillis()); trimCache(context, file); return true;
    }

    static String cacheSummary(Context context) {
        File[] files = cacheDir(context).listFiles((d, n) -> isCacheImage(n)); long bytes = 0; int count = 0;
        if (files != null) for (File file : files) { count++; bytes += file.length(); }
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return count + " / " + p.getInt(CACHE_COUNT_KEY, DEFAULT_CACHE_COUNT) + " images, " + String.format(java.util.Locale.ROOT, "%.1f / %d MB", bytes / 1048576f, p.getInt(CACHE_MB_KEY, DEFAULT_CACHE_MB));
    }

    static void clearCache(Context context) { File[] files = cacheDir(context).listFiles(); if (files != null) for (File file : files) if (file.isFile() && (isCacheImage(file.getName()) || file.getName().endsWith(".tmp"))) file.delete(); }
    static void clear(Context context) { clearCache(context); context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(URL_KEY).remove(MANIFEST_KEY).apply(); stop(); }
    private static File cacheDir(Context context) { File dir = new File(context.getFilesDir(), "lan-wallpapers"); if (!dir.exists() && !dir.mkdirs()) Log.w("TvHome.LanWallpaper", "Cannot create wallpaper cache"); return dir; }
    private static boolean isLanFile(Context context, File file) { return file != null && file.getParentFile() != null && cacheDir(context).equals(file.getParentFile()) && file.getName().startsWith("lan_"); }
    private static boolean isCacheImage(String name) { return name.startsWith("lan_") && isImage(name.substring(4)); }

    static void trimCache(Context context, File protectedFile) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int maxCount = Math.max(MIN_CACHE_COUNT, Math.min(MAX_CACHE_COUNT, prefs.getInt(CACHE_COUNT_KEY, DEFAULT_CACHE_COUNT)));
        long maxBytes = Math.max(MIN_CACHE_MB, Math.min(MAX_CACHE_MB, prefs.getInt(CACHE_MB_KEY, DEFAULT_CACHE_MB))) * 1024L * 1024L;
        File[] files = cacheDir(context).listFiles((d, n) -> isCacheImage(n) && new File(d, n).isFile()); if (files == null) return;
        java.util.Arrays.sort(files, (x, y) -> Long.compare(x.lastModified(), y.lastModified())); long bytes = 0; for (File file : files) bytes += file.length(); int count = files.length;
        for (File file : files) { if (count <= maxCount && bytes <= maxBytes) break; if (protectedFile != null && file.equals(protectedFile)) continue; long length = file.length(); if (file.delete()) { count--; bytes -= length; } }
    }

    private static List<File> sync(Context context, String base) throws Exception {
        URL manifestUrl = LanWallpaperUrls.manifestUrl(base);
        validateBase(base);
        JSONObject manifest = new JSONObject(readText(manifestUrl, MAX_MANIFEST_BYTES));
        if (manifest.optInt("version", -1) != 1) throw new IllegalArgumentException("Unsupported manifest version");
        JSONArray items = manifest.optJSONArray("items"); if (items == null || items.length() > MAX_ITEMS) throw new IllegalArgumentException("Invalid manifest items");
        JSONArray normalized = new JSONArray(); Set<String> names = new HashSet<>(); Set<String> seen = new HashSet<>(); File dir = cacheDir(context);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i); if (item == null) throw new IllegalArgumentException("Manifest item must be an object");
            String remotePath = item.optString("file", ""), hash = item.optString("hash", ""); long size = item.optLong("size", -1);
            boolean legacy = !item.has("cache");
            if (!(legacy ? safeName(remotePath) && isImage(remotePath) : LanWallpaperUrls.validImagePath(remotePath))
                    || !hash.matches("(?i)[0-9a-f]{8}") || size < 1)
                throw new IllegalArgumentException("Invalid wallpaper manifest item");
            String cache = legacy ? remotePath : LanWallpaperUrls.cacheName(remotePath);
            if (legacy) remotePath = "wallpapers/" + remotePath;
            if (!seen.add(cache)) throw new IllegalArgumentException("Duplicate wallpaper manifest item");
            if (size > MAX_IMAGE_BYTES) { Log.w("TvHome.LanWallpaper", "Skipping oversized image: " + remotePath); continue; }
            names.add(cache);
            JSONObject clean = new JSONObject(); clean.put("file", remotePath); clean.put("cache", cache);
            clean.put("hash", hash.toLowerCase(java.util.Locale.ROOT)); clean.put("size", size); normalized.put(clean);
        }
        File[] cached = dir.listFiles(); if (cached != null) for (File file : cached) if (file.isFile() && isCacheImage(file.getName()) && !names.contains(file.getName().substring(4))) file.delete();
        JSONObject saved = new JSONObject(); saved.put("version", 1); saved.put("items", normalized);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(MANIFEST_KEY, saved.toString()).apply(); trimCache(context, null); return rotationFiles(context);
    }

    private static URL validateBase(String value) throws Exception {
        URL manifestUrl = LanWallpaperUrls.manifestUrl(value);
        URL url = LanWallpaperUrls.rootUrl(manifestUrl);
        String host = url.getHost();
        InetAddress[] addresses = InetAddress.getAllByName(host);
        boolean allowed = addresses.length > 0 && (host.endsWith(".local") || host.matches("[0-9.]+"));
        for (InetAddress address : addresses) {
            boolean privateAddress = false;
            if (address instanceof Inet4Address) {
                byte[] b = address.getAddress();
                int b0 = b[0] & 255, b1 = b[1] & 255;
                privateAddress = (b0 == 10) || (b0 == 192 && b1 == 168)
                        || (b0 == 172 && b1 >= 16 && b1 <= 31);
            }
            allowed &= privateAddress;
        }
        if (!allowed) throw new IllegalArgumentException("Server must resolve only to private LAN IPv4 addresses");
        return new URL(url.getProtocol(), url.getHost(), url.getPort(), "");
    }

    private static String readText(URL url, int max) throws Exception {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IllegalStateException("Manifest HTTP " + code);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int total = 0, n;
                while ((n = in.read(buffer)) != -1) {
                    total += n; if (total > max) throw new IllegalArgumentException("Manifest too large");
                    out.write(buffer, 0, n);
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally { c.disconnect(); }
    }

    private static void download(URL url, File target, long expectedSize, String expectedHash) throws Exception {
        HttpURLConnection c = open(url);
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IllegalStateException("Image HTTP " + code);
            long declared = c.getContentLengthLong();
            if (declared > MAX_IMAGE_BYTES || (declared >= 0 && declared != expectedSize))
                throw new IllegalArgumentException("Image size mismatch or too large");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[32768]; int total = 0, n;
                while ((n = in.read(buffer)) != -1) {
                    total += n; if (total > MAX_IMAGE_BYTES) throw new IllegalArgumentException("Image too large");
                    out.write(buffer, 0, n);
                }
                if (total != expectedSize || !validImage(temp) || !md5Prefix(temp).equalsIgnoreCase(expectedHash))
                    throw new IllegalArgumentException("Invalid image payload or manifest hash mismatch");
            }
            if (!temp.renameTo(target)) throw new IllegalStateException("Cannot commit image cache");
        } finally {
            c.disconnect();
            if (temp.exists()) temp.delete();
        }
    }

    private static HttpURLConnection open(URL url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", "application/json,image/jpeg,image/png,image/webp");
        int code = c.getResponseCode();
        if (code >= 300 && code < 400) {
            c.disconnect();
            throw new IllegalStateException("Redirects are not followed for LAN wallpaper requests");
        }
        return c;
    }


    private static String cacheName(JSONObject item) {
        String cache = item.optString("cache", "");
        return cache.isEmpty() ? item.optString("file", "") : cache;
    }

    private static String md5Prefix(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[32768]; int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        byte[] bytes = digest.digest();
        StringBuilder out = new StringBuilder(8);
        for (int i = 0; i < 4; i++) out.append(String.format(java.util.Locale.ROOT, "%02x", bytes[i] & 255));
        return out.toString();
    }

    private static boolean validImage(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] b = new byte[12]; int n = in.read(b);
            return n >= 3 && ((b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255
                    || n >= 8 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                    || n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P');
        } catch (Exception ignored) { return false; }
    }

    private static boolean safeName(String name) {
        return name != null && !name.isEmpty() && name.length() <= 180
                && !".".equals(name) && !"..".equals(name)
                && !name.contains("/") && !name.contains("\\")
                && new File(name).getName().equals(name);
    }

    private static boolean isImage(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
    }
}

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
    private static final String HASHES_KEY = "hashes";
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_ITEMS = 100;
    private static final long MAX_CACHE_BYTES = 250L * 1024 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ScheduledExecutorService scheduler;

    interface Listener { void onUpdated(List<File> files); }

    private LanWallpaperSync() {}

    static synchronized void start(Context context, Listener listener) {
        Context app = context.getApplicationContext();
        List<File> cached = cachedFiles(app);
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

    static List<File> cachedFiles(Context context) {
        File dir = cacheDir(context);
        File[] list = dir.listFiles((d, n) -> isImage(n) && new File(d, n).length() > 0);
        List<File> result = new ArrayList<>();
        if (list != null) {
            java.util.Arrays.sort(list, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            java.util.Collections.addAll(result, list);
        }
        return result;
    }

    static void clear(Context context) {
        File dir = cacheDir(context);
        File[] files = dir.listFiles();
        if (files != null) for (File file : files) if (file.isFile()) file.delete();
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(HASHES_KEY).apply();
        stop();
    }

    private static File cacheDir(Context context) {
        File dir = new File(context.getFilesDir(), "lan-wallpapers");
        if (!dir.exists() && !dir.mkdirs()) Log.w("TvHome.LanWallpaper", "Cannot create wallpaper cache");
        return dir;
    }

    private static List<File> sync(Context context, String base) throws Exception {
        URL root = validateBase(base);
        JSONObject manifest = new JSONObject(readText(new URL(root, "/wallpapers.json"), MAX_MANIFEST_BYTES));
        if (manifest.optInt("version", -1) != 1) throw new IllegalArgumentException("Unsupported manifest version");
        JSONArray items = manifest.optJSONArray("items");
        if (items == null || items.length() > MAX_ITEMS) throw new IllegalArgumentException("Invalid manifest items");
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject previous = new JSONObject(prefs.getString(HASHES_KEY, "{}"));
        JSONObject current = new JSONObject();
        Set<String> keep = new HashSet<>();
        long plannedBytes = 0;
        File dir = cacheDir(context);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) throw new IllegalArgumentException("Manifest item must be an object");
            String name = item.optString("file", "");
            String hash = item.optString("hash", "");
            long size = item.optLong("size", -1);
            if (!safeName(name) || !isImage(name)
                    || !hash.matches("(?i)[0-9a-f]{8}") || size < 1)
                throw new IllegalArgumentException("Invalid wallpaper manifest item");
            String localName = "lan_" + name;
            File target = new File(dir, localName);
            if (size < 1 || size > MAX_IMAGE_BYTES || plannedBytes + size > MAX_CACHE_BYTES) {
                if (target.isFile()) keep.add(localName);
                continue;
            }
            keep.add(localName);
            plannedBytes += size;
            current.put(name, hash);
            if (hash.equals(previous.optString(name, "")) && target.isFile() && target.length() == size) continue;
            String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8.name()).replace("+", "%20");
            URL imageUrl = new URL(root, "/wallpapers/" + encoded);
            download(imageUrl, target, size, hash);
        }
        // Only commit the new manifest and prune after the entire valid manifest has been processed.
        File[] existing = dir.listFiles();
        if (existing != null) for (File file : existing) {
            if (file.isFile() && !keep.contains(file.getName())) file.delete();
        }
        prefs.edit().putString(HASHES_KEY, current.toString()).apply();
        return cachedFiles(context);
    }

    private static URL validateBase(String value) throws Exception {
        URL url = new URL(value);
        if (!"http".equalsIgnoreCase(url.getProtocol()) && !"https".equalsIgnoreCase(url.getProtocol()))
            throw new IllegalArgumentException("Only HTTP/HTTPS is supported");
        if (url.getUserInfo() != null || url.getQuery() != null || url.getRef() != null
                || (url.getPath() != null && !url.getPath().isEmpty() && !"/".equals(url.getPath())))
            throw new IllegalArgumentException("Server address must not contain credentials, query or fragment");
        String host = url.getHost();
        InetAddress[] addresses = InetAddress.getAllByName(host);
        boolean allowed = addresses.length > 0 && (host.endsWith(".local") || host.matches("[0-9.]+"));
        for (InetAddress address : addresses) {
            boolean privateAddress = false;
            if (address instanceof Inet4Address) {
                byte[] b = address.getAddress();
                privateAddress = (b[0] == 10) || (b[0] == 192 && b[1] == 168)
                        || (b[0] == 172 && b[1] >= 16 && b[1] <= 31);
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
                && !name.contains("/") && !name.contains("\\\\")
                && new File(name).getName().equals(name);
    }

    private static boolean isImage(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
    }
}

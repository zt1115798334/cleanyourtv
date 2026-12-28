package com.gathin.tvhome;

import java.net.URL;
import java.net.URI;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** URL rules for LAN wallpaper manifests and their root-relative image paths. */
final class LanWallpaperUrls {
    private LanWallpaperUrls() {}

    static URL manifestUrl(String value) throws Exception {
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("Manifest URL is empty");
        URL input = new URL(value.trim());
        requireHttp(input);
        if (input.getUserInfo() != null || input.getRef() != null)
            throw new IllegalArgumentException("Credentials and fragments are not allowed");
        String path = input.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            String query = input.getQuery() == null ? "" : "?" + input.getQuery();
            return new URL(input.getProtocol(), input.getHost(), input.getPort(), "/wallpapers.json" + query);
        }
        return input;
    }

    static URL rootUrl(URL manifest) throws Exception {
        return new URL(manifest.getProtocol(), manifest.getHost(), manifest.getPort(), "/");
    }

    static boolean validImagePath(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 1024
                || value.indexOf('?') >= 0 || value.indexOf('#') >= 0 || value.indexOf('\\') >= 0
                || value.startsWith("//")) return false;
        try {
            URL absolute = new URL(value);
            requireHttp(absolute);
            return absolute.getHost() != null && !absolute.getHost().isEmpty()
                    && absolute.getUserInfo() == null && absolute.getRef() == null;
        } catch (Exception notAbsolute) {
            try {
                URI uri = new URI(value);
                if (uri.isAbsolute() || uri.getRawQuery() != null || uri.getRawFragment() != null) return false;
                String path = uri.getPath();
                if (path == null || path.isEmpty()) return false;
                String lower = value.toLowerCase(Locale.ROOT);
                if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) return false;
                for (String part : path.split("/")) if (".".equals(part) || "..".equals(part)) return false;
                String p = path.toLowerCase(Locale.ROOT);
                return p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".png") || p.endsWith(".webp");
            } catch (Exception invalid) { return false; }
        }
    }

    static URL imageUrl(URL manifest, String file) throws Exception {
        if (!validImagePath(file)) throw new IllegalArgumentException("Invalid wallpaper file path");
        try {
            URL absolute = new URL(file);
            requireHttp(absolute);
            return absolute;
        } catch (java.net.MalformedURLException relative) {
            String path = file.replaceFirst("^/+", "");
            return new URL(rootUrl(manifest), path);
        }
    }

    static String cacheName(String path) throws Exception {
        if (!validImagePath(path)) throw new IllegalArgumentException("Invalid wallpaper file path");
        String clean = path;
        try { clean = new URL(path).getPath(); } catch (Exception ignored) {}
        int slash = clean.lastIndexOf('/');
        String leaf = clean.substring(slash + 1);
        int dot = leaf.lastIndexOf('.');
        String extension = dot >= 0 ? leaf.substring(dot).toLowerCase(Locale.ROOT) : ".jpg";
        byte[] digest = MessageDigest.getInstance("MD5").digest(path.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < 8; i++) hex.append(String.format(Locale.ROOT, "%02x", digest[i] & 255));
        return "item_" + hex + extension;
    }

    private static void requireHttp(URL url) {
        if (!"http".equalsIgnoreCase(url.getProtocol()) && !"https".equalsIgnoreCase(url.getProtocol()))
            throw new IllegalArgumentException("Only HTTP/HTTPS is supported");
    }
}

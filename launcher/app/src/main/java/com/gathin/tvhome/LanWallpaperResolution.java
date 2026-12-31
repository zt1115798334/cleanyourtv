package com.gathin.tvhome;

import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure URL helpers for the LAN wallpaper resolution dropdown (no Android dependencies). */
final class LanWallpaperResolution {
    static final String ALL = "all";
    static final String DEFAULT_KEY = "3840x2160";

    static final class Option {
        final String key;
        final String label;

        Option(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }

    private LanWallpaperResolution() {}

    /** Returns "WIDTHxHEIGHT" when both query parameters are valid, or null when absent/invalid. */
    static String parseKey(String url) {
        if (url == null) return null;
        int mark = url.indexOf('?');
        if (mark < 0) return null;
        String width = null, height = null;
        for (String part : url.substring(mark + 1).split("&")) {
            int eq = part.indexOf('=');
            String name = eq < 0 ? part : part.substring(0, eq);
            String value = eq < 0 ? "" : part.substring(eq + 1);
            try {
                name = URLDecoder.decode(name.replace('+', ' '), "UTF-8");
                value = URLDecoder.decode(value.replace('+', ' '), "UTF-8");
            } catch (Exception ignored) {}
            if ("width".equals(name)) width = value;
            else if ("height".equals(name)) height = value;
        }
        if (width == null || height == null) return null;
        try {
            int w = Integer.parseInt(width.trim()), h = Integer.parseInt(height.trim());
            if (w > 0 && h > 0 && w <= 16384 && h <= 16384) return w + "x" + h;
        } catch (NumberFormatException ignored) {}
        return null;
    }

    static String resolveKey(String url) {
        String key = parseKey(url);
        return key == null ? DEFAULT_KEY : key;
    }

    /** Replaces (or adds) width/height in a server root address or complete manifest URL. */
    static String apply(String url, String key) {
        if (url == null || url.trim().isEmpty()) return "";
        String trimmed = url.trim();
        int mark = trimmed.indexOf('?');
        String base = mark < 0 ? trimmed : trimmed.substring(0, mark);
        String query = mark < 0 ? "" : trimmed.substring(mark + 1);
        StringBuilder kept = new StringBuilder();
        for (String part : query.split("&")) {
            if (part.isEmpty()) continue;
            int eq = part.indexOf('=');
            String name = eq < 0 ? part : part.substring(0, eq);
            try { name = URLDecoder.decode(name.replace('+', ' '), "UTF-8"); } catch (Exception ignored) {}
            if ("width".equals(name) || "height".equals(name)) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(part);
        }
        if (ALL.equals(key)) return kept.length() > 0 ? base + "?" + kept : base;
        int[] dimensions = parseDimensions(key);
        if (dimensions == null) return trimmed;
        if (kept.length() > 0) kept.append('&');
        kept.append("width=").append(dimensions[0]).append("&height=").append(dimensions[1]);
        return base + "?" + kept;
    }

    static int[] parseDimensions(String key) {
        if (key == null) return null;
        String[] parts = key.toLowerCase(Locale.ROOT).split("x");
        if (parts.length != 2) return null;
        try {
            int w = Integer.parseInt(parts[0]), h = Integer.parseInt(parts[1]);
            return (w > 0 && h > 0 && w <= 16384 && h <= 16384) ? new int[]{w, h} : null;
        } catch (NumberFormatException invalid) { return null; }
    }

    /** Unfiltered manifest URL used to discover the server's available resolutions. */
    static String manifestUrlWithoutResolution(String value) throws Exception {
        return LanWallpaperUrls.manifestUrl(apply(value, ALL)).toString();
    }

    static String resolutionLabel(int width, int height, int count) {
        String size = width + "×" + height + (width == 3840 && height == 2160 ? " · 4K" : "");
        return count > 0 ? size + "（" + count + "）" : size;
    }

    static List<Option> fallbackOptions(String allLabel) {
        List<Option> result = new ArrayList<>();
        result.add(new Option(ALL, allLabel));
        result.add(new Option(DEFAULT_KEY, resolutionLabel(3840, 2160, 0)));
        result.add(new Option("2560x1440", resolutionLabel(2560, 1440, 0)));
        result.add(new Option("1920x1080", resolutionLabel(1920, 1080, 0)));
        return result;
    }
}

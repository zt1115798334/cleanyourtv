package com.gathin.tvhome;

import java.io.File;
import java.util.List;

/** Pure decisions that keep a usable wallpaper visible while a LAN replacement is unavailable. */
final class WallpaperFallbackPolicy {
    private WallpaperFallbackPolicy() {}

    static File startupCandidate(List<File> cachedLanFiles, List<File> themeFiles) {
        File cached = firstUsable(cachedLanFiles);
        return cached != null ? cached : themeFallback(themeFiles);
    }

    static File themeFallback(List<File> themeFiles) {
        return firstUsable(themeFiles);
    }

    static boolean shouldKeepCurrentFrame(boolean hasCurrentFrame, List<File> incomingLanFiles) {
        return hasCurrentFrame && (incomingLanFiles == null || incomingLanFiles.isEmpty());
    }

    static boolean shouldWaitForLanImage(List<File> lanFiles) {
        return lanFiles == null || lanFiles.isEmpty();
    }

    private static File firstUsable(List<File> files) {
        if (files == null) return null;
        for (File file : files) {
            if (file != null && file.isFile() && file.length() > 0) return file;
        }
        return null;
    }
}

package com.gathin.tvhome;
final class LanWallpaperLimits {
    static final long MAX_IMAGE_BYTES = 30L * 1024L * 1024L;
    private LanWallpaperLimits() {}
    static boolean acceptsImageSize(long bytes) { return bytes > 0 && bytes <= MAX_IMAGE_BYTES; }
}

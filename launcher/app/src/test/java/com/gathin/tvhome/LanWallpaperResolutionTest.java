package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class LanWallpaperResolutionTest {
    @Test public void defaultsTo4KWhenAddressIsBlank() {
        assertEquals(LanWallpaperResolution.DEFAULT_KEY, LanWallpaperResolution.resolveKey(""));
        assertEquals(LanWallpaperResolution.DEFAULT_KEY, LanWallpaperResolution.resolveKey(null));
    }

    @Test public void parsesResolutionFromQuery() {
        assertEquals("3840x2160", LanWallpaperResolution.parseKey(
                "http://192.168.3.26:18082/?width=3840&height=2160"));
        assertEquals("1920x1080", LanWallpaperResolution.parseKey(
                "http://192.168.3.26:18082/wallpapers.json?width=1920&height=1080"));
        assertNull(LanWallpaperResolution.parseKey("http://192.168.3.26:18082/"));
    }

    @Test public void appliesAndReplacesResolutionOnRootAddress() {
        assertEquals("http://192.168.3.26:18082/?width=3840&height=2160",
                LanWallpaperResolution.apply("http://192.168.3.26:18082/", "3840x2160"));
        assertEquals("http://192.168.3.26:18082/?width=1920&height=1080",
                LanWallpaperResolution.apply("http://192.168.3.26:18082/?width=3840&height=2160", "1920x1080"));
    }

    @Test public void preservesOtherQueryParameters() {
        assertEquals("http://192.168.1.10:8080/wallpapers.json?tag=night&width=2560&height=1440",
                LanWallpaperResolution.apply(
                        "http://192.168.1.10:8080/wallpapers.json?tag=night&width=3840&height=2160",
                        "2560x1440"));
    }

    @Test public void allOptionRemovesResolutionParameters() throws Exception {
        assertEquals("http://192.168.3.26:18082/",
                LanWallpaperResolution.apply("http://192.168.3.26:18082/?width=3840&height=2160",
                        LanWallpaperResolution.ALL));
        assertEquals("http://192.168.3.26:18082/wallpapers.json",
                LanWallpaperResolution.manifestUrlWithoutResolution(
                        "http://192.168.3.26:18082/?width=3840&height=2160"));
    }

    @Test public void labelsMark4KAndCounts() {
        assertEquals("3840×2160 · 4K（13）", LanWallpaperResolution.resolutionLabel(3840, 2160, 13));
        assertEquals("1920×1080（43）", LanWallpaperResolution.resolutionLabel(1920, 1080, 43));
        assertEquals("2560×1440", LanWallpaperResolution.resolutionLabel(2560, 1440, 0));
    }
}

package com.gathin.tvhome;

import org.junit.Test;
import java.net.URL;
import static org.junit.Assert.*;

public class LanWallpaperUrlsTest {
    @Test public void rootAddressAddsManifestPath() throws Exception {
        assertEquals("http://192.168.1.10:8080/wallpapers.json",
                LanWallpaperUrls.manifestUrl("http://192.168.1.10:8080").toString());
        assertEquals("http://192.168.1.10:8080/wallpapers.json",
                LanWallpaperUrls.manifestUrl("http://192.168.1.10:8080/").toString());
    }

    @Test public void completeManifestUrlAndQueryArePreserved() throws Exception {
        String input = "http://192.168.1.10:8080/wallpapers.json?width=3840&height=2160";
        assertEquals(input, LanWallpaperUrls.manifestUrl(input).toString());
    }

    @Test public void completeManifestPathWithoutQueryIsPreserved() throws Exception {
        String input = "https://192.168.1.10:8443/custom/wallpapers.json";
        assertEquals(input, LanWallpaperUrls.manifestUrl(input).toString());
    }

    @Test public void rootRelativeImageUsesOnlyOriginAndPort() throws Exception {
        URL manifest = LanWallpaperUrls.manifestUrl(
                "http://192.168.1.10:8080/wallpapers.json?width=3840&height=2160");
        assertEquals("http://192.168.1.10:8080/wallpapers/4k/scene%20one.jpg",
                LanWallpaperUrls.imageUrl(manifest, "wallpapers/4k/scene%20one.jpg").toString());
        assertEquals("http://192.168.1.10:8080/wallpapers/scene.jpg",
                LanWallpaperUrls.imageUrl(manifest, "/wallpapers/scene.jpg").toString());
    }

    @Test public void absoluteImageUrlIsUsedAsIs() throws Exception {
        URL manifest = LanWallpaperUrls.manifestUrl("http://192.168.1.10:8080/wallpapers.json?width=3840");
        String absolute = "https://cdn.example.test/wallpapers/scene.webp?token=abc";
        assertEquals(absolute, LanWallpaperUrls.imageUrl(manifest, absolute).toString());
    }

    @Test public void absoluteImageUrlsMustUseSupportedExtensionsCaseInsensitively() {
        assertTrue(LanWallpaperUrls.validImagePath("https://cdn.example.test/photo.WEBP?token=abc"));
        assertTrue(LanWallpaperUrls.validImagePath("https://cdn.example.test/photo.JPEG"));
        assertFalse(LanWallpaperUrls.validImagePath("https://cdn.example.test/photo.gif"));
    }

    @Test public void rejectsTraversalAndQueryOnRelativePath() {
        assertFalse(LanWallpaperUrls.validImagePath("../secret.jpg"));
        assertFalse(LanWallpaperUrls.validImagePath("wallpapers/../secret.jpg"));
        assertFalse(LanWallpaperUrls.validImagePath("wallpapers/a.jpg?width=4"));
        assertFalse(LanWallpaperUrls.validImagePath("wallpapers/%2e%2e/a.jpg"));
    }

    @Test public void cacheKeysAreStableAndDistinctForDifferentPaths() throws Exception {
        assertEquals(LanWallpaperUrls.cacheName("wallpapers/a.jpg"),
                LanWallpaperUrls.cacheName("wallpapers/a.jpg"));
        assertNotEquals(LanWallpaperUrls.cacheName("wallpapers/a.jpg"),
                LanWallpaperUrls.cacheName("archive/a.jpg"));
    }
}

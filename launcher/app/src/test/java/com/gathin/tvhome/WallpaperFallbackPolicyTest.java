package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class WallpaperFallbackPolicyTest {
    private static File image(File dir, String name) throws Exception {
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[] {1, 2, 3});
        }
        return file;
    }

    @Test
    public void coldStartPrefersAnExistingLocalCacheImage() throws Exception {
        File dir = Files.createTempDirectory("wallpaper-fallback").toFile();
        File cached = image(dir, "lan_cached.jpg");
        File theme = image(dir, "theme.jpg");
        assertEquals(cached, WallpaperFallbackPolicy.startupCandidate(
                Collections.singletonList(cached), Collections.singletonList(theme)));
    }

    @Test
    public void coldStartUsesThemeImageWhenNoLocalCacheExists() throws Exception {
        File dir = Files.createTempDirectory("wallpaper-fallback").toFile();
        File missingCache = new File(dir, "lan_not-downloaded.jpg");
        File theme = image(dir, "theme.jpg");
        assertEquals(theme, WallpaperFallbackPolicy.startupCandidate(
                Collections.singletonList(missingCache), Collections.singletonList(theme)));
    }

    @Test
    public void coldStartHasNoCandidateWhenNeitherCacheNorThemeIsUsable() throws Exception {
        File dir = Files.createTempDirectory("wallpaper-fallback").toFile();
        assertNull(WallpaperFallbackPolicy.startupCandidate(
                Collections.singletonList(new File(dir, "missing.jpg")), Collections.emptyList()));
    }

    @Test
    public void emptyManifestKeepsTheCurrentFrameAndWaitsForAReplacement() throws Exception {
        File dir = Files.createTempDirectory("wallpaper-fallback").toFile();
        File restored = image(dir, "lan_restored.jpg");
        assertTrue(WallpaperFallbackPolicy.shouldKeepCurrentFrame(true, Collections.emptyList()));
        assertFalse(WallpaperFallbackPolicy.shouldKeepCurrentFrame(false, Collections.emptyList()));
        assertFalse(WallpaperFallbackPolicy.shouldKeepCurrentFrame(true, Collections.singletonList(restored)));
        assertTrue(WallpaperFallbackPolicy.shouldWaitForLanImage(Collections.emptyList()));
        assertFalse(WallpaperFallbackPolicy.shouldWaitForLanImage(Arrays.asList(restored)));
    }
}

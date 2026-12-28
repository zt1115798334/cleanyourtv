package com.gathin.tvhome;
import org.junit.Test;import java.util.*;import static org.junit.Assert.*;
public class LanWallpaperCachePolicyTest {
 @Test public void defaultsAndDecimalMbConversion(){assertEquals(8,LanWallpaperCachePolicy.DEFAULT_COUNT);assertEquals(128,LanWallpaperCachePolicy.DEFAULT_MB);assertEquals(256_000_000L,LanWallpaperCachePolicy.bytesForMB(256));assertTrue(LanWallpaperCachePolicy.bytesForMB(32)>=30L*1024*1024);}
 @Test public void clampsSettings(){assertEquals(1,LanWallpaperCachePolicy.clampCount(-1));assertEquals(20,LanWallpaperCachePolicy.clampCount(99));assertEquals(32,LanWallpaperCachePolicy.clampMB(0));assertEquals(256,LanWallpaperCachePolicy.clampMB(999));}
 @Test public void readsLegacyAndMalformedPreferencesSafely(){assertEquals(64,LanWallpaperCachePolicy.readBoundedInt(64,128,32,256));assertEquals(256,LanWallpaperCachePolicy.readBoundedInt("999",128,32,256));assertEquals(128,LanWallpaperCachePolicy.readBoundedInt("bad",128,32,256));assertEquals(8,LanWallpaperCachePolicy.readBoundedInt(null,8,1,20));}
 @Test public void migratesLegacyBinaryMiBToDecimalMB(){assertEquals(67,LanWallpaperCachePolicy.legacyMiBToMB(64));assertEquals(105,LanWallpaperCachePolicy.legacyMiBToMB(100));}
 @Test public void evictsLruUntilBothCountAndBytesFit(){
  List<LanWallpaperCachePolicy.Entry> e=Arrays.asList(new LanWallpaperCachePolicy.Entry("old",40,1),new LanWallpaperCachePolicy.Entry("middle",40,2),new LanWallpaperCachePolicy.Entry("new",40,3));
  assertEquals(Arrays.asList("old"),LanWallpaperCachePolicy.evictionCandidates(e,8,80,null));
  assertEquals(Arrays.asList("old"),LanWallpaperCachePolicy.evictionCandidates(e,2,256,null));
 }
 @Test public void preservesActiveFileDuringEviction(){
  List<LanWallpaperCachePolicy.Entry> e=Arrays.asList(new LanWallpaperCachePolicy.Entry("old",40,1),new LanWallpaperCachePolicy.Entry("active",40,2),new LanWallpaperCachePolicy.Entry("new",40,3));
  assertEquals(Arrays.asList("old","new"),LanWallpaperCachePolicy.evictionCandidates(e,1,30,"active"));
 }
}

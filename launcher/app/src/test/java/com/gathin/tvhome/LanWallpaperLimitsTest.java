package com.gathin.tvhome;
import org.junit.Test;import static org.junit.Assert.*;
public class LanWallpaperLimitsTest {
 @Test public void exactlyThirtyMiBIsAllowed(){assertTrue(LanWallpaperLimits.acceptsImageSize(30L*1024*1024));}
 @Test public void oneByteOverThirtyMiBIsRejected(){assertFalse(LanWallpaperLimits.acceptsImageSize(30L*1024*1024+1));}
 @Test public void emptyAndNegativeSizesAreRejected(){assertFalse(LanWallpaperLimits.acceptsImageSize(0));assertFalse(LanWallpaperLimits.acceptsImageSize(-1));}
}

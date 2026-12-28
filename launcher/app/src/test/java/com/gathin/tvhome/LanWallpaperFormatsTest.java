package com.gathin.tvhome;
import org.junit.Test;import static org.junit.Assert.*;
public class LanWallpaperFormatsTest {
 private byte[] jpeg(){return new byte[]{(byte)255,(byte)216,(byte)255,0};}
 private byte[] png(){return new byte[]{(byte)137,'P','N','G',13,10,26,10,0};}
 private byte[] webp(){return new byte[]{'R','I','F','F',0,0,0,0,'W','E','B','P'};}
 @Test public void extensionsAreCaseInsensitive(){for(String s:new String[]{"a.jpg","a.JPEG","a.PNG","a.WeBp"})assertTrue(LanWallpaperFormats.isSupportedExtension(s));assertFalse(LanWallpaperFormats.isSupportedExtension("a.gif"));}
 @Test public void signatureAndMimeMustMatchEachFormat(){
  assertTrue(LanWallpaperFormats.isValidPayload("A.JPG","image/jpeg; charset=binary",jpeg(),jpeg().length));
  assertTrue(LanWallpaperFormats.isValidPayload("a.png","IMAGE/PNG",png(),png().length));
  assertTrue(LanWallpaperFormats.isValidPayload("a.WEBP","image/webp",webp(),webp().length));
  assertFalse(LanWallpaperFormats.isValidPayload("a.jpg","image/png",png(),png().length));
 }
 @Test public void missingOrGenericMimeStillRequiresMatchingMagic(){assertTrue(LanWallpaperFormats.isValidPayload("a.webp",null,webp(),webp().length));assertTrue(LanWallpaperFormats.isValidPayload("a.webp","application/octet-stream",webp(),webp().length));assertFalse(LanWallpaperFormats.isValidPayload("a.webp","text/html",webp(),webp().length));}
}

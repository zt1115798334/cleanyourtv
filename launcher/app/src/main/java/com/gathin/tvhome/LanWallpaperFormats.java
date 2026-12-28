package com.gathin.tvhome;
import java.util.Locale;
final class LanWallpaperFormats {
    private LanWallpaperFormats() {}
    static boolean isSupportedExtension(String path){
        if(path==null)return false;String v=path;int q=v.indexOf('?');if(q>=0)v=v.substring(0,q);
        int h=v.indexOf('#');if(h>=0)v=v.substring(0,h);v=v.toLowerCase(Locale.ROOT);
        return v.endsWith(".jpg")||v.endsWith(".jpeg")||v.endsWith(".png")||v.endsWith(".webp");
    }
    static boolean isAllowedDeclaredMime(String mime){
        String m=normalize(mime);
        return m==null||m.equals("application/octet-stream")||m.equals("image/jpeg")||m.equals("image/jpg")
                ||m.equals("image/pjpeg")||m.equals("image/png")||m.equals("image/webp");
    }
    static boolean mimeMatchesExtension(String path,String mime){
        if(!isSupportedExtension(path)||!isAllowedDeclaredMime(mime))return false;
        String m=normalize(mime);if(m==null||m.equals("application/octet-stream"))return true;
        String expected=expectedMime(path);
        return (m.equals("image/jpg")||m.equals("image/pjpeg"))?expected.equals("image/jpeg"):expected.equals(m);
    }
    static boolean isValidPayload(String path,String mime,byte[] header,int length){
        if(!mimeMatchesExtension(path,mime)||header==null)return false;
        String detected=detectMime(header,length);return detected!=null&&expectedMime(path).equals(detected);
    }
    static String detectMime(byte[] b,int n){
        if(b==null)return null;
        if(n>=3&&(b[0]&255)==0xff&&(b[1]&255)==0xd8&&(b[2]&255)==0xff)return "image/jpeg";
        if(n>=8&&(b[0]&255)==0x89&&b[1]=='P'&&b[2]=='N'&&b[3]=='G'&&b[4]==13&&b[5]==10&&b[6]==26&&b[7]==10)return "image/png";
        if(n>=12&&b[0]=='R'&&b[1]=='I'&&b[2]=='F'&&b[3]=='F'&&b[8]=='W'&&b[9]=='E'&&b[10]=='B'&&b[11]=='P')return "image/webp";
        return null;
    }
    private static String expectedMime(String p){
        String v=p.toLowerCase(Locale.ROOT);
        if(v.endsWith(".jpg")||v.endsWith(".jpeg"))return "image/jpeg";
        if(v.endsWith(".png"))return "image/png";if(v.endsWith(".webp"))return "image/webp";return "";
    }
    private static String normalize(String mime){
        if(mime==null||mime.trim().isEmpty())return null;int i=mime.indexOf(';');
        String v=(i>=0?mime.substring(0,i):mime).trim().toLowerCase(Locale.ROOT);return v.isEmpty()?null:v;
    }
}

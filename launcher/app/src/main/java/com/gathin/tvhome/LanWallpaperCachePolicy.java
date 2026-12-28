package com.gathin.tvhome;
import java.util.*;
final class LanWallpaperCachePolicy {
    static final int DEFAULT_COUNT=8, MIN_COUNT=1, MAX_COUNT=20;
    static final int DEFAULT_MIB=128, MIN_MIB=30, MAX_MIB=256;
    static final long BYTES_PER_MIB=1024L*1024L;
    private LanWallpaperCachePolicy() {}
    static int clampCount(int v){return Math.max(MIN_COUNT,Math.min(MAX_COUNT,v));}
    static int clampMiB(int v){return Math.max(MIN_MIB,Math.min(MAX_MIB,v));}
    static long bytesForMiB(int v){return (long)clampMiB(v)*BYTES_PER_MIB;}
    static int readBoundedInt(Object raw,int fallback,int min,int max){
        int v=fallback;
        if(raw instanceof Number)v=((Number)raw).intValue();
        else if(raw instanceof String)try{v=Integer.parseInt(((String)raw).trim());}catch(NumberFormatException ignored){}
        return Math.max(min,Math.min(max,v));
    }
    static final class Entry {
        final String name; final long bytes,lastModified;
        Entry(String n,long b,long m){name=n;bytes=Math.max(0,b);lastModified=m;}
    }
    static List<String> evictionCandidates(List<Entry> entries,int maxCount,long maxBytes,String protectedName){
        List<Entry> ordered=new ArrayList<>(entries);
        ordered.sort(Comparator.comparingLong((Entry e)->e.lastModified).thenComparing(e->e.name));
        long bytes=0;for(Entry e:ordered)bytes+=e.bytes;
        int count=ordered.size();List<String> remove=new ArrayList<>();
        for(Entry e:ordered){
            if(count<=maxCount&&bytes<=maxBytes)break;
            if(e.name.equals(protectedName))continue;
            remove.add(e.name);count--;bytes-=e.bytes;
        }
        return remove;
    }
}

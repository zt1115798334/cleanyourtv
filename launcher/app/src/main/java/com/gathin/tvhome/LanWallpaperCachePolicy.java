package com.gathin.tvhome;
import java.util.*;
/** Pure-Java bounds and LRU eviction policy. Cache capacity uses decimal MB (1 MB = 1,000,000 bytes). */
final class LanWallpaperCachePolicy {
    static final int DEFAULT_COUNT=8, MIN_COUNT=1, MAX_COUNT=20;
    static final int DEFAULT_MB=128, MIN_MB=32, MAX_MB=256;
    static final long BYTES_PER_MB=1_000_000L;
    private LanWallpaperCachePolicy() {}
    static int clampCount(int v){return Math.max(MIN_COUNT,Math.min(MAX_COUNT,v));}
    static int clampMB(int v){return Math.max(MIN_MB,Math.min(MAX_MB,v));}
    static long bytesForMB(int v){return (long)clampMB(v)*BYTES_PER_MB;}
    static int readBoundedInt(Object raw,int fallback,int min,int max){
        long value=fallback;
        if(raw instanceof Number)value=((Number)raw).longValue();
        else if(raw instanceof String)try{value=Long.parseLong(((String)raw).trim());}catch(NumberFormatException ignored){}
        return (int)Math.max(min,Math.min(max,value));
    }
    /** Convert a value persisted by the previous release, where the UI said MB but code used MiB. */
    static int legacyMiBToMB(int oldMiB){return clampMB((int)Math.round(Math.max(32,Math.min(100,oldMiB))*1024.0*1024.0/1_000_000.0));}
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

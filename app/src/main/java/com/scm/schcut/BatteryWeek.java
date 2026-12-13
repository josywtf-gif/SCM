package com.scm.schcut;

import java.util.Map;
import java.util.TreeMap;

/** Hourly buckets keep a bounded rolling 168-hour history. */
final class BatteryWeek {
    static final long HOUR=3600000L, WINDOW=168*HOUR;
    static final class Bucket {
        long on,off,discharge;
        double used,charged,rateUsed;
    }
    static final class Summary {
        double used,charged,rateUsed;
        long on,off,discharge;
        long observed(){return on+off;}
        double hourly(){return BatteryUsage.hourly(rateUsed,discharge);}
    }
    static long hour(long wall){return Math.floorDiv(wall,HOUR)*HOUR;}
    private final TreeMap<Long,Bucket> buckets=new TreeMap<>();
    Map<Long,Bucket> buckets(){return buckets;}
    Bucket at(long time){return buckets.computeIfAbsent(hour(time),k->new Bucket());}
    void prune(long now){
        long first=hour(now-WINDOW),last=hour(now);
        buckets.headMap(first,false).clear();
        buckets.tailMap(last,false).clear();
    }
    void interval(long from,long to,boolean screenOn,boolean plugged,int oldLevel,int newLevel){
        if(to<from||oldLevel<0||oldLevel>100||newLevel<0||newLevel>100)return;
        long start=Math.max(from,to-WINDOW);
        for(long cursor=start;cursor<to;){
            long end=Math.min(to,hour(cursor)+HOUR);
            Bucket b=at(cursor);
            if(screenOn)b.on+=end-cursor;else b.off+=end-cursor;
            if(!plugged)b.discharge+=end-cursor;
            cursor=end;
        }
        // Count actual percentage-point changes only in the relevant power state.
        // Attribute a level transition to the observation time, not every hour it spans.
        int delta=newLevel-oldLevel;
        if(plugged&&delta>0)at(to).charged+=delta;
        if(!plugged&&delta<0){
            Bucket b=at(to);b.used-=delta;
            // Legacy totals have no matching discharge duration. Rate uses only
            // consumption observed with the new duration counter.
            if(to>from)b.rateUsed-=delta;
        }
        prune(to);
    }
    Summary summary(long now){
        Summary result=new Summary();
        long cutoff=now-WINDOW;
        for(Map.Entry<Long,Bucket> entry:buckets.entrySet()){
            long start=entry.getKey();
            if(start>now||start+HOUR<=cutoff)continue;
            // Only the oldest partial hour is estimated; all complete buckets are exact.
            double fraction=Math.min(1d,Math.max(0d,(start+HOUR-cutoff)/(double)HOUR));
            Bucket b=entry.getValue();
            result.on+=Math.round(b.on*fraction);result.off+=Math.round(b.off*fraction);
            result.used+=b.used*fraction;result.charged+=b.charged*fraction;
            result.discharge+=Math.round(b.discharge*fraction);result.rateUsed+=b.rateUsed*fraction;
        }
        return result;
    }
}

package com.scm.schcut;

import java.util.*;
import java.util.regex.*;

// BatteryStats is cumulative; device components overlap with UID attribution.
final class BatteryUsage {
    static final String TOTAL="total", CAPACITY="capacity";
    private static final String NUM="([0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)";
    private static final Pattern HEADER=Pattern.compile("Capacity:\\s*"+NUM+"\\s*,\\s*Computed drain:\\s*"+NUM,Pattern.CASE_INSENSITIVE);
    private static final Pattern UID=Pattern.compile("^uid\\s+(\\S+):\\s*"+NUM,Pattern.CASE_INSENSITIVE);
    private static final Pattern UID_STATE=Pattern.compile("(?:^|\\s)(fg|bg|fgs|cached):\\s*"+NUM+"(?=\\s|$)");
    private static final Pattern COMPONENT=Pattern.compile("^([^:]+):\\s*"+NUM+"(?:\\s|$)");
    static Map<String,Double> parse(String dump){
        Map<String,Double> out=new HashMap<>();
        boolean section=false, users=false;
        for(String raw:dump.split("\\r?\\n")){
            String line=raw.trim();
            if(line.contains("Estimated power use (mAh)")){if(section)break;section=true;continue;}
            if(!section)continue;
            Matcher h=HEADER.matcher(line);
            if(h.find()){out.put(CAPACITY,Double.parseDouble(h.group(1)));out.put(TOTAL,Double.parseDouble(h.group(2)));continue;}
            if(line.isEmpty()){if(out.containsKey(TOTAL))break;continue;}
            Matcher u=UID.matcher(line);
            if(u.find()){
                users=true;String id=u.group(1);out.put("uid:"+id,Double.parseDouble(u.group(2)));
                String suffix=line.substring(u.end());int details=suffix.indexOf('(');if(details>=0)suffix=suffix.substring(0,details);
                Matcher state=UID_STATE.matcher(suffix);
                while(state.find())out.put("state:"+id+":"+state.group(1),Double.parseDouble(state.group(2)));
                continue;
            }
            if(line.startsWith("User ")) {users=true;continue;}
            if(users||line.equals("Global"))continue;
            Matcher c=COMPONENT.matcher(line);
            if(c.find()){
                String key=c.group(1).trim();
                // Process/screen-state breakdowns overlap their parent component.
                if(!key.contains("(")&&!key.contains("[")&&!key.equalsIgnoreCase("capacity"))
                    out.put("component:"+key,Double.parseDouble(c.group(2)));
            }
        }
        if(!out.containsKey(TOTAL)||!out.containsKey(CAPACITY)||out.get(CAPACITY)<=0)
            throw new IllegalArgumentException("Android не предоставил совместимую статистику батареи");
        return out;
    }
    static boolean restarted(Map<String,Double> before,Map<String,Double> now){
        return now.getOrDefault(TOTAL,0d)+0.05<before.getOrDefault(TOTAL,0d);
    }
    static void accumulate(Map<String,Double> sum,Map<String,Double> before,Map<String,Double> now){
        if(restarted(before,now))return;
        for(Map.Entry<String,Double> e:now.entrySet()){
            if(CAPACITY.equals(e.getKey()))continue;
            if(e.getKey().startsWith("state:")&&!before.containsKey(e.getKey())&&before.containsKey("uid:"+e.getKey().substring(6,e.getKey().lastIndexOf(':'))))continue;
            double delta=e.getValue()-before.getOrDefault(e.getKey(),0d);
            if(delta>0&&Double.isFinite(delta))sum.merge(e.getKey(),delta,Double::sum);
        }
    }
    // Normalize only the display snapshot, not cumulative baselines. If the
    // same entity appears under two aliases, keep the larger estimate, not their sum.
    static Map<String,Double> uniqueRows(Map<String,Double> source){
        Map<String,Double> result=new HashMap<>();
        for(Map.Entry<String,Double> entry:source.entrySet()){
            String key=entry.getKey();
            if(key.startsWith("component:")){
                String original=key.substring(10),name=original.toLowerCase(Locale.ROOT);
                switch(name){
                    case "display":name="screen";break;
                    case "wi-fi":name="wifi";break;
                    case "mobile radio":case "cell":name="mobile_radio";break;
                    case "sensors":name="sensor";break;
                    case "screen":case "cpu":case "gpu":case "wifi":case "mobile_radio":case "sensor":case "bluetooth":case "gps":case "camera":case "audio":case "video":case "idle":case "wakelock":case "flashlight":case "phone":case "ambient_display":case "system_services":break;
                    default:name=original;break;
                }
                key="component:"+name;
            }else if(key.startsWith("uid:")){
                int id=uid(key.substring(4));if(id>=0)key="uid:"+id;
            }else if(key.startsWith("state:")){
                int colon=key.lastIndexOf(':');
                if(colon>6){int id=uid(key.substring(6,colon));if(id>=0)key="state:"+id+key.substring(colon);}
            }
            result.merge(key,entry.getValue(),Math::max);
        }
        return result;
    }
    // Every positive reported delta is meaningful; zero and invalid values are excluded.
    static boolean visibleApp(double amount){
        return Double.isFinite(amount)&&amount>0d;
    }
    static double dischargeWatts(int microamps,int millivolts){
        if(microamps==Integer.MIN_VALUE||microamps>=0||millivolts<=0)return Double.NaN;
        return -(double)microamps*millivolts/1000000000d;
    }
    // Share of the observed net battery loss, not the display's own power.
    // Quantized readings can temporarily rise; do not fabricate shares in that case.
    static double screenShare(int loss,int otherLoss){
        if(loss<0||otherLoss<0||(long)loss+otherLoss<=0)return Double.NaN;
        return 100d*loss/((long)loss+otherLoss);
    }
    // A timeline interval is solid only if the entire elapsed interval was
    // observed in one screen state; gaps and mixed intervals remain unknown.
    static int screenInterval(long elapsed,long on,long off){
        if(elapsed<=0||on<0||off<0)return -1;
        if(on==elapsed&&off==0)return 1;
        if(off==elapsed&&on==0)return 0;
        return -1;
    }
    // Reconstruct wall labels from the stored session anchor, even when frozen.
    static long graphWallTime(long wallAnchor,long elapsedAnchor,long elapsed){
        if(wallAnchor<=0||elapsedAnchor<0||elapsed<0||elapsed>elapsedAnchor)return -1;
        long age=elapsedAnchor-elapsed;
        return age>wallAnchor?-1:wallAnchor-age;
    }
    static final long MIN_RATE_TIME=600000;
    // Do not turn short, quantized battery observations into hourly forecasts.
    static double hourly(double loss,long millis){
        if(millis<MIN_RATE_TIME||!Double.isFinite(loss)||loss<0)return Double.NaN;
        return loss*3600000d/millis;
    }
    // Reject invalid levels, rebooted monotonic clocks and major wall-clock discontinuities.
    static long sessionDuration(int start,int end,long startElapsed,long endElapsed,long startWall,long endWall){
        if(start<0||start>100||end<0||end>100||startElapsed<0||startWall<0)return 0;
        long duration=endElapsed-startElapsed;
        if(duration<=0||Math.abs((endWall-startWall)-duration)>120000)return 0;
        return duration;
    }
    static int uid(String name){
        try{
            if(!name.startsWith("u"))return Integer.parseInt(name);
            int i=1;while(i<name.length()&&Character.isDigit(name.charAt(i)))i++;
            int user=Integer.parseInt(name.substring(1,i));
            char type=name.charAt(i);int id=Integer.parseInt(name.substring(i+1));
            if(type=='a')id+=10000;else if(type=='i')id+=99000;else if(type!='s')return -1;
            return user*100000+id;
        }catch(RuntimeException e){return -1;}
    }
}

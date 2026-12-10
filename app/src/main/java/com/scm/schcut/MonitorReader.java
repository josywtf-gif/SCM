package com.scm.schcut;

import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

/** Shizuku shell process, read-only metrics and management of SCM's own monitor tile. */
public final class MonitorReader extends IMonitorReader.Stub {
    private static final String COMPONENT="com.scm.schcut/com.scm.schcut.MonitorTile";
    private long[] lastCpu;
    private static final Pattern CPU_TEMP=Pattern.compile("Temperature\\{mValue=([-+0-9.Ee]+),\\s*mType=0(?:,|\\})");
    private static final Pattern TOTAL=Pattern.compile("(?m)^\\s*([0-9]+(?:\\.[0-9]+)?)%\\s+TOTAL\\b");
    private static String command(String... args)throws Exception{
        Process p=new ProcessBuilder(args).redirectErrorStream(true).start();
        try{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=p.getInputStream()){
                byte[] buf=new byte[4096];long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
                while(true){
                    int available=in.available();
                    if(available>0){
                        int n=in.read(buf,0,Math.min(available,buf.length));if(n<0)break;
                        out.write(buf,0,n);if(out.size()>262144)throw new IOException("Output limit");
                    }else if(!p.isAlive())break;
                    else Thread.sleep(15);
                    if(System.nanoTime()>end)throw new IOException("Timeout");
                }
            }
            if(!p.waitFor(1,TimeUnit.SECONDS)||p.exitValue()!=0)throw new IOException("Command failed");
            return out.toString("UTF-8").trim();
        }finally{p.destroyForcibly();}
    }
    @Override public boolean hasTile(int user){
        try{
            if(user<0)throw new IllegalArgumentException("Invalid user");
            String raw=command("/system/bin/settings","--user",String.valueOf(user),"get","secure","sysui_qs_tiles");
            for(String item:raw.split(",")){
                String spec=item.trim();
                if(spec.equals("custom("+COMPONENT+")")||spec.equals("custom(com.scm.schcut/.MonitorTile)"))return true;
            }
            return false;
        }catch(Exception e){throw new IllegalStateException(e.getMessage());}
    }
    @Override public void setTile(int user,boolean enabled){
        try{
            if(!String.valueOf(user).equals(command("/system/bin/am","get-current-user")))throw new IllegalStateException("Неверный пользователь");
            command("/system/bin/cmd","statusbar",enabled?"add-tile":"remove-tile",COMPONENT);
        }catch(Exception e){throw new IllegalStateException(e.getMessage());}
    }
    static long[] parseCpu(String line){
        if(line==null)return null;
        String[] parts=line.trim().split("\\s+");
        if(parts.length<5||!"cpu".equals(parts[0]))return null;
        try{
            long total=0,idle=0;
            for(int i=1;i<Math.min(parts.length,9);i++){
                long n=Long.parseLong(parts[i]);if(n<0)return null;
                total+=n;if(i==4||i==5)idle+=n;
            }
            return new long[]{total,idle};
        }catch(NumberFormatException e){return null;}
    }
    private double cpuLoad(){
        try(BufferedReader r=new BufferedReader(new FileReader("/proc/stat"))){
            long[] now=parseCpu(r.readLine());
            if(now!=null){
                long[] before=lastCpu;lastCpu=now;
                if(before==null)return Double.NaN;
                long total=now[0]-before[0],idle=now[1]-before[1];
                if(total>0&&idle>=0&&idle<=total)return 100.0*(total-idle)/total;
                return Double.NaN;
            }
        }catch(Exception ignored){}
        lastCpu=null;
        try{
            Matcher m=TOTAL.matcher(command("/system/bin/dumpsys","-t","2","cpuinfo"));
            if(m.find()){double v=Double.parseDouble(m.group(1));if(v>=0&&v<=100)return v;}
        }catch(Exception ignored){}
        return Double.NaN;
    }
    private static String line(File file)throws IOException{
        try(BufferedReader r=new BufferedReader(new FileReader(file))){return r.readLine();}
    }
    static double temperature(double v){
        if(Math.abs(v)>1000)v/=1000;
        return Double.isFinite(v)&&v>=-20&&v<=150?v:Double.NaN;
    }
    private double cpuTemperature(){
        double max=Double.NaN;
        File[] zones=new File("/sys/class/thermal").listFiles();
        if(zones!=null)for(File zone:zones){
            if(!zone.getName().startsWith("thermal_zone"))continue;
            try{
                String name=line(new File(zone,"type")).trim().toLowerCase(Locale.ROOT);
                if(!name.matches("cpu(?:[0-9_\\-].*|)|cpu.*cluster.*|cpuss.*|apc[0-9_\\-].*"))continue;
                double v=temperature(Double.parseDouble(line(new File(zone,"temp")).trim()));
                if(Double.isFinite(v))max=Double.isNaN(max)?v:Math.max(max,v);
            }catch(Exception ignored){}
        }
        if(Double.isFinite(max))return max;
        try{
            Matcher m=CPU_TEMP.matcher(command("/system/bin/dumpsys","-t","2","thermalservice"));
            while(m.find()){
                double v=temperature(Double.parseDouble(m.group(1)));
                if(Double.isFinite(v))max=Double.isNaN(max)?v:Math.max(max,v);
            }
        }catch(Exception ignored){}
        return max;
    }
    private double gpuLoad(){
        try{
            String value=line(new File("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")).trim();
            Matcher match=Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\s*%?$").matcher(value);
            if(match.matches()){double n=Double.parseDouble(match.group(1));if(n>=0&&n<=100)return n;}
        }catch(Exception ignored){}
        try{
            String[] parts=line(new File("/sys/class/kgsl/kgsl-3d0/gpubusy")).trim().split("\\s+");
            if(parts.length==2){
                double busy=Double.parseDouble(parts[0]),total=Double.parseDouble(parts[1]);
                if(total>0&&busy>=0&&busy<=total)return 100*busy/total;
            }
        }catch(Exception ignored){}
        return Double.NaN;
    }
    @Override public String sample(int mask){
        double temp=MonitorOptions.has(mask,MonitorOptions.CPU_TEMP)?cpuTemperature():Double.NaN;
        double load=Double.NaN;
        if(MonitorOptions.has(mask,MonitorOptions.CPU_LOAD))load=cpuLoad();else lastCpu=null;
        double gpu=MonitorOptions.has(mask,MonitorOptions.GPU_LOAD)?gpuLoad():Double.NaN;
        return format(temp)+"|"+format(load)+"|"+format(gpu);
    }
    private static String format(double v){return Double.isFinite(v)?String.format(Locale.ROOT,"%.0f",v):"—";}
    @Override public void destroy(){System.exit(0);}
}

package com.scm.schcut;

import java.io.*;
import java.nio.charset.StandardCharsets;

public final class BatteryReader extends IBatteryReader.Stub {
    @Override public String readUsage(){
        Process p=null;
        try{
            p=new ProcessBuilder("/system/bin/dumpsys","-t","12","batterystats","--usage").redirectErrorStream(true).start();
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=p.getInputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){
                    if(data.size()+n>400000)throw new IOException("Слишком большой отчёт Android");
                    data.write(buffer,0,n);
                }
            }
            if(p.waitFor()!=0)throw new IOException("Ошибка BatteryStats");
            String raw=new String(data.toByteArray(),StandardCharsets.UTF_8);
            // Validate before returning the report to the UI process.
            BatteryUsage.parse(raw);
            return raw;
        }catch(Exception e){throw new IllegalStateException(e.getMessage(),e);}
        finally{if(p!=null)p.destroyForcibly();}
    }
    @Override public void destroy(){System.exit(0);}
}

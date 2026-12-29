package com.scm.schcut;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

// Privileged entry point accepts only the two allowlisted Happ actions, never arbitrary shell text.
public final class AutomationShell extends IAutomationShell.Stub {
    @Override public String setHapp(int user, boolean enabled) {
        if(user<0) throw new IllegalArgumentException("Invalid user");
        String uri=enabled?"happ://connect_without_ui":"happ://disconnect_without_ui";
        try {
            java.lang.Process p=new ProcessBuilder("/system/bin/am","start","--user",String.valueOf(user),
                "-a","android.intent.action.VIEW","-d",uri,"-p","com.happproxy").redirectErrorStream(true).start();
            try {
                if(!p.waitFor(5,TimeUnit.SECONDS))throw new IllegalStateException("Happ не ответил");
                try(InputStream in=p.getInputStream()){
                    java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
                    byte[] buffer=new byte[1024];int count;
                    while((count=in.read(buffer))!=-1)data.write(buffer,0,count);
                    String output=new String(data.toByteArray(),StandardCharsets.UTF_8);
                    if(p.exitValue()!=0||output.contains("Error")||output.contains("Exception")||output.contains("Permission Denial"))
                        throw new IllegalStateException("Happ не принял команду");
                    return "Команда отправлена";
                }
            }finally{p.destroyForcibly();}
        }catch(Exception e){throw new IllegalStateException(e.getMessage()==null?"Ошибка Happ":e.getMessage());}
    }
    @Override public void destroy(){System.exit(0);}
}

package com.scm.schcut;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

// Only explicit package operations; no shell parsing, uninstall or data clearing.
public final class AppService extends IAppService.Stub {
    @Override public void change(int user,String pkg,int action){
        if(user<0||pkg==null||!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")||pkg.length()>255)
            throw new IllegalArgumentException("Неверный пакет или пользователь");
        if(action!=2&&action!=4&&("android".equals(pkg)||"com.scm.schcut".equals(pkg)||"moe.shizuku.privileged.api".equals(pkg)))
            throw new IllegalArgumentException("Пакет защищён");
        String id=Integer.toString(user);
        switch(action){
            case 0:
                execute("/system/bin/am","force-stop","--user",id,pkg);
                return;
            case 1:
            case 2:
                String expected=action==1?"disabled-user":"enabled";
                String output=execute("/system/bin/pm",action==1?"disable-user":"enable","--user",id,pkg);
                if(!output.contains("new state: "+expected))
                    throw new IllegalStateException("Android не подтвердил состояние: "+output);
                return;
            case 3:
            case 4:
                String suspended=execute("/system/bin/pm",action==3?"suspend":"unsuspend","--user",id,pkg);
                if(!suspended.contains("new suspended state: "+(action==3?"true":"false")))
                    throw new IllegalStateException("Android не подтвердил заморозку/разморозку: "+suspended);
                return;
            default:throw new IllegalArgumentException("Неизвестная операция");
        }
    }
    private static String execute(String... command){
        try{
            Process p=new ProcessBuilder(command).redirectErrorStream(true).start();
            try{
                if(!p.waitFor(8,TimeUnit.SECONDS))throw new IllegalStateException("Истекло время выполнения команды");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=p.getInputStream()){byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
                String text=new String(out.toByteArray(),StandardCharsets.UTF_8).trim();
                String lower=text.toLowerCase(java.util.Locale.ROOT);
                if(p.exitValue()!=0||lower.contains("exception")||lower.startsWith("error")||lower.startsWith("failure"))
                    throw new IllegalStateException(text.isEmpty()?"Код ошибки "+p.exitValue():text);
                return text;
            }finally{p.destroyForcibly();}
        }catch(Exception e){throw new IllegalStateException(e.getMessage(),e);}
    }
    @Override public void destroy(){System.exit(0);}
}

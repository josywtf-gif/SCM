package com.scm.schcut;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class AutomationShell extends IAutomationShell.Stub {
    @Override public String runAction(int user,int type,String value){
        if(user<0)throw new IllegalArgumentException("Invalid user");
        List<String> cmd=new ArrayList<>();
        switch(type){
            case 0:case 1:
                if(value.isEmpty()){
                    Collections.addAll(cmd,"/system/bin/am","start","--user",String.valueOf(user),"-a","android.intent.action.VIEW","-d",type==0?"happ://connect_without_ui":"happ://disconnect_without_ui","-p","com.happproxy");
                }else{
                    String[] parts=value.split("\\|",3);
                    if(parts.length!=3||!parts[0].matches("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+")||!parts[1].matches("[A-Za-z0-9_.$-]+"))
                        throw new IllegalArgumentException("Некорректная Activity VPN");
                    String uri=parts[2];
                    if(uri.length()>4096||!uri.isEmpty()&&(!uri.matches("[A-Za-z][A-Za-z0-9+.-]*:.*")||uri.startsWith("intent:")||uri.startsWith("file:")))throw new IllegalArgumentException("Некорректный URI VPN");
                    Collections.addAll(cmd,"/system/bin/am","start","--user",String.valueOf(user),"-a",parts[1],"-n",parts[0]);
                    if(!uri.isEmpty())Collections.addAll(cmd,"-d",uri);
                }
                break;
            case 2:case 3:
                Collections.addAll(cmd,"/system/bin/svc","wifi",type==2?"enable":"disable");break;
            case 5:
                int percent=Integer.parseInt(value);
                if(percent<0||percent>100)throw new IllegalArgumentException("Некорректная яркость");
                Collections.addAll(cmd,"/system/bin/settings","--user",String.valueOf(user),"put","system","screen_brightness",String.valueOf(Math.max(1,Math.round(percent*255/100f))));break;
            case 6:
                if(!value.matches("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+"))throw new IllegalArgumentException("Некорректное приложение");
                Collections.addAll(cmd,"/system/bin/am","start","--user",String.valueOf(user),"-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",value);break;
            case 7:
                if(value.length()>4096||!value.matches("[A-Za-z][A-Za-z0-9+.-]*:.*")||value.startsWith("intent:")||value.startsWith("file:"))throw new IllegalArgumentException("Некорректная ссылка");
                Collections.addAll(cmd,"/system/bin/am","start","--user",String.valueOf(user),"-a","android.intent.action.VIEW","-d",value);break;
            default:throw new IllegalArgumentException("Недоступное действие");
        }
        try{
            Process p=new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try{
                if(!p.waitFor(5,TimeUnit.SECONDS))throw new IllegalStateException("Нет ответа");
                try(InputStream in=p.getInputStream()){
                    ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int count;
                    while((count=in.read(buffer))!=-1)data.write(buffer,0,count);
                    String output=new String(data.toByteArray(),StandardCharsets.UTF_8);
                    if(p.exitValue()!=0||output.contains("Error")||output.contains("Exception")||output.contains("Permission Denial"))
                        throw new IllegalStateException("Система отклонила команду");
                    return "Команда отправлена";
                }
            }finally{p.destroyForcibly();}
        }catch(Exception e){throw new IllegalStateException(e.getMessage()==null?"Ошибка действия":e.getMessage());}
    }
    @Override public void destroy(){System.exit(0);}
}

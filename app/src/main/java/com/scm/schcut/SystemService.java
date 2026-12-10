package com.scm.schcut;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
public final class SystemService extends ISystemService.Stub {
    private static void check(int user,String table){
        if(user<0||!("system".equals(table)||"secure".equals(table)||"global".equals(table)))throw new IllegalArgumentException("Неверная таблица");
    }
    @Override public String list(int user,String table){check(user,table);return execute("/system/bin/settings","--user",String.valueOf(user),"list",table);}
    @Override public String displayInfo(String key){
        if(!"size".equals(key)&&!"density".equals(key))throw new IllegalArgumentException("Неверный параметр");
        return execute("/system/bin/wm",key).trim();
    }
    @Override public String read(int user,String table,String key){
        check(user,table);if(!SystemCatalog.editable(table,key,"0"))throw new IllegalArgumentException("Только чтение");
        return execute("/system/bin/settings","--user",String.valueOf(user),"get",table,key).trim();
    }
    @Override public void write(int user,String table,String key,String expected,String value,boolean restoring){
        check(user,table);
        if(!SystemCatalog.valid(table,key,value,restoring)||!SystemCatalog.numeric(expected))throw new IllegalArgumentException("Недопустимое значение");
        if(!SystemCatalog.equal(read(user,table,key),expected))throw new IllegalStateException("Значение изменилось. Обновите список.");
        execute("/system/bin/settings","--user",String.valueOf(user),"put",table,key,value);
        if(!SystemCatalog.equal(read(user,table,key),value))throw new IllegalStateException("Прошивка не подтвердила значение");
    }
    private static String execute(String... command){
        Process process=null;
        try{
            process=new ProcessBuilder(command).redirectErrorStream(true).start();final Process p=process;
            FutureTask<String> read=new FutureTask<>(()->{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=p.getInputStream()){
                    byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){
                        if(out.size()+n>320000)throw new IllegalStateException("Слишком большой ответ Android");out.write(buf,0,n);
                    }
                }return new String(out.toByteArray(),StandardCharsets.UTF_8);
            });
            Thread reader=new Thread(read,"scm-settings-read");reader.setDaemon(true);reader.start();
            if(!p.waitFor(8,TimeUnit.SECONDS))throw new IllegalStateException("Истекло время выполнения");
            String result=read.get(2,TimeUnit.SECONDS);String lower=result.trim().toLowerCase(java.util.Locale.ROOT);
            if(p.exitValue()!=0||lower.startsWith("error")||lower.startsWith("exception")||lower.startsWith("securityexception"))throw new IllegalStateException("Android отклонил запрос");
            return result;
        }catch(Exception e){throw new IllegalStateException(e.getMessage(),e);}finally{if(process!=null)process.destroyForcibly();}
    }
    @Override public void destroy(){System.exit(0);}
}

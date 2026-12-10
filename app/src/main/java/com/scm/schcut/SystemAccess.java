package com.scm.schcut;
import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;
final class SystemAccess {
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    static final class Entry {
        final String table,key,value;
        Entry(String t,String k,String v){table=t;key=k;value=v;}
        String id(){return table+"/"+key;}
        SystemCatalog.Spec spec(){return SystemCatalog.spec(table,key);}
        String title(){return spec()==null?key:spec().title;}
        String description(){return spec()==null?"":spec().description;}
        boolean editable(){return SystemCatalog.editable(table,key,value);}
        boolean toggle(){return SystemCatalog.toggle(table,key,value);}
        boolean checked(){return SystemCatalog.checked(table,key,value);}
        int category(){return SystemCatalog.category(table,key);}
    }
    interface Loaded{void done(List<Entry> entries,String error);}
    interface Changed{void done(String error);}
    private interface Job<T>{T run(ISystemService service,int user)throws Exception;}
    private static <T>T withService(Context c,Job<T> job)throws Exception{
        if(!RateController.ready())throw new IllegalStateException("Подключите Shizuku");
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(c,SystemService.class)).processNameSuffix("systemsettings").daemon(false).version(2);
        AtomicReference<ISystemService> service=new AtomicReference<>();CountDownLatch connected=new CountDownLatch(1);
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){service.set(ISystemService.Stub.asInterface(b));connected.countDown();}
            @Override public void onServiceDisconnected(ComponentName n){service.set(null);connected.countDown();}
        };
        boolean bound=false;try{
            Shizuku.bindUserService(args,connection);bound=true;
            if(!connected.await(10,TimeUnit.SECONDS)||service.get()==null)throw new IllegalStateException("Нет связи с Shizuku");
            return job.run(service.get(),android.os.Process.myUserHandle().hashCode());
        }finally{if(bound)try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
    }
    static void load(Context context,Loaded callback){
        Context c=context.getApplicationContext();WORK.execute(()->{
            List<Entry> result=new ArrayList<>();String failure=null;
            try{failure=withService(c,(service,user)->{
                StringBuilder errors=new StringBuilder();
                for(String table:new String[]{"system","secure","global"})try{
                    for(String line:service.list(user,table).split("\\r?\\n")){
                        int at=line.indexOf('=');if(at<=0)continue;String key=line.substring(0,at);
                        if(!key.matches("[A-Za-z0-9_.:-]+"))continue;
                        if(key.toLowerCase(Locale.ROOT).matches(".*(password|passwd|secret|token|credential|android_id|account|auth_key|private_key|serial_number).*"))continue;
                        Entry entry=new Entry(table,key,line.substring(at+1));
                        if(entry.toggle()||entry.editable()&&original(c,entry)!=null)result.add(entry);
                    }
                }catch(Exception e){errors.append(table).append(" — недоступно. ");}
                return errors.length()==0?null:errors.toString();
            });}catch(Exception e){failure=e.getMessage()==null?"Не удалось прочитать настройки":e.getMessage();}
            result.sort((a,b)->{int order=Boolean.compare(b.spec()!=null,a.spec()!=null);return order!=0?order:a.id().compareToIgnoreCase(b.id());});
            String error=failure;MAIN.post(()->callback.done(Collections.unmodifiableList(result),error));
        });
    }
    private static SharedPreferences backups(Context c){return c.getSharedPreferences("system_originals",Context.MODE_PRIVATE);}
    private static String backupKey(Entry e){return android.os.Process.myUserHandle().hashCode()+"/"+e.id();}
    static String original(Context c,Entry e){return backups(c).getString(backupKey(e),null);}
    static void change(Context context,Entry entry,String proposed,boolean restore,Changed callback){
        Context c=context.getApplicationContext();WORK.execute(()->{
            String failure=null;try{withService(c,(service,user)->{
                SharedPreferences prefs=backups(c);String k=backupKey(entry);String current=service.read(user,entry.table,entry.key);
                if(!SystemCatalog.equal(current,entry.value))throw new IllegalStateException("Значение изменилось. Обновите список.");
                String target=restore?prefs.getString(k,null):proposed;
                if(!SystemCatalog.valid(entry.table,entry.key,target,restore))throw new IllegalArgumentException("Недопустимое значение");
                if(!restore&&!prefs.contains(k)&&!prefs.edit().putString(k,current).commit())throw new IllegalStateException("Не удалось сохранить исходное значение");
                service.write(user,entry.table,entry.key,current,target,restore);
                if(restore&&!prefs.edit().remove(k).commit())throw new IllegalStateException("Значение восстановлено, но резервная запись не очищена");
                return null;
            });}catch(Exception e){failure=e.getMessage()==null?"Ошибка изменения":e.getMessage();}
            String error=failure;MAIN.post(()->callback.done(error));
        });
    }
}

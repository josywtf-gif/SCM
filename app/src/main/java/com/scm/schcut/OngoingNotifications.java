package com.scm.schcut;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import java.util.HashMap;
import java.util.UUID;

/** Common policy for notifications of explicitly enabled, ongoing SCM features. */
final class OngoingNotifications {
    private OngoingNotifications(){}
    // Scoped to the lifetime of an already running service. No polling, alarms,
    // notification listener access, or automatic service restart.
    static final class Keeper {
        private final Context context;
        private final Handler main=new Handler(Looper.getMainLooper());
        private final HashMap<Integer,Entry> entries=new HashMap<>();
        private String action;
        private boolean registered;
        private int sequence;
        private static final class Entry {
            final int token;
            final PendingIntent deleted;
            Notification notification;
            Runnable restore;
            Entry(int token,PendingIntent deleted){this.token=token;this.deleted=deleted;}
        }
        Keeper(Context context){this.context=context;}
        private final BroadcastReceiver receiver=new BroadcastReceiver(){
            @Override public void onReceive(Context c,Intent intent){
                if(!registered||!action.equals(intent.getAction()))return;
                int id=intent.getIntExtra("id",-1);
                Entry entry=entries.get(id);
                if(entry==null||entry.token!=intent.getIntExtra("token",-1))return;
                if(entry.restore!=null)main.removeCallbacks(entry.restore);
                entry.restore=()->restore(id,entry);
                main.postDelayed(entry.restore,800);
            }
        };
        private void open(){
            if(registered)return;
            action=context.getPackageName()+".NOTICE_DISMISSED."+UUID.randomUUID();
            IntentFilter filter=new IntentFilter(action);
            if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(receiver,filter);
            registered=true;
        }
        Notification keep(int id,Notification.Builder builder){
            open();forget(id);
            int token=++sequence;
            Intent intent=new Intent(action).setPackage(context.getPackageName()).putExtra("id",id).putExtra("token",token);
            PendingIntent deleted=PendingIntent.getBroadcast(context,token,intent,PendingIntent.FLAG_IMMUTABLE);
            Entry entry=new Entry(token,deleted);
            entry.notification=builder.setDeleteIntent(deleted).build();
            entries.put(id,entry);
            return entry.notification;
        }
        private void restore(int id,Entry entry){
            entry.restore=null;
            if(!registered||entries.get(id)!=entry)return;
            NotificationManager nm=context.getSystemService(NotificationManager.class);
            if(!nm.areNotificationsEnabled())return;
            NotificationChannel channel=nm.getNotificationChannel(entry.notification.getChannelId());
            if(channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return;
            for(android.service.notification.StatusBarNotification active:nm.getActiveNotifications())
                if(active.getId()==id&&active.getTag()==null)return;
            try{
                // A restored child notification must not alert as a new event.
                Notification restored=Notification.Builder.recoverBuilder(context,entry.notification)
                    .setGroup(context.getPackageName()+".restored."+id)
                    .setGroupSummary(false).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                    .setOnlyAlertOnce(true).build();
                nm.notify(id,restored);
            }catch(RuntimeException ignored){}
        }
        void forget(int id){
            Entry entry=entries.remove(id);
            if(entry==null)return;
            if(entry.restore!=null)main.removeCallbacks(entry.restore);
            entry.deleted.cancel();
        }
        void close(){
            for(Integer id:new java.util.ArrayList<>(entries.keySet()))forget(id);
            if(registered){registered=false;context.unregisterReceiver(receiver);}
            action=null;
        }
    }
    static void statusChannel(Context c,String id,String name){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm.getNotificationChannel(id)!=null)return;
        NotificationChannel channel=new NotificationChannel(id,name,NotificationManager.IMPORTANCE_HIGH);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }
    static Notification.Builder status(Context c,String id){
        Notification.Builder builder=new Notification.Builder(c,id)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(Notification.PRIORITY_HIGH)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true);
        if(Build.VERSION.SDK_INT>=31)
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder;
    }
}

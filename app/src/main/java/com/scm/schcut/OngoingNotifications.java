package com.scm.schcut;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/** Common policy for notifications of explicitly enabled, ongoing SCM features. */
final class OngoingNotifications {
    private OngoingNotifications(){}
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

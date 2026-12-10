package com.scm.schcut;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public final class MonitorTile extends TileService {
    @Override public void onTileAdded(){super.onTileAdded();MonitorAccess.record(this,true);}
    @Override public void onTileRemoved(){super.onTileRemoved();MonitorAccess.record(this,false);MonitorOverlay.stop(this);}
    @Override public void onStartListening(){super.onStartListening();refresh();}
    @Override public void onClick(){
        super.onClick();
        if(isLocked()){unlockAndRun(this::toggle);return;}
        toggle();
    }
    private void toggle(){
        if(MonitorOverlay.active()||MonitorOverlay.starting()){MonitorOverlay.stop(this);refresh();return;}
        if(!Settings.canDrawOverlays(this)||!RateController.ready()){
            Intent i=new Intent(this,MainActivity.class).putExtra("monitor_permission",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,41,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            else startActivityAndCollapse(i);
            return;
        }
        try{MonitorOverlay.start(this);}catch(Exception e){Toast.makeText(this,"Не удалось открыть мониторинг: "+e.getMessage(),Toast.LENGTH_LONG).show();}
        refresh();
    }
    private void refresh(){
        Tile t=getQsTile();if(t==null)return;
        t.setLabel("Мониторинг");
        t.setState(MonitorOverlay.active()?Tile.STATE_ACTIVE:MonitorOverlay.starting()?Tile.STATE_UNAVAILABLE:Tile.STATE_INACTIVE);
        if(Build.VERSION.SDK_INT>=29)t.setSubtitle(MonitorOverlay.active()?"Включён":"Выключен");
        t.updateTile();
    }
}

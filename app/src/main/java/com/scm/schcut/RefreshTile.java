package com.scm.schcut;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import android.content.Intent;
import android.app.PendingIntent;
import android.os.Build;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

public final class RefreshTile extends TileService {
    @Override public void onTileAdded() { super.onTileAdded(); RateController.recordTile(this, true); }
    @Override public void onTileRemoved() {
        super.onTileRemoved();
        RateController.recordTile(this, false);
        if (RateController.active(this) && RateController.ready() && !RateController.busy())
            RateController.syncTile(this, msg -> {});
    }
    private boolean listening;
    private final DisplayManager.DisplayListener displayListener=new DisplayManager.DisplayListener(){
        @Override public void onDisplayAdded(int id){}
        @Override public void onDisplayRemoved(int id){}
        @Override public void onDisplayChanged(int id){if(listening&&id==Display.DEFAULT_DISPLAY)refresh();}
    };
    @Override public void onStartListening(){
        super.onStartListening();
        if(!listening){listening=true;getSystemService(DisplayManager.class).registerDisplayListener(displayListener,new Handler(Looper.getMainLooper()));}
        refresh();
    }
    private void stopWatching(){
        if(listening){listening=false;getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);}
    }
    @Override public void onStopListening(){stopWatching();super.onStopListening();}
    @Override public void onDestroy(){stopWatching();super.onDestroy();}
    @Override public void onClick() {
        super.onClick();
        if (isLocked()) { unlockAndRun(this::perform); return; }
        perform();
    }
    private void perform() {
        if (!RateController.ready()) {
            Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
            else startActivityAndCollapse(i);
            return;
        }
        RateController.toggle(this, msg -> { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); refresh(); });
        refresh();
    }
    private void refresh() {
        Tile tile = getQsTile(); if (tile == null) return;
        boolean on = RateController.confirmed(this);
        tile.setLabel("Частота экрана");
        tile.setState(RateController.busy() ? Tile.STATE_UNAVAILABLE : on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(RateController.tileSubtitle(this));
        tile.updateTile();
    }
}

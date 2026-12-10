package com.scm.schcut;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import android.content.Intent;
import android.app.PendingIntent;
import android.os.Build;

public final class RefreshTile extends TileService {
    @Override public void onTileAdded() { super.onTileAdded(); RateController.recordTile(this, true); }
    @Override public void onTileRemoved() {
        super.onTileRemoved();
        RateController.recordTile(this, false);
        if (RateController.active(this) && RateController.ready() && !RateController.busy())
            RateController.syncTile(this, msg -> {});
    }
    @Override public void onStartListening() { super.onStartListening(); refresh(); }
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
        boolean on = RateController.active(this);
        tile.setLabel("Частота экрана");
        tile.setState(RateController.busy() ? Tile.STATE_UNAVAILABLE : on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(RateController.busy() ? "Переключение" : on ? "60 Гц • восстановить" : "Авто / исходная");
        tile.updateTile();
    }
}

package nl.larguspapio.largus;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The switch in the pulled-down notifications. */
public final class DutyTile extends TileService {
    @Override public void onStartListening() {
        Tile t = getQsTile(); if (t == null) return;
        t.setLabel("Largus"); t.setState(DutyService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setSubtitle(DutyService.running ? "Recording" : "Off duty"); t.updateTile();
    }
    @Override public void onClick() {
        if (DutyService.running) { DutyService.send(this, DutyService.STOP); return; }
        if (isLocked()) unlockAndRun(this::open); else open();
    }
    @SuppressLint({"StartActivityAndCollapseDeprecated", "deprecation"}) @SuppressWarnings("deprecation")
    private void open() {
        Intent i = new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE)); else startActivityAndCollapse(i);
    }
}

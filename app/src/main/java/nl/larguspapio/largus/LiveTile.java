package nl.larguspapio.largus;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The interpreter's switch in the pulled-down notifications. */
public final class LiveTile extends TileService {
    @Override public void onStartListening() {
        Tile t = getQsTile(); if (t == null) return;
        t.setLabel("Largus translator"); t.setState(LiveService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setSubtitle(LiveService.running ? "Translating" : "Off"); t.updateTile();
    }
    @Override public void onClick() {
        if (LiveService.running) { LiveService.stop(this); return; }
        if (isLocked()) unlockAndRun(this::open); else open();
    }
    @SuppressLint({"StartActivityAndCollapseDeprecated", "deprecation"}) @SuppressWarnings("deprecation")
    private void open() {
        Intent i = new Intent(this, StartActivity.class).setAction("live").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 4, i, PendingIntent.FLAG_IMMUTABLE)); else startActivityAndCollapse(i);
    }
}

package nl.larguspapio.largus;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Android lets an app open the microphone only while it is on screen, so the tile opens this clear window for a moment. */
public final class StartActivity extends Activity {
    private boolean gone;
    @Override protected void onResume() {
        super.onResume(); if (gone) return; gone = true;
        boolean live = "live".equals(getIntent().getAction()), may = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (live && may && !new Store(this).secret("gemini").isEmpty()) startForegroundService(new Intent(this, LiveService.class));
        else if (live) startActivity(new Intent(this, MainActivity.class).putExtra("live", true));
        else if (may) startForegroundService(new Intent(this, DutyService.class));
        else startActivity(new Intent(this, MainActivity.class).putExtra("duty", true));
        getWindow().getDecorView().postDelayed(this::finish, 300);
    }
}

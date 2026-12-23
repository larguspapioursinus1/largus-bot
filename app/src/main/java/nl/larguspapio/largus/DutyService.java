package nl.larguspapio.largus;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.quicksettings.TileService;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** On duty: records in the background in pieces of 5 minutes, turns each into text on the phone, then deletes the sound. Android shows it the whole time. */
public final class DutyService extends Service {
    static final String STOP = "stop", PAUSE = "pause", RESUME = "resume", CHANNEL = "duty", FINDS = "finds";
    static volatile boolean running;
    private static final int PIECE = 5 * 60000, QUIET = 900;
    private final Handler main = new Handler(Looper.getMainLooper()); private final ExecutorService work = Executors.newSingleThreadExecutor();
    private Store store; private MediaRecorder recorder; private File file; private int loudest, kept; private boolean paused, ending; private String trouble = "";
    private final Runnable meter = new Runnable() { @Override public void run() { if (recorder != null) { try { loudest = Math.max(loudest, recorder.getMaxAmplitude()); } catch (IllegalStateException ignored) { } main.postDelayed(this, 1000); } } };

    static void send(Context c, String action) { if (running) c.startService(new Intent(c, DutyService.class).setAction(action)); }
    static File folder(Context c) { File d = new File(c.getFilesDir(), "sound"); d.mkdirs(); return d; }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String action = i == null ? null : i.getAction();
        if (STOP.equals(action)) { end(); return START_NOT_STICKY; }
        if (PAUSE.equals(action)) { paused = true; cut(); tell(); return START_NOT_STICKY; }
        if (RESUME.equals(action)) { if (paused) { paused = false; record(); tell(); } return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        store = new Store(this); channels(this);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return START_NOT_STICKY; }
        try { startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); } catch (RuntimeException e) { stopSelf(); return START_NOT_STICKY; }
        running = true; tile(this);
        File[] left = folder(this).listFiles(); if (left != null) { Arrays.sort(left); for (File f : left) work.execute(() -> decipher(f)); }   // pieces of a run that was broken off
        LiveService.stop(this); record(); tell();
        return START_NOT_STICKY;
    }

    private void record() {
        if (ending || paused) return;
        file = new File(folder(this), System.currentTimeMillis() + ".m4a"); loudest = 0;
        MediaRecorder r = new MediaRecorder(this);
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioChannels(1); r.setAudioSamplingRate(16000); r.setAudioEncodingBitRate(32000); r.setMaxDuration(PIECE); r.setOutputFile(file);
            r.setOnInfoListener((x, what, extra) -> { if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED && x == recorder) { cut(); record(); } });
            r.setOnErrorListener((x, what, extra) -> { if (x == recorder) { cut(); main.postDelayed(this::record, 5000); } });
            r.prepare(); r.start(); recorder = r; trouble = ""; main.removeCallbacks(meter); main.postDelayed(meter, 500);
        } catch (IOException | RuntimeException e) { r.release(); file.delete(); trouble = "The microphone is in use elsewhere. Trying again."; tell(); main.removeCallbacksAndMessages(null); main.postDelayed(this::record, 30000); }
    }

    /** Ends the piece that is running and hands it on. */
    private void cut() {
        MediaRecorder r = recorder; File f = file; if (r == null) return;
        recorder = null; main.removeCallbacks(meter); boolean good = true;
        try { r.stop(); } catch (RuntimeException e) { good = false; } r.release();
        if (!good || loudest < QUIET) { f.delete(); return; }   // nothing was said
        work.execute(() -> decipher(f));
    }

    private void decipher(File f) {
        if (!f.exists()) return;
        try {
            String text = Transcriber.text(this, Uri.fromFile(f), store.get("language", "en-US")); f.delete();
            if (text.isEmpty()) return;
            String report = Extract.report(text); store.add("records", Store.item("name", "background", "text", text, "report", report)); kept++; trouble = "";
            if (report.startsWith("To do")) find(this, "Something to do was said", report);
        } catch (IOException e) {
            trouble = e.getMessage(); File[] all = folder(this).listFiles();
            if (all != null && all.length > 60) { Arrays.sort(all); all[0].delete(); }   // never more than 5 hours of sound that waits
        }
        main.post(this::tell);
    }

    private void end() {
        if (ending) return; ending = true; cut(); running = false; tile(this);
        if (store == null) { stopSelf(); return; }
        tell(); work.execute(() -> main.post(() -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }));   // after the last piece is read
    }

    private void tell() { if (store != null && (running || ending)) getSystemService(NotificationManager.class).notify(1, note()); }

    private Notification note() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE), stop = PendingIntent.getService(this, 1, new Intent(this, DutyService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        String text = !trouble.isEmpty() ? trouble : kept == 0 ? "Nothing written down yet" : kept == 1 ? "1 recording written down" : kept + " recordings written down";
        Notification.Builder b = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_bell).setContentTitle(ending ? "Largus is finishing the last recording" : paused ? "Largus has paused recording" : "Largus is recording").setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (!ending) b.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_bell), "Stop", stop).build());
        return b.build();
    }

    static void channels(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(CHANNEL, "On duty", NotificationManager.IMPORTANCE_LOW)); n.createNotificationChannel(new NotificationChannel(FINDS, "Mail and findings", NotificationManager.IMPORTANCE_DEFAULT));
    }
    static void find(Context c, String title, String text) {
        channels(c); NotificationManager n = c.getSystemService(NotificationManager.class); if (!n.areNotificationsEnabled()) return;
        n.notify((int) (System.currentTimeMillis() / 1000), new Notification.Builder(c, FINDS).setSmallIcon(R.drawable.ic_bell).setContentTitle(title).setContentText(text.replace('\n', ' ')).setStyle(new Notification.BigTextStyle().bigText(text)).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
    }
    static void tile(Context c) { TileService.requestListeningState(c, new ComponentName(c, DutyTile.class)); }

    @Override public void onDestroy() { if (recorder != null) { try { recorder.stop(); } catch (RuntimeException ignored) { } recorder.release(); recorder = null; } main.removeCallbacksAndMessages(null); work.shutdown(); running = false; tile(this); super.onDestroy(); }
}

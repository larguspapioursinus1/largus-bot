package nl.larguspapio.largus;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.quicksettings.TileService;
import android.util.Base64;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** The live interpreter: hears both people in the background, and says each line in the other language. Android shows it the whole time. */
public final class LiveService extends Service {
    private static final String STOP = "stop"; private static final int NOTE = 2, WAITING = 4;
    static volatile boolean running;
    private final Handler main = new Handler(Looper.getMainLooper()); private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Interpreter.Line> lines = new ArrayDeque<>(); private final StringBuffer all = new StringBuffer();
    private Store store; private Voice voice; private String mine, theirs, shown = "", trouble = ""; private volatile boolean deaf = true, hearing; private final AtomicInteger waiting = new AtomicInteger(); private boolean speaking;
    private final Runnable watch = new Runnable() { @Override public void run() {
        boolean call = getSystemService(AudioManager.class).getMode() == AudioManager.MODE_IN_CALL;
        if (call) trouble(CALL); else if (CALL.equals(trouble)) trouble("");
        main.postDelayed(this, 3000);
    } };
    private static final String CALL = "Android keeps the sound of a phone call on this phone from me. Put the call on another phone, on speaker.";

    static void stop(Context c) { if (running) c.startService(new Intent(c, LiveService.class).setAction(STOP)); }
    static void tile(Context c) { TileService.requestListeningState(c, new ComponentName(c, LiveTile.class)); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        store = new Store(this); DutyService.channels(this); mine = store.get("mine", "en"); theirs = store.get("theirs", "nl");
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return START_NOT_STICKY; }
        shown = "Introducing myself…";
        try { startForeground(NOTE, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); } catch (RuntimeException e) { stopSelf(); return START_NOT_STICKY; }
        running = hearing = true; tile(this); DutyService.send(this, DutyService.STOP); voice = new Voice(this);
        main.postDelayed(() -> { if (hearing) voice.say(Interpreter.opening(theirs), theirs, () -> { shown = "Listening for " + Interpreter.name(mine) + " and " + Interpreter.name(theirs); deaf = false; tell(); }); }, 1500);   // the phone's voice needs a moment to wake
        main.postDelayed(watch, 1000); new Thread(this::ear, "ear").start();
        return START_NOT_STICKY;
    }

    @SuppressLint("MissingPermission")   // looked at in onStartCommand
    private void ear() {
        AudioRecord r = null; Utterance u = new Utterance(); short[] frame = new short[Utterance.FRAME];
        try {
            int size = Math.max(AudioRecord.getMinBufferSize(Utterance.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), Utterance.RATE);
            r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Utterance.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size); r.startRecording();
            while (hearing) {
                if (r.read(frame, 0, frame.length) != frame.length) throw new IllegalStateException("short read");
                if (deaf) { u.clear(); continue; }   // while he speaks he must not hear himself
                short[] said = u.add(frame); if (said == null) continue;
                if (waiting.get() >= WAITING) { main.post(() -> trouble("That went too fast for me. Please pause a moment.")); continue; }
                waiting.incrementAndGet(); work.execute(() -> translate(said));
            }
        } catch (IllegalStateException | IllegalArgumentException e) { main.post(() -> trouble("The microphone is in use elsewhere. Stop me and start again.")); }
        finally { if (r != null) r.release(); }
    }

    private void translate(short[] said) {
        try {
            if (!hearing) return;
            String before = all.substring(Math.max(0, all.length() - 600)), answer = new Gemini(store.secret("gemini")).answer(Interpreter.ask(mine, theirs, before), "audio", Base64.encodeToString(Utterance.wav(said), Base64.NO_WRAP), "audio/wav");
            Interpreter.Line l = Interpreter.read(answer, mine, theirs); if (l == null) return;
            all.append(l.his ? "You: " : "They: ").append(l.heard).append("\n   ").append(l.said).append('\n');
            main.post(() -> { trouble = ""; shown = (l.his ? "You said, in " : "They said, in ") + Interpreter.name(l.to) + ": " + l.said; tell(); lines.add(l); next(); });
        } catch (IOException e) { String m = e.getMessage(); main.post(() -> trouble(m == null || m.contains("googleapis") ? "There is no connection. The last line was not translated." : m)); }
        finally { waiting.decrementAndGet(); }
    }

    /** One line at a time, on the main thread. */
    private void next() {
        if (speaking || !hearing) return; Interpreter.Line l = lines.poll(); if (l == null) { deaf = false; return; }
        if (!l.his && !store.on("tellMe", true)) { next(); return; }
        speaking = deaf = true; voice.say(l.said, l.to, () -> main.postDelayed(() -> { speaking = false; next(); }, 250));
    }

    private void trouble(String t) { if (t.equals(trouble)) return; trouble = t; tell(); }
    private void tell() { if (running) getSystemService(NotificationManager.class).notify(NOTE, note()); }
    private Notification note() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE), stop = PendingIntent.getService(this, 3, new Intent(this, LiveService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        String text = trouble.isEmpty() ? shown : trouble;
        return new Notification.Builder(this, DutyService.CHANNEL).setSmallIcon(R.drawable.ic_bell).setContentTitle("Largus is translating").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_bell), "Stop", stop).build()).build();
    }

    @Override public void onDestroy() {
        hearing = running = false; main.removeCallbacksAndMessages(null); work.shutdownNow(); if (voice != null) voice.close();
        if (all.length() > 0) store.add("records", Store.item("name", "translated talk", "text", all.toString().trim(), "report", ""));
        tile(this); super.onDestroy();
    }
}

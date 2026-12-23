package nl.larguspapio.largus;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.speech.SpeechRecognizer;
import java.io.IOException;

/** Tries every part on the phone itself and says what works. The report holds no key, no mail and nothing that was said. Call run off the main thread. */
final class FieldTest {
    interface Seen { void line(String text); }
    private final Context context; private final Store store; private final Seen seen; private final StringBuilder report = new StringBuilder(); private int good, bad;

    FieldTest(Context c, Seen s) { context = c; store = new Store(c); seen = s; }

    String run() {
        report.append("Largus field test\n").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append(", app ").append(version()).append('\n');
        boolean mic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        mark(mic, "Microphone allowed", "Tap Talk once and allow it");
        mark(context.getSystemService(NotificationManager.class).areNotificationsEnabled(), "Notifications allowed", "Allow them in the phone's settings for Largus");
        mark(SpeechRecognizer.isOnDeviceRecognitionAvailable(context), "Speech recognition on the phone", "Background recording cannot be written down on this phone");
        if (mic) { seen.line("Say something for 5 seconds, sir…"); hear(); }
        String key = store.secret("gemini");
        if (key.isEmpty()) mark(false, "Gemini key", "Add it in Settings. Conversation and the translator need it");
        else { Gemini g = new Gemini(key); mind(g); sound(g); }
        if (store.secret("mail").isEmpty()) note("Mailbox: not set up, skipped"); else { String m = new Brain(context).mail(); mark(!m.startsWith("The mailbox"), "Mailbox opens", "Check the address, app password and server"); }
        String end = good + " good, " + bad + " to mend."; report.append(end); seen.line(end); return report.toString();
    }

    @SuppressLint("MissingPermission")   // looked at in run
    private void hear() {
        AudioRecord r = null; int spoken = 0, top = 0;
        try {
            r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Utterance.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Utterance.RATE * 2); r.startRecording();
            Utterance u = new Utterance(); short[] f = new short[Utterance.FRAME];
            for (int i = 0; i < 5000 / 30; i++) { if (r.read(f, 0, f.length) != f.length) throw new IllegalStateException(); long sum = 0; for (short s : f) sum += Math.abs((int) s); top = Math.max(top, (int) (sum / f.length)); if (u.add(f) != null) spoken++; }
            mark(top > 260, "Hears your voice (level " + top + ")", top == 0 ? "The microphone gives silence. Is a call going on?" : "Too soft. Speak louder or closer");
            note("Sentences heard: " + spoken);
        } catch (IllegalStateException | IllegalArgumentException e) { mark(false, "Hears your voice", "The microphone is in use elsewhere"); } finally { if (r != null) r.release(); }
    }
    private void mind(Gemini g) {
        long t = System.currentTimeMillis();
        try { String a = g.answer("Translate into Dutch and answer with the translation only: Who is responsible for information requests?", null, null, null); mark(!a.isEmpty(), "Translates in " + (System.currentTimeMillis() - t) / 100 / 10.0 + " seconds: " + Brain.cut(a, 120), ""); }
        catch (IOException e) { mark(false, "Translates", why(e)); }
    }
    private void sound(Gemini g) {
        long t = System.currentTimeMillis(); short[] quiet = new short[Utterance.RATE];
        try { g.answer("Answer with only the word: received", "audio", android.util.Base64.encodeToString(Utterance.wav(quiet), android.util.Base64.NO_WRAP), "audio/wav"); mark(true, "Google takes sound in " + (System.currentTimeMillis() - t) / 100 / 10.0 + " seconds", ""); }
        catch (IOException e) { mark(false, "Google takes sound", why(e)); }
    }
    private static String why(IOException e) { return e.getMessage() == null || e.getMessage().contains("googleapis") ? "There is no connection" : e.getMessage(); }
    private void mark(boolean ok, String what, String help) { if (ok) good++; else bad++; String s = (ok ? "✓ " : "✗ ") + what + (ok || help.isEmpty() ? "" : ". " + help + "."); note(s); }
    private void note(String s) { report.append(s).append('\n'); seen.line(s); }
    private String version() { try { return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { return "?"; } }
}

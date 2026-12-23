package nl.larguspapio.largus;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** His voice. With a key: one made from a description. Without a key or a connection: a male voice of the phone. */
final class Voice {
    static final String DESCRIPTION = "An African American man in his fifties with a deep, warm, resonant baritone. A distinguished majordomo: unhurried, assured, articulate, with a trace of dry humor.";
    private static final String SPARE = "Algieba";
    private final Context context; private final Store store; private final Handler main = new Handler(Looper.getMainLooper()); private final ExecutorService work = Executors.newSingleThreadExecutor();
    private TextToSpeech phone; private boolean ready; private MediaPlayer player; private Runnable after; private volatile int turn;

    Voice(Context c) {
        context = c.getApplicationContext(); store = new Store(c);
        phone = new TextToSpeech(context, status -> main.post(() -> { ready = status == TextToSpeech.SUCCESS && phone != null; if (ready) phone.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { } @Override public void onDone(String id) { done(id); } @Override public void onError(String id) { done(id); }
            private void done(String id) { main.post(() -> { if (id.equals("t" + turn)) finish(); }); }
        }); }));
    }

    /** Call on the main thread. then runs once the words are out, not after quiet(). */
    void say(String text, Runnable then) { say(text, null, then); }
    /** language: a code such as nl, or null for the one that he hears. */
    void say(String text, String language, Runnable then) {
        quiet(); after = then; int mine = ++turn; String key = store.secret("gemini"), words = Brain.cut(text, 2500);
        if (key.isEmpty() || !store.on("cloudVoice", true)) { local(words, language); return; }
        work.execute(() -> {
            try {
                Gemini g = new Gemini(key); String id = store.get("voice", "");
                if (id.isEmpty()) { try { id = g.makeVoice("Largus", DESCRIPTION); } catch (IOException e) { id = SPARE; } if (!id.equals(SPARE)) store.set("voice", id); }
                byte[] wav = Base64.decode(g.speak(words, id), Base64.DEFAULT); File f = new File(context.getCacheDir(), "largus.wav");
                if (mine != turn) return;
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(wav); }
                main.post(() -> { if (mine == turn) play(f, words, language); });
            } catch (IOException | IllegalArgumentException e) { store.set("voice", ""); main.post(() -> { if (mine == turn) local(words, language); }); }
        });
    }

    private void play(File f, String words, String language) {
        try {
            player = new MediaPlayer(); player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(f.getPath()); player.setOnCompletionListener(p -> finish()); player.prepare(); player.start();
        } catch (IOException | IllegalStateException e) { local(words, language); }
    }

    private void local(String words, String language) {
        if (!ready) { finish(); return; }
        Locale l = Locale.forLanguageTag(language == null ? store.get("language", "en-US") : language);
        if (phone.setLanguage(l) < 0) { if (language != null) { finish(); return; } phone.setLanguage(Locale.US); }   // no voice for a translation: the notification still shows its words
        if (l.getLanguage().equals("en") && phone.getVoices() != null) for (android.speech.tts.Voice v : phone.getVoices()) if (v.getName().matches("en-us-x-(iom|iol|tpd)-local")) { phone.setVoice(v); break; }   // the male ones of Google's engine
        phone.setPitch(0.88f); phone.setSpeechRate(0.95f);
        if (phone.speak(words, TextToSpeech.QUEUE_FLUSH, new Bundle(), "t" + turn) != TextToSpeech.SUCCESS) finish();
    }

    private void finish() { if (player != null) { player.release(); player = null; } Runnable then = after; after = null; if (then != null) then.run(); }
    void quiet() { turn++; after = null; if (player != null) { player.release(); player = null; } if (phone != null && ready) phone.stop(); }
    void close() { quiet(); work.shutdownNow(); if (phone != null) { phone.shutdown(); phone = null; ready = false; } }
}

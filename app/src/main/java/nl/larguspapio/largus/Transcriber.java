package nl.larguspapio.largus;

import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Sound of a recording or a video into text, on the phone itself. Call it off the main thread. */
final class Transcriber {
    static final int RATE = 16000;

    static String text(Context c, Uri source, String language) throws IOException {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(c)) throw new IOException("This phone has no speech recognition of its own.");
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        StringBuffer heard = new StringBuffer(); AtomicReference<String> fault = new AtomicReference<>(); CountDownLatch end = new CountDownLatch(1);
        AtomicReference<SpeechRecognizer> ear = new AtomicReference<>(); Handler main = new Handler(Looper.getMainLooper());
        Intent ask = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE).putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
        Runnable shut = () -> { try { pipe[0].close(); } catch (IOException ignored) { } end.countDown(); };   // else the writer below would wait for ever on a pipe that nobody reads
        main.postDelayed(shut, 45 * 60000);
        main.post(() -> {
            SpeechRecognizer r = SpeechRecognizer.createOnDeviceSpeechRecognizer(c); ear.set(r);
            r.setRecognitionListener(new Listener() {
                @Override public void onSegmentResults(Bundle b) { add(b); }
                @Override public void onResults(Bundle b) { add(b); shut.run(); }
                @Override public void onEndOfSegmentedSession() { shut.run(); }
                @Override public void onError(int e) {
                    if (e != SpeechRecognizer.ERROR_NO_MATCH && e != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) fault.set(why(e));
                    if (e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) r.triggerModelDownload(ask);
                    shut.run();
                }
                private void add(Bundle b) { ArrayList<String> t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (t != null && !t.isEmpty() && !t.get(0).trim().isEmpty()) heard.append(t.get(0).trim()).append('\n'); }
            });
            r.startListening(ask);
        });
        IOException broken = null; long ms = 0;
        try (OutputStream out = new BufferedOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]), 32000)) { ms = decode(c, source, out, end); }
        catch (IOException e) { if (end.getCount() > 0) broken = e; }   // the recognizer closed its side first: its own fault says why
        try { if (broken == null && !end.await(60000 + ms, TimeUnit.MILLISECONDS)) fault.compareAndSet(null, "The recognition took too long."); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        main.removeCallbacks(shut); main.post(() -> { if (ear.get() != null) ear.get().destroy(); });
        pipe[0].close();
        if (broken != null) throw broken;
        if (heard.length() == 0 && fault.get() != null) throw new IOException(fault.get());
        return heard.toString().trim();
    }

    /** Decodes the first sound track to 16 kHz mono PCM. Gives its length in ms. */
    private static long decode(Context c, Uri source, OutputStream out, CountDownLatch end) throws IOException {
        MediaExtractor x = new MediaExtractor(); MediaCodec codec = null;
        try {
            x.setDataSource(c, source, null);
            MediaFormat f = null;
            for (int i = 0; i < x.getTrackCount() && f == null; i++) { MediaFormat t = x.getTrackFormat(i); String m = t.getString(MediaFormat.KEY_MIME); if (m != null && m.startsWith("audio/")) { x.selectTrack(i); f = t; } }
            if (f == null) throw new IOException("There is no sound in this file.");
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)); codec.configure(f, null, null, 0); codec.start();
            int channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); boolean fed = false; double at = 0; long samples = 0, last = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (end.getCount() > 0) {
                if (!fed) { int i = codec.dequeueInputBuffer(10000); if (i >= 0) { int n = x.readSampleData(codec.getInputBuffer(i), 0); if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true; } else { codec.queueInputBuffer(i, 0, n, x.getSampleTime(), 0); x.advance(); } } }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { MediaFormat n = codec.getOutputFormat(); channels = n.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = n.getInteger(MediaFormat.KEY_SAMPLE_RATE); }
                if (o < 0) continue;
                ByteBuffer raw = codec.getOutputBuffer(o); raw.position(info.offset).limit(info.offset + info.size);
                ShortBuffer pcm = raw.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); int frames = pcm.remaining() / channels; double step = rate / (double) RATE;
                byte[] bytes = new byte[((int) (frames / step) + 2) * 2]; int n = 0;
                for (; at < frames && n + 1 < bytes.length; at += step) {   // the mean of the frames that one new sample stands for
                    long sum = 0; int from = (int) at, to = Math.max(from + 1, Math.min(frames, (int) (at + step)));
                    for (int k = from; k < to; k++) for (int ch = 0; ch < channels; ch++) sum += pcm.get(k * channels + ch);
                    int v = (int) (sum / ((long) (to - from) * channels)); bytes[n++] = (byte) v; bytes[n++] = (byte) (v >> 8);
                }
                at = Math.max(0, at - frames); samples += n / 2;
                codec.releaseOutputBuffer(o, false); out.write(bytes, 0, n);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            return samples * 1000 / RATE;
        } catch (IllegalStateException | IllegalArgumentException e) { throw new IOException("This file could not be opened.", e); }
        finally { x.release(); if (codec != null) { try { codec.stop(); } catch (IllegalStateException ignored) { } codec.release(); } }
    }

    static String why(int e) {
        switch (e) {
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE: return "The language pack is not on the phone yet. I have asked for the download: try again in a few minutes.";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: return "The phone's own recognition does not know this language.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "The microphone permission is off.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "The recognition is busy. Try again in a moment.";
            default: return "The recognition stopped (error " + e + ").";
        }
    }

    /** A listener in which only what is needed has to be written. */
    abstract static class Listener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle b) { } @Override public void onBeginningOfSpeech() { } @Override public void onRmsChanged(float v) { } @Override public void onBufferReceived(byte[] b) { }
        @Override public void onEndOfSpeech() { } @Override public void onPartialResults(Bundle b) { } @Override public void onEvent(int t, Bundle b) { }
    }
    private Transcriber() { }
}

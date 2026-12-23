package nl.larguspapio.largus;

import java.util.Arrays;

/** Cuts a stream of sound into what was said between two silences. No Android here, so it can be tested. */
final class Utterance {
    static final int RATE = 16000, FRAME = 480;   // 30 ms
    private static final int BEFORE = 10, START = 3, SILENCE = 27, LEAST = 8, MOST = 20 * RATE;
    private short[] sound = new short[RATE]; private int length, loudFrames, inRow, quiet; private boolean open; private double floor = 120;

    void clear() { length = loudFrames = inRow = quiet = 0; open = false; }

    /** Takes one frame. Gives the whole utterance once it has ended, else null. */
    short[] add(short[] frame) {
        long sum = 0; for (short s : frame) sum += Math.abs((int) s);
        double level = sum / (double) frame.length; boolean loud = level > Math.max(260, floor * 3);
        if (!open) {
            if (!loud) floor = Math.min(1500, Math.max(20, floor * 0.95 + level * 0.05));
            if (length >= BEFORE * FRAME) { System.arraycopy(sound, FRAME, sound, 0, length - FRAME); length -= FRAME; }   // keep a little of what came before
        }
        if (length + frame.length > sound.length) sound = Arrays.copyOf(sound, sound.length * 2);
        System.arraycopy(frame, 0, sound, length, frame.length); length += frame.length;
        inRow = loud ? inRow + 1 : 0; if (loud && open) loudFrames++;
        if (!open) { if (inRow >= START) { open = true; loudFrames = inRow; quiet = 0; } return null; }
        quiet = loud ? 0 : quiet + 1;
        if (quiet < SILENCE && length < MOST) return null;
        short[] whole = loudFrames >= LEAST ? Arrays.copyOf(sound, length) : null; clear(); return whole;
    }

    /** The same sound as a WAV file. */
    static byte[] wav(short[] pcm) {
        int n = pcm.length * 2; byte[] b = new byte[44 + n];
        text(b, 0, "RIFF"); four(b, 4, 36 + n); text(b, 8, "WAVEfmt "); four(b, 16, 16); b[20] = 1; b[22] = 1; four(b, 24, RATE); four(b, 28, RATE * 2); b[32] = 2; b[34] = 16; text(b, 36, "data"); four(b, 40, n);
        for (int i = 0; i < pcm.length; i++) { b[44 + 2 * i] = (byte) pcm[i]; b[45 + 2 * i] = (byte) (pcm[i] >> 8); }
        return b;
    }
    private static void text(byte[] b, int at, String s) { for (int i = 0; i < s.length(); i++) b[at + i] = (byte) s.charAt(i); }
    private static void four(byte[] b, int at, int v) { for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> (8 * i)); }
}

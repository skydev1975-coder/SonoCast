package com.sky75.sonocast.core;

/**
 * 5-band EQ (low shelf, 3 peaking, high shelf) + preamp + soft limiter.
 * Works on interleaved 16-bit PCM. Settings can be changed live from any thread.
 */
public final class Equalizer {

    public static final float[] FREQS = {60f, 230f, 910f, 3600f, 14000f};
    public static final String[] LABELS = {"60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz"};
    /** Shelf corners sit an octave inside the labels so the full gain lands on 60 Hz / 14 kHz. */
    private static final float LOW_SHELF_HZ = 120f;
    private static final float HIGH_SHELF_HZ = 7000f;
    public static final int BANDS = FREQS.length;
    public static final float MAX_DB = 12f;

    public static final String[] PRESET_NAMES = {
            "Flat", "Bass Boost", "Rock", "Loudness", "Vocal", "Treble",
            "Pop", "Hip-Hop", "Dance", "Electronic", "Jazz", "Classical",
            "Acoustic", "Podcast", "Late Night", "Play:1 Boost"};
    public static final float[][] PRESETS = {
            {0, 0, 0, 0, 0},
            {8, 4, 0, 0, 0},
            {5, 2, -2, 3, 5},
            {6, 2, 0, 2, 5},
            {-2, 0, 4, 3, 0},
            {0, 0, 0, 4, 7},
            {-1, 2, 4, 2, -1},
            {6, 4, 0, 1, 3},
            {6, 3, 0, 2, 4},
            {5, 3, -1, 2, 5},
            {3, 2, -2, 2, 4},
            {4, 3, -1, 3, 4},
            {4, 1, 1, 2, 3},
            {-5, 0, 5, 3, -2},
            {-4, -1, 1, 2, 0},
            {4, 2, 0, 1, 2},
    };

    private final int sampleRate;
    private final int channels;

    private final float[] gainsDb = new float[BANDS];
    private float preampDb = 0f;
    private boolean enabled = true;
    private boolean dirty = true;

    // b0, b1, b2, a1, a2 (normalised by a0)
    private final double[][] coef = new double[BANDS][5];
    private final boolean[] active = new boolean[BANDS];
    private double preampLin = 1.0;
    private boolean bypass = false;
    // [band][channel][x1,x2,y1,y2]
    private final double[][][] state;

    public Equalizer(int sampleRate, int channels) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.state = new double[BANDS][channels][4];
    }

    public synchronized void setBand(int band, float db) {
        gainsDb[band] = clamp(db, -MAX_DB, MAX_DB);
        dirty = true;
    }

    public synchronized float getBand(int band) { return gainsDb[band]; }

    public synchronized void setPreamp(float db) {
        preampDb = clamp(db, -MAX_DB, MAX_DB);
        dirty = true;
    }

    public synchronized float getPreamp() { return preampDb; }

    public synchronized void setEnabled(boolean on) {
        enabled = on;
        dirty = true;
    }

    public synchronized boolean isEnabled() { return enabled; }

    public synchronized void applyPreset(int index) {
        for (int i = 0; i < BANDS; i++) gainsDb[i] = PRESETS[index][i];
        dirty = true;
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    private synchronized void rebuildIfDirty() {
        if (!dirty) return;
        dirty = false;
        bypass = !enabled;
        preampLin = enabled ? Math.pow(10.0, preampDb / 20.0) : 1.0;
        for (int b = 0; b < BANDS; b++) {
            boolean was = active[b];
            active[b] = enabled && Math.abs(gainsDb[b]) > 0.01f;
            if (!active[b]) continue;
            if (!was) for (double[] s : state[b]) java.util.Arrays.fill(s, 0);
            double a = Math.pow(10.0, gainsDb[b] / 40.0);
            float f = b == 0 ? LOW_SHELF_HZ : (b == BANDS - 1 ? HIGH_SHELF_HZ : FREQS[b]);
            double w0 = 2 * Math.PI * f / sampleRate;
            double cs = Math.cos(w0), sn = Math.sin(w0);
            double b0, b1, b2, a0, a1, a2;
            if (b == 0) { // low shelf, S = 1
                double alpha = sn / 2 * Math.sqrt(2);
                double sq = 2 * Math.sqrt(a) * alpha;
                b0 = a * ((a + 1) - (a - 1) * cs + sq);
                b1 = 2 * a * ((a - 1) - (a + 1) * cs);
                b2 = a * ((a + 1) - (a - 1) * cs - sq);
                a0 = (a + 1) + (a - 1) * cs + sq;
                a1 = -2 * ((a - 1) + (a + 1) * cs);
                a2 = (a + 1) + (a - 1) * cs - sq;
            } else if (b == BANDS - 1) { // high shelf, S = 1
                double alpha = sn / 2 * Math.sqrt(2);
                double sq = 2 * Math.sqrt(a) * alpha;
                b0 = a * ((a + 1) + (a - 1) * cs + sq);
                b1 = -2 * a * ((a - 1) + (a + 1) * cs);
                b2 = a * ((a + 1) + (a - 1) * cs - sq);
                a0 = (a + 1) - (a - 1) * cs + sq;
                a1 = 2 * ((a - 1) - (a + 1) * cs);
                a2 = (a + 1) - (a - 1) * cs - sq;
            } else { // peaking, Q = 0.9
                double alpha = sn / (2 * 0.9);
                b0 = 1 + alpha * a;
                b1 = -2 * cs;
                b2 = 1 - alpha * a;
                a0 = 1 + alpha / a;
                a1 = -2 * cs;
                a2 = 1 - alpha / a;
            }
            double[] c = coef[b];
            c[0] = b0 / a0; c[1] = b1 / a0; c[2] = b2 / a0; c[3] = a1 / a0; c[4] = a2 / a0;
        }
    }

    /** Process interleaved samples in place. len = number of shorts. */
    public void process(short[] buf, int len) {
        rebuildIfDirty();
        if (bypass) return;
        boolean any = preampLin != 1.0;
        for (boolean x : active) any |= x;
        if (!any) return;
        for (int i = 0; i < len; i++) {
            int ch = i % channels;
            double y = buf[i] / 32768.0 * preampLin;
            for (int b = 0; b < BANDS; b++) {
                if (!active[b]) continue;
                double[] c = coef[b];
                double[] s = state[b][ch];
                double out = c[0] * y + c[1] * s[0] + c[2] * s[1] - c[3] * s[2] - c[4] * s[3];
                s[1] = s[0]; s[0] = y;
                s[3] = s[2]; s[2] = out;
                y = out;
            }
            buf[i] = (short) Math.round(softClip(y) * 32767.0);
        }
    }

    /** Transparent below 0.8, smoothly limits above so boosts never hard-clip. */
    static double softClip(double y) {
        double ay = Math.abs(y);
        if (ay <= 0.8) return y;
        double lim = 0.8 + 0.2 * Math.tanh((ay - 0.8) / 0.2);
        return Math.copySign(lim, y);
    }
}

package com.sky75.sonocast;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import com.sky75.sonocast.core.Equalizer;

/** Shared state between the screen, the casting service and the tile. */
public final class AppState {

    public interface Listener { void onStateChanged(); }

    public static final String VERSION_NAME = "1.3.7";
    public static final String REPO = "skydev1975-coder/SonoCast";
    public static final String GITHUB_URL = "https://github.com/skydev1975-coder";
    public static final String ISSUES_URL = "https://github.com/skydev1975-coder/SonoCast/issues/new";
    public static final String COFFEE_URL = "https://buymeacoffee.com/skydev1975n";
    public static final String SQUARE_URL = "https://square.link/u/V0XEInQx";
    public static final String BTC_ADDRESS = "3KTYCLkBbWiJEiszsNtQheNNH8Gmxtk2LE";

    public static final int SAMPLE_RATE = 44100;
    public static final int CHANNELS = 2;
    public static final int HTTP_PORT = 8899;

    public static final Equalizer EQ = new Equalizer(SAMPLE_RATE, CHANNELS);

    public static volatile boolean casting = false;
    public static volatile String status = "Idle";
    public static volatile String speakerName = "";
    /** Volume of each selected speaker (same order as the selection); -1 = unknown. */
    public static volatile int[] volumes = new int[0];
    public static volatile String detail = "";
    public static volatile long sleepEndsAt = 0;

    private static Listener listener;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean eqLoaded = false;

    private AppState() { }

    public static void setListener(Listener l) { listener = l; }

    public static void update(String newStatus) {
        if (newStatus != null) status = newStatus;
        MAIN.post(new Runnable() { @Override public void run() { if (listener != null) listener.onStateChanged(); } });
    }

    // ---------- persistence ----------

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sonocast", Context.MODE_PRIVATE);
    }

    public static synchronized void loadEq(Context c) {
        if (eqLoaded) return;
        eqLoaded = true;
        SharedPreferences p = prefs(c);
        EQ.setEnabled(p.getBoolean("eq_on", true));
        EQ.setPreamp(p.getFloat("eq_pre", 0f));
        for (int i = 0; i < Equalizer.BANDS; i++) EQ.setBand(i, p.getFloat("eq_" + i, 0f));
    }

    public static void saveEq(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        e.putBoolean("eq_on", EQ.isEnabled());
        e.putFloat("eq_pre", EQ.getPreamp());
        for (int i = 0; i < Equalizer.BANDS; i++) e.putFloat("eq_" + i, EQ.getBand(i));
        e.apply();
    }

    public static boolean hasMyPreset(Context c) { return prefs(c).contains("my_0"); }

    public static void saveMyPreset(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        e.putFloat("my_pre", EQ.getPreamp());
        for (int i = 0; i < Equalizer.BANDS; i++) e.putFloat("my_" + i, EQ.getBand(i));
        e.apply();
    }

    public static void applyMyPreset(Context c) {
        SharedPreferences p = prefs(c);
        EQ.setPreamp(p.getFloat("my_pre", 0f));
        for (int i = 0; i < Equalizer.BANDS; i++) EQ.setBand(i, p.getFloat("my_" + i, 0f));
        EQ.setEnabled(true);
    }

    /**
     * If the app was killed while the phone was silenced for casting, give the phone its volume back.
     */
    public static void restorePhoneVolume(Context c) {
        SharedPreferences p = prefs(c);
        int orig = p.getInt("muted_orig", -1);
        if (orig < 0) return;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, orig, 0);
        } catch (Exception ignored) { }
        p.edit().remove("muted_orig").apply();
    }
}

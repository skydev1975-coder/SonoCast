package com.sky75.sonocast;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small rolling log kept on the phone so bugs can be sent for debugging. */
public final class DebugLog {

    private static final int MAX_BYTES = 200 * 1024;
    private static File file;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    private DebugLog() { }

    public static synchronized void init(Context c) {
        if (file == null) file = new File(c.getFilesDir(), "sonocast.log");
    }

    public static synchronized void i(String msg) {
        if (file == null) return;
        try {
            if (file.length() > MAX_BYTES) trim();
            FileOutputStream f = new FileOutputStream(file, true);
            f.write((FMT.format(new Date()) + "  " + msg + "\n").getBytes("UTF-8"));
            f.close();
        } catch (Exception ignored) { }
    }

    private static void trim() throws Exception {
        byte[] all = read(file, (int) file.length());
        int cut = all.length / 2;
        while (cut < all.length && all[cut] != '\n') cut++;
        FileOutputStream f = new FileOutputStream(file, false);
        f.write(all, Math.min(cut + 1, all.length), Math.max(0, all.length - cut - 1));
        f.close();
    }

    private static byte[] read(File f, int max) throws Exception {
        RandomAccessFile r = new RandomAccessFile(f, "r");
        long len = r.length();
        int n = (int) Math.min(len, max);
        byte[] b = new byte[n];
        r.seek(len - n);
        r.readFully(b);
        r.close();
        return b;
    }

    /** Device info + the latest part of the log (about 60 KB), ready to share as text. */
    public static synchronized String export(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("SonoCast ").append(AppState.VERSION_NAME).append("\n")
                .append("Android ").append(android.os.Build.VERSION.RELEASE).append(" (API ")
                .append(android.os.Build.VERSION.SDK_INT).append(")  ")
                .append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append("\n\n");
        try {
            if (file != null && file.exists()) sb.append(new String(read(file, 60 * 1024), "UTF-8"));
            else sb.append("(log is empty)");
        } catch (Exception e) { sb.append("(could not read log: ").append(e.getMessage()).append(")"); }
        return sb.toString();
    }

    public static synchronized void clear() {
        if (file != null) file.delete();
    }
}

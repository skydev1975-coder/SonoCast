package com.sky75.sonocast;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Process;

import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Catches any crash and shows the error on screen so it can be reported and fixed. */
public final class SonoApp extends Application {

    static final String CRASH_FILE = "crash.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        DebugLog.init(this);
        DebugLog.i("--- app process started v" + AppState.VERSION_NAME);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    FileOutputStream f = openFileOutput(CRASH_FILE, Context.MODE_PRIVATE);
                    f.write(("Thread: " + t.getName() + "\n" + sw).getBytes("UTF-8"));
                    f.close();
                    Intent i = new Intent(SonoApp.this, CrashActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Throwable ignored) {
                }
                if (previous != null) previous.uncaughtException(t, e);
                Process.killProcess(Process.myPid());
            }
        });
    }
}

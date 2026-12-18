package com.sky75.sonocast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;

/**
 * The only place that touches Android calls newer than API 23.
 * Everything else in the app is compiled against the real Android library.
 */
final class Compat {

    private Compat() { }

    static void createChannel(Context c, String id, String name, String desc) {
        NotificationChannel ch = new NotificationChannel(id, name, 2 /* IMPORTANCE_LOW */);
        ch.setDescription(desc);
        ch.setShowBadge(false);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    static Notification.Builder newBuilder(Context c, String channel) {
        Notification.Builder b = new Notification.Builder(c, channel);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(1 /* IMMEDIATE */);
        return b;
    }

    /** Foreground service of type media projection + microphone. */
    static void startForeground(Service s, int id, Notification n) {
        int type = 0x20; // FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (Build.VERSION.SDK_INT >= 30) type |= 0x80; // FOREGROUND_SERVICE_TYPE_MICROPHONE
        s.startForeground(id, n, type);
    }

    static void stopForegroundRemove(Service s) {
        s.stopForeground(1 /* STOP_FOREGROUND_REMOVE */);
    }

    static void startForegroundService(Context c, Intent i) {
        c.startForegroundService(i);
    }

    /** Records everything the phone plays as media / game / unknown audio. */
    static AudioRecord createCaptureRecorder(MediaProjection p, int sampleRate, int bufBytes, int onlyUid) {
        android.media.AudioPlaybackCaptureConfiguration.Builder cb =
                new android.media.AudioPlaybackCaptureConfiguration.Builder(p)
                        .addMatchingUsage(1);  // USAGE_MEDIA
        if (onlyUid >= 0) {
            cb.addMatchingUid(onlyUid); // 1.3.14: just this one music app, music (media) sound only
        } else {
            cb.addMatchingUsage(14)  // USAGE_GAME
              .addMatchingUsage(0);  // USAGE_UNKNOWN
        }
        android.media.AudioPlaybackCaptureConfiguration config = cb.build();
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build();
        AudioRecord r = new AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufBytes)
                .setAudioPlaybackCaptureConfig(config)
                .build();
        if (r.getState() != 1 /* STATE_INITIALIZED */) {
            throw new IllegalStateException("audio capture not available");
        }
        return r;
    }

    static Intent screenCaptureIntent(MediaProjectionManager m) {
        if (Build.VERSION.SDK_INT >= 34) {
            return m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay());
        }
        return m.createScreenCaptureIntent();
    }

    private static final String[] KNOWN_MUSIC = {
            "com.maxrave.simpmusic", "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.amazon.mp3", "com.apple.android.music", "com.deezer.android.app", "com.aspiro.tidal",
            "com.soundcloud.android", "org.videolan.vlc", "com.maxmpz.audioplayer", "com.pandora.android",
            "com.google.android.music", "com.kapp.youtube.final", "org.schabi.newpipe", "com.shaiban.audioplayer.mplayer",
            "org.oxycblt.auxio", "com.simplemobiletools.musicplayer", "com.maxrave.kotlinytmusicscraper",
            "com.dd3boh.outertune", "com.metrolist.music", "app.revanced.android.apps.youtube.music"};

    /** True for well-known music players and for any app that declares itself an audio app (API 26+). */
    static boolean isMusicApp(android.content.pm.ApplicationInfo ai) {
        for (String k : KNOWN_MUSIC) if (k.equals(ai.packageName)) return true;
        try {
            return ai.getClass().getField("category").getInt(ai) == 1; // CATEGORY_AUDIO
        } catch (Throwable t) {
            return false;
        }
    }

    /** Logs when other apps start or stop playing sound (usage codes: 1 media, 2 call, 13 UI sounds, 14 game ...). */
    interface Sink { void log(String line); }

    static Object startPlaybackWatch(Context c, android.os.Handler h, final Sink sink) {
        AudioManager am = (AudioManager) c.getSystemService("audio");
        AudioManager.AudioPlaybackCallback cb = new AudioManager.AudioPlaybackCallback() {
            @Override public void onPlaybackConfigChanged(java.util.List<AudioPlaybackConfiguration> cfgs) {
                StringBuilder sb = new StringBuilder();
                for (AudioPlaybackConfiguration p : cfgs) {
                    AudioAttributes a = p.getAudioAttributes();
                    if (sb.length() > 0) sb.append(',');
                    sb.append(a == null ? "?" : String.valueOf(a.getUsage()));
                    sb.append(playerInfo(c, p));
                }
                sink.log("phone audio players: " + cfgs.size() + " usages=[" + sb + "]");
            }
        };
        am.registerAudioPlaybackCallback(cb, h);
        return cb;
    }

    /** 1.3.19: player state and app, when Android shows them to us (it may hide them). Log only. */
    static String playerInfo(Context c, AudioPlaybackConfiguration p) {
        String out = "";
        try {
            int st = ((Integer) AudioPlaybackConfiguration.class.getMethod("getPlayerState").invoke(p)).intValue();
            String[] names = {"released", "idle", "started", "paused", "stopped"};
            out += ":" + (st >= 0 && st < names.length ? names[st] : "state" + st);
        } catch (Throwable t) { out += ":?"; }
        try {
            int uid = ((Integer) AudioPlaybackConfiguration.class.getMethod("getClientUid").invoke(p)).intValue();
            if (uid > 0) out += "@uid=" + uid;
        } catch (Throwable t) { /* hidden by Android */ }
        return out;
    }

    static void stopPlaybackWatch(Context c, Object cb) {
        if (cb == null) return;
        AudioManager am = (AudioManager) c.getSystemService("audio");
        am.unregisterAudioPlaybackCallback((AudioManager.AudioPlaybackCallback) cb);
    }
}

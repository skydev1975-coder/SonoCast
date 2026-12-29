package com.sky75.sonocast;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.VolumeProvider;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import com.sky75.sonocast.core.SonosController;
import com.sky75.sonocast.core.WavStreamServer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shares all media audio playing on the phone with one or more Sonos speakers.
 * Lives in the notification shade (the Android equivalent of a tray icon) while casting.
 */
public final class CastService extends Service {

    private static final String TAG = "SonoCast";

    public static final String ACTION_START = "com.sky75.sonocast.START";
    public static final String ACTION_STOP = "com.sky75.sonocast.STOP";
    public static final String ACTION_VOL_UP = "com.sky75.sonocast.VOL_UP";
    public static final String ACTION_VOL_DOWN = "com.sky75.sonocast.VOL_DOWN";
    public static final String ACTION_SET_VOL = "com.sky75.sonocast.SET_VOL";
    public static final String ACTION_RECONNECT = "com.sky75.sonocast.RECONNECT";
    public static final String ACTION_MARK = "com.sky75.sonocast.MARK";

    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_DATA = "data";
    public static final String EXTRA_HOSTS = "hosts";
    public static final String EXTRA_UUIDS = "uuids";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_VOLUME = "volume";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_BUFFER = "buffer";
    public static final String EXTRA_UID = "capture_uid";

    private static final int KEY_STEP = 4;
    private static volatile CastService live;

    /** A volume key press from the helper service: +1 up, -1 down. */
    static void pressKey(int dir) { CastService c = live; if (c != null) c.changeVolume(dir * KEY_STEP); }
    private static final String CHANNEL_ID = "cast";
    private static final int NOTIF_ID = 87;

    /** One selected speaker. Stereo pairs and groups are driven through their coordinator. */
    private static final class Member {
        final String name;
        final String coordHost;
        final String coordUuid;
        final SonosController ctl;

        Member(String name, String coordHost, String coordUuid) {
            this.name = name;
            this.coordHost = coordHost;
            this.coordUuid = coordUuid;
            this.ctl = new SonosController(coordHost);
        }
    }

    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private MediaProjection projection;
    private AudioRecord recorder;
    private Thread captureThread;
    private volatile boolean capturing;
    private WavStreamServer server;
    private volatile List<Member> members = new ArrayList<>();
    private volatile String streamUrl;
    private int mode;
    private int bufferMs = 800;
    private int captureUid = -1;
    private Object playbackWatch;
    private volatile int lastPeak;
    private volatile int stalls;
    private volatile int readErrors;
    // 1.3.19 diagnostics (log only)
    private volatile long lastPlayersAt;
    private volatile String lastPlayersTxt = "";
    private volatile long lastStallAt;
    private int tickN;
    private long lastRetry;
    private volatile boolean polling;
    private volatile String transport = "?";
    private MediaSession session;
    private VolumeProvider volumeProvider;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private WifiManager.WifiLock wifiLock2;

    // phone muting while casting
    private boolean muteWanted;
    private volatile boolean phoneMuted;
    private boolean muteVerified;
    private int loudMs;
    private int quietMs;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() {
            DebugLog.i("MediaProjection onStop (Android ended the share)");
            main.post(new Runnable() { @Override public void run() { shutdown("Audio sharing ended"); } });
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) { stopSelf(); return START_NOT_STICKY; }
        switch (action) {
            case ACTION_START: start(intent); break;
            case ACTION_STOP: shutdown("Stopped"); break;
            case ACTION_VOL_UP: changeVolume(+KEY_STEP); break;
            case ACTION_VOL_DOWN: changeVolume(-KEY_STEP); break;
            case ACTION_SET_VOL: setVolume(intent.getIntExtra(EXTRA_INDEX, -1), intent.getIntExtra(EXTRA_VOLUME, -1)); break;
            case ACTION_RECONNECT: connectSpeaker(); break;
            case ACTION_MARK: markHeard(); break;
            default: break;
        }
        return START_NOT_STICKY;
    }

    // ---------------- start / stop ----------------

    private void start(Intent intent) {
        Compat.createChannel(this, CHANNEL_ID, "Casting", "Shows while phone audio is going to your Sonos");
        Compat.startForeground(this, NOTIF_ID, buildNotification("Connecting…"));

        if (capturing) teardownCapture();

        final String[] hosts = intent.getStringArrayExtra(EXTRA_HOSTS);
        final String[] uuids = intent.getStringArrayExtra(EXTRA_UUIDS);
        final String[] names = intent.getStringArrayExtra(EXTRA_NAMES);
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        if (hosts == null || hosts.length == 0 || data == null) { shutdown("Missing speaker or audio share permission"); return; }

        DebugLog.i("START speakers=" + java.util.Arrays.toString(names) + " hosts=" + java.util.Arrays.toString(hosts)
                + " mode=" + intent.getIntExtra(EXTRA_MODE, 0) + " buf=" + intent.getIntExtra(EXTRA_BUFFER, 800)
                + " uid=" + intent.getIntExtra(EXTRA_UID, -1));
        mode = intent.getIntExtra(EXTRA_MODE, 0);
        bufferMs = intent.getIntExtra(EXTRA_BUFFER, 800);
        captureUid = intent.getIntExtra(EXTRA_UID, -1);
        muteWanted = AppState.prefs(this).getBoolean("mute_phone", false)
                && !AppState.prefs(this).getBoolean("mute_broken", false);
        phoneMuted = false;
        muteVerified = false;
        loudMs = 0;
        quietMs = 0;
        AppState.detail = "";
        AppState.speakerName = hosts.length > 1 ? (names[0] + " +" + (hosts.length - 1)) : displayName(names, hosts, 0);
        int[] vols = new int[hosts.length];
        for (int i = 0; i < vols.length; i++) vols[i] = -1;
        AppState.volumes = vols;

        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(resultCode, data);
            if (projection == null) { shutdown("Audio share permission denied"); return; }
            projection.registerCallback(projectionCallback, main);
            startCapture();
            server = new WavStreamServer(AppState.HTTP_PORT, AppState.SAMPLE_RATE, AppState.CHANNELS);
            server.setBufferMs(bufferMs);
            server.setListener(new WavStreamServer.Listener() { @Override public void onClientsChanged(int count) {
                refreshStatus();
            } });
            server.start();
        } catch (Exception e) {
            Log.e(TAG, "start failed", e);
            shutdown("Couldn't start audio share: " + e.getMessage());
            return;
        }

        acquireLocks();
        try { playbackWatch = Compat.startPlaybackWatch(this, main, new Compat.Sink() { @Override public void log(String line) { if (line.startsWith("phone audio players")) { line = nameApps(line); lastPlayersAt = System.currentTimeMillis(); lastPlayersTxt = line; } DebugLog.i(line); reclaimSoon(); } }); } catch (Throwable t) { DebugLog.i("playback watch unavailable: " + t); }
        AppState.casting = true;
        live = this;
        startVolumeSession();
        lastRetry = System.currentTimeMillis();
        polling = true;
        main.postDelayed(monitor, 3000);
        shownStreaming = false;
        AppState.update("Connecting to " + AppState.speakerName + "… waiting for the Sonos or your network");

        net.execute(new Runnable() { @Override public void run() {
            try {
                ArrayList<Member> list = new ArrayList<>();
                for (int i = 0; i < hosts.length; i++) {
                    String[] c = {hosts[i], uuids == null ? null : uuids[i]};
                    try { c = new SonosController(hosts[i]).findCoordinator(c[1]); } catch (Exception ignored) { }
                    list.add(new Member(displayName(names, hosts, i), c[0], c[1]));
                }
                members = list;
                Member p = list.get(0);
                String myIp = SonosController.localAddressFor(p.coordHost);
                streamUrl = (mode == 1 ? "x-rincon-mp3radio://" : "http://") + myIp + ":" + server.getPort() + WavStreamServer.PATH;
            } catch (Exception e) {
                Log.e(TAG, "resolve failed", e);
                final String msg = e.getMessage();
                main.post(new Runnable() { @Override public void run() { shutdown("Can't reach speaker: " + msg); } });
                return;
            }
            connectSpeaker();
        } });
    }

    private static String displayName(String[] names, String[] hosts, int i) {
        String n = names != null && i < names.length ? names[i] : null;
        return n == null || n.isEmpty() ? hosts[i] : n;
    }

    private void connectSpeaker() {
        if (!capturing || streamUrl == null || members.isEmpty() || net.isShutdown()) return;
        net.execute(new Runnable() { @Override public void run() {
            List<Member> ms = members;
            if (ms.isEmpty()) return;
            Member p = ms.get(0);
            try {
                // party mode: other speakers follow the first one, in sync
                for (int i = 1; i < ms.size(); i++) {
                    Member m = ms.get(i);
                    if (m.coordHost.equals(p.coordHost)) continue;
                    try { m.ctl.joinGroup(p.coordUuid); }
                    catch (Exception e) { Log.w(TAG, "join " + m.name, e); noteServer("Couldn't add " + m.name + ": " + e.getMessage()); }
                }
                try {
                    p.ctl.playStream(streamUrl, "Phone audio · SonoCast");
                } catch (java.io.IOException first) {
                    DebugLog.i("first play attempt failed (" + first + "), retrying");
                    Thread.sleep(800);
                    p.ctl.playStream(streamUrl, "Phone audio · SonoCast");
                }
                readVolumes();
                AppState.update("Connecting to " + AppState.speakerName + "… waiting for the Sonos or your network");
            } catch (Exception e) {
                Log.e(TAG, "play failed", e);
                DebugLog.i("play failed: " + e);
                AppState.update("Speaker error: " + e.getMessage());
            }
            refreshNotification();
        } });
    }

    private void noteServer(String s) {
        DebugLog.i("note: " + s);
        WavStreamServer srv = server;
        if (srv != null) srv.note(s);
    }

    private void startCapture() {
        int min = AudioRecord.getMinBufferSize(AppState.SAMPLE_RATE, android.media.AudioFormat.CHANNEL_IN_STEREO,
                android.media.AudioFormat.ENCODING_PCM_16BIT);
        final int bufBytes = Math.max(min * 4, AppState.SAMPLE_RATE * AppState.CHANNELS * 2 * 4); // 4 s (was 1 s): rides out freezes without losing audio
        DebugLog.i("capture ring " + (bufBytes * 1000L / (AppState.SAMPLE_RATE * AppState.CHANNELS * 2)) + " ms");
        DebugLog.i("capture filter: " + (captureUid >= 0 ? "music app only (uid " + captureUid + "), media sound only" : "all apps"));
        recorder = Compat.createCaptureRecorder(projection, AppState.SAMPLE_RATE, bufBytes, captureUid);
        recorder.startRecording();
        capturing = true;
        final int chunk = AppState.SAMPLE_RATE / 50 * AppState.CHANNELS; // 20 ms
        captureThread = new Thread(new Runnable() { @Override public void run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
            short[] buf = new short[chunk];
            long lastOk = System.currentTimeMillis();
            // 1.3.12 diagnostic: is audio lost during a stall, or only delayed?
            final long t0 = lastOk;
            long capFrames = 0;
            long lagPrev = 0;
            long chkAt = 0, chkCap = 0, chkLagBefore = 0;
            while (capturing) {
                int n = recorder.read(buf, 0, buf.length);
                long now = System.currentTimeMillis();
                if (n > 0) {
                    capFrames += n / AppState.CHANNELS;
                    long lag = (now - t0) - capFrames * 1000L / AppState.SAMPLE_RATE;
                    if (now - lastOk > 150 && lastPeak > 300) {
                        stalls++;
                        DebugLog.i("capture stall " + (now - lastOk) + " ms, peak " + lastPeak + ", lag " + lagPrev + " -> " + lag + " ms");
                        noteServer("Capture stalled " + (now - lastOk) + " ms");
                        lastStallAt = now;
                        logCtxAsync("stall " + (now - lastOk) + " ms");
                        chkAt = now + 1000; chkCap = capFrames; chkLagBefore = lagPrev;
                    }
                    if (chkAt > 0 && now >= chkAt) {
                        DebugLog.i("after stall: got " + ((capFrames - chkCap) * 1000L / AppState.SAMPLE_RATE) + " ms of audio in "
                                + (now - (chkAt - 1000)) + " ms, lag " + lag + " ms (before stall " + chkLagBefore + ")");
                        chkAt = 0;
                    }
                    lagPrev = lag;
                    lastOk = now;
                } else if (n < 0) readErrors++;
                if (n <= 0) {
                    if (n < 0) { Log.w(TAG, "read error " + n); DebugLog.i("capture read error " + n); }
                    try { Thread.sleep(5); } catch (InterruptedException e) { return; }
                    continue;
                }
                int peak = 0;
                for (int i = 0; i < n; i += 4) {
                    int a = Math.abs((int) buf[i]);
                    if (a > peak) peak = a;
                }
                lastPeak = peak;
                watchMute(peak, n / AppState.CHANNELS * 1000 / AppState.SAMPLE_RATE);
                AppState.EQ.process(buf, n);
                WavStreamServer s = server;
                if (s != null) s.write(buf, n);
            }
        } }, "SonoCast-capture");
        captureThread.start();
    }

    private void teardownCapture() {
        capturing = false;
        if (captureThread != null) {
            try { captureThread.join(500); } catch (InterruptedException ignored) { }
            captureThread = null;
        }
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) { }
            recorder.release();
            recorder = null;
        }
        if (server != null) { server.stop(); server = null; }
        if (projection != null) {
            projection.unregisterCallback(projectionCallback);
            projection.stop();
            projection = null;
        }
    }

    private void shutdown(String reason) {
        live = null;
        DebugLog.i("STOP: " + reason);
        try { Compat.stopPlaybackWatch(this, playbackWatch); } catch (Throwable ignored) { }
        playbackWatch = null;
        stopVolumeSession();
        polling = false;
        main.removeCallbacks(monitor);
        final List<Member> ms = members;
        final boolean wasCasting = AppState.casting;
        members = new ArrayList<>();
        streamUrl = null;
        teardownCapture();
        releaseLocks();
        restorePhone();
        AppState.casting = false;
        AppState.update(reason);
        if (!ms.isEmpty() && wasCasting && !net.isShutdown()) {
            net.execute(new Runnable() { @Override public void run() {
                try { ms.get(0).ctl.stop(); } catch (Exception ignored) { }
                for (int i = 1; i < ms.size(); i++) {
                    if (ms.get(i).coordHost.equals(ms.get(0).coordHost)) continue;
                    try { ms.get(i).ctl.leaveGroup(); } catch (Exception ignored) { }
                }
            } });
        }
        Compat.stopForegroundRemove(this);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (AppState.casting) shutdown("Stopped");
        net.shutdown();
        volExec.shutdown();
        super.onDestroy();
    }

    // ---------------- status + monitor ----------------

    private volatile long lastPlayingAt;
    private volatile boolean shownStreaming;

    private void refreshStatus() {
        WavStreamServer srv = server;
        int n = srv == null ? 0 : srv.clientCount();
        long now = System.currentTimeMillis();
        boolean playing = transport.equals("PLAYING") && n > 0;
        if (playing) { lastPlayingAt = now; shownStreaming = true; }
        else if (shownStreaming && now - lastPlayingAt > 8000) shownStreaming = false; // brief blips do not flip the text
        String text;
        if (shownStreaming) text = "Streaming to " + AppState.speakerName;
        else text = "Connecting to " + AppState.speakerName + "… waiting for the Sonos or your network";
        AppState.update(text);
        refreshNotification();
    }

    /** Every 3 s: ask the Sonos what it is doing, show it, restart playback if it dropped. */
    private final Runnable monitor = new Runnable() {
        @Override public void run() {
            if (!polling || !AppState.casting) return;
            if (!net.isShutdown()) net.execute(new Runnable() { @Override public void run() { poll(); } });
            main.postDelayed(this, 3000);
        }
    };

    private void poll() {
        List<Member> ms = members;
        WavStreamServer srv = server;
        if (ms.isEmpty() || srv == null || streamUrl == null) return;
        Member p = ms.get(0);
        final String url = streamUrl;
        try {
            String prev = transport;
            long t0 = System.currentTimeMillis();
            transport = String.valueOf(p.ctl.getTransportState());
            long took = System.currentTimeMillis() - t0;
            if (took > 1500) DebugLog.i("slow Sonos reply: transport check took " + took + " ms");
            if (!polling || !AppState.casting || url == null) return; // stopped while we were asking
            if (!transport.equals(prev)) { DebugLog.i("Sonos transport " + prev + " -> " + transport); logCtx("transport change"); }
            if (!transport.equals("PLAYING") && !transport.equals("TRANSITIONING")
                    && System.currentTimeMillis() - lastRetry > 6000) {
                lastRetry = System.currentTimeMillis();
                srv.note("Sonos was " + transport + " — sending play again");
                p.ctl.playStream(url, "Phone audio · SonoCast");
            }
            readVolumes();
            keepVolumeKeys();
            DebugLog.i("tick transport=" + transport + " clients=" + srv.clientCount() + " underruns=" + srv.underruns
                    + " level=" + (lastPeak * 100 / 32768) + "% stalls=" + stalls + " errs=" + readErrors
                    + " phoneMuted=" + phoneMuted + " vols=" + java.util.Arrays.toString(AppState.volumes));
            if (++tickN % 20 == 1) logCtx("every minute");
            StringBuilder d = new StringBuilder();
            d.append("Sonos: ").append(transport).append("   connections: ").append(srv.clientCount())
                    .append("   buffer: ").append(bufferMs).append(" ms   dropouts: ").append(srv.underruns)
                    .append("   sent: ").append(srv.totalSent / 1024).append(" KB");
            d.append("\nCapture: ").append(captureUid >= 0 ? "one app only" : "ALL apps")
                    .append("   level: ").append(lastPeak * 100 / 32768).append("%   stalls: ").append(stalls)
                    .append("   errors: ").append(readErrors);
            d.append("\nPhone: ").append(phoneMuted ? "silenced (Sonos only)" : (muteWanted ? "will silence when music plays" : "playing too"));
            d.append('\n').append(srv.recentLog());
            AppState.detail = d.toString();
        } catch (Exception e) {
            DebugLog.i("poll failed: " + e);
            logCtx("poll failed");
            AppState.detail = "Sonos check failed: " + e.getMessage() + "\n" + srv.recentLog();
        }
        refreshStatus();
    }

    private void readVolumes() {
        if (volSending || System.currentTimeMillis() - lastVolInput < 5000) return;
        List<Member> ms = members;
        int[] v = new int[ms.size()];
        for (int i = 0; i < v.length; i++) {
            try { v[i] = ms.get(i).ctl.getVolume(); } catch (Exception e) { v[i] = -1; }
        }
        AppState.volumes = v;
        synchronized (volLock) {
            volTarget = v.clone();
            volSent = v.clone();
        }
        VolumeProvider vp = volumeProvider;
        if (vp != null && v.length > 0 && v[0] >= 0) vp.setCurrentVolume(v[0]);
    }

    // ---------------- volume ----------------

    // Volume is applied instantly on screen, then sent to the speakers in the background.
    // Fast presses are merged: only the newest value is sent, so nothing queues up and lags.
    private final ExecutorService volExec = Executors.newSingleThreadExecutor();
    private final Object volLock = new Object();
    private int[] volTarget = new int[0];
    private int[] volSent = new int[0];
    private boolean volSending;
    private volatile long lastVolInput;

    private void changeVolume(int delta) {
        synchronized (volLock) {
            int n = members.size();
            ensureVolArrays(n);
            for (int i = 0; i < n; i++) {
                int base = volTarget[i] >= 0 ? volTarget[i] : 20;
                volTarget[i] = Math.max(0, Math.min(100, base + delta));
            }
        }
        volumeChanged();
    }

    /** index -1 = every speaker. */
    private void setVolume(int index, int v) {
        if (v < 0) return;
        synchronized (volLock) {
            int n = members.size();
            ensureVolArrays(n);
            for (int i = 0; i < n; i++) if (index < 0 || i == index) volTarget[i] = Math.max(0, Math.min(100, v));
        }
        volumeChanged();
    }

    private void ensureVolArrays(int n) {
        if (volTarget.length != n) {
            int[] known = AppState.volumes;
            volTarget = new int[n];
            volSent = new int[n];
            for (int i = 0; i < n; i++) {
                volTarget[i] = i < known.length ? known[i] : -1;
                volSent[i] = volTarget[i];
            }
        }
    }

    private void volumeChanged() {
        lastVolInput = System.currentTimeMillis();
        int[] shown;
        synchronized (volLock) { shown = volTarget.clone(); }
        AppState.volumes = shown;
        VolumeProvider vp = volumeProvider;
        if (vp != null && shown.length > 0 && shown[0] >= 0) vp.setCurrentVolume(shown[0]);
        AppState.update(null);
        refreshNotification();
        synchronized (volLock) {
            if (volSending || volExec.isShutdown()) return;
            volSending = true;
        }
        volExec.execute(new Runnable() { @Override public void run() { sendVolumes(); } });
    }

    private void sendVolumes() {
        while (true) {
            int[] want;
            int[] sent;
            synchronized (volLock) {
                want = volTarget.clone();
                sent = volSent.clone();
            }
            boolean any = false;
            List<Member> ms = members;
            for (int i = 0; i < want.length && i < ms.size(); i++) {
                if (want[i] < 0 || want[i] == sent[i]) continue;
                any = true;
                long v0 = System.currentTimeMillis();
                try { ms.get(i).ctl.setVolume(want[i]); long vt = System.currentTimeMillis() - v0; if (vt > 800) DebugLog.i("slow volume send: " + vt + " ms (to " + want[i] + ")"); }
                catch (Exception e) { Log.w(TAG, "volume", e); DebugLog.i("volume send failed: " + e); }
                synchronized (volLock) { if (i < volSent.length) volSent[i] = want[i]; }
            }
            synchronized (volLock) {
                if (!any || java.util.Arrays.equals(volTarget, want)) {
                    if (!any) { volSending = false; return; }
                    // sent what we wanted and nothing newer arrived
                    boolean same = true;
                    for (int i = 0; i < volTarget.length; i++) if (volTarget[i] != volSent[i]) same = false;
                    if (same) { volSending = false; return; }
                }
            }
        }
    }

    // ---------------- phone volume buttons ----------------

    /**
     * A remote-playback media session: while casting, the phone's volume keys
     * (even with the screen off) change the Sonos volume instead of the phone's.
     */
    private void startVolumeSession() {
        try {
            session = new MediaSession(this, "SonoCast");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            setSessionState(PlaybackState.STATE_PLAYING);
            session.setCallback(new MediaSession.Callback() {
                @Override public void onStop() { shutdown("Stopped"); }
            });
            volumeProvider = new VolumeProvider(VolumeProvider.VOLUME_CONTROL_ABSOLUTE, 100, 20) {
                @Override public void onSetVolumeTo(int volume) { setVolume(-1, volume); setCurrentVolume(volume); }
                @Override public void onAdjustVolume(int direction) { DebugLog.i("volume key " + direction); if (direction != 0) changeVolume(direction * KEY_STEP); }
            };
            session.setPlaybackToRemote(volumeProvider);
            session.setActive(true);
            main.removeCallbacks(keepAlive);
            main.postDelayed(keepAlive, 1000);
        } catch (Exception e) {
            Log.w(TAG, "volume session", e);
            session = null;
            volumeProvider = null;
        }
    }

    private void setSessionState(int state) {
        MediaSession ms = session;
        if (ms == null) return;
        ms.setPlaybackState(new PlaybackState.Builder()
                .setState(state, 0, 1f)
                .setActions(PlaybackState.ACTION_STOP)
                .build());
    }

    /**
     * Android sends the volume keys to the most recently active playing session. A music app can steal that
     * position on every track change, so we reclaim it regularly: briefly "skip", then "play" again.
     */
    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (session == null || !AppState.casting) return;
            if (false && phoneMuted && muteWanted) { // 1.3.4: guard off, it churned audio when other apps loaded
                try {
                    AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) {
                        DebugLog.i("phone volume rose, silenced again");
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
                        if (!SonoKeyService.connected) changeVolume(KEY_STEP); // a volume-up press that missed us
                    }
                } catch (Exception ignored) { }
            }
            main.postDelayed(this, 1000);
        }
    };

    /** Another app just started or stopped sound: take the volume keys back right away. */
    private void reclaimSoon() { }

    private void keepVolumeKeys() {
        if (session == null) return;
        try {
            setSessionState(PlaybackState.STATE_SKIPPING_TO_NEXT);
            setSessionState(PlaybackState.STATE_PLAYING);
        } catch (Exception ignored) { }
    }

    private void stopVolumeSession() {
        main.removeCallbacks(keepAlive);
        if (session != null) {
            try { session.setActive(false); session.release(); } catch (Exception ignored) { }
            session = null;
        }
        volumeProvider = null;
    }

    // ---------------- silence the phone while casting ----------------

    /**
     * Called for every 20 ms of captured audio. Once music is clearly playing the phone's own speaker is
     * silenced. If silencing also silences the shared audio (some phones do that), it is switched back
     * on and remembered, so the Sonos is never left without sound.
     */
    private void watchMute(int peak, int ms) {
        if (!muteWanted) return;
        if (!phoneMuted) {
            if (peak > 400) loudMs += ms; else loudMs = 0;
            if (loudMs >= 800) {
                phoneMuted = true;
                DebugLog.i("phone silenced");
                muteVerified = false;
                quietMs = 0;
                main.post(new Runnable() { @Override public void run() { silencePhone(); } });
            }
        } else if (!muteVerified) {
            if (peak > 400) muteVerified = true; else quietMs += ms;
            if (!muteVerified && quietMs >= 1500) {
                DebugLog.i("silence check failed: share went quiet, mute disabled");
                muteWanted = false;
                phoneMuted = false;
                AppState.prefs(this).edit().putBoolean("mute_broken", true).apply();
                noteServer("Silencing the phone also silenced the share, so it was turned off");
                main.post(new Runnable() { @Override public void run() { restorePhone(); } });
            }
        }
    }

    private void silencePhone() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (cur > 0) AppState.prefs(this).edit().putInt("muted_orig", cur).apply();
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        } catch (Exception e) { Log.w(TAG, "silence phone", e); }
    }

    private void restorePhone() {
        phoneMuted = false;
        AppState.restorePhoneVolume(this);
    }

    // ---------------- locks ----------------

    @SuppressWarnings("deprecation")
    private void acquireLocks() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SonoCast:cast");
        wakeLock.acquire();
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        wifiLock = wm.createWifiLock(4 /* WIFI_MODE_FULL_LOW_LATENCY */, "SonoCast:wifi");
        wifiLock.acquire();
        wifiLock2 = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SonoCast:wifi2");
        wifiLock2.acquire();
    }

    private void releaseLocks() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        wifiLock = null;
        if (wifiLock2 != null && wifiLock2.isHeld()) wifiLock2.release();
        wifiLock2 = null;
    }

    // ---------------- 1.3.19 diagnostics (log only, no effect on audio) ----------------

    /** Turns "@uid=10234" in a player line into the app's package name (log only). */
    private String nameApps(String line) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("@uid=(\\d+)").matcher(line);
            StringBuffer out = new StringBuffer();
            while (m.find()) {
                String[] pk = getPackageManager().getPackagesForUid(Integer.parseInt(m.group(1)));
                m.appendReplacement(out, "@" + (pk != null && pk.length > 0 ? pk[0] : m.group(1)));
            }
            m.appendTail(out);
            return out.toString();
        } catch (Throwable t) { return line; }
    }

    /** One line about the phone's state: Wi-Fi, screen, power saving, heat, battery. */
    private String ctx() {
        StringBuilder sb = new StringBuilder();
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            sb.append("wifi ").append(wi.getRssi()).append(" dBm, ").append(wi.getLinkSpeed()).append(" Mbps, ")
                    .append(wi.getFrequency()).append(" MHz");
        } catch (Throwable t) { sb.append("wifi n/a"); }
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            sb.append(" | screen ").append(pm.isInteractive() ? "on" : "off")
                    .append(", battery saver ").append(pm.isPowerSaveMode() ? "ON" : "off")
                    .append(", doze ").append(pm.isDeviceIdleMode() ? "yes" : "no");
            try {
                Object th = PowerManager.class.getMethod("getCurrentThermalStatus").invoke(pm);
                String[] names = {"none", "light", "moderate", "severe", "critical", "emergency", "shutdown"};
                int ti = ((Integer) th).intValue();
                sb.append(", heat ").append(ti >= 0 && ti < names.length ? names[ti] : String.valueOf(ti));
            } catch (Throwable t) { sb.append(", heat n/a"); }
        } catch (Throwable t) { sb.append(" | power n/a"); }
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                sb.append(" | battery ").append(b.getIntExtra("level", -1)).append("% ")
                        .append(b.getIntExtra("temperature", 0) / 10.0).append("C")
                        .append(b.getIntExtra("plugged", 0) != 0 ? " charging" : "");
            }
        } catch (Throwable t) { /* ignore */ }
        return sb.toString();
    }

    private void logCtx(String why) {
        long now = System.currentTimeMillis();
        String sw = lastPlayersAt == 0 ? "no player change yet" : "last player change " + (now - lastPlayersAt) / 1000.0 + " s ago";
        DebugLog.i("ctx[" + why + "] " + ctx() + " | " + sw);
    }

    /** Same, but off the audio capture thread, and not queued behind a slow Sonos check. */
    private void logCtxAsync(final String why) {
        try {
            Thread t = new Thread(new Runnable() { @Override public void run() { logCtx(why); } }, "SonoCast-ctx");
            t.setDaemon(true);
            t.start();
        } catch (Throwable ignored) { }
    }

    /** The "Heard it" button in the notification: stamps this moment in the log. */
    private void markHeard() {
        long now = System.currentTimeMillis();
        DebugLog.i("=== HEARD IT === last stall " + (lastStallAt == 0 ? "none" : (now - lastStallAt) / 1000.0 + " s ago")
                + " | last players: " + (lastPlayersAt == 0 ? "none" : (now - lastPlayersAt) / 1000.0 + " s ago " + lastPlayersTxt)
                + " | level " + (lastPeak * 100 / 32768) + "% | transport " + transport);
        logCtxAsync("heard it");
        android.widget.Toast.makeText(this, "Marked in the log", android.widget.Toast.LENGTH_SHORT).show();
    }

    // ---------------- notification ("tray icon") ----------------

    private void refreshNotification() {
        if (!AppState.casting) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(NOTIF_ID, buildNotification(AppState.status));
    }

    private PendingIntent servicePi(String action, int req) {
        Intent i = new Intent(this, CastService.class).setAction(action);
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.MediaStyle mediaStyle() {
        Notification.MediaStyle st = new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2);
        if (session != null) st.setMediaSession(session.getSessionToken());
        return st;
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String title = "SonoCast → " + (AppState.speakerName.isEmpty() ? "Sonos" : AppState.speakerName);
        int[] v = AppState.volumes;
        String vol = v.length > 0 && v[0] >= 0 ? "  ·  Vol " + v[0] : "";
        Notification.Builder b = Compat.newBuilder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_cast)
                .setContentTitle(title)
                .setContentText(text + vol)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_vol_down), "Vol −", servicePi(ACTION_VOL_DOWN, 1)).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_vol_up), "Vol +", servicePi(ACTION_VOL_UP, 2)).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_mark), "Heard it", servicePi(ACTION_MARK, 5)).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stop), "Stop", servicePi(ACTION_STOP, 4)).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_refresh), "Reconnect", servicePi(ACTION_RECONNECT, 3)).build())
                .setStyle(mediaStyle());
        return b.build();
    }
}

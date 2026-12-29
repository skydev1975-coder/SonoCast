package com.sky75.sonocast;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.sky75.sonocast.core.Equalizer;
import com.sky75.sonocast.core.SonosController;
import com.sky75.sonocast.core.SonosDevice;
import com.sky75.sonocast.core.SonosDiscovery;
import com.sky75.sonocast.core.UpdateChecker;

import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity implements AppState.Listener {

    public static final String EXTRA_AUTOSTART = "autostart";

    private static final int REQ_PERMS = 1;
    private static final int REQ_PROJECTION = 2;

    // Skin colours (set by applySkin before the screen is built)
    static int BG, CARD, CARD_LINE, BTN, BTN_LINE, CYAN, PINK, TEXT, DIM, TITLE, ON_CYAN, ON_PINK;
    static int RADIUS_DP = 14;
    static boolean LIGHT = false, SERIF = false;
    private static final String[] SKIN_NAME = {"Graphite", "Paper", "Harbor"};
    private static int pendingScroll = -1;

    static void applySkin(int i) {
        switch (i) {
            case 1: // Paper: warm light
                BG = Color.parseColor("#F3EEE5"); CARD = Color.parseColor("#FBF8F2"); CARD_LINE = Color.parseColor("#E2D9C9");
                BTN = Color.parseColor("#EFE8DA"); BTN_LINE = Color.parseColor("#D8CDB9");
                CYAN = Color.parseColor("#A9462A"); ON_CYAN = Color.parseColor("#FFFFFF");
                PINK = Color.parseColor("#6B4A35"); ON_PINK = Color.parseColor("#FFFFFF");
                TEXT = Color.parseColor("#2A2520"); DIM = Color.parseColor("#6F655A"); TITLE = Color.parseColor("#2A2520");
                RADIUS_DP = 18; LIGHT = true; SERIF = true;
                break;
            case 2: // Harbor: deep blue
                BG = Color.parseColor("#0F1B2D"); CARD = Color.parseColor("#182840"); CARD_LINE = Color.parseColor("#2A4466");
                BTN = Color.parseColor("#1F3452"); BTN_LINE = Color.parseColor("#2A4466");
                CYAN = Color.parseColor("#8FB4E3"); ON_CYAN = Color.parseColor("#0F1B2D");
                PINK = Color.parseColor("#C9A36B"); ON_PINK = Color.parseColor("#0F1B2D");
                TEXT = Color.parseColor("#E8EEF7"); DIM = Color.parseColor("#9DB0C9"); TITLE = Color.parseColor("#E8EEF7");
                RADIUS_DP = 20; LIGHT = false; SERIF = false;
                break;
            default: // Graphite: grey, black, white
                BG = Color.parseColor("#151516"); CARD = Color.parseColor("#222224"); CARD_LINE = Color.parseColor("#2E2E31");
                BTN = Color.parseColor("#2A2A2D"); BTN_LINE = Color.parseColor("#3A3A3E");
                CYAN = Color.parseColor("#F2F2F3"); ON_CYAN = Color.parseColor("#111113");
                PINK = Color.parseColor("#B8B8BE"); ON_PINK = Color.parseColor("#111113");
                TEXT = Color.parseColor("#ECECEE"); DIM = Color.parseColor("#A1A1A6"); TITLE = Color.parseColor("#FFFFFF");
                RADIUS_DP = 16; LIGHT = false; SERIF = false;
                break;
        }
    }

    private static final int[] BUF_MS = {300, 800, 1500, 2500};
    private static final String[] BUF_NAME = {"Low delay", "Balanced", "Smooth", "Extra smooth"};

    private TextView qualityView;
    private TextView statusView;
    private TextView detailView;
    private TextView updateBanner;
    private Button castButton;
    private TextView castSub;
    private Button bufferButton;
    private Button muteButton;
    private ScrollView scrollView;
    private Button batteryButton;
    private Button keysButton;
    private Button captureButton;
    private LinearLayout speakerList;
    private LinearLayout volumeBox;
    private EditText ipInput;
    private Button eqToggle;
    private final SeekBar[] bandBars = new SeekBar[Equalizer.BANDS];
    private final TextView[] bandLabels = new TextView[Equalizer.BANDS];
    private SeekBar preampBar;
    private TextView preampLabel;
    private final List<SeekBar> volBars = new ArrayList<>();
    private final List<TextView> volLabels = new ArrayList<>();
    private boolean draggingVolume;

    private final List<SonosDevice> speakers = new ArrayList<>();
    /** Hosts of the selected speakers; the first one plays the stream, the rest join it in sync. */
    private final List<String> sel = new ArrayList<>();
    private String updateUrl;

    // ---------------- lifecycle ----------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (prefs().getInt("buf_v", 0) < 1) prefs().edit().putInt("buf", 2).putInt("buf_v", 1).apply();
        applySkin(prefs().getInt("skin", 0));
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(LIGHT ? (0x2000 | 0x10) : 0);
        AppState.loadEq(this);
        DebugLog.i("screen opened");
        if (!AppState.casting) AppState.restorePhoneVolume(this);
        loadSelection();
        autoPickMusicApp();
        setContentView(buildUi());
        refreshEqUi();
        renderSpeakers();
        renderVolume();
        scan();
        fetchVolumes();
        autoCheckUpdate();
        handleIntent(getIntent());
        if (pendingScroll >= 0) {
            final int y = pendingScroll;
            pendingScroll = -1;
            scrollView.post(new Runnable() { @Override public void run() { scrollView.scrollTo(0, y); } });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i != null && i.getBooleanExtra(EXTRA_AUTOSTART, false) && !AppState.casting) {
            i.removeExtra(EXTRA_AUTOSTART);
            onCastClicked();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (batteryButton != null) refreshOptions();
        AppState.setListener(this);
        refreshQuality();
        onStateChanged();
        maybeAskVolumeKeys();
    }

    /** Once, after the first successful cast: offer the optional volume-key switch. */
    private void maybeAskVolumeKeys() {
        if (!AppState.casting || SonoKeyService.connected || prefs().getBoolean("key_prompt_done", false)) return;
        String st = AppState.status == null ? "" : AppState.status;
        if (!st.startsWith("Streaming")) return;
        prefs().edit().putBoolean("key_prompt_done", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Volume buttons")
                .setMessage("Want the phone's volume buttons to control the Sonos in every app?\n\nIt takes one switch in Settings.")
                .setPositiveButton("Turn on", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { openKeySettings(); }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    @Override protected void onPause() {
        AppState.setListener(null);
        super.onPause();
    }

    // ---------------- UI ----------------

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = vbox();
        root.setPadding(dp(18), dp(24), dp(18), dp(32));
        scroll.addView(root);

        LinearLayout head = hbox();
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final int curSkin = prefs().getInt("skin", 0);
        Button lookBtn = button("Look: " + SKIN_NAME[curSkin], false);
        click(lookBtn, new Runnable() { @Override public void run() {
            prefs().edit().putInt("skin", (curSkin + 1) % SKIN_NAME.length).apply();
            pendingScroll = scrollView.getScrollY();
            recreate();
        } });
        LinearLayout.LayoutParams lkp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lkp.rightMargin = dp(12);
        head.addView(lookBtn, lkp);
        TextView title = text("SonoCast", 30, TITLE);
        title.setTypeface(SERIF ? Typeface.create("serif", Typeface.BOLD) : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.addView(title);
        root.addView(head);
        root.addView(text("Any app's audio → your Sonos", 14, DIM));
        qualityView = text("", 12, CYAN);
        qualityView.setPadding(0, dp(4), 0, 0);
        root.addView(qualityView);

        updateBanner = text("", 14, ON_PINK);
        updateBanner.setBackground(round(PINK, PINK));
        updateBanner.setPadding(dp(14), dp(10), dp(14), dp(10));
        updateBanner.setVisibility(View.GONE);
        click(updateBanner, new Runnable() { @Override public void run() { if (updateUrl != null) openUrl(updateUrl); } });
        LinearLayout.LayoutParams ulp = matchWrap();
        ulp.topMargin = dp(12);
        root.addView(updateBanner, ulp);

        statusView = text("Idle", 15, TEXT);
        statusView.setPadding(0, dp(14), 0, dp(6));
        root.addView(statusView);

        TextView tipIcon = text("ⓘ  Made for music", 12, DIM);
        tipIcon.setPadding(0, 0, 0, dp(2));
        tipIcon.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showVideoTip(); } });
        root.addView(tipIcon);

        // Music app filter
        LinearLayout mc = card(root, "MUSIC APP");
        captureButton = button("", false);
        click(captureButton, new Runnable() { @Override public void run() { chooseCaptureApp(); } });
        mc.addView(captureButton, matchWrap());
        mc.addView(text("Only this app's sound goes to the Sonos. Other apps stay on the phone.", 12, DIM));

        // Speakers
        LinearLayout sp = card(root, "SPEAKERS");
        speakerList = vbox();
        sp.addView(speakerList);
        sp.addView(text("Tick more than one for party mode: they play together, in sync.", 12, DIM));
        LinearLayout row = hbox();
        ipInput = new EditText(this);
        ipInput.setHint("Or type speaker IP, e.g. 192.168.1.40");
        ipInput.setHintTextColor(DIM);
        ipInput.setTextColor(TEXT);
        ipInput.setSingleLine(true);
        ipInput.setInputType(InputType.TYPE_CLASS_PHONE);
        row.addView(ipInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button use = button("Add", false);
        click(use, new Runnable() { @Override public void run() { useManualIp(); } });
        row.addView(use);
        sp.addView(row);
        Button scanBtn = button("Scan network", false);
        click(scanBtn, new Runnable() { @Override public void run() { scan(); } });
        sp.addView(scanBtn, matchWrap());

        // Cast button
        castButton = button("START CASTING", true);
        castButton.setTextSize(18);
        click(castButton, new Runnable() { @Override public void run() { onCastClicked(); } });
        android.widget.FrameLayout castWrap = new android.widget.FrameLayout(this);
        castWrap.addView(castButton, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        castSub = new TextView(this);
        castSub.setTextSize(12);
        castSub.setElevation(dp(16));
        castSub.setSingleLine(true);
        castSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        castSub.setGravity(android.view.Gravity.CENTER);
        castSub.setPadding(dp(14), 0, dp(14), 0);
        android.widget.FrameLayout.LayoutParams slp2 = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM);
        slp2.bottomMargin = dp(10);
        castWrap.addView(castSub, slp2);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(78));
        clp.topMargin = dp(16);
        root.addView(castWrap, clp);
        updateCastSub();

        // Volume
        LinearLayout vc = card(root, "SONOS VOLUME");
        volumeBox = vbox();
        vc.addView(volumeBox);
        vc.addView(text("Phone volume buttons also control the Sonos while casting.", 12, DIM));

        // EQ
        LinearLayout eq = card(root, "EQUALIZER");
        eqToggle = button("EQ ON", false);
        click(eqToggle, new Runnable() { @Override public void run() {
            AppState.EQ.setEnabled(!AppState.EQ.isEnabled());
            AppState.saveEq(MainActivity.this);
            refreshEqUi();
        } });
        eq.addView(eqToggle, matchWrap());

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout presets = hbox();
        for (int i = 0; i < Equalizer.PRESET_NAMES.length; i++) {
            final int idx = i;
            Button b = button(Equalizer.PRESET_NAMES[i], false);
            click(b, new Runnable() { @Override public void run() {
                AppState.EQ.applyPreset(idx);
                AppState.EQ.setEnabled(true);
                AppState.saveEq(MainActivity.this);
                refreshEqUi();
            } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            presets.addView(b, lp);
        }
        hs.addView(presets);
        eq.addView(hs);

        LinearLayout mine = hbox();
        Button myApply = button("★ My preset", false);
        click(myApply, new Runnable() { @Override public void run() {
            if (!AppState.hasMyPreset(MainActivity.this)) { toast("Set the sliders, then tap \"Save as My preset\""); return; }
            AppState.applyMyPreset(MainActivity.this);
            AppState.saveEq(MainActivity.this);
            refreshEqUi();
        } });
        Button mySave = button("Save as My preset", false);
        click(mySave, new Runnable() { @Override public void run() {
            AppState.saveMyPreset(MainActivity.this);
            toast("Saved as My preset");
        } });
        mine.addView(myApply);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = dp(6);
        mine.addView(mySave, mlp);
        eq.addView(mine);

        preampLabel = text("", 13, DIM);
        eq.addView(preampLabel);
        preampBar = seek(24);
        preampBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!user) return;
                AppState.EQ.setPreamp(v - 12);
                preampLabel.setText(dbLabel("Preamp", v - 12));
            }
            @Override public void onStopTrackingTouch(SeekBar s) { AppState.saveEq(MainActivity.this); }
        });
        eq.addView(preampBar, matchWrap());

        for (int i = 0; i < Equalizer.BANDS; i++) {
            final int band = i;
            bandLabels[i] = text("", 13, DIM);
            eq.addView(bandLabels[i]);
            bandBars[i] = seek(24);
            bandBars[i].setOnSeekBarChangeListener(new SimpleSeek() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                    if (!user) return;
                    AppState.EQ.setBand(band, v - 12);
                    bandLabels[band].setText(dbLabel(Equalizer.LABELS[band], v - 12));
                }
                @Override public void onStopTrackingTouch(SeekBar s) { AppState.saveEq(MainActivity.this); }
            });
            eq.addView(bandBars[i], matchWrap());
        }

        // Options
        bufferButton = optionButton(root);
        click(bufferButton, new Runnable() { @Override public void run() {
            int i = (prefs().getInt("buf", 2) + 1) % BUF_MS.length;
            prefs().edit().putInt("buf", i).apply();
            refreshOptions();
            applyHint();
        } });
        muteButton = optionButton(root);
        click(muteButton, new Runnable() { @Override public void run() {
            boolean broken = prefs().getBoolean("mute_broken", false);
            boolean on = prefs().getBoolean("mute_phone", false);
            if (broken) {
                prefs().edit().putBoolean("mute_broken", false).putBoolean("mute_phone", true).apply();
            } else {
                prefs().edit().putBoolean("mute_phone", !on).apply();
            }
            refreshOptions();
            applyHint();
        } });
        batteryButton = optionButton(root);
        click(batteryButton, new Runnable() { @Override public void run() { askBattery(); } });
        keysButton = optionButton(root);
        click(keysButton, new Runnable() { @Override public void run() { openKeySettings(); } });
        refreshOptions();

        detailView = text("", 11, DIM);
        detailView.setTextIsSelectable(true);
        detailView.setPadding(0, dp(8), 0, 0);
        root.addView(detailView);

        // About & support
        LinearLayout ab = card(root, "ABOUT & SUPPORT");
        ab.addView(text("SonoCast v" + AppState.VERSION_NAME + "  ·  made by skydev1975", 13, TEXT));
        ab.addView(text("Free forever. No ads, no license, no account, no expiry. Donations are optional and never unlock anything.", 12, TEXT));
        Button upd = button("Check for updates", false);
        click(upd, new Runnable() { @Override public void run() { checkUpdate(true); } });
        ab.addView(upd, matchWrap());
        Button coffee = button("☕ Buy me a coffee", false);
        click(coffee, new Runnable() { @Override public void run() { openUrl(AppState.COFFEE_URL); } });
        ab.addView(coffee, matchWrap());
        Button square = button("Donate (card) — Square", false);
        click(square, new Runnable() { @Override public void run() { openUrl(AppState.SQUARE_URL); } });
        ab.addView(square, matchWrap());
        Button gh = button("GitHub", false);
        click(gh, new Runnable() { @Override public void run() { openUrl(AppState.GITHUB_URL); } });
        ab.addView(gh, matchWrap());
        Button logShare = button("Share debug log", false);
        click(logShare, new Runnable() { @Override public void run() {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "SonoCast debug log")
                    .putExtra(Intent.EXTRA_TEXT, DebugLog.export(MainActivity.this));
            startActivity(Intent.createChooser(i, "Send debug log"));
        } });
        ab.addView(logShare, matchWrap());
        Button logCopy = button("Copy debug log", false);
        click(logCopy, new Runnable() { @Override public void run() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("SonoCast log", DebugLog.export(MainActivity.this)));
            toast("Debug log copied — paste it in the chat");
        } });
        ab.addView(logCopy, matchWrap());
        Button logClear = button("Clear debug log", false);
        click(logClear, new Runnable() { @Override public void run() { DebugLog.clear(); toast("Log cleared"); } });
        ab.addView(logClear, matchWrap());
        Button bug = button("Report a bug / send a suggestion", false);
        click(bug, new Runnable() { @Override public void run() { openUrl(AppState.ISSUES_URL); } });
        ab.addView(bug, matchWrap());
        TextView btc = text("Bitcoin: " + AppState.BTC_ADDRESS, 11, DIM);
        btc.setTextIsSelectable(true);
        btc.setPadding(0, dp(8), 0, 0);
        ab.addView(btc);
        Button copy = button("Copy Bitcoin address", false);
        click(copy, new Runnable() { @Override public void run() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Bitcoin address", AppState.BTC_ADDRESS));
            toast("Bitcoin address copied");
        } });
        ab.addView(copy, matchWrap());

        TextView tip = text("Audio share: Android shows a \"start recording or casting\" prompt. That is only how it lets "
                + "SonoCast hear your music. Choose \"Entire screen\". Only sound is shared — the screen is never recorded or sent. "
                + "Made for music: video will be about 2 seconds late (Sonos).", 12, DIM);
        tip.setPadding(0, dp(14), 0, 0);
        root.addView(tip);
        return scroll;
    }

    private Button optionButton(LinearLayout root) {
        Button b = button("", false);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = dp(8);
        root.addView(b, lp);
        return b;
    }

    private void refreshOptions() {
        int i = prefs().getInt("buf", 2);
        if (i < 0 || i >= BUF_MS.length) i = 2;
        bufferButton.setText("Smoothness: " + BUF_NAME[i] + "  (tap to change)\nChoppy sound? Pick a higher level.");
        String capLabel = prefs().getString("cap_label", null);
        captureButton.setText(capLabel == null
                ? "All apps  (tap to pick your music app)" : "\u266A  " + capLabel + "  (tap to change)");
        updateCastSub();
        PowerManager pmx = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean bgOk = pmx.isIgnoringBatteryOptimizations(getPackageName());
        batteryButton.setText(bgOk
                ? "Background running: allowed" : "Background running: tap to allow (keeps sound steady)");
        batteryButton.setTextColor(bgOk ? CYAN : TEXT);
        boolean broken = prefs().getBoolean("mute_broken", false);
        boolean on = prefs().getBoolean("mute_phone", false);
        muteButton.setText(broken ? "Silence phone: auto-disabled (this phone silences the share) \u2014 tap to retry"
                : "Silence phone while casting: " + (on ? "ON" : "OFF") + "  (tap to switch)");
        muteButton.setTextColor(on && !broken ? CYAN : TEXT);
        boolean keysOn = SonoKeyService.connected;
        keysButton.setText(keysOn
                ? "Volume keys in any app: ON"
                : "Volume keys in any app: tap to turn on\n(so the buttons change Sonos while another app is open)");
        keysButton.setTextColor(keysOn ? CYAN : TEXT);
    }

    private void openKeySettings() {
        if (SonoKeyService.connected) { toast("Already on"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Volume keys: 2 steps")
                .setMessage("1. Open App permissions, tap the three dots (top right), then \"Allow restricted settings\". (Phones block installed apps until you do.)\n\n2. Open Accessibility, tap Installed apps, then SonoCast volume keys, and switch it on.")
                .setPositiveButton("1. Permissions", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            startActivity(new Intent("android.intent.action.MANAGE_APP_PERMISSIONS")
                                    .putExtra("android.intent.extra.PACKAGE_NAME", getPackageName()));
                        } catch (Exception e) {
                            try {
                                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + getPackageName())));
                                toast("Tap Permissions, then the three dots");
                            } catch (Exception e2) { toast("Open Settings > Apps > SonoCast > Permissions"); }
                        }
                    }
                })
                .setNeutralButton("2. Accessibility", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                        catch (Exception e) { toast("Open Settings > Accessibility"); }
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void chooseCaptureApp() { chooseCaptureApp(false); }

    private void chooseCaptureApp(final boolean showOther) {
        if (AppState.casting) { toast("Stop casting to change this"); return; }
        toast("Loading apps…");
        new Thread(new Runnable() { @Override public void run() {
            final android.content.pm.PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(q, 0);
            java.util.HashSet<String> players = new java.util.HashSet<>();
            String[] acts = {"android.media.browse.MediaBrowserService", "androidx.media3.session.MediaSessionService", "androidx.media.MediaBrowserServiceCompat"};
            for (String act : acts) {
                try {
                    for (android.content.pm.ResolveInfo si : pm.queryIntentServices(new Intent(act), 0)) players.add(si.serviceInfo.packageName);
                } catch (Throwable ignored) { }
            }
            java.util.TreeMap<String, String> music = new java.util.TreeMap<>();
            java.util.TreeMap<String, String> other = new java.util.TreeMap<>();
            for (android.content.pm.ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName())) continue;
                String key = ri.loadLabel(pm).toString() + "\u0000" + pkg;
                if (players.contains(pkg) || Compat.isMusicApp(ri.activityInfo.applicationInfo)) music.put(key, pkg); else other.put(key, pkg);
            }
            final List<String> pkgs = new ArrayList<>();
            final List<String> labels = new ArrayList<>();
            pkgs.add(null);
            labels.add("All apps (other apps may cause dropouts)");
            for (java.util.Map.Entry<String, String> e : music.entrySet()) {
                labels.add("\u266A  " + e.getKey().substring(0, e.getKey().indexOf('\u0000')));
                pkgs.add(e.getValue());
            }
            if (showOther) {
                for (java.util.Map.Entry<String, String> e : other.entrySet()) {
                    labels.add(e.getKey().substring(0, e.getKey().indexOf('\u0000')));
                    pkgs.add(e.getValue());
                }
            } else {
                labels.add("Not listed? Show all other apps\u2026");
                pkgs.add("*more*");
            }
            runOnUiThread(new Runnable() { @Override public void run() {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Which app should play on the Sonos?")
                        .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                if ("*more*".equals(pkgs.get(which))) { chooseCaptureApp(true); return; }
                                SharedPreferences.Editor ed = prefs().edit();
                                if (pkgs.get(which) == null) ed.remove("cap_pkg").remove("cap_label");
                                else ed.putString("cap_pkg", pkgs.get(which))
                                        .putString("cap_label", labels.get(which).replace("\u266A  ", ""));
                                ed.putBoolean("cap_auto_done", true).apply();
                                refreshOptions();
                            }
                        })
                        .show();
            } });
        } }).start();
    }

    /** First launch: pre-select SimpMusic (or another known music app) so the filter is on by default. */
    private void autoPickMusicApp() {
        if (prefs().getBoolean("cap_auto_done", false) || prefs().getString("cap_pkg", null) != null) return;
        prefs().edit().putBoolean("cap_auto_done", true).apply();
        android.content.pm.PackageManager pm = getPackageManager();
        String[] order = {"com.maxrave.simpmusic", "com.spotify.music", "com.google.android.apps.youtube.music"};
        for (String pkg : order) {
            try {
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                prefs().edit().putString("cap_pkg", pkg).putString("cap_label", ai.loadLabel(pm).toString()).apply();
                return;
            } catch (Exception ignored) { }
        }
    }

    private int captureUid() {
        String pkg = prefs().getString("cap_pkg", null);
        if (pkg == null) return -1;
        try { return getPackageManager().getApplicationInfo(pkg, 0).uid; }
        catch (Exception e) { return -1; }
    }

    /** Visual only: a small line inside the cast button showing the music app and speaker(s). */
    private void updateCastSub() {
        if (castSub == null || castButton == null) return;
        String app = prefs().getString("cap_label", null);
        StringBuilder sp = new StringBuilder();
        for (int i = 0; i < sel.size(); i++) {
            if (i > 0) sp.append(", ");
            sp.append(speakerName(sel.get(i)));
        }
        castSub.setText("\u266A  " + (app == null ? "All apps" : app) + "  \u2192  " + (sp.length() == 0 ? "no speaker" : sp.toString()));
        castSub.setTextColor(AppState.casting ? ON_PINK : ON_CYAN);
        castButton.setPadding(dp(14), dp(6), dp(14), dp(26));
    }

    private void applyHint() {
        if (AppState.casting) toast("Stop and start casting to apply");
    }

    private void refreshQuality() {
        String wifi = "";
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            int ls = wi == null ? -1 : wi.getLinkSpeed();
            if (ls > 0) wifi = "  ·  Wi-Fi " + ls + " Mbps";
        } catch (Exception ignored) { }
        qualityView.setText("Stream: 44.1 kHz · 16-bit · stereo · uncompressed (1411 kbps)" + wifi);
    }

    private void refreshEqUi() {
        boolean on = AppState.EQ.isEnabled();
        eqToggle.setText(on ? "EQ ON" : "EQ OFF");
        styleButton(eqToggle, on);
        int pre = Math.round(AppState.EQ.getPreamp());
        preampBar.setProgress(pre + 12);
        preampLabel.setText(dbLabel("Preamp", pre));
        for (int i = 0; i < Equalizer.BANDS; i++) {
            int g = Math.round(AppState.EQ.getBand(i));
            bandBars[i].setProgress(g + 12);
            bandLabels[i].setText(dbLabel(Equalizer.LABELS[i], g));
        }
    }

    private static String dbLabel(String name, int db) {
        return name + "   " + (db > 0 ? "+" : "") + db + " dB";
    }

    private void renderSpeakers() {
        speakerList.removeAllViews();
        if (speakers.isEmpty()) {
            speakerList.addView(text("No speakers found yet", 14, DIM));
            updateCastSub();
            return;
        }
        for (final SonosDevice d : speakers) {
            int pos = sel.indexOf(d.host);
            String mark = pos < 0 ? "☐ " : (pos == 0 ? "☑ " : "☑ ");
            String tag = pos == 0 && sel.size() > 1 ? "   (main)" : "";
            Button b = button(mark + d.label() + tag, pos >= 0);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            click(b, new Runnable() { @Override public void run() { toggle(d); } });
            LinearLayout.LayoutParams lp = matchWrap();
            lp.bottomMargin = dp(6);
            speakerList.addView(b, lp);
        }
        updateCastSub();
    }

    private void renderVolume() {
        volumeBox.removeAllViews();
        volBars.clear();
        volLabels.clear();
        int[] cur = AppState.volumes;
        if (cur.length != sel.size()) {
            cur = new int[sel.size()];
            for (int i = 0; i < cur.length; i++) cur[i] = -1;
            if (!AppState.casting) AppState.volumes = cur;
        }
        if (sel.isEmpty()) {
            volumeBox.addView(text("Pick a speaker first", 14, DIM));
            return;
        }
        for (int i = 0; i < sel.size(); i++) {
            final int idx = i;
            TextView label = text(speakerName(sel.get(i)) + "   —", 14, TEXT);
            volumeBox.addView(label);
            SeekBar bar = seek(100);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                    if (user) volLabels.get(idx).setText(speakerName(sel.get(idx)) + "   " + v);
                }
                @Override public void onStartTrackingTouch(SeekBar s) { draggingVolume = true; }
                @Override public void onStopTrackingTouch(SeekBar s) {
                    draggingVolume = false;
                    pushVolume(idx, s.getProgress());
                }
            });
            volumeBox.addView(bar, matchWrap());
            volLabels.add(label);
            volBars.add(bar);
        }
        syncVolumeBars();
    }

    private void syncVolumeBars() {
        int[] v = AppState.volumes;
        for (int i = 0; i < volBars.size() && i < sel.size(); i++) {
            if (i < v.length && v[i] >= 0) {
                volBars.get(i).setProgress(v[i]);
                volLabels.get(i).setText(speakerName(sel.get(i)) + "   " + v[i]);
            }
        }
    }

    private String speakerName(String host) {
        for (SonosDevice d : speakers) {
            if (d.host.equals(host)) return d.roomName == null || d.roomName.isEmpty() ? host : d.roomName;
        }
        return host;
    }

    @Override
    public void onStateChanged() {
        String s = AppState.status;
        statusView.setText(AppState.casting ? "● " + s : s);
        statusView.setTextColor(AppState.casting ? CYAN : TEXT);
        castButton.setText(AppState.casting ? "STOP CASTING" : "START CASTING");
        styleButton(castButton, !AppState.casting);
        if (AppState.casting) { castButton.setBackground(round(PINK, PINK)); castButton.setTextColor(ON_PINK); }
        updateCastSub();
        detailView.setText(AppState.casting ? AppState.detail : "");
        if (!draggingVolume) syncVolumeBars();
    }

    // ---------------- speakers ----------------

    private void loadSelection() {
        SharedPreferences p = prefs();
        String saved = p.getString("sel", null);
        if (saved == null && p.getString("host", null) != null) saved = p.getString("host", null); // from v1.0
        if (saved != null) {
            for (String h : saved.split(",")) {
                if (h.isEmpty() || sel.contains(h)) continue;
                sel.add(h);
                speakers.add(new SonosDevice(h, p.getString("n_" + h, p.getString("name", null)), null, p.getString("u_" + h, p.getString("uuid", null))));
            }
        }
    }

    private void saveSelection() {
        StringBuilder sb = new StringBuilder();
        for (String h : sel) { if (sb.length() > 0) sb.append(','); sb.append(h); }
        prefs().edit().putString("sel", sb.toString()).apply();
    }

    private void saveDevice(SonosDevice d) {
        prefs().edit().putString("n_" + d.host, d.roomName).putString("u_" + d.host, d.uuid).apply();
    }

    private void toggle(SonosDevice d) {
        if (AppState.casting) { toast("Stop casting to change speakers"); return; }
        if (sel.contains(d.host)) sel.remove(d.host); else sel.add(d.host);
        saveDevice(d);
        saveSelection();
        AppState.volumes = new int[0];
        renderSpeakers();
        renderVolume();
        fetchVolumes();
    }

    private void useManualIp() {
        final String ip = ipInput.getText().toString().trim();
        if (ip.isEmpty()) return;
        new Thread(new Runnable() { @Override public void run() {
            final SonosDevice d = SonosDiscovery.describe(ip);
            runOnUiThread(new Runnable() { @Override public void run() {
                if (d.roomName == null) toast("Couldn't read a Sonos at " + ip + " — adding it anyway");
                addOrReplace(d);
                if (!sel.contains(d.host)) toggle(d); else renderSpeakers();
            } });
        } }).start();
    }

    private void addOrReplace(SonosDevice d) {
        for (int i = 0; i < speakers.size(); i++) {
            if (speakers.get(i).host.equals(d.host)) { speakers.set(i, d); saveDevice(d); return; }
        }
        speakers.add(d);
        saveDevice(d);
    }

    /** True when a VPN is active on the phone (it can hide the Sonos from the scan). */
    private boolean vpnOn() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private void scan() {
        if (!AppState.casting) AppState.update("Scanning for Sonos…");
        new Thread(new Runnable() { @Override public void run() {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiManager.MulticastLock lock = wm.createMulticastLock("sonocast");
            lock.setReferenceCounted(false);
            List<SonosDevice> found;
            try {
                lock.acquire();
                found = SonosDiscovery.discover(3000);
            } catch (Exception e) {
                found = new ArrayList<>();
            } finally {
                lock.release();
            }
            final List<SonosDevice> result = found;
            runOnUiThread(new Runnable() { @Override public void run() {
                for (SonosDevice d : result) addOrReplace(d);
                if (sel.isEmpty() && result.size() == 1) toggle(result.get(0));
                renderSpeakers();
                renderVolume();
                boolean vpn = vpnOn();
                DebugLog.i("scan: found " + result.size() + ", vpn " + (vpn ? "on" : "off"));
                if (!AppState.casting) {
                    AppState.update(result.isEmpty()
                            ? (vpn ? "No Sonos found — VPN is on, it can hide the Sonos" : "No Sonos found — check Wi-Fi or type the IP")
                            : "Found " + result.size() + " speaker" + (result.size() == 1 ? "" : "s"));
                }
            } });
        } }).start();
    }

    private void fetchVolumes() {
        if (AppState.casting) return;
        final List<String> hosts = new ArrayList<>(sel);
        new Thread(new Runnable() { @Override public void run() {
            int[] v = new int[hosts.size()];
            for (int i = 0; i < v.length; i++) {
                try { v[i] = new SonosController(hosts.get(i)).getVolume(); } catch (Exception e) { v[i] = -1; }
            }
            if (!AppState.casting && v.length == sel.size()) { AppState.volumes = v; AppState.update(null); }
        } }).start();
    }

    private void pushVolume(final int idx, final int v) {
        int[] cur = AppState.volumes.clone();
        if (idx < cur.length) cur[idx] = v;
        if (!AppState.casting) AppState.volumes = cur;
        if (AppState.casting) {
            startService(new Intent(this, CastService.class).setAction(CastService.ACTION_SET_VOL)
                    .putExtra(CastService.EXTRA_VOLUME, v).putExtra(CastService.EXTRA_INDEX, idx));
        } else if (idx < sel.size()) {
            final String host = sel.get(idx);
            new Thread(new Runnable() { @Override public void run() {
                try { new SonosController(host).setVolume(v); } catch (Exception ignored) { }
            } }).start();
        }
    }

    // ---------------- volume keys while the screen is open ----------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (AppState.casting && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            startService(new Intent(this, CastService.class)
                    .setAction(keyCode == KeyEvent.KEYCODE_VOLUME_UP ? CastService.ACTION_VOL_UP : CastService.ACTION_VOL_DOWN));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (AppState.casting && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) return true;
        return super.onKeyUp(keyCode, event);
    }

    // ---------------- start / stop ----------------

    private void onCastClicked() {
        if (AppState.casting) {
            startService(new Intent(this, CastService.class).setAction(CastService.ACTION_STOP));
            return;
        }
        if (sel.isEmpty()) { toast("Pick a speaker first"); return; }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            need.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            return;
        }
        explainThenStart();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Audio permission is needed to share what's playing");
            return;
        }
        explainThenStart();
    }

    private void showVideoTip() {
        new AlertDialog.Builder(this)
                .setTitle("Made for music")
                .setMessage("Music, podcasts and radio sound perfect.\n\nVideo will be about 2 seconds behind the picture. "
                        + "That is how Sonos works, not a problem with the app.")
                .setPositiveButton("Got it", null)
                .show();
    }

    /** First time only: one short note about Android's prompt. After that, straight to the prompt. */
    private void explainThenStart() {
        if (!prefs().getBoolean("seen_share_info", false)) {
            new AlertDialog.Builder(this)
                    .setTitle("Audio share")
                    .setMessage("Android will ask to start recording or casting. That is only how it lets SonoCast hear "
                            + "your music app. Only sound is shared, never your screen.\n\nChoose \"Entire screen\".\n\nTip: made for music. Video will be about 2 seconds late (Sonos).")
                    .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            prefs().edit().putBoolean("seen_share_info", true).apply();
                            requestProjection();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        requestProjection();
    }

    private void askBattery() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) { toast("Already allowed"); return; }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
        }
    }

    @SuppressWarnings("deprecation")
    private void requestProjection() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(Compat.screenCaptureIntent(mpm), REQ_PROJECTION);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PROJECTION) return;
        if (resultCode != RESULT_OK || data == null) {
            AppState.update("Audio share was cancelled");
            return;
        }
        String[] hosts = new String[sel.size()];
        String[] uuids = new String[sel.size()];
        String[] names = new String[sel.size()];
        for (int i = 0; i < hosts.length; i++) {
            hosts[i] = sel.get(i);
            names[i] = speakerName(sel.get(i));
            uuids[i] = prefs().getString("u_" + sel.get(i), null);
            for (SonosDevice d : speakers) if (d.host.equals(sel.get(i)) && d.uuid != null) uuids[i] = d.uuid;
        }
        int buf = BUF_MS[Math.max(0, Math.min(BUF_MS.length - 1, prefs().getInt("buf", 2)))];
        Intent svc = new Intent(this, CastService.class)
                .setAction(CastService.ACTION_START)
                .putExtra(CastService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(CastService.EXTRA_DATA, data)
                .putExtra(CastService.EXTRA_HOSTS, hosts)
                .putExtra(CastService.EXTRA_UUIDS, uuids)
                .putExtra(CastService.EXTRA_NAMES, names)
                .putExtra(CastService.EXTRA_MODE, 0)
                .putExtra(CastService.EXTRA_BUFFER, buf)
                .putExtra(CastService.EXTRA_UID, captureUid());
        Compat.startForegroundService(this, svc);
    }

    // ---------------- updates + links ----------------

    private void autoCheckUpdate() {
        long last = prefs().getLong("last_update_check", 0);
        if (System.currentTimeMillis() - last < 24L * 3600 * 1000) return;
        checkUpdate(false);
    }

    private void checkUpdate(final boolean manual) {
        new Thread(new Runnable() { @Override public void run() {
            UpdateChecker.Result r = null;
            boolean failed = false;
            try {
                r = UpdateChecker.check(AppState.REPO, AppState.VERSION_NAME);
                prefs().edit().putLong("last_update_check", System.currentTimeMillis()).apply();
            } catch (Exception e) {
                failed = true;
            }
            final UpdateChecker.Result res = r;
            final boolean err = failed;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (res != null && res.newer) {
                    updateUrl = res.apkUrl != null ? res.apkUrl : res.pageUrl;
                    updateBanner.setText("Update available: v" + res.latest + " — tap to download");
                    updateBanner.setVisibility(View.VISIBLE);
                } else if (manual) {
                    if (err) toast("Couldn't check for updates — are you online?");
                    else if (res == null) toast("No releases published yet");
                    else toast("You're up to date (v" + AppState.VERSION_NAME + ")");
                }
            } });
        } }).start();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("No app can open this link");
        }
    }

    // ---------------- view helpers ----------------

    private SharedPreferences prefs() { return AppState.prefs(this); }

    private void click(View v, final Runnable r) {
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { r.run(); } });
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout card(LinearLayout parent, String heading) {
        LinearLayout c = vbox();
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        c.setBackground(round(CARD, CARD_LINE));
        TextView h = text(heading, 12, PINK);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setLetterSpacing(0.15f);
        h.setPadding(0, 0, 0, dp(8));
        c.addView(h);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = dp(14);
        parent.addView(c, lp);
        return c;
    }

    private GradientDrawable round(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(RADIUS_DP));
        g.setStroke(dp(1), stroke);
        return g;
    }

    private Button button(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        styleButton(b, primary);
        return b;
    }

    private void styleButton(Button b, boolean primary) {
        b.setTextColor(primary ? ON_CYAN : TEXT);
        b.setBackground(primary ? round(CYAN, CYAN) : round(BTN, BTN_LINE));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
    }

    private SeekBar seek(int max) {
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.getProgressDrawable().setTint(CYAN);
        s.getThumb().setTint(PINK);
        return s;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }
}

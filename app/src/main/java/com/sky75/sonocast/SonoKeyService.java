package com.sky75.sonocast;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Optional. Lets SonoCast hear the phone's volume keys while another app is on screen,
 * so they change the Sonos volume instead of the phone's. It reads nothing else.
 * Because it takes the keys, Android draws no volume bar, so it draws a small one itself.
 */
public class SonoKeyService extends AccessibilityService {
    public static volatile boolean connected;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout bar;
    private TextView barText;
    private View barFill;
    private int barWidth;
    private boolean barShown;
    private final Runnable hideBar = new Runnable() {
        @Override public void run() { removeBar(); }
    };

    @Override protected void onServiceConnected() { connected = true; DebugLog.i("volume key helper on"); }
    @Override public boolean onUnbind(android.content.Intent i) { connected = false; ui.removeCallbacks(hideBar); removeBar(); return super.onUnbind(i); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if ((k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN) || !AppState.casting) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            DebugLog.i("volume key (helper) " + (k == KeyEvent.KEYCODE_VOLUME_UP ? "up" : "down"));
            CastService.pressKey(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            int[] v = AppState.volumes;
            if (v != null && v.length > 0 && v[0] >= 0) showBar(v[0]);
        }
        return true;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void showBar(int vol) {
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (bar == null) {
                bar = new LinearLayout(this);
                bar.setOrientation(LinearLayout.VERTICAL);
                bar.setPadding(dp(20), dp(12), dp(20), dp(14));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#EE1B2430"));
                bg.setCornerRadius(dp(22));
                bar.setBackground(bg);
                barText = new TextView(this);
                barText.setTextColor(Color.WHITE);
                barText.setTextSize(15);
                barText.setGravity(Gravity.CENTER);
                bar.addView(barText, new LinearLayout.LayoutParams(-1, -2));
                barWidth = dp(200);
                FrameLayout track = new FrameLayout(this);
                GradientDrawable tg = new GradientDrawable();
                tg.setColor(Color.parseColor("#44FFFFFF"));
                tg.setCornerRadius(dp(4));
                track.setBackground(tg);
                barFill = new View(this);
                GradientDrawable fg = new GradientDrawable();
                fg.setColor(Color.parseColor("#4DD0E1"));
                fg.setCornerRadius(dp(4));
                barFill.setBackground(fg);
                track.addView(barFill, new FrameLayout.LayoutParams(0, dp(8)));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(barWidth, dp(8));
                tlp.topMargin = dp(8);
                bar.addView(track, tlp);
            }
            barText.setText("Sonos volume  " + vol);
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) barFill.getLayoutParams();
            flp.width = barWidth * Math.max(0, Math.min(100, vol)) / 100;
            barFill.setLayoutParams(flp);
            if (!barShown) {
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        2032, // TYPE_ACCESSIBILITY_OVERLAY: no extra permission needed
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.y = dp(90);
                wm.addView(bar, lp);
                barShown = true;
            }
            ui.removeCallbacks(hideBar);
            ui.postDelayed(hideBar, 1300);
        } catch (Exception ex) { DebugLog.i("volume bar failed: " + ex); barShown = false; }
    }

    private void removeBar() {
        if (!barShown || bar == null) return;
        try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(bar); } catch (Exception ignored) { }
        barShown = false;
    }
}

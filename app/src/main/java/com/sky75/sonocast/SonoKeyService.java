package com.sky75.sonocast;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional. Lets SonoCast hear the phone's volume keys while another app is on screen,
 * so they change the Sonos volume instead of the phone's. It reads nothing else.
 */
public class SonoKeyService extends AccessibilityService {
    public static volatile boolean connected;

    @Override protected void onServiceConnected() { connected = true; DebugLog.i("volume key helper on"); }
    @Override public boolean onUnbind(android.content.Intent i) { connected = false; return super.onUnbind(i); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if ((k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN) || !AppState.casting) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            DebugLog.i("volume key (helper) " + (k == KeyEvent.KEYCODE_VOLUME_UP ? "up" : "down"));
            CastService.pressKey(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
        }
        return true;
    }
}

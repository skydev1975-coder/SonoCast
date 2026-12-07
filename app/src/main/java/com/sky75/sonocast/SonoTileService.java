package com.sky75.sonocast;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: tap to start or stop casting without opening the app first. */
public final class SonoTileService extends TileService {

    @Override public void onStartListening() { refresh(); }

    @Override public void onClick() {
        try {
            if (AppState.casting) {
                startService(new Intent(this, CastService.class).setAction(CastService.ACTION_STOP));
                refresh();
                return;
            }
            // Starting needs Android's audio-share prompt, so open the app and start from there.
            Intent i = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_AUTOSTART, true);
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 5, i,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } else {
                startActivityAndCollapse(i);
            }
        } catch (Throwable ignored) {
            // never let the tile crash the app
        }
    }

    private void refresh() {
        try {
            Tile t = getQsTile();
            if (t == null) return;
            t.setLabel("SonoCast");
            t.setState(AppState.casting ? 2 /* STATE_ACTIVE */ : 1 /* STATE_INACTIVE */);
            t.updateTile();
        } catch (Throwable ignored) { }
    }
}

package com.defha.ensakhha;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings tile: stops the floating button when it is running,
 * otherwise opens the app to run the consent flow (Android requires
 * the MediaProjection consent dialog from an activity).
 */
public class QuickTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (BubbleService.running) {
            startService(new Intent(this, BubbleService.class)
                    .setAction(BubbleService.ACTION_STOP));
            updateTile();
        } else {
            Intent i = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("start_bubble", true);
            if (Build.VERSION.SDK_INT >= 34) {
                android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                        this, 3, i,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                | android.app.PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(i);
            }
        }
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(BubbleService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("انسخها");
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(BubbleService.running ? "الزر يعمل" : "تشغيل الزر");
        }
        tile.updateTile();
    }
}

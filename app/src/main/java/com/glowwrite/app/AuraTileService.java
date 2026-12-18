package com.glowwrite.app;

import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/**
 * Quick Settings tile for pausing/resuming the floating AuraType Orb with one tap.
 */
public class AuraTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTileState();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!GlowAccessibilityService.isServiceConnected()) {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(android.app.PendingIntent.getActivity(
                        this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE));
            } else {
                startActivityAndCollapseCompat(i);
            }
            return;
        }
        boolean currentlyPaused = GlowAccessibilityService.isPausedByTile(this);
        boolean nextPaused = !currentlyPaused;
        GlowAccessibilityService.setPausedByTile(this, nextPaused);
        Toast.makeText(
                this,
                nextPaused ? "AuraType Orb paused" : "AuraType Orb resumed",
                Toast.LENGTH_SHORT
        ).show();
        updateTileState();
    }

    @SuppressWarnings("deprecation")
    private void startActivityAndCollapseCompat(Intent intent) {
        startActivityAndCollapse(intent);
    }

    private void updateTileState() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean connected = GlowAccessibilityService.isServiceConnected();
        boolean paused = GlowAccessibilityService.isPausedByTile(this);
        if (!connected) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setLabel("AuraType Orb");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Enable A11y");
            }
        } else if (paused) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setLabel("AuraType Orb");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Paused");
            }
        } else {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setLabel("AuraType Orb");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Active");
            }
        }
        tile.updateTile();
    }
}

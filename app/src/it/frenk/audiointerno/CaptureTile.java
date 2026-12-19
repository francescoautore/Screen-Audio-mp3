package it.frenk.audiointerno;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class CaptureTile extends TileService {
    static void refresh(Context context) {
        requestListeningState(context, new ComponentName(context, CaptureTile.class));
    }

    @Override public void onStartListening() { update(); }

    @Override public void onClick() {
        if (isLocked()) unlockAndRun(this::launch);
        else launch();
    }

    private void launch() {
        Intent intent = new Intent(this, QuickStartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 24, intent, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(intent);
        }
    }

    private void update() {
        Tile tile = getQsTile();
        if (tile == null) return;
        AudioService.State state = AudioService.state;
        boolean active = !state.operation.isEmpty();
        tile.setLabel("Audio MP3");
        tile.setSubtitle(state.stopping ? "Preparazione MP3" : active ? "In registrazione" : "Apri comandi");
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}

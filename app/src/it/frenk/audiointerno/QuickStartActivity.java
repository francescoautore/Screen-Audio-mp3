package it.frenk.audiointerno;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public final class QuickStartActivity extends MainActivity {
    static final String START_RECORDING = "start_with_overlay";
    private static final int ENABLE_OVERLAY = 30;
    private boolean settingsOpen;

    @Override protected boolean launchedFromTile() { return true; }

    @Override public void onCreate(Bundle previous) {
        super.onCreate(previous);
        settingsOpen = previous != null && previous.getBoolean("settings_open");
        if (START_RECORDING.equals(getIntent().getAction())) {
            if (previous == null) getWindow().getDecorView().post(this::requestRecording);
        } else if (settingsOpen) {
            return;
        } else if (Settings.canDrawOverlays(this)) {
            showControls();
        } else {
            new AlertDialog.Builder(this).setTitle("Comandi sopra il video")
                    .setMessage("Consenti a Screen Audio MP3 di apparire sopra le altre app per usare il menu flottante.")
                    .setPositiveButton("Apri impostazioni", (dialog, button) -> openSettings())
                    .setNegativeButton("Annulla", (dialog, button) -> finish())
                    .setOnCancelListener(dialog -> finish()).show();
        }
    }

    private void openSettings() {
        Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        try {
            settingsOpen = true;
            startActivityForResult(settings, ENABLE_OVERLAY);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "Cerca «Mostra sopra altre app» nelle impostazioni.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ENABLE_OVERLAY) {
            settingsOpen = false;
            if (Settings.canDrawOverlays(this)) showControls();
            else finish();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("settings_open", settingsOpen);
        super.onSaveInstanceState(state);
    }

    private void showControls() {
        if (!OverlayControls.show(this)) {
            Toast.makeText(this, "Impossibile aprire i comandi flottanti.", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}

package it.frenk.audiointerno;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

public final class SaveActivity extends Activity {
    private static final String STOP = "stop_before_save";
    private static CompletableFuture<String> saving;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private TextView message;
    private EditText name;
    private Button preview;
    private MediaPlayer player;
    private boolean ready;
    private boolean editingPrepared;
    private CompletableFuture<String> observed;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refresh();
            if (!isFinishing()) ui.postDelayed(this, 160);
        }
    };

    static Intent intent(Context context, boolean stop) {
        return new Intent(context, SaveActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(STOP, stop);
    }

    @Override public void onCreate(Bundle previous) {
        super.onCreate(previous);
        setupDialog(previous);
        if (previous == null) stopIfRequested(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        stopIfRequested(intent);
    }

    private void stopIfRequested(Intent intent) {
        AudioService.State state = AudioService.state;
        if (intent.getBooleanExtra(STOP, false) && !state.operation.isEmpty() && !state.stopping) {
            startService(new Intent(this, AudioService.class).setAction(AudioService.STOP));
        }
    }

    private void setupDialog(Bundle previous) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding / 2, padding, 0);
        message = new TextView(this);
        message.setTextSize(15);
        form.addView(message);
        name = new EditText(this);
        name.setSingleLine(true);
        name.setSelectAllOnFocus(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setHint("Nome del file");
        name.setVisibility(View.GONE);
        form.addView(name);
        preview = new Button(this);
        preview.setText("Ascolta");
        preview.setAllCaps(false);
        preview.setVisibility(View.GONE);
        preview.setOnClickListener(v -> togglePreview());
        form.addView(preview);
        if (previous != null && previous.getBoolean("prepared")) {
            editingPrepared = true;
            name.setText(previous.getString("name", ""));
        }
        dialog = new AlertDialog.Builder(this).setTitle("Salva MP3")
                .setView(form).setNegativeButton("Dopo", (d, b) -> finish())
                .setNeutralButton("Elimina", null).setPositiveButton("Salva", null)
                .setOnCancelListener(d -> finish()).create();
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> confirmDiscard());
    }

    private void refresh() {
        if (saving != null) {
            showSaving();
            observe(saving);
            return;
        }
        boolean active = !AudioService.state.operation.isEmpty();
        boolean available = DraftStore.exists(this);
        ready = available && !active;
        name.setEnabled(ready);
        name.setVisibility(ready ? View.VISIBLE : View.GONE);
        preview.setVisibility(ready ? View.VISIBLE : View.GONE);
        preview.setEnabled(ready);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ready);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(ready);
        if (ready) {
            message.setText("Dai un nome alla registrazione. Il file verrà salvato in Download.");
            if (!editingPrepared) {
                name.setText(DraftStore.suggestedName(this));
                name.selectAll();
                editingPrepared = true;
            }
        } else if (active) {
            message.setText("Preparazione della registrazione…");
        } else {
            String result = AudioService.state.message;
            message.setText(result.isEmpty() ? "Nessuna registrazione da salvare." : result);
        }
    }

    private void togglePreview() {
        if (player != null) {
            releasePreview();
            return;
        }
        if (!ready || saving != null) return;
        try (ParcelFileDescriptor file = DraftStore.openForPlayback(this)) {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setDataSource(file.getFileDescriptor());
            player.setOnPreparedListener(audio -> {
                if (player == audio) audio.start();
            });
            player.setOnCompletionListener(audio -> releasePreview());
            player.setOnErrorListener((audio, what, extra) -> {
                previewFailure();
                return true;
            });
            preview.setText("Ferma ascolto");
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            previewFailure();
        }
    }

    private void previewFailure() {
        releasePreview();
        Toast.makeText(this, "Impossibile riprodurre la registrazione.", Toast.LENGTH_SHORT).show();
    }

    private void releasePreview() {
        if (player == null) return;
        player.release();
        player = null;
        preview.setText("Ascolta");
    }

    private void confirmDiscard() {
        if (!ready || saving != null) return;
        releasePreview();
        new AlertDialog.Builder(this).setTitle("Eliminare la registrazione?")
                .setMessage("La registrazione verrà cancellata.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Elimina", (confirmation, button) -> discard()).show();
    }

    private void discard() {
        if (saving != null) return;
        try {
            DraftStore.discard(this);
            AudioService.draftDiscarded();
            OverlayControls.refresh();
            Toast.makeText(this, "Registrazione eliminata", Toast.LENGTH_SHORT).show();
            finish();
        } catch (IOException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void save() {
        if (!ready || saving != null) return;
        String requested = name.getText().toString();
        try { DraftStore.fileName(requested); }
        catch (IOException e) {
            name.setError(e.getMessage());
            return;
        }
        releasePreview();
        Context app = getApplicationContext();
        CompletableFuture<String> result = new CompletableFuture<>();
        saving = result;
        observe(result);
        showSaving();
        new Thread(() -> {
            try { result.complete(DraftStore.save(app, requested)); }
            catch (IOException | RuntimeException e) { result.completeExceptionally(e); }
        }, "publish-mp3").start();
    }

    private void showSaving() {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
        preview.setEnabled(false);
        name.setEnabled(false);
        message.setText("Salvataggio in Download…");
    }

    private void observe(CompletableFuture<String> result) {
        if (observed == result) return;
        observed = result;
        result.whenComplete((file, failure) -> ui.post(() -> {
            if (saving == result) saving = null;
            OverlayControls.refresh();
            if (isFinishing() || isDestroyed()) return;
            if (failure == null) {
                Toast.makeText(this, "Salvato in Download: " + file, Toast.LENGTH_LONG).show();
                finish();
            } else {
                refresh();
                name.setError(failure instanceof IOException ? failure.getMessage()
                        : "Impossibile salvare in Download. Riprova.");
            }
        }));
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(ticker);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(ticker);
        releasePreview();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("prepared", editingPrepared);
        state.putString("name", name.getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}

package it.frenk.audiointerno;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import java.io.IOException;
import android.app.StatusBarManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int AUDIO_PERMISSION = 10;
    private static final int NOTIFICATION_PERMISSION = 11;
    private static final int PROJECTION_PERMISSION = 12;
    private static final int LIGHT = 0xffeff8f2;
    private static final int MINT = 0xffa9f2cb;
    private static final int MUTED = 0xffbacdc5;
    private static final int PANEL = 0xff1d2b28;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Button recordButton;
    private TextView status, timer, fileName;
    private LinearLayout saved;
    private boolean requesting;
    private long launchUntil;
    private String localStatus = "";
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 250);
        }
    };

    protected boolean launchedFromTile() { return false; }

    @Override public void onCreate(Bundle previous) {
        super.onCreate(previous);
        requesting = previous != null && previous.getBoolean("requesting");
        if (!launchedFromTile()) buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = column();
        page.setPadding(dp(24), dp(28), dp(24), dp(28));
        scroll.addView(page);
        setContentView(scroll);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_audio);
        page.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));
        TextView title = label("Screen Audio MP3", 32, LIGHT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add(page, title, 13);
        add(page, label("Registra in diretta l’audio riprodotto dal telefono.", 16, MUTED), 7);

        LinearLayout controls = card();
        status = label("Pronto per registrare", 17, LIGHT);
        status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(controls, status, 0);
        timer = label("00:00", 34, MINT);
        timer.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        add(controls, timer, 3);
        recordButton = button("Registra", true, () -> {
            if (AudioService.state.operation.isEmpty()) requestRecording();
            else startActivity(SaveActivity.intent(this, true));
        });
        add(controls, recordButton, 12);
        add(page, controls, 24);

        add(page, button("Aggiungi ai pulsanti rapidi", false, this::addTile), 12);
        add(page, label("Le nuove registrazioni si salvano nella cartella Download.", 14, MUTED), 15);

        saved = card();
        add(saved, label("Ultima registrazione", 16, LIGHT), 0);
        fileName = label("", 14, MUTED);
        add(saved, fileName, 4);
        LinearLayout actions = new LinearLayout(this);
        Button listenButton = button("Apri MP3", false, () -> openLast(false));
        Button shareButton = button("Condividi", false, () -> openLast(true));
        actions.addView(listenButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        LinearLayout.LayoutParams share = new LinearLayout.LayoutParams(0, dp(52), 1);
        share.leftMargin = dp(8);
        actions.addView(shareButton, share);
        add(saved, actions, 12);
        add(saved, button("Elimina", false, this::confirmDeleteLast), 8);
        add(page, saved, 17);
        render();
    }

    protected final void requestRecording() {
        if (DraftStore.exists(this)) {
            startActivity(SaveActivity.intent(this, false));
            if (launchedFromTile()) finish();
            return;
        }
        if (requesting || SystemClock.elapsedRealtime() < launchUntil || !AudioService.state.operation.isEmpty()) return;
        requesting = true;
        localStatus = "";
        render();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO_PERMISSION);
        } else requestNotificationPermission();
    }

    private void requestNotificationPermission() {
        SharedPreferences prefs = getSharedPreferences(AudioService.PREFS, MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("notification_asked", false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("notification_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
        } else askForProjection();
    }

    private void askForProjection() {
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        Intent approval = Build.VERSION.SDK_INT >= 34
                ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : manager.createScreenCaptureIntent();
        startActivityForResult(approval, PROJECTION_PERMISSION);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == AUDIO_PERMISSION) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) requestNotificationPermission();
            else finishRequest("Per registrare l’audio, consenti il permesso audio di Android.");
        } else if (code == NOTIFICATION_PERMISSION) askForProjection();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PROJECTION_PERMISSION) return;
        if (result != RESULT_OK || data == null) {
            finishRequest("Registrazione annullata.");
            return;
        }
        try {
            launchUntil = SystemClock.elapsedRealtime() + 2500;
            startForegroundService(new Intent(this, AudioService.class).setAction(AudioService.RECORD)
                    .putExtra("permission", data));
            finishRequest("");
        } catch (RuntimeException e) {
            launchUntil = 0;
            finishRequest("Impossibile avviare la registrazione. Riprova.");
        }
    }

    private void finishRequest(String message) {
        requesting = false;
        localStatus = message;
        if (launchedFromTile()) {
            if (!message.isEmpty()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            finish();
        } else render();
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, CaptureTile.class), "Audio MP3",
                    Icon.createWithResource(this, R.drawable.ic_status), getMainExecutor(), result -> {
                        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                            Toast.makeText(this, "Audio MP3 è nei pulsanti rapidi", Toast.LENGTH_SHORT).show();
                        } else showTileHelp();
                    });
        } else showTileHelp();
    }

    private void showTileHelp() {
        new android.app.AlertDialog.Builder(this).setTitle("Pulsanti rapidi")
                .setMessage("Apri del tutto il menu a tendina, tocca Modifica o il simbolo + e trascina Audio MP3 tra i pulsanti visibili.")
                .setPositiveButton("OK", null).show();
    }

    private void confirmDeleteLast() {
        SharedPreferences prefs = getSharedPreferences(AudioService.PREFS, MODE_PRIVATE);
        String uri = prefs.getString(AudioService.LAST_URI, "");
        String name = prefs.getString(AudioService.LAST_NAME, "");
        if (uri.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Eliminare l’MP3?")
                .setMessage("«" + name + "» verrà eliminato dal telefono.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Elimina", (dialog, button) -> deleteLast(uri)).show();
    }

    private void deleteLast(String uri) {
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                DraftStore.deleteLastSaved(app, uri);
                result = "MP3 eliminato";
            } catch (IOException e) {
                result = e.getMessage();
            } catch (RuntimeException e) {
                result = "Impossibile eliminare il file.";
            }
            String message = result;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                render();
            });
        }, "delete-mp3").start();
    }

    private void openLast(boolean share) {
        String stored = getSharedPreferences(AudioService.PREFS, MODE_PRIVATE).getString(AudioService.LAST_URI, "");
        if (stored.isEmpty()) return;
        Uri uri = Uri.parse(stored);
        Intent intent = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
        if (share) {
            intent.setType("audio/mpeg");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.setClipData(ClipData.newRawUri("MP3", uri));
        } else intent.setDataAndType(uri, "audio/mpeg");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(share ? Intent.createChooser(intent, "Condividi MP3") : intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Apri il file dall’app Archivio.", Toast.LENGTH_SHORT).show();
        }
    }

    private void render() {
        if (launchedFromTile()) return;
        AudioService.State current = AudioService.state;
        boolean active = !current.operation.isEmpty();
        if (active) launchUntil = 0;
        boolean waiting = requesting || SystemClock.elapsedRealtime() < launchUntil;
        String message = active ? current.message : !localStatus.isEmpty() ? localStatus
                : waiting ? "In attesa dell’avvio…" : current.message.isEmpty() ? "Pronto per registrare" : current.message;
        if (!status.getText().toString().equals(message)) status.setText(message);
        long seconds = current.started == 0 ? 0 : (SystemClock.elapsedRealtime() - current.started) / 1000;
        timer.setText(String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60));
        recordButton.setEnabled(!waiting && !current.stopping);
        recordButton.setText(active ? "Stop" : DraftStore.exists(this) ? "Salva registrazione" : "Registra");
        String name = getSharedPreferences(AudioService.PREFS, MODE_PRIVATE).getString(AudioService.LAST_NAME, "");
        saved.setVisibility(name.isEmpty() ? LinearLayout.GONE : LinearLayout.VISIBLE);
        fileName.setText(name);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!launchedFromTile()) ui.post(ticker);
    }
    @Override protected void onPause() { ui.removeCallbacks(ticker); super.onPause(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("requesting", requesting);
        super.onSaveInstanceState(state);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout layout = column();
        layout.setBackground(shape(PANEL, 22));
        layout.setPadding(dp(16), dp(14), dp(16), dp(16));
        return layout;
    }

    private TextView label(String content, int size, int color) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String text, boolean primary, Runnable click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(15);
        button.setTextColor(primary ? Color.rgb(16, 49, 37) : LIGHT);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(52));
        button.setPadding(dp(8), dp(10), dp(8), dp(10));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337F9C8E),
                shape(primary ? MINT : 0xff314741, 15), null));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private void add(LinearLayout parent, android.view.View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }
}

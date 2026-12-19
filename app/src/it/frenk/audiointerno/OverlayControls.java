package it.frenk.audiointerno;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

final class OverlayControls {
    private static OverlayControls visible;
    private final Context app;
    private final WindowManager windows;
    private final LinearLayout panel;
    private final Button record;
    private final Button stop;

    static boolean show(Context context) {
        if (!Settings.canDrawOverlays(context)) return false;
        if (visible != null && visible.panel.isAttachedToWindow()) {
            refresh();
            return true;
        }
        try {
            visible = new OverlayControls(context.getApplicationContext());
            refresh();
            return true;
        } catch (WindowManager.BadTokenException | SecurityException e) {
            visible = null;
            return false;
        }
    }

    static void refresh() {
        if (visible == null) return;
        AudioService.State state = AudioService.state;
        boolean active = !state.operation.isEmpty();
        visible.record.setEnabled(!active);
        visible.stop.setEnabled(!state.stopping && (active || DraftStore.exists(visible.app)));
        visible.record.setAlpha(visible.record.isEnabled() ? 1f : .45f);
        visible.stop.setAlpha(visible.stop.isEnabled() ? 1f : .45f);
    }

    private OverlayControls(Context app) {
        this.app = app;
        windows = app.getSystemService(WindowManager.class);
        panel = new LinearLayout(app);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(4), dp(3), dp(4), dp(3));
        panel.setBackground(shape(0xc922302d, 15));
        panel.setElevation(dp(4));
        record = button("Registra", 0xffb7f4d0, this::onRecord);
        stop = button("Stop", 0xffffcecc, this::onStop);
        button("Chiudi", 0xffedf5f2, this::close);

        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.END;
        layout.x = dp(8);
        layout.y = dp(8);
        windows.addView(panel, layout);
    }

    private void onRecord() {
        if (DraftStore.exists(app)) open(SaveActivity.intent(app, false));
        else open(new Intent(app, QuickStartActivity.class).setAction(QuickStartActivity.START_RECORDING));
    }

    private void onStop() {
        AudioService.State state = AudioService.state;
        if (!state.operation.isEmpty() && !state.stopping) {
            try {
                app.startService(new Intent(app, AudioService.class).setAction(AudioService.STOP));
            } catch (IllegalStateException e) {
                // The foreground save screen can deliver the stop if Android limits background starts.
            }
        }
        open(SaveActivity.intent(app, true));
    }

    private void open(Intent intent) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(app, "Apri Screen Audio MP3 per continuare.", Toast.LENGTH_SHORT).show();
        }
    }

    private void close() {
        if (visible == this) visible = null;
        if (panel.isAttachedToWindow()) windows.removeViewImmediate(panel);
    }

    private Button button(String text, int color, Runnable action) {
        Button button = new Button(app);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(13);
        button.setTextColor(color);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x447f9c8e),
                shape(0x383c6055, 10), null));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(48));
        size.setMargins(dp(2), 0, dp(2), 0);
        panel.addView(button, size);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * app.getResources().getDisplayMetrics().density);
    }
}

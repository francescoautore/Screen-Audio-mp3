package it.frenk.audiointerno;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.util.Log;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.io.File;
import java.io.FileOutputStream;

public final class AudioService extends Service {
    static final String RECORD = "record";
    static final String STOP = "stop";
    static final String PREFS = "audio_files";
    static final String LAST_URI = "last_uri";
    static final String LAST_NAME = "last_name";
    static final String CHANNEL = "audio_work";
    static final int DRAFT_NOTICE = 19;
    private static final int NOTICE = 18;

    static final class State {
        final String operation;
        final String message;
        final long started;
        final boolean stopping;
        State(String operation, String message, long started, boolean stopping) {
            this.operation = operation;
            this.message = message;
            this.started = started;
            this.stopping = stopping;
        }
    }

    static volatile State state = new State("", "", 0, false);

    static void draftDiscarded() {
        if (state.operation.isEmpty()) state = new State("", "Registrazione eliminata", 0, false);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stopRequested;
    private MediaProjection projection;
    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() { requestStop(); }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (STOP.equals(action)) {
            if (state.operation.isEmpty()) stopSelf(startId);
            else requestStop();
            return START_NOT_STICKY;
        }
        if (!state.operation.isEmpty()) return START_NOT_STICKY;
        if (!RECORD.equals(action)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        stopRequested = false;
        state = new State(RECORD, "Avvio della registrazione…", 0, false);
        CaptureTile.refresh(this);
        OverlayControls.refresh();
        try {
            startForeground(NOTICE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            if (DraftStore.exists(this)) {
                complete("Dai un nome alla registrazione da salvare.");
                return START_NOT_STICKY;
            }
            Intent permission = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra("permission", Intent.class) : intent.getParcelableExtra("permission");
            if (permission == null) throw new IOException("Autorizzazione Android mancante.");
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(Activity.RESULT_OK, permission);
            if (projection == null) throw new IOException("Autorizzazione Android non disponibile.");
            projection.registerCallback(projectionCallback, main);
            MediaProjection activeProjection = projection;
            new Thread(() -> runJob(activeProjection), "audio-mp3").start();
        } catch (IOException | RuntimeException e) {
            Log.w("AudioInterno", "Service start failed", e);
            complete(e instanceof IOException ? e.getMessage() : "Riavvia la registrazione e conferma il permesso Android.");
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Registrazione audio", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent save = PendingIntent.getActivity(this, 1,
                SaveActivity.intent(this, true), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_status).setContentTitle("Screen Audio MP3")
                .setContentText("Registrazione dell’audio del telefono")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Stop", save).build());
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    private void requestStop() {
        stopRequested = true;
        State current = state;
        if (current.operation.isEmpty()) return;
        state = new State(current.operation, "Preparazione dell’MP3…", current.started, true);
        OverlayControls.refresh();
        CaptureTile.refresh(this);
    }

    private void runJob(MediaProjection token) {
        File working = new File(getFilesDir(), "recording.part");
        String result;
        try {
            try (FileOutputStream output = new FileOutputStream(working)) {
                record(token, output);
                output.getFD().sync();
            }
            DraftStore.finishRecording(this, working);
            result = "Registrazione pronta da salvare";
        } catch (IOException | RuntimeException e) {
            Log.w("AudioInterno", "Audio job ended", e);
            result = e instanceof IOException ? e.getMessage() : "Registrazione non riuscita. Riprova.";
        } finally {
            if (working.exists() && !working.delete()) Log.w("AudioInterno", "Temporary MP3 cleanup failed");
        }
        String message = result;
        main.post(() -> complete(message));
    }

    private void record(MediaProjection token, OutputStream output) throws IOException {
        AudioPlaybackCaptureConfiguration capture = new AudioPlaybackCaptureConfiguration.Builder(token)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
        AudioRecord audio = null;
        int rate = 0;
        for (int candidate : new int[]{48000, 44100}) {
            int minimum = AudioRecord.getMinBufferSize(candidate, AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) continue;
            try {
                audio = new AudioRecord.Builder().setAudioPlaybackCaptureConfig(capture)
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(candidate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(Math.max(4 * minimum, 65536)).build();
                if (audio.getState() == AudioRecord.STATE_INITIALIZED) {
                    rate = audio.getSampleRate();
                    break;
                }
                audio.release();
                audio = null;
            } catch (IllegalArgumentException | UnsupportedOperationException e) {
                if (audio != null) audio.release();
                audio = null;
            }
        }
        if (audio == null) throw new IOException("Il telefono non ha avviato la cattura dell’audio interno.");

        try (Mp3Writer writer = new Mp3Writer(output, rate, 2, AudioFormat.ENCODING_PCM_16BIT)) {
            audio.startRecording();
            if (audio.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("Android non ha avviato la registrazione.");
            }
            main.post(() -> {
                if (!stopRequested) {
                    state = new State(RECORD, "Registrazione in corso", SystemClock.elapsedRealtime(), false);
                    OverlayControls.refresh();
                }
            });
            ByteBuffer pcm = ByteBuffer.allocateDirect(8192);
            while (!stopRequested) {
                pcm.clear();
                int count = audio.read(pcm, pcm.capacity(), AudioRecord.READ_NON_BLOCKING);
                if (count < 0) {
                    if (writer.hasSignal()) break;
                    throw new IOException("La sorgente audio è stata interrotta.");
                }
                if (count == 0) {
                    SystemClock.sleep(10);
                    continue;
                }
                pcm.limit(count);
                writer.write(pcm);
            }
            if (!writer.hasSignal()) {
                throw new IOException("Nessun suono rilevato. Riproduci il video durante la registrazione e verifica che la tua app consenta la cattura.");
            }
            writer.finish();
        } finally {
            try {
                if (audio.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) audio.stop();
            } finally { audio.release(); }
        }
    }

    private void complete(String message) {
        releaseProjection();
        state = new State("", message, 0, false);
        CaptureTile.refresh(this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        OverlayControls.refresh();
        if (DraftStore.exists(this) && (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            PendingIntent save = PendingIntent.getActivity(this, 2, SaveActivity.intent(this, false),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            getSystemService(NotificationManager.class).notify(DRAFT_NOTICE,
                    new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_status)
                            .setContentTitle("Registrazione pronta da salvare")
                            .setContentText("Tocca per dare un nome all’MP3 e salvarlo in Download")
                            .setContentIntent(save).setAutoCancel(true).build());
        }
        stopSelf();
    }

    private void releaseProjection() {
        if (projection == null) return;
        projection.unregisterCallback(projectionCallback);
        projection.stop();
        projection = null;
    }

    @Override public void onDestroy() {
        stopRequested = true;
        releaseProjection();
        super.onDestroy();
    }
}

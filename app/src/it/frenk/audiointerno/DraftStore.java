package it.frenk.audiointerno;

import android.app.NotificationManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class DraftStore {
    private static File draft(Context context) {
        return new File(context.getFilesDir(), "recording.ready.mp3");
    }

    static boolean exists(Context context) {
        return draft(context).isFile();
    }

    static ParcelFileDescriptor openForPlayback(Context context) throws IOException {
        return ParcelFileDescriptor.open(draft(context), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    static synchronized void discard(Context context) throws IOException {
        File file = draft(context);
        if (!file.delete() && file.exists()) throw new IOException("Impossibile eliminare la registrazione.");
        context.getSystemService(NotificationManager.class).cancel(AudioService.DRAFT_NOTICE);
    }

    static synchronized void deleteLastSaved(Context context, String expectedUri) throws IOException {
        SharedPreferences prefs = context.getSharedPreferences(AudioService.PREFS, Context.MODE_PRIVATE);
        if (expectedUri.isEmpty() || !expectedUri.equals(prefs.getString(AudioService.LAST_URI, ""))) {
            throw new IOException("L’ultima registrazione è cambiata. Selezionala di nuovo.");
        }
        ContentResolver resolver = context.getContentResolver();
        Uri file = Uri.parse(expectedUri);
        if (resolver.delete(file, null, null) == 0) {
            // The file may already have been deleted through the phone's file manager.
            try (Cursor cursor = resolver.query(file, new String[]{MediaStore.MediaColumns._ID}, null, null, null)) {
                if (cursor == null || cursor.moveToFirst()) throw new IOException("Impossibile eliminare il file.");
            }
        }
        prefs.edit().remove(AudioService.LAST_URI).remove(AudioService.LAST_NAME).apply();
    }

    static String suggestedName(Context context) {
        return "Registrazione-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                .format(new Date(draft(context).lastModified()));
    }

    static synchronized void finishRecording(Context context, File working) throws IOException {
        File target = draft(context);
        if (target.exists() || !working.renameTo(target)) {
            throw new IOException("Impossibile preparare la registrazione.");
        }
    }

    static String fileName(String input) throws IOException {
        String name = input.trim();
        if (name.toLowerCase(Locale.ROOT).endsWith(".mp3")) name = name.substring(0, name.length() - 4).trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) throw new IOException("Inserisci un nome per il file.");
        if (name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 160) {
            throw new IOException("Usa un nome più breve.");
        }
        for (int i = 0; i < name.length(); i++) {
            char character = name.charAt(i);
            if (Character.isISOControl(character) || "/\\:*?\"<>|".indexOf(character) >= 0) {
                throw new IOException("Il nome contiene un carattere non valido.");
            }
        }
        return name + ".mp3";
    }

    static synchronized String save(Context context, String input) throws IOException {
        String name = fileName(input);
        File draft = draft(context);
        if (!draft.isFile()) throw new IOException("Nessuna registrazione da salvare.");
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, "audio/mpeg");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri file = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (file == null) throw new IOException("Impossibile creare il file in Download.");
        boolean published = false;
        try {
            try (OutputStream output = resolver.openOutputStream(file, "w")) {
                if (output == null) throw new IOException("Impossibile scrivere il file in Download.");
                Files.copy(draft.toPath(), output);
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(file, values, null, null) != 1) {
                throw new IOException("Impossibile completare il salvataggio in Download.");
            }
            published = true;
        } finally {
            if (!published) {
                try { resolver.delete(file, null, null); }
                catch (RuntimeException e) { Log.w("AudioInterno", "Pending download cleanup failed", e); }
            }
        }

        if (!draft.delete()) Log.w("AudioInterno", "Saved draft cleanup failed");
        try (Cursor cursor = resolver.query(file, new String[]{MediaStore.Downloads.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (RuntimeException e) {
            Log.w("AudioInterno", "Download display name unavailable", e);
        }
        context.getSharedPreferences(AudioService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(AudioService.LAST_URI, file.toString()).putString(AudioService.LAST_NAME, name).apply();
        context.getSystemService(NotificationManager.class).cancel(AudioService.DRAFT_NOTICE);
        return name;
    }
}

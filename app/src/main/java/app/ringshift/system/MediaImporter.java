package app.ringshift.system;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.UUID;

import app.ringshift.core.Track;

/**
 * Копирует выбранные пользователем аудиофайлы в MediaStore (Ringtones/RingShift) как рингтоны.
 * Приложение является владельцем этих записей, поэтому на Android 10+ ему не нужен доступ к хранилищу.
 */
public final class MediaImporter {
    public static final long MAX_BYTES = 50L * 1024 * 1024;
    public static final String SUBDIR = "RingShift";

    public static final class ImportException extends Exception {
        public ImportException(String message) {
            super(message);
        }

        public ImportException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Context context;

    public MediaImporter(Context context) {
        this.context = context.getApplicationContext();
    }

    /** MIME для поддерживаемого расширения или null. */
    public static String mimeForName(String name) {
        if (name == null) {
            return null;
        }
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".wav")) return "audio/x-wav";
        if (n.endsWith(".ogg") || n.endsWith(".oga")) return "audio/ogg";
        return null;
    }

    private static String mimeFromDeclared(String declared) {
        if (declared == null) {
            return null;
        }
        switch (declared.toLowerCase(Locale.ROOT)) {
            case "audio/mpeg":
            case "audio/mp3":
                return "audio/mpeg";
            case "audio/mp4":
            case "audio/x-m4a":
            case "audio/m4a":
                return "audio/mp4";
            case "audio/wav":
            case "audio/x-wav":
            case "audio/wave":
                return "audio/x-wav";
            case "audio/ogg":
            case "application/ogg":
                return "audio/ogg";
            default:
                return null;
        }
    }

    private static String extensionForMime(String mime) {
        switch (mime) {
            case "audio/mpeg": return ".mp3";
            case "audio/mp4": return ".m4a";
            case "audio/x-wav": return ".wav";
            default: return ".ogg";
        }
    }

    public Track importUri(Uri src) throws ImportException {
        ContentResolver cr = context.getContentResolver();
        String name = null;
        long size = -1;
        try (Cursor c = cr.query(src, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (RuntimeException e) {
            throw new ImportException("не удалось прочитать сведения о файле", e);
        }
        if (name == null || name.trim().isEmpty()) {
            name = src.getLastPathSegment() == null ? "melody" : src.getLastPathSegment();
        }
        String mime = mimeForName(name);
        if (mime == null) {
            mime = mimeFromDeclared(cr.getType(src));
        }
        if (mime == null) {
            throw new ImportException("формат не поддерживается (нужен MP3, M4A, WAV или OGG)");
        }
        if (size == 0) {
            throw new ImportException("файл пустой");
        }
        if (size > MAX_BYTES) {
            throw new ImportException("файл слишком большой (максимум 50 МБ)");
        }
        String base = stripExtension(name);
        if (base.isEmpty()) {
            base = "melody";
        }
        String fileName = mimeForName(name) != null ? name : base + extensionForMime(mime);

        long duration = probeDuration(src);

        Uri collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        v.put(MediaStore.MediaColumns.TITLE, base);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES + "/" + SUBDIR);
        v.put(MediaStore.Audio.Media.IS_RINGTONE, 1);
        v.put(MediaStore.Audio.Media.IS_NOTIFICATION, 0);
        v.put(MediaStore.Audio.Media.IS_ALARM, 0);
        v.put(MediaStore.Audio.Media.IS_MUSIC, 0);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri item;
        try {
            item = cr.insert(collection, v);
        } catch (RuntimeException e) {
            throw new ImportException("система отказала в создании файла: " + e.getMessage(), e);
        }
        if (item == null) {
            throw new ImportException("система не создала файл в папке рингтонов");
        }

        long copied = 0;
        try (InputStream in = cr.openInputStream(src); OutputStream out = cr.openOutputStream(item, "w")) {
            if (in == null || out == null) {
                throw new IOException("не удалось открыть поток");
            }
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                copied += n;
                if (copied > MAX_BYTES) {
                    throw new IOException("файл превысил 50 МБ");
                }
            }
        } catch (IOException | RuntimeException e) {
            cr.delete(item, null, null);
            String reason = e.getMessage() == null ? "ошибка записи" : e.getMessage();
            if (reason.contains("ENOSPC")) {
                reason = "недостаточно места в памяти телефона";
            }
            throw new ImportException("не удалось скопировать файл: " + reason, e);
        }
        if (copied == 0) {
            cr.delete(item, null, null);
            throw new ImportException("файл пустой");
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        try {
            cr.update(item, done, null, null);
        } catch (RuntimeException e) {
            cr.delete(item, null, null);
            throw new ImportException("не удалось завершить запись файла", e);
        }
        return new Track(UUID.randomUUID().toString(), item.toString(), fileName, base, mime,
                copied, duration, System.currentTimeMillis());
    }

    /** Проверка, что файл — действительно воспроизводимое аудио. Возвращает длительность, мс. */
    private long probeDuration(Uri src) throws ImportException {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(context, src);
            String hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (hasAudio == null && dur == null) {
                throw new ImportException("файл повреждён или не содержит звука");
            }
            long ms = dur == null ? 0 : Long.parseLong(dur);
            if (ms <= 0) {
                throw new ImportException("не удалось определить длительность — файл повреждён");
            }
            return ms;
        } catch (ImportException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ImportException("файл повреждён или не является аудио", e);
        } finally {
            try {
                r.release();
            } catch (IOException ignored) {
                // нечего делать
            }
        }
    }

    /** Удаляет файл из MediaStore. false — система не позволила (например, файл создан до переустановки). */
    public boolean delete(String uri) {
        try {
            return context.getContentResolver().delete(Uri.parse(uri), null, null) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        String b = dot > 0 ? name.substring(0, dot) : name;
        return b.trim();
    }
}

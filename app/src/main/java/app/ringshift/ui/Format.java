package app.ringshift.ui;

import java.util.Locale;

/** Форматирование для интерфейса. */
public final class Format {
    private Format() {
    }

    public static String duration(long ms) {
        if (ms <= 0) {
            return "—";
        }
        long sec = Math.round(ms / 1000.0);
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
    }

    public static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.0f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    public static String format(String mime) {
        if (mime == null) return "";
        switch (mime) {
            case "audio/mpeg": return "MP3";
            case "audio/mp4": return "M4A";
            case "audio/x-wav": return "WAV";
            case "audio/ogg": return "OGG";
            default: return "";
        }
    }
}

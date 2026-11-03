package app.ringshift.core;

/** Результат операции контроллера. {@code needsWriteSettings} — для подсказки пользователю выдать разрешение. */
public final class OpResult {
    public final boolean ok;
    public final String message;
    public final boolean needsWriteSettings;

    private OpResult(boolean ok, String message, boolean needsWriteSettings) {
        this.ok = ok;
        this.message = message;
        this.needsWriteSettings = needsWriteSettings;
    }

    public static OpResult ok(String message) {
        return new OpResult(true, message, false);
    }

    public static OpResult fail(String message) {
        return new OpResult(false, message, false);
    }

    public static OpResult needPermission(String message) {
        return new OpResult(false, message, true);
    }
}

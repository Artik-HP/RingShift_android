package app.ringshift.core;

/** Доступ к системному рингтону. Реализация для Android — в {@code system.AndroidRingtoneApplier}. */
public interface RingtoneApplier {
    /** Исключение установки рингтона. {@code permission} = true, если нет разрешения WRITE_SETTINGS. */
    class ApplyException extends Exception {
        public final boolean permission;

        public ApplyException(String message, boolean permission, Throwable cause) {
            super(message, cause);
            this.permission = permission;
        }
    }

    boolean canWriteSettings();

    /** Текущий системный рингтон по умолчанию (null — «без звука»). */
    String getDefault();

    /** Установить системный рингтон (null — «без звука»). */
    void setDefault(String uri) throws ApplyException;

    /** Рингтон слота 2 — физической SIM 2 или eSIM (Samsung, ключ Settings.System "ringtone_2"), null если не задан. */
    String getSim2();

    /** Записать рингтон слота 2. Бросает исключение, если система запретила запись или не сохранила значение. */
    void setSim2(String uri) throws ApplyException;

    /** Существует ли ещё запись в MediaStore и читается ли она. */
    boolean exists(String uri);
}

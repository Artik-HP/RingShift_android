package app.ringshift.core;

/** Порядок смены мелодий. */
public enum Mode {
    SEQUENTIAL,
    RANDOM;

    public static Mode fromName(String name) {
        if (name != null) {
            for (Mode m : values()) {
                if (m.name().equals(name)) {
                    return m;
                }
            }
        }
        return SEQUENTIAL;
    }
}

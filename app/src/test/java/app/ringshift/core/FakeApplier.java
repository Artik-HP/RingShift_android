package app.ringshift.core;

import java.util.HashSet;
import java.util.Set;

/** Поддельный системный рингтон для тестов. */
final class FakeApplier implements RingtoneApplier {
    boolean canWrite = true;
    String current = "content://settings/system/ringtone_original";
    String sim2 = "content://settings/system/sim2_original";
    final Set<String> existing = new HashSet<>();
    final Set<String> rejected = new HashSet<>();
    int setCalls;
    int sim2Calls;
    boolean failSim2;

    @Override
    public boolean canWriteSettings() {
        return canWrite;
    }

    @Override
    public String getDefault() {
        return current;
    }

    @Override
    public void setDefault(String uri) throws ApplyException {
        if (!canWrite) {
            throw new ApplyException("нет разрешения", true, null);
        }
        if (uri != null && rejected.contains(uri)) {
            throw new ApplyException("формат не поддерживается", false, null);
        }
        setCalls++;
        current = uri;
    }

    @Override
    public String getSim2() {
        return sim2;
    }

    @Override
    public void setSim2(String uri) throws ApplyException {
        if (failSim2) {
            throw new ApplyException("sim2 недоступна", false, null);
        }
        sim2Calls++;
        sim2 = uri;
    }

    @Override
    public boolean exists(String uri) {
        return existing.contains(uri);
    }
}

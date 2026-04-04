package kassuk.addon.blackout.utils;

public class DebugThrottle {
    private String lastKey;
    private long lastMs;

    public boolean shouldLog(String key, int cooldownMs) {
        long now = System.currentTimeMillis();
        boolean changed = lastKey == null || !lastKey.equals(key);

        if (!changed && now - lastMs < cooldownMs) return false;

        lastKey = key;
        lastMs = now;
        return true;
    }

    public void reset() {
        lastKey = null;
        lastMs = 0;
    }
}


package dev.ksu.editor.client;

/** One held gesture. Its first dab is sent on press, before this timer starts. */
final class TerrainBrushRepeat {
    private static final int[] INTERVALS_MS = {450, 350, 300, 250};
    private final long serverCooldownMillis;
    private static final int CLICK_INTERVAL_MS = 350;
    private long lastDab = -1;
    private int stage;

    boolean allowPress(long now) {
        stop();
        stage = 0;
        if (lastDab < 0) return true;
        long gap = Math.max(CLICK_INTERVAL_MS,serverCooldownMillis);
        long earliest = lastDab + Math.min(gap, Long.MAX_VALUE - lastDab);
        if (now >= earliest) return true;
        nextMillis = earliest;
        return false;
    }
    private long nextMillis = -1, repeatSentAtMillis = -1;

    TerrainBrushRepeat(long serverCooldownTicks) {
        serverCooldownMillis = serverCooldownTicks > Long.MAX_VALUE / 50 ? Long.MAX_VALUE : serverCooldownTicks * 50;
    }

    void start(long nowMillis) {
        stage = 0;
        lastDab = nowMillis;
        repeatSentAtMillis = -1;
        schedule(nowMillis);
    }

    void stop() {
        nextMillis = -1;
        repeatSentAtMillis = -1;
    }

    boolean due(long nowMillis) { return nextMillis >= 0 && repeatSentAtMillis < 0 && nowMillis >= nextMillis; }

    void sent(long nowMillis) { lastDab = repeatSentAtMillis = nowMillis; }

    void accepted() {
        if (repeatSentAtMillis < 0) return;
        stage = Math.min(stage + 1, INTERVALS_MS.length - 1);
        schedule(repeatSentAtMillis);
        repeatSentAtMillis = -1;
    }

    void busy(long nowMillis) {
        if (nextMillis < 0) return;
        repeatSentAtMillis = -1;
        schedule(nowMillis);
    }

    private void schedule(long nowMillis) {
        long delay = Math.max(INTERVALS_MS[stage], serverCooldownMillis);
        nextMillis = nowMillis + Math.min(delay, Long.MAX_VALUE - nowMillis);
    }
}

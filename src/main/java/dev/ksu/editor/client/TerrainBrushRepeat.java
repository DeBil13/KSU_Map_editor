package dev.ksu.editor.client;

/** One held gesture. Its first dab is sent on press, before this timer starts. */
final class TerrainBrushRepeat {
    private static final int[] INTERVALS = {24, 16, 12, 8, 6, 4};
    private final long serverCooldown;
    private int stage;
    private long nextTick = -1, repeatSentAt = -1;

    TerrainBrushRepeat(long serverCooldown) { this.serverCooldown = serverCooldown; }

    void start(long tick) {
        stage = 0;
        repeatSentAt = -1;
        schedule(tick);
    }

    void stop() {
        nextTick = -1;
        repeatSentAt = -1;
    }

    boolean due(long tick) { return nextTick >= 0 && repeatSentAt < 0 && tick >= nextTick; }

    void sent(long tick) { repeatSentAt = tick; }

    void accepted() {
        if (repeatSentAt < 0) return;
        stage = Math.min(stage + 1, INTERVALS.length - 1);
        schedule(repeatSentAt);
        repeatSentAt = -1;
    }

    void busy(long tick) {
        if (nextTick < 0) return;
        repeatSentAt = -1;
        schedule(tick);
    }

    private void schedule(long tick) {
        long delay = Math.max(INTERVALS[stage], serverCooldown);
        nextTick = tick + Math.min(delay, Long.MAX_VALUE - tick);
    }
}

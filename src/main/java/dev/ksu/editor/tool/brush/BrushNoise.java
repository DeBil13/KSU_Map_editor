package dev.ksu.editor.tool.brush;

/** Stateless sampling keeps results identical irrespective of iteration order or preview budget. */
public final class BrushNoise {
    public static long mix(long value) {
        value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }
    public static double unit(long seed, long key, int channel) {
        return (mix(seed ^ mix(key) ^ (0x9e3779b97f4a7c15L * channel)) >>> 11) * 0x1.0p-53;
    }
    public static boolean chance(long seed, long key, int channel, double percent) {
        return percent > 0 && (percent >= 100 || unit(seed, key, channel) * 100 < percent);
    }
    public static int jitter(long seed, long key, int channel, int span) {
        return (int) ((long) Math.floor(unit(seed, key, channel) * (2L * span + 1)) - span);
    }
    private BrushNoise() {}
}

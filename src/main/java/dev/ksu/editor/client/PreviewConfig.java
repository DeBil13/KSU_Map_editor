package dev.ksu.editor.client;

import java.io.File;
import net.minecraftforge.common.config.Configuration;

/** Local performance policy. Time slices throttle progress, never the dimensions of a stroke. */
final class PreviewConfig {
    static int frameMillis = 5, shellRadius = 30, parallelThreshold = 512;
    static int workers = Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()-1));
    static int reserveMiB = 64, pathCells = 0, structureModelCells = 2048;

    static void load(File file) {
        Configuration c = new Configuration(file);
        c.load();
        frameMillis = number(c,"frameMillis",frameMillis,1,"Target milliseconds per frame for planning and baking brush previews.");
        shellRadius = number(c,"instantShellRadius",shellRadius,0,"Largest simple paint shell built synchronously. Larger strokes stream in full. Zero disables the shortcut.");
        parallelThreshold = number(c,"parallelThreshold",parallelThreshold,0,"Section model count above which visibility is calculated on workers.");
        workers = number(c,"workerThreads",workers,1,"Number of worker threads for section visibility.");
        reserveMiB = number(c,"heapReserveMiB",reserveMiB,0,"Stop a preview when available Java heap falls below this many MiB. Zero disables this check.");
        pathCells = number(c,"pathDetailCells",pathCells,0,"Optional line and pen detail limit. Zero permits full detail.");
        structureModelCells = number(c,"structureModelCells",structureModelCells,0,"Largest placement preview rendered with individual models. Larger structures use colored faces. Zero always uses models.");
        if (c.hasChanged()) c.save();
    }

    private static int number(Configuration c,String key,int value,int min,String help) {
        return c.getInt(key,"preview",value,min,Integer.MAX_VALUE,help);
    }

    static boolean lowMemory() {
        Runtime vm = Runtime.getRuntime();
        return reserveMiB > 0 && vm.maxMemory()-(vm.totalMemory()-vm.freeMemory()) < ((long)reserveMiB << 20);
    }
    private PreviewConfig() {}
}

package dev.ksu.editor.server;

import java.io.File;
import net.minecraftforge.common.config.Configuration;

/** The server chooses the edit radius. The client receives its value when opening a session. */
public final class ServerRules {
    private static int reach = 96;

    public static void load(File file) {
        Configuration cfg = new Configuration(file);
        cfg.load();
        reach = cfg.getInt("editRadius", "editor", 96, 0, 4096,
                "Distance in blocks from the player's body. 0 allows editing anywhere in loaded chunks.");
        if (cfg.hasChanged()) cfg.save();
    }

    public static int reach() { return reach; }
    private ServerRules() {}
}

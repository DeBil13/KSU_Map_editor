package dev.ksu.editor;

import dev.ksu.editor.network.EditorChannel;
import dev.ksu.editor.server.AccessCommand;
import dev.ksu.editor.server.EditorService;
import dev.ksu.editor.server.ServerRules;
import java.io.File;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.*;

@Mod(modid = KsuEditor.ID, name = "KSU Map Editor", version = "0.2.0-beta.22",
     acceptedMinecraftVersions = "[1.12.2]", acceptableRemoteVersions = "[0.2.0-beta.22]")
public final class KsuEditor {
    public static final String ID = "ksueditor";
    @SidedProxy(clientSide = "dev.ksu.editor.client.ClientProxy", serverSide = "dev.ksu.editor.CommonProxy")
    public static CommonProxy proxy;

    private File legacyConfig;

    @Mod.EventHandler public void configure(FMLPreInitializationEvent event) {
        EditorLog.configure(event.getModConfigurationDirectory().toPath());
        legacyConfig = event.getSuggestedConfigurationFile();
    }

    @Mod.EventHandler public void init(FMLInitializationEvent event) {
        EditorChannel.register();
        MinecraftForge.EVENT_BUS.register(EditorService.INSTANCE);
        proxy.init();
    }

    @Mod.EventHandler public void start(FMLServerStartingEvent event) {
        ServerRules.load(legacyConfig);
        event.registerServerCommand(new AccessCommand());
    }

    @Mod.EventHandler public void stop(FMLServerStoppedEvent event) {
        EditorService.INSTANCE.reset();
    }
}

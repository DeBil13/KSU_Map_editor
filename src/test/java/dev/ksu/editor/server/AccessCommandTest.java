package dev.ksu.editor.server;

import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import java.io.File;
import java.net.Proxy;
import net.minecraft.command.CommandSenderWrapper;
import net.minecraft.init.Bootstrap;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.datafix.DataFixesManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class AccessCommandTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void dedicatedServerRequiresTheLocalConsoleSender() throws Exception {
        Bootstrap.register();
        File gameDirectory = temp.newFolder("world");
        YggdrasilAuthenticationService auth = new YggdrasilAuthenticationService(Proxy.NO_PROXY, "test");
        DedicatedServer server = new DedicatedServer(gameDirectory, DataFixesManager.createFixer(), auth,
                auth.createMinecraftSessionService(), auth.createProfileRepository(), null);
        AccessCommand command = new AccessCommand();
        assertTrue(command.checkPermission(server, server));
        assertFalse(command.checkPermission(server, new RConConsoleSource(server)));
        assertFalse(command.checkPermission(server, CommandSenderWrapper.create(server)));
    }
}

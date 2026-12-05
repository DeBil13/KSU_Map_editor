package dev.ksu.editor.server;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.command.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;

public final class AccessCommand extends CommandBase {
    @Override public String getName() { return "mapeditor"; }
    @Override public String getUsage(ICommandSender sender) { return "/mapeditor <grant|revoke> <player|UUID>"; }

    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        if (server.isDedicatedServer()) return sender == server;
        if (!(sender instanceof EntityPlayerMP)) return false;
        EntityPlayerMP player = (EntityPlayerMP) sender;
        return player.connection != null && player.connection.netManager.isLocalChannel()
                && player.getName().equals(server.getServerOwner());
    }

    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (!checkPermission(server, sender)) throw new CommandException("commands.generic.permission");
        if (args.length != 2 || !("grant".equals(args[0]) || "revoke".equals(args[0])))
            throw new WrongUsageException(getUsage(sender));
        boolean grant = "grant".equals(args[0]);
        EntityPlayerMP player = server.getPlayerList().getPlayerByUsername(args[1]);
        UUID id;
        if (player != null) id = player.getGameProfile().getId();
        else {
            try {
                id = UUID.fromString(args[1]);
                if (!id.toString().equalsIgnoreCase(args[1])) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                throw new PlayerNotFoundException("ksu.command.unknown");
            }
            player = server.getPlayerList().getPlayerByUUID(id);
        }
        AccessList.get(server).set(server,id,grant);
        server.getWorld(0).getMapStorage().saveAllData();
        if (player != null) {
            if (!grant) EditorService.INSTANCE.revoke(player);
            player.sendMessage(new TextComponentTranslation(grant ? "ksu.access.granted" : "ksu.access.revoked"));
        }
        sender.sendMessage(new TextComponentTranslation(grant ? "ksu.command.granted" : "ksu.command.revoked",
                player == null ? id.toString() : player.getName()));
    }

    @Override public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos pos) {
        if (!checkPermission(server, sender)) return Collections.emptyList();
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, "grant", "revoke");
        if (args.length == 2) return getListOfStringsMatchingLastWord(args, server.getOnlinePlayerNames());
        return Collections.emptyList();
    }
}

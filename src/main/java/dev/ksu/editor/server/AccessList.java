package dev.ksu.editor.server;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

public final class AccessList extends WorldSavedData {
    private static final String KEY = "ksueditor_access";
    private final Set<UUID> members = new HashSet<>();

    private final Set<UUID> lanGuests = new HashSet<>();

    public AccessList(String name) { super(name); }

    static AccessList get(MinecraftServer server) {
        MapStorage store = server.getWorld(0).getMapStorage();
        AccessList list = (AccessList) store.getOrLoadData(AccessList.class, KEY);
        if (list == null) {
            list = new AccessList(KEY);
            store.setData(KEY, list);
        }
        return list;
    }

    static boolean allows(EntityPlayerMP player) {
        MinecraftServer server = player.getServer();
        AccessList list = get(server);
        UUID profile = player.getGameProfile().getId();
        if (!server.isDedicatedServer() && !player.connection.netManager.isLocalChannel())
            return list.lanGuests.contains(profile);
        return list.members.contains(profile);
    }

    void set(MinecraftServer server, UUID id, boolean grant) {
        if (!server.isDedicatedServer()) {
            if (grant) lanGuests.add(id); else lanGuests.remove(id);
            EntityPlayerMP target = server.getPlayerList().getPlayerByUUID(id);
            if (target == null || !target.connection.netManager.isLocalChannel()) {
                if (!grant) set(id,false);
                return;
            }
        }
        set(id,grant);
    }

    void set(UUID id, boolean grant) {
        if (grant ? members.add(id) : members.remove(id)) markDirty();
    }

    @Override public void readFromNBT(NBTTagCompound root) {
        members.clear();
        NBTTagList entries = root.getTagList("players", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            if (entry.hasUniqueId("id")) members.add(entry.getUniqueId("id"));
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound root) {
        NBTTagList entries = new NBTTagList();
        for (UUID id : members) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setUniqueId("id", id);
            entries.appendTag(entry);
        }
        root.setTag("players", entries);
        return root;
    }
}

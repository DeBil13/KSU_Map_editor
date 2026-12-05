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
            EntityPlayerMP target = server.getPlayerList().getPlayerByUUID(id);
            if (target == null || !target.connection.netManager.isLocalChannel()) {
                if (grant ? lanGuests.add(id) : lanGuests.remove(id)) markDirty();
                if (!grant) set(id,false);
                return;
            }
            if (!grant && lanGuests.remove(id)) markDirty();
        }
        set(id,grant);
    }

    void set(UUID id, boolean grant) {
        if (grant ? members.add(id) : members.remove(id)) markDirty();
    }

    @Override public void readFromNBT(NBTTagCompound root) {
        read(root,"players",members);
        read(root,"lanGuests",lanGuests);
    }

    private static void read(NBTTagCompound root,String key,Set<UUID> ids) {
        ids.clear();
        NBTTagList entries = root.getTagList(key, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            if (entry.hasUniqueId("id")) ids.add(entry.getUniqueId("id"));
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound root) {
        write(root,"players",members);
        write(root,"lanGuests",lanGuests);
        return root;
    }

    private static void write(NBTTagCompound root,String key,Set<UUID> ids) {
        NBTTagList entries = new NBTTagList();
        for (UUID id : ids) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setUniqueId("id", id);
            entries.appendTag(entry);
        }
        root.setTag(key, entries);
    }
}

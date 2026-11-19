package dev.ksu.editor.server;

import dev.ksu.editor.network.*;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.*;
import java.util.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;

public final class EditorService {
    public static final EditorService INSTANCE = new EditorService();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private long sequence;

    public void handle(EntityPlayerMP player, EditRequest r) {
        if (r.action == null) return;
        UUID id = player.getUniqueID();
        Session s = sessions.get(id);
        if (!AccessList.allows(player) || !player.isEntityAlive()) {
            discard(id);
            send(player, null, Result.DENIED, r.session, 0);
            return;
        }
        if (r.action == EditRequest.Action.OPEN) {
            if (s == null || s.dimension != player.dimension) {
                discard(id);
                s = new Session(++sequence, player);
                sessions.put(id, s);
            }
            send(player, s, Result.OPENED, s.id, 0);
            return;
        }
        if (s == null || r.session != s.id || s.dimension != player.dimension) {
            send(player, null, Result.CLOSED, r.session, 0);
            return;
        }
        if (r.action == EditRequest.Action.CLOSE) {
            discard(id);
            return;
        }

        if (r.action == EditRequest.Action.VIEW) {
            s.chunks.target(r.a, r.radius);
            return;
        }

        try {
            if (r.action == EditRequest.Action.CLEAR) {
                s.selection = null;
                send(player, s, Result.CLEARED, s.id, 0);
                return;
            }
            long tick = player.getServerWorld().getTotalWorldTime();
            if (tick < s.nextEdit) throw new EditFailure(Result.BUSY);
            s.nextEdit = tick + 2;
            if (r.action == EditRequest.Action.UNDO || r.action == EditRequest.Action.REDO) {
                boolean redo = r.action == EditRequest.Action.REDO;
                int count = s.replay(player, redo);
                send(player, s, redo ? Result.REDONE : Result.UNDONE, s.id, count);
                return;
            }

            ChangeSet.checkLocation(player, r.a);
            if (r.tool == null) throw new EditFailure(Result.INVALID);
            if (r.tool.twoPoints) ChangeSet.checkLocation(player, r.b);
            if (r.tool == Tool.SELECT) {
                s.selection = new Box(r.a, r.b);
                send(player, s, Result.SELECTED, s.id, 0);
                return;
            }
            ChangeSet changes = EditOperations.plan(player, s.selection, r);
            if (changes.size() == 0) throw new EditFailure(Result.NO_CHANGE);
            changes.apply(player, true);
            s.undo.addLast(changes);
            if (s.undo.size() > Limits.HISTORY) s.undo.removeFirst();
            s.redo.clear();
            send(player, s, Result.CHANGED, s.id, changes.size());
        } catch (EditFailure e) {
            send(player, s, e.reason, s.id, 0);
        }
    }

    private void send(EntityPlayerMP player, Session s, Result result, long token, int count) {
        EditorReply reply = new EditorReply(result, token, player.dimension);
        reply.count = count;
        reply.reach = ServerRules.reach();
        if (s != null) {
            reply.selection = s.selection;
            reply.undo = s.undo.size();
            reply.redo = s.redo.size();
        }
        EditorChannel.reply(player, reply);
    }

    private Session discard(UUID id) {
        Session s = sessions.remove(id);
        if (s != null) s.chunks.clear();
        return s;
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) for (Session s : sessions.values()) s.chunks.tick();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void travel(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof EntityPlayerMP) revoke((EntityPlayerMP) event.getEntity());
    }

    public void revoke(EntityPlayerMP player) {
        Session s = discard(player.getUniqueID());
        if (s != null) send(player, null, Result.CLOSED, s.id, 0);
    }

    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.player instanceof EntityPlayerMP) discard(e.player.getUniqueID());
    }

    @SubscribeEvent public void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.player instanceof EntityPlayerMP) revoke((EntityPlayerMP) e.player);
    }

    @SubscribeEvent public void death(LivingDeathEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayerMP) revoke((EntityPlayerMP) e.getEntityLiving());
    }

    public void reset() { sessions.clear(); }

    private static final class Session {
        final long id;
        final int dimension;
        final Deque<ChangeSet> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
        final CameraChunks chunks;
        long nextEdit;
        Box selection;

        Session(long id, EntityPlayerMP player) {
            this.id = id;
            dimension = player.dimension;
            chunks = new CameraChunks(player);
        }

        int replay(EntityPlayerMP player, boolean forward) {
            Deque<ChangeSet> from = forward ? redo : undo;
            ChangeSet change = from.peekLast();
            if (change == null) throw new EditFailure(Result.EMPTY);
            change.apply(player, forward);
            from.removeLast();
            (forward ? undo : redo).addLast(change);
            return change.size();
        }
    }
    private EditorService() {}
}

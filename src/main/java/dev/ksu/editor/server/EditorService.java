package dev.ksu.editor.server;

import dev.ksu.editor.EditorLog;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.network.*;
import io.netty.buffer.ByteBuf;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.*;
import dev.ksu.editor.tool.brush.*;
import dev.ksu.editor.structure.*;
import java.util.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraft.block.Block;

public final class EditorService {
    public static final EditorService INSTANCE = new EditorService();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Set<UUID> observers = new HashSet<>();
    private void broadcast(EditorPresence data) {
        for (EntityPlayerMP observer : net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance().getPlayerList().getPlayers()) {
            if (observers.contains(observer.getUniqueID()) && observer.dimension == data.dimension && !observer.getUniqueID().equals(data.player))
                EditorChannel.presence(observer,data);
        }
    }
    private final Deque<UUID> waiting = new ArrayDeque<>();
    private long sequence;

    public void receivePart(EntityPlayerMP player, EditTransfer part) {
        UUID id = player.getUniqueID();
        Session s = sessions.get(id);
        if (!AccessList.allows(player) || !player.isEntityAlive()) {
            discard(id);
            if (part.offset == 0) send(player, null, Result.DENIED, part.session, 0);
            return;
        }
        if (s == null || !s.active || s.id != part.session || s.dimension != player.dimension) {
            if (part.offset == 0) send(player, null, Result.CLOSED, part.session, 0);
            return;
        }
        try {
            if (part.kind == EditTransfer.Kind.REPLY) throw new IllegalArgumentException("unexpected reply");
            ByteBuf bytes = s.uploads.append(part, ServerRules.current());
            if (bytes == null) return;
            try {
                EditRequest r = new EditRequest();
                r.read(bytes, ServerRules.current());
                if (r.transferKind() != part.kind || r.session != s.id || bytes.isReadable())
                    throw new IllegalArgumentException("invalid transfer");
                handle(player, r);
            } finally { bytes.release(); }
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
            s.uploads.clear();
            send(player, s, Result.INVALID, s.id, 0);
        }
    }

    public void handle(EntityPlayerMP player, EditRequest r) {
        if (r.action == null) return;
        // A remote client can receive play packets once it has actually entered its world.
        if (r.action == EditRequest.Action.WATCH) { observers.add(player.getUniqueID()); return; }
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
            else if (!s.active) {
                s.resumeToken = s.id;
                s.id = ++sequence;
                s.active = true;
            }
            send(player, s, Result.OPENED, s.id, 0);
            return;
        }
        if (s == null || !s.active || r.session != s.id || s.dimension != player.dimension) {
            send(player, null, Result.CLOSED, r.session, 0);
            return;
        }
        if (r.action == EditRequest.Action.CLOSE) {
            s.uploads.clear();
            s.chunks.clear();
            cancelLoad(s);
            s.structures.draft = null;
            s.active = false;
            s.view = null;
            s.action = null;
            broadcast(new EditorPresence(id,s.dimension,null,null,null));
            return;
        }

        if (r.action == EditRequest.Action.VIEW) {
            if (r.view != null && r.a.equals(r.view.chunkTarget())
                    && s.chunks.target(r.a,r.viewDistance)) s.view = r.view;
            return;
        }

        if (s.loading != null) { send(player,s,Result.BUSY,s.id,0); return; }
        execute(player,s,r,false);
    }

    private void execute(EntityPlayerMP player,Session s,EditRequest r,boolean resumed) {
        if (EditorLog.debugEnabled()) EditorLog.debug("execution/"+r.operationName(),
                (resumed ? "Resumed " : "Started ")+r.action+(r.dab == null ? "" : r.dab.heldRepeat ? " repeat" : " press")+" player="+s.player+" target="+r.a);
        try {
            if (r.action == EditRequest.Action.STRUCTURE && r.operation == StructureAction.CANCEL) {
                s.structures.require(r.stage);
                s.structures.draft = null;
                send(player, s, Result.CANCELLED, s.id, 0);
                return;
            }
            if (s.structures.draft != null && (r.action != EditRequest.Action.STRUCTURE || r.operation != StructureAction.CONFIRM))
                throw new EditFailure(Result.STALE);
            if (r.action == EditRequest.Action.CLEAR) {
                s.selection = null;
                send(player, s, Result.CLEARED, s.id, 0);
                return;
            }
            long tick = player.getServerWorld().getTotalWorldTime();
            if (!resumed && !r.isBrushPress() && tick < s.nextEdit) throw new EditFailure(Result.BUSY);
            long delay = ServerRules.current().get(Limits.COOLDOWN);
            if (!resumed) s.nextEdit = tick + Math.min(delay, Long.MAX_VALUE - tick);
            if (r.action == EditRequest.Action.FILL) {
                ChangeSet changes = SelectionFill.plan(player,s.selection,r);
                if (changes.size() > 0) s.apply(player,changes);
                s.action("ksu.key.fill",s.selection.centerCell());
                send(player,s,changes.size()==0 ? Result.NO_CHANGE : Result.CHANGED,s.id,changes.size());
                return;
            }
            if (r.action == EditRequest.Action.STRUCTURE) {
                StructureAction operation = r.operation == StructureAction.CONFIRM && s.structures.draft != null ? s.structures.draft.kind : r.operation;
                structure(player, s, r);
                if (r.operation == StructureAction.CONFIRM) {
                    s.action("ksu.stage."+operation.name().toLowerCase(Locale.ROOT),r.a);
                } else if (operation == StructureAction.COPY || operation == StructureAction.EXPORT) {
                    s.action("ksu.op."+operation.name().toLowerCase(Locale.ROOT),s.selection.centerCell());
                }
                return;
            }
            if (r.action == EditRequest.Action.UNDO || r.action == EditRequest.Action.REDO) {
                boolean redo = r.action == EditRequest.Action.REDO;
                int count = s.replay(player, redo);
                s.action(redo ? "ksu.key.redo" : "ksu.key.undo",s.chunks.camera());
                send(player, s, redo ? Result.REDONE : Result.UNDONE, s.id, count);
                return;
            }

            if (r.action == EditRequest.Action.RESIZE || r.action == EditRequest.Action.CENTER) {
                if (s.selection == null) throw new EditFailure(Result.NO_SELECTION);
                if (r.action == EditRequest.Action.RESIZE && r.face == null) throw new EditFailure(Result.INVALID);
                Box resized = r.action == EditRequest.Action.CENTER ? s.selection.centeredAt(r.a) : s.selection.resizeFace(r.face, r.faceOffset);
                ChangeSet.checkRange(player, resized.min);
                ChangeSet.checkRange(player, resized.max);
                if (resized.exceedsVolume(ServerRules.current().get(Limits.VOLUME))) throw new EditFailure(Result.LIMIT);
                s.selection = resized;
                send(player, s, Result.SELECTED, s.id, 0);
                return;
            }
            if (r.settings == null) throw new EditFailure(Result.INVALID);
            if (!r.settings.allowedBy(ServerRules.current())) throw new EditFailure(Result.LIMIT);
            Tool tool = r.settings.tool;
            if (tool == Tool.SELECT) {
                ChangeSet.checkRange(player,r.a);
                ChangeSet.checkRange(player,r.b);
                Box selection = BrushShape.of(r.settings).selection(r.a, r.b);
                if (selection.exceedsVolume(ServerRules.current().get(Limits.VOLUME))) throw new EditFailure(Result.LIMIT);
                s.selection = selection;
                s.action(Tool.SELECT.key(),r.b);
                send(player, s, Result.SELECTED, s.id, 0);
                return;
            }
            ChangeSet.checkLocation(player,r.a);
            if (tool.twoPoints) ChangeSet.checkLocation(player,r.b);
            ChangeSet changes = tool.brush ? brush(player,s,r) : EditOperations.plan(player, s.selection, r);
            if (changes.size() == 0) throw new EditFailure(Result.NO_CHANGE);
            s.apply(player, changes);
            s.action(tool.brush ? BrushOptions.operation(tool).key()+"."+r.settings.get(BrushOptions.operation(tool)) : tool.key(),r.a);
            send(player, s, changes.size() == 0 ? Result.NO_CHANGE : Result.CHANGED, s.id, changes.size());
        } catch (EditChunks.Missing missing) {
            if (s.loading == null) s.loading = new EditChunks(player.getServerWorld(),r);
            Box batch = null;
            if (r.action == EditRequest.Action.FILL || r.action == EditRequest.Action.STRUCTURE &&
                    (r.operation.usesSource() || r.operation == StructureAction.COPY || r.operation == StructureAction.EXPORT))
                batch = s.selection;
            if (r.action == EditRequest.Action.STRUCTURE && r.operation == StructureAction.CONFIRM) {
                StructureSession.Draft draft = s.structures.draft;
                if (draft.source != null && draft.source.contains(missing.position)) batch = draft.source;
                else if (draft.kind != StructureAction.DELETE && draft.original.skippedCount() == 0 && r.includeAir) {
                    int[] size = r.orientation.dimensions(draft.original.width,draft.original.height,draft.original.length);
                    batch = new Box(r.a,r.a.add(size[0]-1,size[1]-1,size[2]-1));
                }
            }
            if (batch != null && batch.volume.shape != BrushShape.CUBE) batch = null;
            s.loading.need(missing.position,batch);
            waiting.addLast(s.player);
            return;
        } catch (EditFailure e) {
            send(player,s,e.reason,s.id,0,null,e.pos);
        } catch (RuntimeException unexpected) {
            EditorLog.critical("execution/"+r.operationName(),"Unexpected failure applying "+r.action+" for "+s.player,unexpected);
            send(player,s,Result.INVALID,s.id,0);
        }
        cancelLoad(s);
    }

    private void cancelLoad(Session s) {
        if (s.loading == null) return;
        s.loading.close();
        s.loading = null;
        waiting.remove(s.player);
    }

    private void advanceLoad() {
        UUID id = waiting.pollFirst();
        if (id == null) return;
        Session s = sessions.get(id);
        if (s == null || s.loading == null) return;
        EntityPlayerMP player = net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance().getPlayerList().getPlayerByUUID(id);
        if (player == null || !s.active || player.dimension != s.dimension || !player.isEntityAlive() || !AccessList.allows(player)) {
            discard(id);
            if (player != null) send(player,null,Result.CLOSED,s.id,0);
            return;
        }
        try {
            if (!s.loading.advance(pos -> ChangeSet.checkRange(player,pos))) { waiting.addLast(id); return; }
            execute(player,s,s.loading.request,true);
            if (!waiting.contains(id)) cancelLoad(s);
        } catch (EditFailure failed) {
            cancelLoad(s);
            send(player,s,failed.reason,s.id,0,null,failed.pos);
        } catch (RuntimeException failed) {
            cancelLoad(s);
            EditorLog.critical("execution","Could not finish a deferred editor operation",failed);
            send(player,s,Result.INVALID,s.id,0);
        }
    }

    private ChangeSet brush(EntityPlayerMP player, Session session, EditRequest r) {
        if (r.dab == null || r.mask == null) throw new EditFailure(Result.INVALID);
        if (r.dab.upload != null) {
            session.assets = r.dab.upload;
            session.assetRevision = r.dab.revision;
        }
        if (r.dab.revision != session.assetRevision) throw new EditFailure(Result.STALE);
        if (BrushOptions.usesPalette(r.settings) && session.assets.materials.isEmpty()
                && !ServerRules.current().blocks.material(StructureData.material(r.material)))
            throw new EditFailure(Result.MATERIAL);
        try {
            BrushPlan plan = BrushPlanner.plan(player.getServerWorld(),session.selection,r,ServerRules.current(),
                    session.assets,pos -> ChangeSet.checkLocation(player,pos));
            ChangeSet edit = new ChangeSet();
            plan.blocks.forEach((pos,cell) -> {
                if (cell.fromStructure) edit.put(player,pos,new BlockSnapshot(cell.state,cell.tile));
                else edit.add(player,null,pos,cell.state);
            });
            if (!plan.biomes.isEmpty() || !plan.removed.isEmpty() || !plan.drops.isEmpty())
                edit.include(new BrushWorldChanges(player.getServerWorld(),plan));
            return edit;
        } catch (BrushPlanner.InsufficientMemory e) { throw new EditFailure(Result.MEMORY); }
        catch (PathTool.Rejected e) {
            throw new EditFailure(e.reason == PathTool.Problem.RANGE ? Result.RANGE : Result.LIMIT);
        } catch (BrushPlanner.Restricted e) { throw new EditFailure(Result.MATERIAL); }
        catch (IllegalArgumentException e) { throw new EditFailure(Result.INVALID); }
    }

    private void structure(EntityPlayerMP player, Session s, EditRequest r) {
        StructureSession structures = s.structures;
        if (r.operation == null) throw new EditFailure(Result.INVALID);
        switch (r.operation) {
            case COPY:
                structures.clipboard = StructureSession.capture(player, s.selection);
                structures.clipboardRegion = s.selection;
                send(player, s, Result.COPIED, s.id, structures.clipboard.size(), structures.clipboard);
                return;
            case EXPORT:
                StructureData export = StructureSession.capture(player, s.selection);
                send(player, s, Result.EXPORT_READY, s.id, export.size(), export);
                return;
            case CONFIRM:
                StructureSession.Draft draft = structures.require(r.stage);
                BitSet omitted = new BitSet();
                StructureData current = draft.current(player,omitted);
                StructureData oriented;
                try { oriented = draft.kind == StructureAction.DELETE ? current : current.transformed(r.orientation); }
                catch (IllegalArgumentException unsupported) { throw new EditFailure(Result.ORIENTATION); }
                if (!draft.kind.usesSource() && r.mask != Mask.OFF) {
                    net.minecraft.util.math.BlockPos support = oriented.bounds(r.a).contactCell(r.placementFace)
                            .offset(r.placementFace.getOpposite());
                    ChangeSet.checkLocation(player,support);
                    if (!r.mask.accepts(player.world.getBlockState(support),r.maskBlocks))
                        throw new EditFailure(Result.MASKED);
                }
                ChangeSet changes = draft.plan(player,r.a,current,oriented,r.orientation,r.fillOnly,r.includeAir,omitted);
                try { s.apply(player,changes); }
                finally { changes.onOmitted = null; }
                if (draft.kind == StructureAction.CUT || draft.kind == StructureAction.IMPORT) {
                    structures.clipboard = current.without(omitted);
                    structures.clipboardRegion = draft.region;
                }
                s.selection = draft.kind == StructureAction.DELETE ? null : draft.bounds(oriented, r.a, r.orientation);
                structures.draft = null;
                int skipped = 0;
                for (int i=omitted.nextSetBit(0); i>=0; i=omitted.nextSetBit(i+1))
                    if (!draft.original.skipped(i)) skipped++;
                send(player,s,changes.size()==0 ? Result.NO_CHANGE : Result.CHANGED,s.id,changes.size(),
                        draft.kind==StructureAction.CUT ? structures.clipboard : null,null,skipped);
                return;
            default:
                structures.prepare(player, s.selection, r.operation, r.data);
                send(player, s, Result.STAGED, s.id, structures.draft.original.size());
        }
    }

    private void send(EntityPlayerMP player, Session s, Result result, long token, int count) {
        send(player, s, result, token, count, null);
    }

    private void send(EntityPlayerMP player, Session s, Result result, long token, int count, StructureData data) {
        send(player,s,result,token,count,data,null);
    }

    private void send(EntityPlayerMP player, Session s, Result result, long token, int count, StructureData data,
                      net.minecraft.util.math.BlockPos failureAt) {
        send(player,s,result,token,count,data,failureAt,0);
    }

    private void send(EntityPlayerMP player, Session s, Result result, long token, int count, StructureData data,
                      net.minecraft.util.math.BlockPos failureAt,int skipped) {
        switch (result) {
            case INVALID: case LIMIT: case RANGE: case PROTECTED: case CONFLICT: case BLOCK_DATA:
            case WRITE_FAILED: case MEMORY: case DENIED:
                EditorLog.warning("execution",result+" player="+player.getUniqueID()+" session="+token+" at="+failureAt,null);
                break;
            default:
                if (EditorLog.debugEnabled()) EditorLog.debug("execution",result+" player="+player.getUniqueID()+" session="+token+" count="+count);
        }
        EditorReply reply = new EditorReply(result, token, player.dimension);
        reply.skipped = skipped;
        reply.failureAt = failureAt;
        reply.count = count;
        reply.limits = ServerRules.current();
        if (s != null) {
            reply.resumeToken = s.resumeToken;
            reply.data = data;
            reply.clipboard = s.structures.clipboard != null;
            StructureSession.Draft draft = s.structures.draft;
            if (draft != null) {
                reply.stage = draft.id;
                if (result == Result.STAGED) {
                    reply.data = draft.original;
                    reply.operation = draft.kind;
                    reply.anchor = draft.source != null ? draft.source.min : player.getPosition();
                }
            }
            reply.selection = s.selection;
            reply.undo = s.undo.size();
            reply.redo = s.redo.size();
        }
        EditorChannel.reply(player, reply);
    }

    private Session discard(UUID id) {
        Session s = sessions.remove(id);
        if (s != null) { cancelLoad(s); s.uploads.clear(); s.chunks.clear(); broadcast(new EditorPresence(id,s.dimension,null,null,null)); }
        return s;
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        advanceLoad();
        for (Session s : sessions.values()) {
            if (!s.active) continue;
            s.chunks.tick();
            if (++s.age % 4 == 0 && s.view != null) {
                EditorPresence packet = new EditorPresence(s.player,s.dimension,s.chunks.camera(),s.target,
                        s.age-s.actionAt < 40 ? s.action : null);
                packet.view = s.view;
                broadcast(packet);
            }
        }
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
        observers.remove(e.player.getUniqueID());
        if (e.player instanceof EntityPlayerMP) discard(e.player.getUniqueID());
    }

    @SubscribeEvent public void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.player instanceof EntityPlayerMP) revoke((EntityPlayerMP) e.player);
    }

    @SubscribeEvent public void death(LivingDeathEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayerMP) revoke((EntityPlayerMP) e.getEntityLiving());
    }

    public void reset() { observers.clear(); for (Session s : sessions.values()) { cancelLoad(s); s.uploads.clear(); } waiting.clear(); sessions.clear(); }

    private static final class Session {
        EditChunks loading;
        long id, resumeToken;
        boolean active = true;
        final int dimension;
        final Deque<ChangeSet> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
        final CameraChunks chunks;
        final EditTransfer.Inbox uploads = new EditTransfer.Inbox();
        BrushAssets assets = BrushAssets.EMPTY;
        long assetRevision = -1;
        final StructureSession structures = new StructureSession();
        long nextEdit;
        Box selection;
        final UUID player;
        long age,actionAt;
        String action;
        EditorView view;
        net.minecraft.util.math.BlockPos target;
        void action(String key,net.minecraft.util.math.BlockPos position) { action=key; target=position; actionAt=age; }

        Session(long id, EntityPlayerMP player) {
            this.id = id;
            this.player = player.getUniqueID();
            dimension = player.dimension;
            chunks = new CameraChunks(player);
        }

        void apply(EntityPlayerMP player, ChangeSet changes) {
            changes.apply(player, true);
            if (changes.size() == 0) return;
            undo.addLast(changes);
            if (ServerRules.current().exceeds(Limits.HISTORY, undo.size())) undo.removeFirst();
            redo.clear();
        }

        int replay(EntityPlayerMP player, boolean forward) {
            Deque<ChangeSet> from = forward ? redo : undo;
            ChangeSet change = from.peekLast();
            if (change == null) throw new EditFailure(Result.EMPTY);
            change.apply(player, forward);
            from.removeLast();
            if (change.size() > 0) (forward ? undo : redo).addLast(change);
            return change.size();
        }
    }
    private EditorService() {}
}

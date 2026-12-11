package dev.ksu.editor.client;

import dev.ksu.editor.EditorLog;

import dev.ksu.editor.network.*;
import dev.ksu.editor.tool.*;
import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.brush.BrushOptions;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import static dev.ksu.editor.tool.ToolParameters.*;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.biome.Biome;

final class EditorModel {
    enum Pick { NONE, MATERIAL, MASK, HEIGHT, PALETTE, ITEM, BIOME, PIVOT }

    long token;
    final int dimension;
    final Limits limits;
    final BrushWorkspace brush;
    final EditorPreferences preferences;
    private IBlockState submittedMaterial;
    Tool tool = Tool.SELECT;
    Pick pick = Pick.NONE;
    Mask mask = Mask.OFF;
    Set<Integer> maskBlocks = Collections.emptySet();
    IBlockState material = Blocks.STONE.getDefaultState();
    Box selection;
    private int cornerOrder, proposedOrder;
    private boolean proposedBounds;

    private void rememberOrder(BlockPos a,BlockPos b) {
        proposedOrder = (a.getX()>b.getX()?1:0) | (a.getY()>b.getY()?2:0) | (a.getZ()>b.getZ()?4:0);
        proposedBounds = true;
    }
    BlockPos corner(Box box,boolean end) {
        int bits = end ? cornerOrder ^ 7 : cornerOrder;
        return new BlockPos((bits&1)==0?box.min.getX():box.max.getX(),
                (bits&2)==0?box.min.getY():box.max.getY(),(bits&4)==0?box.min.getZ():box.max.getZ());
    }
    boolean moveRegion;
    Placement placement;
    private final EnumMap<Tool, PathDraft> drafts = new EnumMap<>(Tool.class);
    final PathPreview stroke = new PathPreview();
    private PathDraft submittedDraft;
    boolean hasClipboard;
    BlockPos anchor;
    int undo, redo;
    boolean pending;
    private String notice = "";
    private long noticeUntil;

    EditorModel(EditorReply opened) {
        this(opened,new EditorPreferences(opened.limits));
    }

    EditorModel(EditorReply opened,EditorPreferences preferences) {
        token = opened.session;
        brush = new BrushWorkspace(token);
        dimension = opened.dimension;
        limits = opened.limits;
        this.preferences = preferences;
        for (Tool t : Tool.values()) if (t.path != null) drafts.put(t, new PathDraft());
        if (!limits.blocks.material(material)) {
            material = null;
            for (Block block : Block.REGISTRY) {
                if (limits.blocks.material(block.getDefaultState())) { material = block.getDefaultState(); break; }
            }
        }
        for (IBlockState recent : preferences.recent()) {
            if (limits.blocks.material(recent)) { material = recent; break; }
        }
        preferences.restoreWorkspace(this);
        accept(opened);
    }

    void accept(EditorReply reply) {
        if (submittedMaterial != null && reply.result == EditorReply.Result.CHANGED) preferences.remember(submittedMaterial);
        if (submittedDraft != null && reply.result == EditorReply.Result.CHANGED) submittedDraft.clear();
        submittedDraft = null;
        submittedMaterial = null;
        pending = brush.reply(reply.result);
        if (reply.data != null && (reply.result == EditorReply.Result.COPIED ||
                reply.result == EditorReply.Result.CHANGED || reply.result == EditorReply.Result.NO_CHANGE))
            brush.clipboard = reply.data;
        if (placement != null && reply.stage == 0 && placement.kind == StructureAction.IMPORT
                && (reply.result == EditorReply.Result.CHANGED || reply.result == EditorReply.Result.NO_CHANGE))
            brush.clipboard = placement.original;
        if (proposedBounds && reply.result == EditorReply.Result.SELECTED) cornerOrder = proposedOrder;
        proposedBounds = false;
        // Keep the cache key stable when a reply merely echoes the same selection.
        if (selection == null || reply.selection == null || !selection.min.equals(reply.selection.min)
                || !selection.max.equals(reply.selection.max) || selection.volume.shape != reply.selection.volume.shape
                || selection.volume.axis != reply.selection.volume.axis) selection = reply.selection;
        hasClipboard = reply.clipboard;
        if (reply.result == EditorReply.Result.STAGED) {
            placement = new Placement(reply);
            pick = Pick.NONE;
            anchor = null;
        } else if (placement != null && placement.id != reply.stage) placement = null;
        undo = reply.undo;
        redo = reply.redo;
        if (reply.result == EditorReply.Result.SELECTED || reply.result == EditorReply.Result.CHANGED
                || reply.result == EditorReply.Result.CLEARED) anchor = null;
        if (reply.result == EditorReply.Result.STAGED) note(reply.result.key(), EditorKeys.CONFIRM.getDisplayName());
        else if (reply.skipped > 0) note("ksu.result.partial",reply.count,reply.skipped);
        else if (reply.failureAt != null) note(reply.result.key()+".at",reply.failureAt.getX(),reply.failureAt.getY(),reply.failureAt.getZ());
        else if (reply.result != EditorReply.Result.OPENED) note(reply.result.key(), reply.count);
    }

    ToolSettings settings() { return preferences.settings(tool); }

    <T> void setParameter(ToolParameter<T> parameter, T value) {
        if (!settings().set(parameter, value)) return;
        if (parameter == BrushOptions.MODE) beforeEraser = null;
        if (parameter == ADJACENT || parameter == LineStroke.MODE) anchor = null;
        if (parameter == LineStroke.MODE) cancelPathDrag();
    }

    void choose(Tool next) {
        if (placement != null || pending) return;
        cancelPathDrag();
        leaveTemporaryEraser();
        tool = next;
        cancelGesture();
        noticeUntil = 0;
    }

    boolean cancelGesture() {
        if (placement != null) { structure(StructureAction.CANCEL, null); return true; }
        boolean hadGesture = anchor != null || pick != Pick.NONE;
        anchor = null;
        pick = Pick.NONE;
        return hadGesture;
    }

    void arm(Pick next) {
        pick = pick == next ? Pick.NONE : next;
        noticeUntil = 0;
    }

    void sample(Pick kind, RayTraceResult hit) {
        if (hit == null) { note("ksu.hint.miss"); return; }
        IBlockState state = Minecraft.getMinecraft().world.getBlockState(hit.getBlockPos());
        switch (kind) {
            case PIVOT: brush.pivot = hit.getBlockPos(); break;
            case BIOME:
                int biome = Biome.getIdForBiome(Minecraft.getMinecraft().world.getBiome(hit.getBlockPos()));
                if (dev.ksu.editor.tool.BiomeColumns.supports(biome)) brush.biome = biome;
                else note("ksu.brush.invalidBiome");
                break;
            case PALETTE: case MATERIAL: case MASK:
                useBlock(kind, state);
                break;
            case HEIGHT:
                ToolSettings leveling = preferences.settings(Tool.BRUSH);
                leveling.set(HEIGHT_SOURCE, FIXED);
                leveling.set(HEIGHT, Math.min(leveling.maximum(HEIGHT), hit.getBlockPos().getY()));
                note("ksu.picked.height", leveling.get(HEIGHT));
                break;
            default: break;
        }
        pick = Pick.NONE;
    }

    void useBlock(Pick kind, IBlockState state) {
        pick = Pick.NONE;
        if (kind == Pick.MASK) {
            toggleMask(Mask.sample(state),state);
        } else if (kind == Pick.MATERIAL || kind == Pick.PALETTE) {
            if (!limits.blocks.material(state)) {
                note("ksu.result.material");
                return;
            }
            if (kind == Pick.PALETTE) { brush.material(state); return; }
            material = state;
            preferences.remember(state);
            note("ksu.picked.material", stateName(state));
        }
    }

    void toggleMask(int id,IBlockState state) {
        pick = Pick.NONE;
        Set<Integer> next = new LinkedHashSet<>(maskBlocks);
        boolean added = next.add(id);
        if (!added) next.remove(id);
        maskBlocks = Collections.unmodifiableSet(next);
        if (added && mask == Mask.OFF) mask = Mask.ONLY;
        note(added ? "ksu.mask.added" : "ksu.mask.removed", state.getBlock().getLocalizedName());
    }

    BlockPos target(RayTraceResult hit) {
        if (hit == null) return null;
        return (tool.path != null) && settings().get(ADJACENT) && pick == Pick.NONE
                ? hit.getBlockPos().offset(hit.sideHit) : hit.getBlockPos();
    }

    /** Returns true for a submitted terrain dab, allowing a held button to continue the stroke. */
    boolean click(RayTraceResult hit, boolean heldRepeat) {
        if (pending && (heldRepeat || !tool.brush || placement != null || pick != Pick.NONE || !brush.hasPendingStroke())) return false;
        if (hit == null) { note("ksu.hint.miss"); return false; }
        if (placement != null) {
            if (placement.canMove()) placement.attach(hit.getBlockPos().offset(hit.sideHit),hit.sideHit);
            return false;
        }
        if (pick != Pick.NONE) { sample(pick, hit); return false; }
        if (pathActive()) return false; // PathInput owns pointer capture and the editable draft.
        ToolParameter<?> missing = settings().missing();
        if (missing != null) {
            if (missing == HEIGHT) sample(Pick.HEIGHT, hit);
            else note("ksu.hint.parameter", I18n.format(missing.key()));
            return false;
        }
        BlockPos target = target(hit);
        if (tool.brush) {
            if (BrushOptions.stamps(settings()) && brush.assets.stamps.isEmpty()) {
                note("ksu.brush.needStamp");
                return false;
            }
            if (BrushOptions.mode(settings(), "scatter")
                    && settings().get(BrushOptions.SELECTION_SCOPE) && selection == null) {
                note("ksu.ui.noSelection");
                return false;
            }
            EditRequest stroke = brush.request(this,target,hit.sideHit,true);
            stroke.dab.heldRepeat = heldRepeat;
            submit(stroke);
            return true;
        }
        if (tool == Tool.LINE && material == null) { note("ksu.result.material"); return false; }
        if (tool.twoPoints && anchor == null) {
            anchor = target;
            noticeUntil = 0;
            return false;
        }
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = settings().snapshot();
        r.a = tool.twoPoints ? anchor : target;
        r.b = target;
        if (tool == Tool.SELECT) rememberOrder(r.a,r.b);
        r.material = material == null ? -1 : StructureData.encode(material);
        r.mask = mask;
        r.maskBlocks = maskBlocks;
        if (tool == Tool.LINE) submittedMaterial = material;
        submit(r);
        return tool.brush;
    }

    boolean pathActive() { return placement == null && tool.path != null && tool.path.editsNodes(settings()); }
    void toggleExtrusion() {
        if (!pathActive() || pending || draft().editing() || !draft().canExtrude()) return;
        pick = Pick.NONE;
        draft().toggleExtrusion();
    }

    PathDraft draft() { return drafts.get(tool); }
    boolean editingPath() { return draft() != null && draft().editing(); }
    void cancelPathDrag() { if (editingPath()) draft().cancelDrag(); }

    boolean localHistory() { return pathActive() && draft().hasHistory(); }

    int historySize(boolean forward) { return localHistory() ? draft().historySize(forward) : forward ? redo : undo; }

    boolean escape() {
        if (pathActive() && draft().hasHistory() && pick == Pick.NONE) {
            if (!pending) {
                if (draft().editing()) cancelPathDrag();
                else if (draft().extruding()) draft().toggleExtrusion();
                else draft().clear();
            }
            return true;
        }
        return cancelGesture();
    }

    void applyPath() {
        if (!pathActive() || pending) return;
        if (material == null) { note("ksu.result.material"); return; }
        draft().finish();
        if (draft().knots.size() < 2) { note("ksu.pen.need"); return; }
        stroke.update(draft(), settings(), selection);
        if (stroke.error != null) { note(stroke.errorKey()); return; }
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = settings().snapshot();
        try {
            if (stroke.profile != null) {
                r.profile = stroke.profile;
                r.a = new BlockPos(stroke.line.get(0));
                r.b = new BlockPos(stroke.line.get(stroke.line.size()-1));
            } else if (tool == Tool.LINE) r.setLineGeometry(stroke.line, draft().closed);
            else r.setPenGeometry(stroke.line, stroke.centers, limits);
        } catch (PenStroke.Rejected rejected) {
            stroke.error = rejected.reason;
            note(stroke.errorKey());
            return;
        }
        r.material = material == null ? -1 : StructureData.encode(material);
        r.mask = mask;
        r.maskBlocks = maskBlocks;
        submittedMaterial = material;
        submittedDraft = draft();
        submit(r);
    }

    void action(EditRequest.Action action) {
        if (pending || placement != null) return;
        if (localHistory() && (action == EditRequest.Action.UNDO || action == EditRequest.Action.REDO)) {
            draft().history(action == EditRequest.Action.REDO);
            noticeUntil = 0;
            return;
        }
        cancelGesture();
        submit(new EditRequest(action, token));
    }

    void fillSelection() {
        if (pending || placement != null) return;
        if (selection == null) { note("ksu.result.no_selection"); return; }
        EditRequest r = new EditRequest(EditRequest.Action.FILL,token);
        String source = preferences.settings(Tool.SELECT).get(FILL_SOURCE);
        r.material = source.equals("air") ? 0 : source.equals("palette") ? -1 :
                material == null ? -2 : StructureData.encode(material);
        if (r.material == -1) r.palette = brush.assets.materials;
        r.mask = mask;
        r.maskBlocks = maskBlocks;
        r.fillOnly = structureFillOnly();
        submit(r);
    }

    boolean structureFillOnly() { return preferences.settings(Tool.SELECT).get(FILL_ONLY); }
    void toggleStructureFill() { preferences.settings(Tool.SELECT).set(FILL_ONLY, !structureFillOnly()); }

    void structure(StructureAction operation, StructureData imported) {
        if (pending) return;
        boolean finishing = operation == StructureAction.CONFIRM || operation == StructureAction.CANCEL;
        if (finishing != (placement != null)) return;
        EditRequest r = new EditRequest(EditRequest.Action.STRUCTURE, token);
        r.operation = operation;
        r.data = imported;
        if (finishing) {
            r.stage = placement.id;
            r.a = placement.origin;
            r.orientation = placement.orientation;
            r.fillOnly = structureFillOnly();
            r.includeAir = preferences.settings(Tool.SELECT).get(INCLUDE_AIR);
            r.placementFace = placement.normal();
            r.mask = mask;
            r.maskBlocks = maskBlocks;
        } else {
            cancelPathDrag();
            cancelGesture();
        }
        submit(r);
    }

    void orient(Orientation candidate) {
        if (pending || placement == null || !placement.canMove()) return;
        try { placement.change(candidate); }
        catch (IllegalArgumentException e) { note("ksu.result.orientation"); }
    }

    void centerSelection(BlockPos center) {
        if (pending || placement != null || selection == null) return;
        EditRequest request = new EditRequest(EditRequest.Action.CENTER, token);
        request.a = center;
        submit(request);
    }

    void resizeFace(net.minecraft.util.EnumFacing face, int offset) {
        if (pending || selection == null || placement != null || offset == 0) return;
        EditRequest request = new EditRequest(EditRequest.Action.RESIZE, token);
        request.face = face;
        request.faceOffset = offset;
        submit(request);
    }

    private Tool beforeEraser;
    private String previousBrushMode = "paint";

    void toggleEraser() {
        if (placement != null || pending && tool != Tool.BRUSH) return;
        cancelPathDrag();
        if (tool == Tool.BRUSH && BrushOptions.mode(settings(),"erase")) {
            settings().set(BrushOptions.MODE,previousBrushMode);
            if (beforeEraser != null) tool = beforeEraser;
            beforeEraser = null;
        } else {
            beforeEraser = tool;
            tool = Tool.BRUSH;
            String mode = settings().get(BrushOptions.MODE);
            previousBrushMode = mode.equals("erase") ? "paint" : mode;
            settings().set(BrushOptions.MODE,"erase");
        }
        brush.page = BrushWorkspace.Page.TOOL;
        cancelGesture();
        noticeUntil = 0;
    }

    void leaveTemporaryEraser() {
        if (beforeEraser != null) {
            tool = beforeEraser;
            preferences.settings(Tool.BRUSH).set(BrushOptions.MODE,previousBrushMode);
            beforeEraser = null;
        }
    }

    void bounds(BlockPos a, BlockPos b) {
        if (pending || placement != null) return;
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = preferences.settings(Tool.SELECT).snapshot();
        r.a = a;
        r.b = b;
        rememberOrder(a,b);
        cancelGesture();
        submit(r);
    }

    private void submit(EditRequest request) {
        if (EditorLog.debugEnabled()) EditorLog.debug("tool/"+request.operationName(),"Submit "+request.action+" at "+request.a);
        pending = true;
        EditorChannel.request(request);
    }

    void resize(int direction) {
        if (!pathActive() && tool.wheel != null && tool.wheel.visible(settings())) settings().adjust(tool.wheel, direction);
    }

    void note(String key, Object... args) {
        notice = I18n.format(key, args);
        noticeUntil = Minecraft.getSystemTime() + 2400;
    }

    void resume(EditorReply opened) {
        token = opened.session;
        placement = null;
        submittedMaterial = null;
        submittedDraft = null;
        accept(opened);
    }

    boolean hasNotice() { return noticeUntil > Minecraft.getSystemTime(); }

    String hint() {
        if (pick != Pick.NONE) return I18n.format("ksu.pick." + pick.name().toLowerCase(Locale.ROOT));
        if (Minecraft.getSystemTime() < noticeUntil) return notice;
        if (placement != null) return I18n.format(placement.canMove() ? "ksu.preview.place" : "ksu.preview.delete",
                EditorKeys.CONFIRM.getDisplayName());
        if (pathActive()) {
            stroke.update(draft(), settings(), selection);
            if (stroke.error != null) return I18n.format(stroke.errorKey());
            if (stroke.simplified) return I18n.format("ksu.pen.simplified", EditorKeys.CONFIRM.getDisplayName());
            if (draft().extruding()) return I18n.format("ksu.extrude.hint", EditorKeys.EXTRUDE.getDisplayName());
            return I18n.format(draft().knots.isEmpty() ? "ksu.pen.start" : tool.path.tangents ? "ksu.pen.hint" : "ksu.line.hint",
                    EditorKeys.APPLY.getDisplayName(), EditorKeys.CONFIRM.getDisplayName());
        }
        ToolParameter<?> missing = settings().missing();
        if (missing == HEIGHT) return I18n.format("ksu.pick.height");
        if (missing != null) return I18n.format("ksu.hint.parameter", I18n.format(missing.key()));
        if (tool.twoPoints) return I18n.format(anchor == null ? "ksu.hint.first" : "ksu.hint.second");
        return I18n.format("ksu.hint.brush", EditorKeys.APPLY.getDisplayName());
    }

    static String stateName(IBlockState state) {
        if (state == null) return I18n.format("ksu.material.none");
        Block block = state.getBlock();
        ItemStack stack = EditorArt.stack(state);
        return stack.isEmpty() ? block.getLocalizedName() : stack.getDisplayName();
    }
}

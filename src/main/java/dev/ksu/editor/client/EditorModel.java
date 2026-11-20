package dev.ksu.editor.client;

import dev.ksu.editor.network.*;
import dev.ksu.editor.tool.*;
import dev.ksu.editor.structure.*;
import java.util.Locale;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import static dev.ksu.editor.tool.ToolParameters.*;
import net.minecraft.util.math.RayTraceResult;

final class EditorModel {
    enum Pick { NONE, MATERIAL, MASK, HEIGHT }

    final long token;
    final int dimension;
    final Limits limits;
    final EditorPreferences preferences;
    private IBlockState submittedMaterial;
    Tool tool = Tool.SELECT;
    Pick pick = Pick.NONE;
    Mask mask = Mask.OFF;
    Block maskBlock = Blocks.STONE;
    IBlockState material = Blocks.STONE.getDefaultState();
    Box selection;
    Placement placement;
    final PenDraft pen = new PenDraft();
    final PenPreview stroke = new PenPreview();
    private boolean penSubmitted;
    boolean hasClipboard;
    BlockPos anchor;
    int undo, redo;
    boolean pending;
    private String notice = "";
    private long noticeUntil;

    EditorModel(EditorReply opened) {
        token = opened.session;
        dimension = opened.dimension;
        limits = opened.limits;
        preferences = new EditorPreferences(limits);
        if (!preferences.recent().isEmpty()) material = preferences.recent().get(0);
        accept(opened);
    }

    void accept(EditorReply reply) {
        if (submittedMaterial != null && reply.result == EditorReply.Result.CHANGED) preferences.remember(submittedMaterial);
        if (penSubmitted && reply.result == EditorReply.Result.CHANGED) pen.clear();
        penSubmitted = false;
        submittedMaterial = null;
        pending = false;
        selection = reply.selection;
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
        else if (reply.result != EditorReply.Result.OPENED) note(reply.result.key(), reply.count);
    }

    ToolSettings settings() { return preferences.settings(tool); }

    <T> void setParameter(ToolParameter<T> parameter, T value) {
        if (settings().set(parameter, value) && parameter == ADJACENT) anchor = null;
    }

    void choose(Tool next) {
        if (placement != null || pending) return;
        pen.cancelDrag();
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
            case MATERIAL: case MASK:
                useBlock(kind, state);
                break;
            case HEIGHT:
                ToolSettings leveling = preferences.settings(Tool.LEVEL);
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
            maskBlock = state.getBlock();
            if (mask == Mask.OFF) mask = Mask.ONLY;
            note("ksu.picked.mask", maskBlock.getLocalizedName());
        } else if (kind == Pick.MATERIAL) {
            Minecraft mc = Minecraft.getMinecraft();
            if (!LineMaterial.canPlace(state, mc.world, mc.player.getPosition())) {
                note("ksu.result.material");
                return;
            }
            material = state;
            preferences.remember(state);
            note("ksu.picked.material", stateName(state));
        }
    }

    BlockPos target(RayTraceResult hit) {
        if (hit == null) return null;
        return (tool == Tool.LINE || tool == Tool.PEN) && settings().get(ADJACENT) && pick == Pick.NONE
                ? hit.getBlockPos().offset(hit.sideHit) : hit.getBlockPos();
    }

    /** Returns true for a submitted terrain dab, allowing a held button to continue the stroke. */
    boolean click(RayTraceResult hit) {
        if (pending) return false;
        if (hit == null) { note("ksu.hint.miss"); return false; }
        if (placement != null) {
            if (placement.canMove()) placement.origin = hit.getBlockPos().offset(hit.sideHit);
            return false;
        }
        if (pick != Pick.NONE) { sample(pick, hit); return false; }
        if (tool == Tool.PEN) return false; // PenInput owns pointer capture and the editable draft.
        ToolParameter<?> missing = settings().missing();
        if (missing != null) {
            if (missing == HEIGHT) sample(Pick.HEIGHT, hit);
            else note("ksu.hint.parameter", I18n.format(missing.key()));
            return false;
        }
        BlockPos target = target(hit);
        if (tool.twoPoints && anchor == null) {
            anchor = target;
            noticeUntil = 0;
            return false;
        }
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = settings().snapshot();
        r.a = tool.twoPoints ? anchor : target;
        r.b = target;
        r.material = Block.BLOCK_STATE_IDS.get(material);
        r.mask = mask;
        r.maskBlock = Block.getIdFromBlock(maskBlock);
        if (tool == Tool.LINE) submittedMaterial = material;
        submit(r);
        return tool.brush;
    }

    boolean penActive() { return tool == Tool.PEN && placement == null; }

    boolean localHistory() { return penActive() && pen.hasHistory(); }

    int historySize(boolean forward) { return localHistory() ? pen.historySize(forward) : forward ? redo : undo; }

    boolean escape() {
        if (penActive() && pen.hasHistory() && pick == Pick.NONE) {
            if (!pending) {
                if (pen.editing()) pen.cancelDrag();
                else pen.clear();
            }
            return true;
        }
        return cancelGesture();
    }

    void applyPen() {
        if (!penActive() || pending) return;
        pen.finish();
        if (pen.knots.size() < 2) { note("ksu.pen.need"); return; }
        stroke.update(pen, settings(), selection);
        if (stroke.error != null) { note(stroke.errorKey()); return; }
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = settings().snapshot();
        try {
            r.setPenGeometry(stroke.line, stroke.centers, limits);
        } catch (PenStroke.Rejected rejected) {
            stroke.error = rejected.reason;
            note(stroke.errorKey());
            return;
        }
        r.material = Block.BLOCK_STATE_IDS.get(material);
        r.mask = mask;
        r.maskBlock = Block.getIdFromBlock(maskBlock);
        submittedMaterial = material;
        penSubmitted = true;
        submit(r);
    }

    void action(EditRequest.Action action) {
        if (pending || placement != null) return;
        if (localHistory() && (action == EditRequest.Action.UNDO || action == EditRequest.Action.REDO)) {
            pen.history(action == EditRequest.Action.REDO);
            noticeUntil = 0;
            return;
        }
        cancelGesture();
        submit(new EditRequest(action, token));
    }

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
        } else {
            pen.cancelDrag();
            cancelGesture();
        }
        submit(r);
    }

    void orient(Orientation candidate) {
        if (pending || placement == null || !placement.canMove()) return;
        try { placement.change(candidate); }
        catch (IllegalArgumentException e) { note("ksu.result.orientation"); }
    }

    void bounds(BlockPos a, BlockPos b) {
        if (pending || placement != null) return;
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, token);
        r.settings = preferences.settings(Tool.SELECT).snapshot();
        r.a = a;
        r.b = b;
        cancelGesture();
        submit(r);
    }

    private void submit(EditRequest request) {
        pending = true;
        EditorChannel.request(request);
    }

    void resize(int direction) {
        if (tool.wheel != null && tool.wheel.visible(settings())) settings().adjust(tool.wheel, direction);
    }

    void note(String key, Object... args) {
        notice = I18n.format(key, args);
        noticeUntil = Minecraft.getSystemTime() + 2400;
    }

    String hint() {
        if (pick != Pick.NONE) return I18n.format("ksu.pick." + pick.name().toLowerCase(Locale.ROOT));
        if (Minecraft.getSystemTime() < noticeUntil) return notice;
        if (placement != null) return I18n.format(placement.canMove() ? "ksu.preview.place" : "ksu.preview.delete",
                EditorKeys.CONFIRM.getDisplayName());
        if (penActive()) {
            stroke.update(pen, settings(), selection);
            if (stroke.error != null) return I18n.format(stroke.errorKey());
            if (stroke.simplified) return I18n.format("ksu.pen.simplified", EditorKeys.CONFIRM.getDisplayName());
            return I18n.format(pen.knots.isEmpty() ? "ksu.pen.start" : "ksu.pen.hint",
                    EditorKeys.APPLY.getDisplayName(), EditorKeys.CONFIRM.getDisplayName());
        }
        ToolParameter<?> missing = settings().missing();
        if (missing == HEIGHT) return I18n.format("ksu.pick.height");
        if (missing != null) return I18n.format("ksu.hint.parameter", I18n.format(missing.key()));
        if (tool.twoPoints) return I18n.format(anchor == null ? "ksu.hint.first" : "ksu.hint.second");
        return I18n.format("ksu.hint.brush", EditorKeys.APPLY.getDisplayName());
    }

    static String stateName(IBlockState state) {
        Block block = state.getBlock();
        ItemStack stack = EditorArt.stack(state);
        return stack.isEmpty() ? block.getLocalizedName() : stack.getDisplayName();
    }
}

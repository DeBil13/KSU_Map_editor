package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.settings.*;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import org.lwjgl.input.Keyboard;

final class EditorKeys {
    private static final IKeyConflictContext IN_EDITOR = new IKeyConflictContext() {
        public boolean isActive() { return Minecraft.getMinecraft().currentScreen instanceof EditorScreen; }
        public boolean conflicts(IKeyConflictContext other) { return other == this || other == KeyConflictContext.GUI; }
    };

    static final KeyBinding OPEN = register("open", KeyConflictContext.UNIVERSAL, KeyModifier.NONE, Keyboard.KEY_F8);
    static final KeyBinding CONTEXT = bind("context", Keyboard.KEY_F);
    static final KeyBinding APPLY = bind("apply", -100);
    static final KeyBinding LOOK = bind("look", -99);
    static final KeyBinding PANELS = bind("panels", Keyboard.KEY_TAB);
    static final KeyBinding INVENTORY = bind("inventory", Keyboard.KEY_E);
    static final KeyBinding SLOWER = bind("slower", Keyboard.KEY_MINUS);
    static final KeyBinding FASTER = bind("faster", Keyboard.KEY_EQUALS);
    static final KeyBinding MATERIAL = bind("material", -98);
    static final KeyBinding MASK = bind("mask", Keyboard.KEY_M);
    static final KeyBinding HEIGHT = bind("height", Keyboard.KEY_V);
    static final KeyBinding FILL = bind("fill", Keyboard.KEY_B);
    static final KeyBinding COPY = register("copy", IN_EDITOR, KeyModifier.CONTROL, Keyboard.KEY_C);
    static final KeyBinding CUT = register("cut", IN_EDITOR, KeyModifier.CONTROL, Keyboard.KEY_X);
    static final KeyBinding PASTE = register("paste", IN_EDITOR, KeyModifier.CONTROL, Keyboard.KEY_V);
    static final KeyBinding ERASE = bind("erase", Keyboard.KEY_Q);
    static final KeyBinding DELETE = bind("delete", Keyboard.KEY_DELETE);
    static final KeyBinding EXTRUDE = bind("path.extrude", Keyboard.KEY_G);
    static final KeyBinding PATH_CLOSE = bind("pen.close", Keyboard.KEY_O);
    static final KeyBinding PATH_EXTEND = register("pen.extend", IN_EDITOR, KeyModifier.SHIFT, -100);
    static final KeyBinding PATH_REORDER = register("path.reorder", IN_EDITOR, KeyModifier.CONTROL, -100);
    static final KeyBinding PATH_POSITION = bind("pen.position", Keyboard.KEY_N);
    static final KeyBinding PEN_AUTO = bind("pen.auto", Keyboard.KEY_R);
    static final KeyBinding CONFIRM = bind("confirm", Keyboard.KEY_RETURN);
    static final KeyBinding UNDO = register("undo", IN_EDITOR, KeyModifier.CONTROL, Keyboard.KEY_Z);
    static final KeyBinding REDO = register("redo", IN_EDITOR, KeyModifier.CONTROL, Keyboard.KEY_Y);
    static final KeyBinding FORWARD = bind("forward", Keyboard.KEY_W);
    static final KeyBinding BACK = bind("back", Keyboard.KEY_S);
    static final KeyBinding LEFT = bind("left", Keyboard.KEY_A);
    static final KeyBinding RIGHT = bind("right", Keyboard.KEY_D);
    static final KeyBinding UP = bind("up", Keyboard.KEY_SPACE);
    static final KeyBinding DOWN = bind("down", Keyboard.KEY_LSHIFT);
    static final KeyBinding FAST = bind("fast", Keyboard.KEY_LCONTROL);
    static final EnumMap<Tool, KeyBinding> TOOLS = new EnumMap<>(Tool.class);

    static void init() {
        for (Tool t : Tool.values()) {
            int key = t == Tool.LINE ? Keyboard.KEY_5 : t == Tool.PEN ? Keyboard.KEY_6 : t == Tool.COAT ? Keyboard.KEY_4 : t == Tool.SCULPT ? Keyboard.KEY_3 : Keyboard.KEY_1 + t.ordinal();
            TOOLS.put(t, bind("tool." + t.id, key));
        }
    }

    // Alt and Alt+Shift pull tangent handles from a knot even with a plain GUI apply binding.
    static boolean penHandleGesture(int code) {
        return code != Keyboard.KEY_NONE && code == APPLY.getKeyCode() && APPLY.getKeyModifier() == KeyModifier.NONE
                && !GuiScreen.isCtrlKeyDown() && GuiScreen.isAltKeyDown();
    }

    static boolean coarseStep() { return KeyModifier.CONTROL.isActive(); }

    static boolean lookMatches(int code) {
        return code != Keyboard.KEY_NONE && code == LOOK.getKeyCode() && held(LOOK);
    }

    static boolean held(KeyBinding key) {
        int code = key.getKeyCode();
        boolean down = code < 0 ? org.lwjgl.input.Mouse.isButtonDown(code+100) :
                code > 0 && code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code);
        return down && (key.getKeyModifier() == KeyModifier.NONE
                || key.getKeyModifier().isActive(key.getKeyConflictContext()));
    }

    static String speedLabel(KeyBinding binding) {
        if (!binding.isSetToDefaultValue()) return binding.getDisplayName();
        return binding == FASTER ? "+" : "−";
    }

    static boolean speedKey(KeyBinding binding, int code, char typed) {
        if (binding.isActiveAndMatches(code)) return true;
        if (!binding.isSetToDefaultValue() || KeyModifier.CONTROL.isActive() || KeyModifier.ALT.isActive()) return false;
        if (binding == FASTER) return code == Keyboard.KEY_ADD || typed == '+';
        return code == Keyboard.KEY_SUBTRACT || typed == '-';
    }

    private static KeyBinding bind(String key, int code) { return register(key, IN_EDITOR, KeyModifier.NONE, code); }

    private static KeyBinding register(String key, IKeyConflictContext context, KeyModifier modifier, int code) {
        KeyBinding binding = new KeyBinding("ksu.key." + key, context, modifier, code, "ksu.keys.category");
        ClientRegistry.registerKeyBinding(binding);
        return binding;
    }

    private EditorKeys() {}
}

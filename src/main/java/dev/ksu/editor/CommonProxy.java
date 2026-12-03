package dev.ksu.editor;

import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.network.EditTransfer;
import net.minecraft.network.INetHandler;

public class CommonProxy {
    public void init() {}
    public void receivePart(INetHandler connection, EditTransfer part) {}
    public void receive(INetHandler connection, EditorReply reply) {}
}

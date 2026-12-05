package dev.ksu.editor.network;

import dev.ksu.editor.tool.Limits;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.function.Consumer;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

/** A logical edit can span multiple vanilla custom payloads. Only complete edits reach the planner. */
public final class EditTransfer implements IMessage {
    public enum Kind { PEN, IMPORT, REPLY, LINE, PROFILE, BRUSH }
    // This is a transport frame size, independent of every tool limit.
    public static final int FRAME = 24 * 1024;
    public Kind kind;
    public long session;
    public int offset, total;
    private byte[] data;

    public static void send(IMessage message, long session, Kind kind, Consumer<IMessage> send) {
        ByteBuf bytes = Unpooled.buffer();
        try {
            message.toBytes(bytes);
            if (bytes.readableBytes() <= FRAME) { send.accept(message); return; }
            int total = bytes.readableBytes();
            while (bytes.isReadable()) {
                EditTransfer part = new EditTransfer();
                part.kind = kind;
                part.session = session;
                part.total = total;
                part.offset = bytes.readerIndex();
                part.data = new byte[Math.min(FRAME, bytes.readableBytes())];
                bytes.readBytes(part.data);
                send.accept(part);
            }
        } finally { bytes.release(); }
    }

    @Override public void toBytes(ByteBuf out) {
        out.writeByte(kind.ordinal()).writeLong(session).writeInt(offset).writeInt(total).writeBytes(data);
    }

    @Override public void fromBytes(ByteBuf in) {
        int code = in.readUnsignedByte();
        session = in.readLong();
        offset = in.readInt();
        total = in.readInt();
        if (code >= Kind.values().length || in.readableBytes() > FRAME) throw new IllegalArgumentException("invalid frame");
        kind = Kind.values()[code];
        data = new byte[in.readableBytes()];
        in.readBytes(data);
    }

    /** One ordered stream per editor session and direction. Allocate only for actual received bytes. */
    public static final class Inbox {
        private ByteBuf bytes;
        private Kind kind;
        private int total;
        private long session;

        public ByteBuf append(EditTransfer part, Limits limits) {
            try {
                if (part.total <= FRAME || part.offset < 0 || part.offset >= part.total
                        || part.data.length != Math.min(FRAME, part.total - part.offset))
                    throw new IllegalArgumentException("invalid frame size");
                if (part.offset == 0) {
                    clear();
                    String key = part.kind == Kind.PROFILE ? Limits.PROFILE : part.kind == Kind.LINE ? Limits.LINE_NODES : part.kind == Kind.PEN ? Limits.CENTERS : Limits.VOLUME;
                    int bytesPerCell = part.kind == Kind.PROFILE ? 37 : part.kind == Kind.LINE ? 24 : part.kind == Kind.PEN ? 8 : 3;
                    // Masks contain up to one ID per registered block in classic 1.12.
                    // Tile NBT is variable length, so structure volume is checked in StructureData.read.
                    if (part.kind == Kind.BRUSH && limits.exceeds(Limits.ASSET_BYTES, Math.max(0L, part.total-32768L)))
                        throw new IllegalArgumentException("brush transfer size");
                    boolean structure = part.kind == Kind.BRUSH || part.kind == Kind.IMPORT || part.kind == Kind.REPLY;
                    long minimumCells = structure ? 0 : Math.max(0L, part.total - 1024L - 4096L * 4) / bytesPerCell;
                    if (part.kind == Kind.IMPORT) {
                        ByteBuf header = Unpooled.wrappedBuffer(part.data);
                        try {
                            header.skipBytes(10); // request action, session, operation
                            int width = header.readInt(); // negative width denotes 32-bit cells
                            int volume = dev.ksu.editor.structure.StructureData.volume(Math.abs(width),header.readInt(),header.readInt());
                            if (limits.exceeds(Limits.VOLUME, volume)) throw new IllegalArgumentException("import volume");
                            // The wire format adds at most 11 bytes per tile, plus a skip bit per cell.
                            long minimumFileBytes = part.total - 64L - 11L * volume - (volume + 7L) / 8;
                            if (limits.exceeds(Limits.FILE_BYTES, minimumFileBytes)) throw new IllegalArgumentException("import size");
                        } finally { header.release(); }
                    }
                    if (limits.exceeds(key, minimumCells)) throw new IllegalArgumentException("transfer exceeds server limit");
                    kind = part.kind;
                    total = part.total;
                    session = part.session;
                    bytes = Unpooled.buffer(FRAME, total);
                }
                if (bytes == null || kind != part.kind || total != part.total || session != part.session
                        || bytes.writerIndex() != part.offset) throw new IllegalArgumentException("out-of-order frame");
                bytes.writeBytes(part.data);
                if (bytes.writerIndex() != total) return null;
                ByteBuf complete = bytes;
                bytes = null;
                return complete;
            } catch (RuntimeException invalid) { clear(); throw invalid; }
        }

        public void clear() {
            if (bytes != null) { bytes.release(); bytes = null; }
        }
    }
}

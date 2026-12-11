package dev.ksu.editor.tool;

import dev.ksu.editor.EditorLog;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

/** Server-defined, single-hop registry translations for named schematic imports only. */
public final class BlockRoutes {
    static final BlockRoutes EMPTY = new BlockRoutes(Collections.emptyMap());
    private static final String ID = "([a-z0-9_.-]+:[a-z0-9_./-]+)";
    private static final Pattern RULE = Pattern.compile(ID + "(?:@([0-9]{1,9}))?\\s*->\\s*" + ID + "#([0-9]|1[0-5])");
    private final Map<String,Target> rules;

    private BlockRoutes(Map<String,Target> rules) { this.rules = Collections.unmodifiableMap(rules); }

    public static BlockRoutes parse(Properties config) {
        Map<String,Target> rules = new LinkedHashMap<>();
        for (String key : new TreeSet<>(config.stringPropertyNames())) {
            if (!key.startsWith("route.")) continue;
            Matcher match = RULE.matcher(config.getProperty(key).trim());
            if (!match.matches()) {
                EditorLog.warning("routes","Ignoring " + key + ": expected namespace:block -> namespace:block#meta (0-15)",null);
                continue;
            }
            int minimum = match.group(2) == null ? 0 : Integer.parseInt(match.group(2));
            Target target = new Target(match.group(3),Integer.parseInt(match.group(4)),minimum);
            if (rules.putIfAbsent(match.group(1),target) != null)
                EditorLog.warning("routes","Ignoring duplicate " + key + " for " + match.group(1),null);
        }
        if (EditorLog.debugEnabled()) EditorLog.debug("routes","Loaded " + rules.size() + " schematic import rules");
        return new BlockRoutes(rules);
    }

    public Target get(ResourceLocation source,int dataVersion) {
        Target target = rules.get(source.toString());
        return target != null && target.minimum <= dataVersion ? target : null;
    }

    public static final class Target {
        private final ResourceLocation name;
        private final int meta, minimum;

        private Target(String name,int meta,int minimum) {
            this.minimum = minimum;
            this.name = new ResourceLocation(name);
            this.meta = meta;
        }

        /** An absent mod or an invalid metadata value must never silently become air or variant zero. */
        public IBlockState resolve() {
            if (!Block.REGISTRY.containsKey(name)) return null;
            Block block = Block.REGISTRY.getObject(name);
            try {
                IBlockState state = block.getStateFromMeta(meta);
                return state != null && state.getBlock() == block && block.getMetaFromState(state) == meta ? state : null;
            } catch (RuntimeException unsupported) { return null; }
        }
    }

    void write(PacketBuffer out) {
        out.writeVarInt(rules.size());
        rules.forEach((source,target) -> {
            out.writeString(source);
            out.writeResourceLocation(target.name);
            out.writeByte(target.meta);
            out.writeVarInt(target.minimum);
        });
    }

    static BlockRoutes read(PacketBuffer in) {
        int count = in.readVarInt();
        if (count < 0 || count > in.readableBytes()/3) throw new IllegalArgumentException("block route count");
        Map<String,Target> rules = new HashMap<>();
        for (int i=0;i<count;i++) {
            String source = in.readString(32767);
            String name = in.readResourceLocation().toString();
            int meta = in.readUnsignedByte();
            int minimum = in.readVarInt();
            if (minimum < 0 || meta > 15 || rules.put(source,new Target(name,meta,minimum)) != null) throw new IllegalArgumentException("block route");
        }
        return new BlockRoutes(rules);
    }
}

package dev.ksu.editor.server;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.BlockPolicy;
import dev.ksu.editor.tool.BlockRoutes;
import java.util.Arrays;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraftforge.common.config.Configuration;

/** Loaded on logical server start, also when a single-player world is reopened. */
public final class ServerRules {
    public static final String FILE = "ksu-editor-limits.properties";
    private static volatile Limits current = Limits.UNLIMITED;
    public static Limits current() { return current; }
    public static long reach() { return current.get(Limits.REACH); }

    public static void load(File legacy) {
        Path path = legacy.toPath().resolveSibling(FILE);
        try {
            if (!Files.exists(path)) install(path, legacy);
            Properties properties = new Properties();
            try (Reader in = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { properties.load(in); }
            Map<String, Long> values = new HashMap<>();
            for (String key : Limits.keys()) {
                String text = properties.getProperty(key, "0").trim();
                try {
                    long n = Long.parseLong(text);
                    if (n < 0) throw new NumberFormatException();
                    values.put(key, n);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(path + ": " + key + " must be a nonnegative integer, got " + text, e);
                }
            }
            migrateBrushLimit(properties, values, "radius", "raise", "lower", "level");
            migrateBrushLimit(properties, values, "step", "raise", "lower");
            migrateBrushLimit(properties, values, "height", "level");
            current = new Limits(values, loadBlocks(path.resolveSibling("ksu-editor-blocks.properties")));
        } catch (IOException e) { throw new UncheckedIOException("Cannot load " + path, e); }
    }

    private static void migrateBrushLimit(Properties config, Map<String,Long> values, String field, String... legacy) {
        String key = "tools.brush." + field;
        if (config.containsKey(key)) return;
        long bound = 0;
        for (String tool : legacy) {
            long old = Long.parseLong(config.getProperty("tools." + tool + "." + field,"0").trim());
            if (old < 0) throw new IllegalArgumentException("negative legacy " + field);
            if (old > 0 && (bound == 0 || old < bound)) bound = old;
        }
        values.put(key,bound);
    }

    private static BlockPolicy loadBlocks(Path path) throws IOException {
        if (!Files.exists(path)) {
            try (InputStream in = ServerRules.class.getResourceAsStream("/ksu-editor-blocks.properties")) {
                if (in == null) throw new FileNotFoundException(path.toString());
                try { Files.copy(in, path); } catch (FileAlreadyExistsException alreadyInstalled) { }
            }
        }
        Properties config = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { config.load(reader); }
        String mode = config.getProperty("mode", "blacklist").trim();
        if (!mode.equals("blacklist") && !mode.equals("whitelist"))
            throw new IllegalArgumentException(path + ": expected blacklist or whitelist");
        if (!config.containsKey("routes.version") && config.stringPropertyNames().stream().noneMatch(k -> k.startsWith("route.")))
            installRoutes(path,config);
        return new BlockPolicy(mode.equals("whitelist"), Arrays.asList(config.getProperty(mode, "").split(",")),
                BlockRoutes.parse(config));
    }

    // Upgrade old files once, preserving the administrator's lists, whitespace and comments.
    private static void installRoutes(Path path, Properties config) throws IOException {
        StringBuilder section = new StringBuilder("\n\n");
        try (InputStream in = ServerRules.class.getResourceAsStream("/ksu-editor-blocks.properties")) {
            if (in == null) throw new FileNotFoundException(path.toString());
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            boolean routes = false;
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("routes.version=")) routes = true;
                if (routes) section.append(line).append('\n');
            }
            if (!routes) throw new IOException("Block configuration has no route template");
        }
        config.load(new StringReader(section.toString()));
        Path tmp = Files.createTempFile(path.toAbsolutePath().getParent(), "ksu-blocks-", ".tmp");
        try {
            Files.copy(path,tmp,StandardCopyOption.REPLACE_EXISTING);
            Files.write(tmp,section.toString().getBytes(StandardCharsets.UTF_8),StandardOpenOption.APPEND);
            Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }

    private static void install(Path path, File legacy) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path tmp = Files.createTempFile(path.toAbsolutePath().getParent(), "ksu-limits-", ".tmp");
        try {
            try (InputStream in = ServerRules.class.getResourceAsStream("/" + FILE)) {
                if (in == null) throw new FileNotFoundException(FILE);
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            if (legacy.isFile()) {
                Configuration old = new Configuration(legacy);
                old.load();
                if (old.hasKey("editor", "editRadius")) {
                    String previous = old.get("editor", "editRadius", 0).getString();
                    String template = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
                    Files.write(tmp, template.replace(Limits.REACH + "=0", Limits.REACH + "=" + previous)
                            .getBytes(StandardCharsets.UTF_8));
                }
            }
            try { Files.move(tmp, path); }
            catch (FileAlreadyExistsException concurrentStart) { /* Use the installed server policy. */ }
        } finally { Files.deleteIfExists(tmp); }
    }

    private ServerRules() {}
}

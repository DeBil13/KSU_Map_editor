package dev.ksu.editor.server;

import dev.ksu.editor.tool.Limits;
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
            Configuration config = new Configuration(legacy);
            config.load();
            String mode = config.getString("mode", "blocks", "blacklist", "blacklist or whitelist");
            if (!mode.equals("blacklist") && !mode.equals("whitelist"))
                throw new IllegalArgumentException("blocks.mode must be blacklist or whitelist");
            String[] entries = config.getStringList(mode, "blocks", new String[0], "One namespace:block or namespace:* per line");
            config.getStringList(mode.equals("blacklist") ? "whitelist" : "blacklist", "blocks", new String[0],
                    "One namespace:block or namespace:* per line");
            if (config.hasChanged()) config.save();
            current = new Limits(values, new dev.ksu.editor.tool.BlockPolicy(mode.equals("whitelist"), java.util.Arrays.asList(entries)));
        } catch (IOException e) { throw new UncheckedIOException("Cannot load " + path, e); }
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

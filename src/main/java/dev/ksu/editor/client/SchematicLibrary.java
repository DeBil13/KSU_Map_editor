package dev.ksu.editor.client;

import dev.ksu.editor.structure.SchematicIO;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.structure.StructureData;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class SchematicLibrary {
    private static final String EXTENSION = ".schematic";
    private final Path directory;

    private final Limits limits;
    SchematicLibrary(Path gameDirectory) { this(gameDirectory, Limits.UNLIMITED); }
    SchematicLibrary(Path gameDirectory, Limits limits) {
        directory = gameDirectory.resolve("schematics");
        this.limits = limits;
    }

    private Path file(String input) throws IOException {
        String name = input.trim();
        if (name.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) name = name.substring(0, name.length() - EXTENSION.length());
        if (name.isEmpty() || name.length() > 120 || name.startsWith(".") || name.endsWith(".")
                || name.matches(".*[\\p{Cntrl}<>:\"/\\\\|?*].*")) throw new SchematicIO.Problem("name");
        return directory.resolve(input.trim().toLowerCase(Locale.ROOT).endsWith(EXTENSION) ? input.trim() : name + EXTENSION);
    }

    List<String> list() throws IOException {
        Files.createDirectories(directory);
        List<String> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                if (name.toLowerCase(Locale.ROOT).endsWith(EXTENSION) && Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
                    files.add(name);
            }
        }
        files.sort(String.CASE_INSENSITIVE_ORDER);
        return files;
    }

    StructureData load(String name, boolean blocksOnly) throws IOException {
        Path path = file(name);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new SchematicIO.Problem("missing");
        if (limits.exceeds(Limits.FILE_BYTES, Files.size(path))) throw new SchematicIO.Problem("size");
        try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { return SchematicIO.read(in, blocksOnly, limits); }
    }

    String save(String name, StructureData data) throws IOException {
        Path target = file(name);
        Files.createDirectories(directory);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new SchematicIO.Problem("exists");
        Path temp = Files.createTempFile(directory, ".ksu-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) { SchematicIO.write(data, out); }
            Files.move(temp, target);
        } catch (FileAlreadyExistsException collision) {
            throw new SchematicIO.Problem("exists");
        } finally { Files.deleteIfExists(temp); }
        return target.getFileName().toString();
    }
}

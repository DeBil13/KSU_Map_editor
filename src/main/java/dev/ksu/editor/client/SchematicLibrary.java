package dev.ksu.editor.client;

import dev.ksu.editor.EditorLog;
import dev.ksu.editor.structure.SchematicIO;
import dev.ksu.editor.structure.SchematicImport;
import dev.ksu.editor.structure.LitematicIO;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.structure.StructureData;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class SchematicLibrary {
    private static final String EXTENSION = ".schematic";
    private static final String LITEMATIC = ".litematic";
    private final Path directory;

    private final Limits limits;
    SchematicLibrary(Path gameDirectory) { this(gameDirectory, Limits.UNLIMITED); }
    SchematicLibrary(Path gameDirectory, Limits limits) {
        directory = gameDirectory.resolve("schematics");
        this.limits = limits;
    }

    private Path file(String input, boolean saving) throws IOException {
        String name = input.trim();
        String lower = name.toLowerCase(Locale.ROOT);
        String extension = lower.endsWith(LITEMATIC) ? LITEMATIC : EXTENSION;
        if (saving && extension.equals(LITEMATIC)) throw new SchematicIO.Problem("exportFormat");
        boolean explicit = lower.endsWith(extension);
        if (explicit) name = name.substring(0, name.length() - extension.length());
        if (name.isEmpty() || name.length() > 120 || name.startsWith(".") || name.endsWith(".")
                || name.matches(".*[\\p{Cntrl}<>:\"/\\\\|?*].*")) throw new SchematicIO.Problem("name");
        return directory.resolve(explicit ? input.trim() : name + extension);
    }

    List<String> list() throws IOException {
        Files.createDirectories(directory);
        List<String> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                if ((lower.endsWith(EXTENSION) || lower.endsWith(LITEMATIC)) && Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
                    files.add(name);
            }
        }
        files.sort(String.CASE_INSENSITIVE_ORDER);
        return files;
    }

    SchematicImport load(String name, boolean blocksOnly) throws IOException {
        Path path = file(name,false);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new SchematicIO.Problem("missing");
        if (limits.exceeds(Limits.FILE_BYTES, Files.size(path))) throw new SchematicIO.Problem("size");
        try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            boolean lite = path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(LITEMATIC);
            SchematicImport result = lite ? LitematicIO.read(in,blocksOnly,limits) : SchematicIO.readImport(in,blocksOnly,limits);
            if (EditorLog.debugEnabled()) EditorLog.debug("import","Read " + path.getFileName()
                    + ", blocksOnly=" + blocksOnly + ", unresolved IDs=" + result.missing.size());
            return result;
        } catch (IOException failure) {
            EditorLog.warning("import","Failed to import " + path.getFileName(),failure);
            throw failure;
        }
    }

    String save(String name, StructureData data) throws IOException {
        Path target = file(name,true);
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

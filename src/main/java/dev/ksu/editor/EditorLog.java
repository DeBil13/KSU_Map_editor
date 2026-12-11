package dev.ksu.editor;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.*;
import net.minecraftforge.common.config.Configuration;

/** A process-local journal shared by the client and integrated server. */
public final class EditorLog implements AutoCloseable {
    enum Severity { CRITICAL, WARNING, DEBUG }

    private static volatile EditorLog current;
    private final Severity threshold;
    private final FileHandler file;
    private final ThreadPoolExecutor writer;

    static void configure(Path configDirectory) {
        try {
            Configuration config = new Configuration(configDirectory.resolve("ksu-editor-logging.cfg").toFile());
            config.load();
            String setting = config.getString("level","logging","WARNING","CRITICAL, WARNING or DEBUG");
            Severity level;
            try { level = Severity.valueOf(setting.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException invalid) { level = Severity.WARNING; }
            if (config.hasChanged()) config.save();
            EditorLog journal = new EditorLog(configDirectory.toAbsolutePath().getParent().resolve("logs/KSUEditor"),level);
            Runtime.getRuntime().addShutdownHook(new Thread(journal::close,"KSUEditor log shutdown"));
            current = journal;
        } catch (IOException | RuntimeException unavailable) { /* A read-only installation can still edit. */ }
    }

    EditorLog(Path directory,Severity level) throws IOException {
        Files.createDirectories(directory);
        threshold = level;
        String prefix = directory.toString().replace("%","%%");
        file = new FileHandler(prefix+"/editor-%g.log",4*1024*1024,4,true);
        file.setLevel(Level.ALL);
        file.setEncoding("UTF-8");
        file.setFormatter(new Formatter() {
            @Override public String format(LogRecord record) {
                String suffix = "";
                if (record.getThrown() != null) {
                    StringWriter trace = new StringWriter();
                    record.getThrown().printStackTrace(new PrintWriter(trace));
                    suffix = System.lineSeparator()+trace;
                }
                String severity = record.getLevel() == Level.SEVERE ? "CRITICAL" : record.getLevel() == Level.WARNING ? "WARNING" : "DEBUG";
                return Instant.ofEpochMilli(record.getMillis())+" ["+severity+"] ["+record.getLoggerName()+"] "
                        +record.getMessage()+suffix+System.lineSeparator();
            }
        });
        writer = new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(512),
                job -> { Thread thread = new Thread(job,"KSUEditor debug log"); thread.setDaemon(true); return thread; },
                new ThreadPoolExecutor.DiscardPolicy());
    }

    public static boolean debugEnabled() { return current != null && current.threshold == Severity.DEBUG; }
    public static void debug(String source,String message) { if (debugEnabled()) current.record(Severity.DEBUG,source,message,null); }
    public static void warning(String source,String message,Throwable cause) {
        if (current != null) current.record(Severity.WARNING,source,message,cause);
    }
    public static void critical(String source,String message,Throwable cause) {
        if (current != null) current.record(Severity.CRITICAL,source,message,cause);
    }

    void record(Severity severity,String source,String message,Throwable error) {
        if (severity.ordinal() > threshold.ordinal()) return;
        try {
            Level level = severity == Severity.CRITICAL ? Level.SEVERE : severity == Severity.WARNING ? Level.WARNING : Level.FINE;
            LogRecord entry = new LogRecord(level,message);
            entry.setLoggerName(source);
            entry.setThrown(error);
            if (severity == Severity.DEBUG) writer.execute(() -> file.publish(entry));
            else file.publish(entry);
        } catch (RuntimeException unavailable) { /* Logging must not interrupt an edit. */ }
    }

    @Override public void close() {
        writer.shutdown();
        try { writer.awaitTermination(2,TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        finally { file.close(); }
    }
}

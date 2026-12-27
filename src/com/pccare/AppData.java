package com.pccare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Портативные данные приложения. Всё хранится только в папке программы:
 *   <папка программы>\data\backups  — резервные копии (hosts, реестр, файлы)
 *   <папка программы>\data\temp     — временные файлы JVM (удаляются при выходе)
 *   <папка программы>\data\history.log — журнал действий
 * Вне своей папки программа ничего не создаёт.
 */
public final class AppData {
    private static Path home;

    private AppData() {}

    /** Папка программы (рядом с jar или с папкой out). */
    public static synchronized Path home() {
        if (home != null) return home;
        String override = System.getenv("PCCARE_HOME");
        if (override != null && !override.isBlank()) {
            home = Path.of(override).toAbsolutePath().normalize();
            return home;
        }
        // exe из jpackage: данные лежат рядом с PC Care.exe
        String jp = System.getProperty("jpackage.app-path");
        if (jp != null && !jp.isBlank()) {
            try {
                Path exe = Path.of(jp).toAbsolutePath().normalize();
                if (exe.getParent() != null) {
                    home = exe.getParent();
                    return home;
                }
            } catch (Exception ignored) {}
        }
        try {
            Path code = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            Path base = Files.isDirectory(code) ? code : code.getParent();
            if (base != null && base.getFileName() != null && base.getFileName().toString().equalsIgnoreCase("classes")) base = base.getParent();
            if (base != null && base.getFileName() != null && base.getFileName().toString().equalsIgnoreCase("out")) base = base.getParent();
            // layout jpackage app-image: <папка>\app\pc-care.jar → данные в <папка>\data
            if (base != null && base.getFileName() != null && base.getFileName().toString().equalsIgnoreCase("app")) base = base.getParent();
            home = base != null ? base : Path.of("").toAbsolutePath();
        } catch (Exception e) {
            home = Path.of("").toAbsolutePath();
        }
        return home;
    }

    public static Path dataDir() {
        Path p = home().resolve("data");
        ensure(p);
        return p;
    }

    public static Path backupsDir() {
        Path p = dataDir().resolve("backups");
        ensure(p);
        return p;
    }

    public static Path tempDir() {
        Path p = dataDir().resolve("temp");
        ensure(p);
        return p;
    }

    public static Path historyFile() {
        return dataDir().resolve("history.log");
    }

    private static void ensure(Path p) {
        try { Files.createDirectories(p); } catch (IOException ignored) {}
    }

    /** Вызывается при старте: создаёт папки и переносит временную папку JVM внутрь data. */
    public static void init() {
        ensure(dataDir());
        ensure(backupsDir());
        ensure(tempDir());
        System.setProperty("java.io.tmpdir", tempDir().toString());
        AvBundle.startExtractionInBackground();
    }

    /** Запись действия в журнал. */
    public static void history(String action) {
        String line = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "  " + action;
        try {
            ensure(dataDir());
            Files.writeString(historyFile(), line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
    }

    /** Последние строки журнала (старые сверху). */
    public static List<String> readHistory(int maxLines) {
        try {
            if (!Files.exists(historyFile())) return new ArrayList<>();
            List<String> all = Files.readAllLines(historyFile(), StandardCharsets.UTF_8);
            int from = Math.max(0, all.size() - maxLines);
            return new ArrayList<>(all.subList(from, all.size()));
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Удаляет всё содержимое временной папки приложения (следы работы). Возвращает число удалённых объектов. */
    public static int cleanupTemp() {
        Path tmp = tempDir();
        if (!Files.isDirectory(tmp)) return 0;
        int n = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(tmp)) {
            for (Path p : ds) n += deleteTree(p);
        } catch (Exception ignored) {}
        return n;
    }

    private static int deleteTree(Path p) {
        int n = 0;
        try {
            if (Files.isDirectory(p)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
                    for (Path c : ds) n += deleteTree(c);
                }
            }
            Files.deleteIfExists(p);
            n++;
        } catch (Exception ignored) {}
        return n;
    }

    /** Папка программы сокращённо — для подсказок. */
    public static String dataDirDisplay() {
        return dataDir().toString();
    }

    public static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
}

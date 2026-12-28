package com.pccare;

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Фоновое наблюдение за «Загрузками» и рабочим столом: когда там появляется новый установщик
 * (.exe/.msi), PC Care показывает кликабельное уведомление {@link Toasts} — по нажатию
 * открывается мастер «Проверить установщик». Ничего не удаляет и не блокирует.
 */
public final class InstallerFolderWatch {
    private InstallerFolderWatch() {}

    private static final long POLL_MS = 4000L;
    private static volatile boolean started = false;

    /** Папки для наблюдения: «Загрузки», рабочий стол пользователя, OneDrive-рабочий стол и общий рабочий стол. */
    public static List<Path> watchDirs() {
        List<Path> dirs = new ArrayList<>();
        String home = System.getProperty("user.home", "");
        if (home != null && !home.isBlank()) {
            addIfDir(dirs, Path.of(home, "Downloads"));
            addIfDir(dirs, Path.of(home, "Desktop"));
            String od = System.getenv("OneDrive");
            if (od != null && !od.isBlank()) addIfDir(dirs, Path.of(od, "Desktop"));
        }
        String pub = System.getenv("PUBLIC");
        if (pub != null && !pub.isBlank()) addIfDir(dirs, Path.of(pub, "Desktop"));
        return dirs;
    }

    private static void addIfDir(List<Path> dirs, Path p) {
        if (p == null) return;
        try {
            if (Files.isDirectory(p)) {
                Path n = p.toAbsolutePath().normalize();
                for (Path d : dirs) if (d.equals(n)) return;
                dirs.add(n);
            }
        } catch (Exception ignored) {}
    }

    private static String key(Path p) {
        try { return p.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
        catch (Exception e) { return p.toString().toLowerCase(Locale.ROOT); }
    }

    /** Похож ли файл на установщик по расширению. */
    public static boolean isInstallerName(String name) {
        if (name == null) return false;
        String low = name.toLowerCase(Locale.ROOT);
        return low.endsWith(".exe") || low.endsWith(".msi");
    }

    /** Запоминает все уже существующие установщики, чтобы о них не было уведомлений при запуске. */
    public static void markExisting(List<Path> dirs, Set<String> seen) {
        if (dirs == null || seen == null) return;
        for (Path dir : dirs) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    try {
                        if (Files.isRegularFile(p) && isInstallerName(p.getFileName().toString())) seen.add(key(p));
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        }
    }

    /**
     * Один опрос папок. Возвращает новые установщики, которые уже «успокоились» (размер не меняется
     * между опросами — файл докачан). Первое появление файла только запоминается в pending.
     */
    public static List<File> findNewStable(List<Path> dirs, Set<String> seen, Map<String, Long> pending) {
        List<File> out = new ArrayList<>();
        if (dirs == null || seen == null || pending == null) return out;
        for (Path dir : dirs) {
            if (dir == null) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    try {
                        if (!Files.isRegularFile(p)) continue;
                        String name = p.getFileName() == null ? "" : p.getFileName().toString();
                        if (!isInstallerName(name)) continue;
                        String k = key(p);
                        if (seen.contains(k)) continue;
                        if (AllowedPrograms.isAllowed(p.toFile().toPath()) || BlockedPrograms.isBlocked(p.toFile().toPath())) {
                            seen.add(k);
                            pending.remove(k);
                            continue;
                        }
                        long size = Files.size(p);
                        if (size <= 0) continue;
                        Long prev = pending.get(k);
                        if (prev == null || prev != size) {
                            pending.put(k, size);
                            continue;
                        }
                        pending.remove(k);
                        seen.add(k);
                        out.add(p.toFile());
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        }
        if (!pending.isEmpty()) {
            try { pending.keySet().removeIf(k -> !Files.exists(Path.of(k))); } catch (Exception ignored) {}
        }
        return out;
    }

    /** Запуск фонового наблюдения (один раз за процесс). */
    public static void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(InstallerFolderWatch::loop, "pc-care-folder-watch");
        t.setDaemon(true);
        t.start();
    }

    private static void loop() {
        Set<String> seen = ConcurrentHashMap.newKeySet();
        Map<String, Long> pending = new ConcurrentHashMap<>();
        markExisting(watchDirs(), seen);
        while (true) {
            try {
                Thread.sleep(POLL_MS);
                List<Path> dirs = watchDirs();
                if (!GuardMonitor.enabled()) {
                    markExisting(dirs, seen);
                    pending.clear();
                    continue;
                }
                for (File f : findNewStable(dirs, seen, pending)) announce(f);
                seen.removeIf(k -> {
                    try { return !Files.exists(Path.of(k)); } catch (Exception e) { return false; }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void announce(File f) {
        String name = f.getName();
        long size = f.length();
        String text = name + " (" + Utils.bytes(size) + ") — нажмите, чтобы проверить перед запуском.";
        try { AppData.history("Новый установщик: " + f.getAbsolutePath()); } catch (Throwable ignored) {}
        Toasts.warn("Новый установщик", text, () -> TraySupport.checkInstaller(f));
    }
}

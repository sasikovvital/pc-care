package com.pccare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Постоянный чёрный список: программы, которые пользователь заблокировал из уведомления
 * об установщике. Авто-перехват и фоновый монитор больше не отслеживают и не показывают
 * уведомления по этим файлам. Хранится портативно в data\blocked-programs.txt.
 */
public final class BlockedPrograms {
    private BlockedPrograms() {}

    public static final class Entry {
        public final String path; // нормализованный абсолютный путь в нижнем регистре
        public final String name;

        public Entry(String path, String name) {
            this.path = path == null ? "" : path;
            this.name = name == null ? "" : name;
        }
    }

    public static Path blockFile() {
        return AppData.dataDir().resolve("blocked-programs.txt");
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\t", " ").replace("\r", " ").replace("\n", " ").trim();
    }

    private static String stripQuotes(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).trim();
        return s;
    }

    private static String normalize(String rawPath) {
        try {
            Path p = Path.of(stripQuotes(rawPath)).toAbsolutePath().normalize();
            return p.toString().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    public static synchronized List<Entry> load() {
        List<Entry> list = new ArrayList<>();
        Path f = blockFile();
        if (!Files.isRegularFile(f)) return list;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (!line.startsWith("B\t")) continue;
                String[] a = line.split("\t", -1);
                if (a.length >= 2 && !a[1].isBlank()) {
                    list.add(new Entry(a[1].trim(), a.length >= 3 ? a[2].trim() : ""));
                }
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static void save(List<Entry> list) throws IOException {
        Path f = blockFile();
        Files.createDirectories(f.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("# PC Care — программы, заблокированные пользователем (не отслеживаются и не показываются в уведомлениях)\n");
        for (Entry e : list) sb.append("B\t").append(clean(e.path)).append('\t').append(clean(e.name)).append('\n');
        Path tmp = f.resolveSibling("blocked-programs.tmp");
        Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Добавляет файл в чёрный список (повторная запись обновляет имя). */
    public static synchronized void block(String filePath, String name) {
        String norm = normalize(filePath);
        if (norm.isEmpty()) return;
        String cleanName = clean(name);
        if (cleanName.isEmpty()) {
            try {
                Path p = Path.of(stripQuotes(filePath));
                if (p.getFileName() != null) cleanName = p.getFileName().toString();
            } catch (Exception ignored) {}
        }
        List<Entry> list = load();
        boolean updated = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).path.equals(norm)) {
                list.set(i, new Entry(norm, cleanName));
                updated = true;
                break;
            }
        }
        if (!updated) list.add(new Entry(norm, cleanName));
        try { save(list); } catch (Exception ignored) {}
    }

    /** Убирает файл из чёрного списка (например, если пользователь потом добавил его в доверенные). */
    public static synchronized void unblock(String filePath) {
        String norm = normalize(filePath);
        if (norm.isEmpty()) return;
        List<Entry> list = load();
        if (list.removeIf(e -> e.path.equals(norm))) {
            try { save(list); } catch (Exception ignored) {}
        }
    }

    public static boolean isBlocked(Path exe) {
        if (exe == null) return false;
        String norm;
        try { norm = exe.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
        catch (Exception e) { return false; }
        for (Entry en : load()) if (en.path.equals(norm)) return true;
        return false;
    }

    public static boolean isBlocked(String filePath) {
        if (filePath == null || filePath.isBlank()) return false;
        try { return isBlocked(Path.of(stripQuotes(filePath))); } catch (Exception e) { return false; }
    }

    public static int count() {
        return load().size();
    }
}

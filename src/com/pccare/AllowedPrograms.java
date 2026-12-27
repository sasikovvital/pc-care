package com.pccare;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Постоянный белый список: программы, которым пользователь нажал
 * «Разрешить и больше не спрашивать». Авто-песочница и авто-перехват их больше не трогают.
 * Хранится в data\allowed-programs.txt портативно.
 */
public final class AllowedPrograms {
    private AllowedPrograms() {}

    public static final class Entry {
        public final String path; // нормализованный абсолютный путь в нижнем регистре
        public final String hash; // SHA-256 файла (если удалось посчитать)
        public final String name;

        public Entry(String path, String hash, String name) {
            this.path = path == null ? "" : path;
            this.hash = hash == null ? "" : hash;
            this.name = name == null ? "" : name;
        }
    }

    public static Path allowFile() {
        return AppData.dataDir().resolve("allowed-programs.txt");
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

    private static String sha256(Path file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static synchronized List<Entry> load() {
        List<Entry> list = new ArrayList<>();
        Path f = allowFile();
        if (!Files.isRegularFile(f)) return list;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (!line.startsWith("A\t")) continue;
                String[] a = line.split("\t", -1);
                if (a.length >= 4 && !a[1].isBlank()) {
                    list.add(new Entry(a[1].trim(), a[2].trim(), a[3].trim()));
                }
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static void save(List<Entry> list) throws IOException {
        Path f = allowFile();
        Files.createDirectories(f.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("# PC Care — программы, разрешённые пользователем (авто-перехват их не трогает)\n");
        for (Entry e : list) {
            sb.append("A\t").append(clean(e.path)).append('\t').append(clean(e.hash)).append('\t').append(clean(e.name)).append('\n');
        }
        Path tmp = f.resolveSibling("allowed-programs.tmp");
        Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Добавляет файл в белый список: по пути и, если файл существует, по SHA-256. */
    public static synchronized void allow(String filePath) {
        String norm = normalize(filePath);
        if (norm.isEmpty()) return;
        Path p;
        try { p = Path.of(stripQuotes(filePath)); } catch (Exception e) { return; }
        String hash = Files.isRegularFile(p) ? sha256(p) : "";
        String name = p.getFileName() == null ? "" : p.getFileName().toString();
        List<Entry> list = load();
        boolean updated = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).path.equals(norm)) {
                String oldHash = list.get(i).hash;
                list.set(i, new Entry(norm, hash.isBlank() ? oldHash : hash, name));
                updated = true;
                break;
            }
        }
        if (!updated) list.add(new Entry(norm, hash, name));
        try { save(list); } catch (Exception ignored) {}
    }

    /** Проверяет, разрешена ли программа: встроенный список, точный путь или SHA-256 (переименованная копия). */
    public static boolean isAllowed(Path exe) {
        if (exe == null) return false;
        if (SafeProcesses.isTrusted(exe)) return true;
        String norm;
        try { norm = exe.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
        catch (Exception e) { return false; }
        List<Entry> list = load();
        if (list.isEmpty()) return false;
        for (Entry en : list) {
            if (en.path.equals(norm)) return true;
        }
        String hash = null;
        for (Entry en : list) {
            if (en.hash.isBlank()) continue;
            if (hash == null) {
                if (!Files.isRegularFile(exe)) return false;
                hash = sha256(exe);
            }
            if (!hash.isEmpty() && en.hash.equalsIgnoreCase(hash)) return true;
        }
        return false;
    }

    public static boolean isAllowed(String filePath) {
        if (filePath == null || filePath.isBlank()) return false;
        try { return isAllowed(Path.of(stripQuotes(filePath))); } catch (Exception e) { return false; }
    }

    public static int count() {
        return load().size();
    }
}

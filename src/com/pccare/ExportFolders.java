package com.pccare;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Общие папки сохранения PC Care (data\exports) и активная папка из дерева. */
public final class ExportFolders {
    private ExportFolders() {}
    private static Path active;

    public static Path root() {
        Path r = AppData.dataDir().resolve("exports");
        try {
            Files.createDirectories(r);
            for (String s : List.of("Куки", "История", "Медиа")) Files.createDirectories(r.resolve(s));
        } catch (Exception ignored) {}
        return r;
    }

    public static synchronized Path active() {
        Path r = root().toAbsolutePath().normalize();
        if (active == null || !Files.isDirectory(active) || !active.toAbsolutePath().normalize().startsWith(r)) {
            active = r;
        }
        return active;
    }

    public static synchronized void setActive(Path p) {
        if (p == null) return;
        try {
            Path r = root().toAbsolutePath().normalize();
            Path n = p.toAbsolutePath().normalize();
            if (Files.isDirectory(n) && n.startsWith(r)) active = n;
        } catch (Exception ignored) {}
    }

    public static Path unique(Path dir, String name) {
        try { Files.createDirectories(dir); } catch (Exception ignored) {}
        String base = name, ext = "";
        int d = name.lastIndexOf('.');
        if (d > 0) { base = name.substring(0, d); ext = name.substring(d); }
        Path p = dir.resolve(name);
        int n = 2;
        while (Files.exists(p)) p = dir.resolve(base + " (" + (n++) + ")" + ext);
        return p;
    }
}

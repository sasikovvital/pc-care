package com.pccare;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Встроенный комплект av (ClamAV + Sandboxie) в готовом дистрибутиве хранится в сжатом контейнере av.pak (7z),
 * чтобы папка программы занимала меньше места. При старте (в фоне) или при первом использовании PC Care
 * распаковывает архив в папку av рядом с программой и удаляет av.pak; дальше всё работает как обычно.
 * При запуске из исходников папка av уже распакована — контейнер не нужен.
 */
public final class AvBundle {
    private static boolean extractionAttempted = false;
    private static Thread bg;

    private AvBundle() {}

    public static Path avDir() { return AppData.home().resolve("av"); }
    public static Path packFile() { return AppData.home().resolve("av.pak"); }

    private static Path sevenZip() {
        Path[] cs = {
            AppData.home().resolve("app").resolve("7zr.exe"),
            AppData.home().resolve("7zr.exe")
        };
        for (Path p : cs) {
            try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) {}
        }
        return null;
    }

    private static boolean extracted() {
        Path av = avDir();
        return Files.isRegularFile(av.resolve("clamav").resolve("clamscan.exe"))
                && Files.isRegularFile(av.resolve("sandboxie").resolve("Start.exe"));
    }

    /** Запускает фоновую распаковку при старте, чтобы к первому использованию комплект уже был готов. */
    public static synchronized void startExtractionInBackground() {
        if (extracted() || extractionAttempted || bg != null) return;
        if (!Files.isRegularFile(packFile())) return;
        bg = new Thread(() -> ensureExtracted(), "pccare-av-extract");
        bg.setDaemon(true);
        bg.start();
    }

    /** Гарантирует, что встроенный комплект распакован (если он лежит в av.pak). */
    public static synchronized boolean ensureExtracted() {
        if (extracted()) return true;
        if (extractionAttempted) return extracted();
        extractionAttempted = true;
        Path pack = packFile();
        if (!Files.isRegularFile(pack)) return false;
        Path z = sevenZip();
        if (z == null) return false;
        Path av = avDir();
        try {
            Files.createDirectories(av);
            Utils.Proc r = Utils.run(List.of(z.toString(), "x", pack.toString(), "-o" + av.toString(), "-y"), 300);
            if (r.ok() && extracted()) {
                try { Files.deleteIfExists(pack); } catch (Exception ignored) {}
                AppData.history("Встроенный комплект av распакован из контейнера av.pak");
                return true;
            }
        } catch (Exception ignored) {}
        return extracted();
    }
}

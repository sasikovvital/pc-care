package com.pccare;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Удаляет в реальном %TEMP% временные папки, которые создал перехваченный установщик
 * (например, распаковщики Inno Setup / NSIS / 7-Zip: is-*.tmp, ~nsu*.tmp, 7zS*.tmp, nsp*.tmp и другие).
 * Работает для любых программ: удаляются только каталоги, созданные в окне времени перехвата,
 * за исключением служебных папок самой PC Care и JVM.
 */
public final class InstallerTemp {
    private InstallerTemp() {}

    private static boolean protectedName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.isEmpty()) return true;
        return n.startsWith("gigatool") || n.startsWith("pccare") || n.startsWith("sandbox-check")
                || n.startsWith("hsperfdata") || n.equals("temp") || n.equals("tmp")
                || n.startsWith("java") || n.startsWith("jna") || n.startsWith("jetty")
                || n.startsWith("multitool") || n.startsWith("cua") || n.startsWith("pip-") || n.startsWith("nuitka");
    }

    private static long createdMillis(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            long t = a.creationTime().toMillis();
            return t > 0 ? t : a.lastModifiedTime().toMillis();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * Удаляет папки в %TEMP%, созданные в интервале [fromMillis, toMillis].
     * Возвращает имена удалённых папок.
     */
    public static List<String> cleanup(long fromMillis, long toMillis) {
        List<String> removed = new ArrayList<>();
        long from = fromMillis - 5000L;   // установщик мог создать папки чуть раньше перехвата
        long to = toMillis + 2000L;
        Set<Path> roots = new LinkedHashSet<>();
        for (String env : new String[]{"TEMP", "TMP"}) {
            String v = Windows.env(env, "");
            if (!v.isBlank()) { try { roots.add(Path.of(v).toAbsolutePath().normalize()); } catch (Exception ignored) {} }
        }
        String local = Windows.env("LOCALAPPDATA", "");
        if (!local.isBlank()) { try { roots.add(Path.of(local, "Temp").toAbsolutePath().normalize()); } catch (Exception ignored) {} }
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path p : ds) {
                    String name = p.getFileName() == null ? "" : p.getFileName().toString();
                    if (protectedName(name)) continue;
                    if (!Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) continue;
                    long c = createdMillis(p);
                    if (c < from || c > to) continue;
                    WinSoftware.deleteTree(p);
                    if (Files.exists(p)) {
                        try { UnlockDelete.deleteTree(p, null, null); } catch (Exception ignored) {}
                    }
                    if (!Files.exists(p)) removed.add(name);
                }
            } catch (Exception ignored) {}
        }
        return removed;
    }
}

import com.pccare.AllowedPrograms;
import com.pccare.BlockedPrograms;
import com.pccare.InstallerFolderWatch;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public class InstallerFolderWatchTest {
    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) throw new AssertionError(label);
    }

    static void deleteTree(Path root) {
        try (Stream<Path> s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(System.getenv("TEMP"), "pccare-foldwatch-test-" + System.nanoTime());
        Files.createDirectories(dir);
        List<Path> dirs = List.of(dir);
        Set<String> seen = new HashSet<>();
        Map<String, Long> pending = new HashMap<>();

        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "empty_dir_nothing");
        check(InstallerFolderWatch.isInstallerName("Setup.EXE"), "exe_is_installer");
        check(InstallerFolderWatch.isInstallerName("app.msi"), "msi_is_installer");
        check(!InstallerFolderWatch.isInstallerName("note.txt"), "txt_not_installer");

        // новый установщик: первый опрос — только запоминание, второй — карточка
        Path exe = dir.resolve("setup.exe");
        Files.writeString(exe, "installer payload");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "first_poll_waits");
        List<File> got = InstallerFolderWatch.findNewStable(dirs, seen, pending);
        check(got.size() == 1 && got.get(0).getName().equals("setup.exe"), "second_poll_reports");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "no_repeat_after_report");

        // не установщик — игнорируется
        Files.writeString(dir.resolve("readme.txt"), "text");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "txt_ignored");

        // файл докачивается: размер меняется — не спешим
        Path msi = dir.resolve("app.msi");
        Files.writeString(msi, "part1");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "msi_first_waits");
        Files.writeString(msi, "more-bytes", StandardOpenOption.APPEND);
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "msi_growing_waits");
        List<File> got2 = InstallerFolderWatch.findNewStable(dirs, seen, pending);
        check(got2.size() == 1 && got2.get(0).getName().equals("app.msi"), "msi_stable_reports");

        // пустой файл игнорируется
        Files.writeString(dir.resolve("zero.exe"), "");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "zero_size_ignored");
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "zero_size_ignored2");

        // белый список — не беспокоит
        Path allowed = dir.resolve("trusted.exe");
        Files.writeString(allowed, "allowed payload");
        AllowedPrograms.allow(allowed.toString());
        InstallerFolderWatch.findNewStable(dirs, seen, pending);
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "allowed_ignored");

        // чёрный список — тоже молчит
        Path blocked = dir.resolve("blocked.exe");
        Files.writeString(blocked, "blocked payload");
        BlockedPrograms.block(blocked.toString(), "blocked.exe");
        InstallerFolderWatch.findNewStable(dirs, seen, pending);
        check(InstallerFolderWatch.findNewStable(dirs, seen, pending).isEmpty(), "blocked_ignored");

        // markExisting запоминает существующие файлы — старые не всплывают
        Set<String> seen2 = new HashSet<>();
        InstallerFolderWatch.markExisting(dirs, seen2);
        Map<String, Long> pending2 = new HashMap<>();
        check(InstallerFolderWatch.findNewStable(dirs, seen2, pending2).isEmpty(), "existing_not_reported");
        check(InstallerFolderWatch.findNewStable(dirs, seen2, pending2).isEmpty(), "existing_not_reported2");

        deleteTree(dir);
        System.out.println("INSTALLER_FOLDER_WATCH_TEST=OK");
    }
}

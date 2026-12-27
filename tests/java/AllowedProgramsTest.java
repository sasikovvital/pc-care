import com.pccare.AllowedPrograms;
import com.pccare.InstallWatcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class AllowedProgramsTest {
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

    static boolean intercepted(Path exe) throws Exception {
        Process p = new ProcessBuilder(exe.toString(), "-n", "10", "127.0.0.1")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            Thread.sleep(700);
            return InstallWatcher.isInstallerProcess(p.toHandle());
        } finally {
            p.destroyForcibly();
            p.waitFor(3, TimeUnit.SECONDS);
        }
    }

    public static void main(String[] args) throws Exception {
        Path base = Path.of(System.getenv("TEMP"), "pccare-allowed-test-" + System.nanoTime());
        Files.createDirectories(base);
        Files.deleteIfExists(AllowedPrograms.allowFile());
        check(AllowedPrograms.count() == 0, "allowlist_empty_at_start");

        Path f1 = base.resolve("allowed-file.exe");
        Path f2 = base.resolve("renamed-copy.exe");
        Path other = base.resolve("other.exe");
        Files.writeString(f1, "PC Care allow test payload " + System.nanoTime());
        Files.copy(f1, f2, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(other, "different content " + System.nanoTime());
        check(!AllowedPrograms.isAllowed(f1), "not_allowed_before");

        AllowedPrograms.allow(f1.toString());
        check(Files.isRegularFile(AllowedPrograms.allowFile()), "allow_file_saved");
        check(AllowedPrograms.count() == 1, "allow_count_1");
        check(AllowedPrograms.isAllowed(f1), "allowed_by_path");
        check(AllowedPrograms.isAllowed(f2), "allowed_renamed_copy_by_sha256");
        check(!AllowedPrograms.isAllowed(other), "other_file_not_allowed");

        Path launchExe = base.resolve("AllowedLaunchTest.exe");
        Files.copy(Path.of("C:\\Windows\\System32\\PING.EXE"), launchExe, StandardCopyOption.REPLACE_EXISTING);
        check(intercepted(launchExe), "temp_exe_intercepted_before_allow");
        AllowedPrograms.allow(launchExe.toString());
        check(!intercepted(launchExe), "allowed_exe_not_intercepted_after_allow");
        check(AllowedPrograms.count() == 2, "allow_count_2");

        deleteTree(base);
        System.out.println("ALLOWED_PROGRAMS_TEST=OK");
    }
}

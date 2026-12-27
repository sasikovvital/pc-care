import com.pccare.InstallWatcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

public class MultiToolExcludeTest {
    static boolean isIntercepted(Path exe) throws Exception {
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
        Path base = Path.of(System.getenv("TEMP"), "pccare-multitool-exclude-" + System.nanoTime());
        Files.createDirectories(base.resolve("Programs").resolve("MultiTool"));
        Path mt = base.resolve("Programs").resolve("MultiTool").resolve("MultiTool.exe");
        Files.copy(Path.of("C:\\Windows\\System32\\PING.EXE"), mt, StandardCopyOption.REPLACE_EXISTING);
        boolean mtIntercepted = isIntercepted(mt);
        System.out.println("MultiToolIntercepted=" + mtIntercepted + " expected=false");
        if (mtIntercepted) throw new AssertionError("MultiTool intercepted");
        try { Files.deleteIfExists(mt); Files.deleteIfExists(mt.getParent()); Files.deleteIfExists(base.resolve("Programs")); Files.deleteIfExists(base); } catch (Exception ignored) {}
        System.out.println("MULTITOOL_EXCLUDE_TEST=OK");
    }
}

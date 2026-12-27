import com.pccare.InstallWatcher;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;

public class GenericWatchTestRun {
    static boolean check(Path exe, String label, boolean expected) throws Exception {
        Process p = new ProcessBuilder(exe.toString(), "-n", "15", "127.0.0.1")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        Thread.sleep(700);
        boolean r = InstallWatcher.isInstallerProcess(p.toHandle());
        System.out.println(label + "=" + r + " expected=" + expected);
        p.destroyForcibly();
        p.waitFor(3, TimeUnit.SECONDS);
        return r == expected;
    }
    public static void main(String[] args) throws Exception {
        Path base = Path.of(System.getenv("TEMP"), "generic-watch-test2");
        Files.createDirectories(base);
        Path tempExe = base.resolve("randomapp.exe");
        Files.copy(Path.of("C:\\Windows\\System32\\PING.EXE"), tempExe, StandardCopyOption.REPLACE_EXISTING);
        boolean ok1 = check(tempExe, "temp_randomapp", true);

        Path pcExe = base.resolve("PC Care.exe");
        Files.copy(Path.of("C:\\Windows\\System32\\PING.EXE"), pcExe, StandardCopyOption.REPLACE_EXISTING);
        boolean okPc = check(pcExe, "temp_pc_care_name", false);

        Path appDir = Path.of(System.getenv("LOCALAPPDATA"), "Programs", "PCCareGenericTest2");
        Files.createDirectories(appDir);
        Path appExe = appDir.resolve("programki.exe");
        Files.copy(Path.of("C:\\Windows\\System32\\PING.EXE"), appExe, StandardCopyOption.REPLACE_EXISTING);
        boolean ok2 = check(appExe, "appdata_programki", true);

        Process benign = new ProcessBuilder("C:\\Windows\\System32\\PING.EXE", "-n", "15", "127.0.0.1")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        Thread.sleep(700);
        boolean r3 = InstallWatcher.isInstallerProcess(benign.toHandle());
        System.out.println("system_ping=" + r3 + " expected=false");
        benign.destroyForcibly(); benign.waitFor(3, TimeUnit.SECONDS);
        boolean ok3 = r3 == false;

        try { Files.deleteIfExists(tempExe); Files.deleteIfExists(pcExe); Files.deleteIfExists(base); } catch (Exception ignored) {}
        try { Files.deleteIfExists(appExe); Files.deleteIfExists(appDir); } catch (Exception ignored) {}
        System.out.println("GENERIC_WATCH_RESULT=" + (ok1 && ok2 && ok3 && okPc ? "OK" : "FAIL"));
    }
}

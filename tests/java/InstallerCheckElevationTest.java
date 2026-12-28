import com.pccare.InstallerCheckDialog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

public class InstallerCheckElevationTest {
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
        Path dir = Path.of(System.getenv("TEMP"), "pccare-elevation-test-" + System.nanoTime());
        Files.createDirectories(dir);

        Path admin = dir.resolve("setup-admin.exe");
        Files.writeString(admin, "xx<requestedExecutionLevel level=\"requireAdministrator\" uiAccess=\"false\"/>yy");
        check("admin".equals(InstallerCheckDialog.detectElevation(admin.toString(), admin.getFileName().toString())), "requireAdministrator_admin");

        Path highest = dir.resolve("setup-highest.exe");
        Files.writeString(highest, "prefix requestedExecutionLevel level=\"highestAvailable\" suffix");
        check("highest".equals(InstallerCheckDialog.detectElevation(highest.toString(), highest.getFileName().toString())), "highestAvailable_highest");

        Path invoker = dir.resolve("setup-invoker.exe");
        Files.writeString(invoker, "manifest requestedExecutionLevel level=\"asInvoker\" tail");
        check("invoker".equals(InstallerCheckDialog.detectElevation(invoker.toString(), invoker.getFileName().toString())), "asInvoker_invoker");

        Path plain = dir.resolve("setup-plain.exe");
        Files.writeString(plain, "no manifest here");
        check("unknown".equals(InstallerCheckDialog.detectElevation(plain.toString(), plain.getFileName().toString())), "no_manifest_unknown");

        Path msi = dir.resolve("app.msi");
        Files.writeString(msi, "whatever");
        check("msi".equals(InstallerCheckDialog.detectElevation(msi.toString(), msi.getFileName().toString())), "msi_package");

        check("silent".equals(InstallerCheckDialog.silentWord("app-silent-setup.exe")), "silent_word");
        check("quiet".equals(InstallerCheckDialog.silentWord("QuietInstall.exe")), "quiet_word");
        check("unattended".equals(InstallerCheckDialog.silentWord("unattended_x64.exe")), "unattended_word");
        check("тих".equals(InstallerCheckDialog.silentWord("тихая-установка.exe")), "russian_tih");
        check(InstallerCheckDialog.silentWord("normal-app.exe") == null, "no_silent_word");

        // реальный системный файл: notepad.exe — asInvoker
        Path notepad = Path.of("C:\\Windows\\System32\\notepad.exe");
        if (Files.isRegularFile(notepad)) {
            check("invoker".equals(InstallerCheckDialog.detectElevation(notepad.toString(), "notepad.exe")), "notepad_asInvoker");
        } else {
            System.out.println("notepad_missing=skip");
        }

        deleteTree(dir);
        System.out.println("INSTALLER_CHECK_ELEVATION_TEST=OK");
    }
}

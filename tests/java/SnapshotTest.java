import com.pccare.InstallTracker;

import java.nio.file.Files;
import java.nio.file.Path;

public class SnapshotTest {
    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getenv("PCCARE_HOME"));
        Files.deleteIfExists(InstallTracker.snapshotFile());
        check(!InstallTracker.hasSnapshot(), "no_snapshot_at_start");

        InstallTracker.Snapshot before = new InstallTracker.Snapshot();
        before.created = "27.12.2026 10:00";
        before.dirs.add("C:\\Test\\OldDir");
        before.topFiles.add("C:\\Test\\old.txt");
        before.shortcuts.add("C:\\Test\\Old.lnk");
        before.softwareKeys.add("HKLM\\Software\\OldVendor");
        before.uninstallKeys.add("HKLM\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\OldApp");
        before.uninstallNames.put("HKLM\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\OldApp", "Old App");
        before.runValues.add("HKCU|Software\\Microsoft\\Windows\\CurrentVersion\\Run|OldRun");
        before.runCommands.put("HKCU|Software\\Microsoft\\Windows\\CurrentVersion\\Run|OldRun", "old.exe");
        before.services.add("OldSvc");
        before.tasks.add("\\OldTask");

        Path saved = InstallTracker.saveSnapshot(before);
        check(Files.isRegularFile(saved), "snapshot_file_saved");
        check(InstallTracker.hasSnapshot(), "snapshot_detected");
        String info = InstallTracker.snapshotInfo();
        check(info.contains("27.12.2026 10:00"), "snapshot_info_date");

        InstallTracker.Snapshot loaded = InstallTracker.loadSnapshot();
        check(loaded.dirs.equals(before.dirs), "dirs_roundtrip");
        check(loaded.topFiles.equals(before.topFiles), "files_roundtrip");
        check(loaded.shortcuts.equals(before.shortcuts), "shortcuts_roundtrip");
        check(loaded.softwareKeys.equals(before.softwareKeys), "softwareKeys_roundtrip");
        check(loaded.uninstallKeys.equals(before.uninstallKeys), "uninstallKeys_roundtrip");
        check("Old App".equals(loaded.uninstallNames.get("HKLM\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\OldApp")), "uninstallNames_roundtrip");
        check(loaded.runValues.equals(before.runValues), "runValues_roundtrip");
        check("old.exe".equals(loaded.runCommands.get("HKCU|Software\\Microsoft\\Windows\\CurrentVersion\\Run|OldRun")), "runCommands_roundtrip");
        check(loaded.services.equals(before.services), "services_roundtrip");
        check(loaded.tasks.equals(before.tasks), "tasks_roundtrip");

        InstallTracker.Record empty = InstallTracker.diff(loaded, loaded, "", "Изменения после снимка ПК");
        check(InstallTracker.isEmpty(empty), "empty_diff");

        InstallTracker.Snapshot after = new InstallTracker.Snapshot();
        after.dirs.addAll(loaded.dirs);
        after.topFiles.addAll(loaded.topFiles);
        after.shortcuts.addAll(loaded.shortcuts);
        after.softwareKeys.addAll(loaded.softwareKeys);
        after.uninstallKeys.addAll(loaded.uninstallKeys);
        after.uninstallNames.putAll(loaded.uninstallNames);
        after.runValues.addAll(loaded.runValues);
        after.runCommands.putAll(loaded.runCommands);
        after.services.addAll(loaded.services);
        after.tasks.addAll(loaded.tasks);
        after.dirs.add("C:\\Test\\NewAppDir");
        after.topFiles.add("C:\\Test\\new-installer.exe");
        after.shortcuts.add("C:\\Users\\Public\\Desktop\\NewApp.lnk");
        after.softwareKeys.add("HKLM\\Software\\NewVendor");
        String newUninstall = "HKLM\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\NewApp";
        after.uninstallKeys.add(newUninstall);
        after.uninstallNames.put(newUninstall, "New App");
        after.runValues.add("HKLM|Software\\Microsoft\\Windows\\CurrentVersion\\Run|NewRun");
        after.runCommands.put("HKLM|Software\\Microsoft\\Windows\\CurrentVersion\\Run|NewRun", "new.exe");
        after.services.add("NewSvc");
        after.tasks.add("\\NewTask");

        InstallTracker.Record rec = InstallTracker.diff(loaded, after, "", "Изменения после снимка ПК");
        check(!InstallTracker.isEmpty(rec), "diff_not_empty");
        check(rec.dirs.equals(java.util.List.of("C:\\Test\\NewAppDir")), "diff_dirs");
        check(rec.files.equals(java.util.List.of("C:\\Test\\new-installer.exe")), "diff_files");
        check(rec.shortcuts.equals(java.util.List.of("C:\\Users\\Public\\Desktop\\NewApp.lnk")), "diff_shortcuts");
        check(rec.regKeys.equals(java.util.List.of("HKLM\\Software\\NewVendor")), "diff_regKeys");
        check(rec.uninstallKeys.equals(java.util.List.of(newUninstall)), "diff_uninstallKeys");
        check(rec.runValues.equals(java.util.List.of("HKLM|Software\\Microsoft\\Windows\\CurrentVersion\\Run|NewRun")), "diff_runValues");
        check(rec.services.equals(java.util.List.of("NewSvc")), "diff_services");
        check(rec.tasks.equals(java.util.List.of("\\NewTask")), "diff_tasks");
        check("New App".equals(rec.programName), "diff_program_name");

        InstallTracker.Snapshot real = InstallTracker.capture();
        check(!real.created.isEmpty(), "capture_created");
        check(!real.dirs.isEmpty() && !real.topFiles.isEmpty() && !real.services.isEmpty(), "capture_nonempty");
        InstallTracker.saveSnapshot(real);
        InstallTracker.Snapshot real2 = InstallTracker.loadSnapshot();
        check(real2.dirs.size() == real.dirs.size() && real2.topFiles.size() == real.topFiles.size()
                && real2.uninstallKeys.size() == real.uninstallKeys.size()
                && real2.services.size() == real.services.size()
                && real2.tasks.size() == real.tasks.size(), "real_capture_roundtrip");
        System.out.println("SNAPSHOT_INFO=" + InstallTracker.snapshotInfo());
        System.out.println("SNAPSHOT_TEST=OK");
    }
}

package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Python: поиск версий, пакеты pip, удаление версии, управление PATH пользователя. */
public final class WinPython {
    private WinPython() {}

    public static final class PyInstall {
        public final String exe, dir, version, bits, sitePackages, uninstallRegPath;
        public final boolean inPath;

        public PyInstall(String exe, String dir, String version, String bits, String sitePackages,
                         boolean inPath, String uninstallRegPath) {
            this.exe = exe;
            this.dir = dir;
            this.version = version;
            this.bits = bits;
            this.sitePackages = sitePackages;
            this.inPath = inPath;
            this.uninstallRegPath = uninstallRegPath;
        }
    }

    public static final class PyPackage {
        public final String name, version;

        public PyPackage(String name, String version) {
            this.name = name;
            this.version = version;
        }
    }

    // ---------------------------------------------------------------- PATH

    public static String userPath() {
        Utils.Proc r = Utils.ps("try { Write-Output ([string][Environment]::GetEnvironmentVariable('Path','User')) } catch { Write-Output '' }", 30);
        return r.out().trim();
    }

    public static String machinePath() {
        Utils.Proc r = Utils.ps("try { Write-Output ([string][Environment]::GetEnvironmentVariable('Path','Machine')) } catch { Write-Output '' }", 30);
        return r.out().trim();
    }

    public static List<String> splitPath(String value) {
        List<String> res = new ArrayList<>();
        if (value == null) return res;
        for (String e : value.split(";")) {
            String t = e.trim();
            if (!t.isEmpty()) res.add(t);
        }
        return res;
    }

    public static String joinPath(List<String> entries) {
        return String.join(";", entries);
    }

    public static String normDir(String s) {
        if (s == null) return "";
        String r = s.trim().replace("\"", "");
        while (r.endsWith("\\")) r = r.substring(0, r.length() - 1);
        return r.toLowerCase(Locale.ROOT).replace('/', '\\');
    }

    public static boolean pathContains(String pathValue, String dir) {
        String want = normDir(dir);
        if (want.isEmpty()) return true;
        for (String e : splitPath(pathValue)) if (normDir(e).equals(want)) return true;
        return false;
    }

    /** Записывает PATH пользователя (HKCU\Environment, тип ExpandString) и рассылает уведомление об изменении. */
    public static boolean setUserPath(String value) {
        String script = """
                try {
                  $k = [Microsoft.Win32.Registry]::CurrentUser.OpenSubKey('Environment', $true)
                  $k.SetValue('Path', %s, [Microsoft.Win32.RegistryValueKind]::ExpandString)
                  $k.Close()
                  try {
                    $sig = '[DllImport("user32.dll", SetLastError=true, CharSet=CharSet.Auto)] public static extern IntPtr SendMessageTimeout(IntPtr hWnd, uint Msg, UIntPtr wParam, string lParam, uint fuFlags, uint uTimeout, out UIntPtr lpdwResult);'
                    Add-Type -MemberDefinition $sig -Name 'PcCareEnv' -Namespace 'PcCare' -ErrorAction SilentlyContinue | Out-Null
                    $res = [UIntPtr]::Zero
                    [PcCare.PcCareEnv]::SendMessageTimeout([IntPtr]0xffff, 0x1A, [UIntPtr]::Zero, 'Environment', 2, 5000, [ref]$res) | Out-Null
                  } catch {}
                  Write-Output 'OK'
                } catch { Write-Output ('ERR: ' + $_.Exception.Message) }
                """.formatted(Utils.psq(value));
        Utils.Proc r = Utils.ps(script, 40);
        return r.out().trim().startsWith("OK");
    }

    /** Меняет PATH пользователя с резервной копией в data\backups. null = успех. */
    public static String applyUserPath(List<String> entries, String reason) {
        String cur = userPath();
        Path sess = Utils.newBackupSession("PATH");
        try { Files.writeString(sess.resolve("user-path-backup.txt"), cur, StandardCharsets.UTF_8); } catch (Exception ignored) {}
        boolean ok = setUserPath(joinPath(entries));
        if (ok) {
            Utils.appendLog(sess, "PATH пользователя изменён: " + reason);
            AppData.history("PATH: " + reason);
            return null;
        }
        return "не удалось изменить PATH пользователя";
    }

    /** Добавляет папки в PATH пользователя. Возвращает число добавленных записей, 0 — уже были, -1 — ошибка. */
    public static int addDirsToPath(List<String> dirs, String reason) {
        String cur = userPath();
        List<String> entries = splitPath(cur);
        Set<String> have = new HashSet<>();
        for (String e : entries) have.add(normDir(e));
        List<String> added = new ArrayList<>();
        for (String d : dirs) {
            if (d == null || d.isBlank()) continue;
            if (have.add(normDir(d))) {
                entries.add(d);
                added.add(d);
            }
        }
        if (added.isEmpty()) return 0;
        String err = applyUserPath(entries, reason + ": добавлено " + String.join("; ", added));
        return err == null ? added.size() : -1;
    }

    /** Удаляет указанные папки из PATH пользователя. Возвращает число удалённых записей, -1 — ошибка. */
    public static int removeDirsFromPath(List<String> dirs, String reason) {
        String cur = userPath();
        List<String> entries = splitPath(cur);
        Set<String> wanted = new HashSet<>();
        for (String d : dirs) wanted.add(normDir(d));
        List<String> kept = new ArrayList<>();
        int removed = 0;
        for (String e : entries) {
            if (wanted.contains(normDir(e))) removed++;
            else kept.add(e);
        }
        if (removed == 0) return 0;
        String err = applyUserPath(kept, reason + ": удалено записей " + removed);
        return err == null ? removed : -1;
    }

    // ---------------------------------------------------------------- Python

    private static final String PS_PYCORE = """
            $roots = @('HKCU:\\Software\\Python\\PythonCore','HKLM:\\Software\\Python\\PythonCore','HKLM:\\Software\\WOW6432Node\\Python\\PythonCore')
            foreach ($r in $roots) {
              try {
                if (Test-Path $r) {
                  Get-ChildItem -Path $r -ErrorAction SilentlyContinue | ForEach-Object {
                    $ip = Join-Path $_.PSPath 'InstallPath'
                    if (Test-Path $ip) {
                      try {
                        $v = [string](Get-Item -Path $ip).GetValue('')
                        if ($v) {
                          $v = $v -replace "`t", " "
                          Write-Output ("Y`t" + $_.PSChildName + "`t" + $v)
                        }
                      } catch {}
                    }
                  }
                }
              } catch {}
            }
            """;

    private static String findUninstallReg(List<WinSoftware.Program> progs, String ver, String dir) {
        String dl = normDir(dir);
        for (WinSoftware.Program p : progs) {
            if (p.installLocation != null && !p.installLocation.isBlank() && normDir(p.installLocation).equals(dl)) {
                return p.regPath;
            }
        }
        String[] parts = ver.split("\\.");
        String mm = parts.length >= 2 ? parts[0] + "." + parts[1] : ver;
        for (WinSoftware.Program p : progs) {
            String n = p.name.toLowerCase(Locale.ROOT);
            if (n.contains("python") && n.contains(mm)) return p.regPath;
        }
        return null;
    }

    /** Находит все установленные версии Python на компьютере. */
    public static List<PyInstall> detect() {
        Set<String> exes = new LinkedHashSet<>();
        List<Path> bases = new ArrayList<>();
        String local = Windows.env("LOCALAPPDATA", "");
        if (!local.isEmpty()) bases.add(Path.of(local, "Programs", "Python"));
        bases.add(Path.of("C:\\Program Files", "Python"));
        bases.add(Path.of("C:\\Program Files (x86)", "Python"));
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Path.of("C:\\"), "Python3*")) {
            for (Path p : ds) if (Files.isDirectory(p)) bases.add(p);
        } catch (Exception ignored) {}
        for (Path base : bases) {
            if (!Files.isDirectory(base)) continue;
            Path direct = base.resolve("python.exe");
            if (Files.isRegularFile(direct)) {
                exes.add(direct.toString());
                continue;
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(base)) {
                for (Path p : ds) {
                    if (Files.isDirectory(p) && Files.isRegularFile(p.resolve("python.exe"))) {
                        exes.add(p.resolve("python.exe").toString());
                    }
                }
            } catch (Exception ignored) {}
        }
        Utils.Proc core = Utils.ps(PS_PYCORE, 40);
        for (String line : Utils.lines(core.out())) {
            if (!line.startsWith("Y\t")) continue;
            String[] f = Utils.tabs(line, 3);
            String val = f[2].trim();
            if (val.isEmpty()) continue;
            try {
                Path p = Path.of(val);
                Path exe = val.toLowerCase(Locale.ROOT).endsWith("python.exe") ? p : p.resolve("python.exe");
                if (Files.isRegularFile(exe)) exes.add(exe.toString());
            } catch (Exception ignored) {}
        }
        List<WinSoftware.Program> progs = WinSoftware.listPrograms();
        for (WinSoftware.Program p : progs) {
            if (!p.name.toLowerCase(Locale.ROOT).contains("python")) continue;
            if (p.installLocation == null || p.installLocation.isBlank()) continue;
            try {
                Path exe = Path.of(p.installLocation.trim()).resolve("python.exe");
                if (Files.isRegularFile(exe)) exes.add(exe.toString());
            } catch (Exception ignored) {}
        }

        String allPath = userPath() + ";" + machinePath();
        List<PyInstall> res = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String exeStr : exes) {
            Path exe = Path.of(exeStr);
            if (!Files.isRegularFile(exe)) continue;
            String dir = exe.getParent().toString();
            if (!seen.add(normDir(dir))) continue;
            Utils.Proc v = Utils.run(List.of(exeStr, "-X", "utf8", "-c",
                    "import sys,struct,site; print(sys.version.split()[0]); print(struct.calcsize('P')*8); print(site.getsitepackages()[0] if site.getsitepackages() else '')"),
                    30, StandardCharsets.UTF_8);
            if (v.code() != 0) continue;
            String[] ls = v.out().replace("\r", "").split("\n");
            if (ls.length < 2) continue;
            String ver = ls[0].trim();
            String bits = ls[1].trim();
            String sp = ls.length > 2 ? ls[2].trim() : "";
            String reg = findUninstallReg(progs, ver, dir);
            res.add(new PyInstall(exeStr, dir, ver, bits, sp, pathContains(allPath, dir), reg));
        }
        res.sort((a, b) -> b.version.compareTo(a.version));
        return res;
    }

    /** Пакеты (плагины) выбранного Python через pip. */
    public static List<PyPackage> packages(String pythonExe) {
        List<PyPackage> res = new ArrayList<>();
        Utils.Proc r = Utils.run(List.of(pythonExe, "-X", "utf8", "-m", "pip", "list", "--format=freeze", "--disable-pip-version-check"),
                90, StandardCharsets.UTF_8);
        if (r.code() != 0) return res;
        for (String line : Utils.lines(r.out())) {
            int eq = line.indexOf("==");
            if (eq <= 0) continue;
            res.add(new PyPackage(line.substring(0, eq).trim(), line.substring(eq + 2).trim()));
        }
        res.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return res;
    }

    /** Удаляет пакет через pip. null = успех. */
    public static String uninstallPackage(String pythonExe, String pkg) {
        Utils.Proc r = Utils.run(List.of(pythonExe, "-X", "utf8", "-m", "pip", "uninstall", "-y", pkg), 300, StandardCharsets.UTF_8);
        if (r.code() == 0) return null;
        String o = r.out().trim();
        return o.isEmpty() ? "pip вернул код " + r.code() : (o.length() > 300 ? o.substring(o.length() - 300) : o);
    }

    /** Запись «Программы и компоненты» для конкретной версии Python. */
    public static WinSoftware.Program findUninstallProgram(PyInstall py, List<WinSoftware.Program> progs) {
        if (py.uninstallRegPath != null) {
            for (WinSoftware.Program p : progs) if (p.regPath.equalsIgnoreCase(py.uninstallRegPath)) return p;
        }
        String[] parts = py.version.split("\\.");
        String mm = parts.length >= 2 ? parts[0] + "." + parts[1] : py.version;
        for (WinSoftware.Program p : progs) {
            String n = p.name.toLowerCase(Locale.ROOT);
            if (n.contains("python") && n.contains(mm)) return p;
        }
        return null;
    }

    /**
     * Удаляет только одну версию Python: запускает её штатный деинсталлятор (или удаляет папку версии,
     * если деинсталлятора нет) и убирает записи PATH, указывающие на эту версию. Другие версии не затрагиваются.
     */
    public static String uninstallVersion(PyInstall py, Path session) {
        InstallWatcher.beginUninstall();
        try {
            return uninstallVersionInner(py, session);
        } finally {
            InstallWatcher.endUninstall();
        }
    }

    private static String uninstallVersionInner(PyInstall py, Path session) {
        StringBuilder log = new StringBuilder();
        List<WinSoftware.Program> progs = WinSoftware.listPrograms();
        WinSoftware.Program target = findUninstallProgram(py, progs);
        boolean gone = false;
        List<String> cmd = target == null ? null : WinSoftware.uninstallCommand(target);
        if (cmd != null) {
            log.append("Запущен деинсталлятор версии: ").append(String.join(" ", cmd)).append("\n");
            Utils.run(cmd, 1800, Utils.OEM);
            long deadline = System.currentTimeMillis() + 30_000L;
            while (System.currentTimeMillis() < deadline) {
                if (!WinSoftware.regKeyExists(target.regPath)) { gone = true; break; }
                try { Thread.sleep(500); } catch (InterruptedException e) { break; }
            }
            log.append(gone ? "Деинсталлятор завершил удаление.\n"
                    : "Удаление не подтверждено: запись версии осталась в реестре (деинсталлятор мог быть отменён или ещё работает).\n");
        } else {
            log.append("Штатный деинсталлятор для этой версии не найден — удаляем папку версии напрямую.\n");
            gone = true;
        }
        if (gone) {
            Path dir = Path.of(py.dir);
            boolean existed = Files.isDirectory(dir);
            int n = existed ? WinSoftware.deleteTree(dir) : 0;
            if (existed) {
                if (n > 0) log.append("Папка версии удалена (").append(n).append(" объектов): ").append(py.dir).append("\n");
                if (Files.exists(dir)) log.append("Внимание: папка версии удалена не полностью (возможно, нужны права администратора или файлы заняты).\n");
            }
            int cnt = removeDirsFromPath(List.of(py.dir, py.dir + "\\Scripts"), "удаление Python " + py.version);
            if (cnt > 0) log.append("Удалено записей PATH: ").append(cnt).append("\n");
            AppData.history("Удалена версия Python " + py.version + " (" + py.dir + ")");
        }
        return log.toString();
    }
}

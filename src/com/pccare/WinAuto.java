package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Полная автозагрузка Windows: реестр Run/RunOnce (включая WOW6432Node и Policies),
 * Winlogon (Shell/Userinit), папки автозагрузки, задачи планировщика с триггером входа/загрузки,
 * сторонние службы с автоматическим запуском. Отключение — всегда с резервной копией в папке сессии.
 */
public final class WinAuto {
    private WinAuto() {}

    public static final class Entry {
        public final String kind;       // run | file | task | service | winlogon
        public final String name;
        public final String command;
        public final String hive;       // HKCU / HKLM (реестр)
        public final String subKey;     // \Software\...\Run
        public final String regPath;    // HKCU\Software\...\Run
        public final String valueName;  // имя значения реестра / имя службы / имя задачи
        public final String filePath;   // файл автозагрузки
        public final String taskPath;   // папка задачи планировщика
        public final String source;     // человекочитаемый источник
        public final String target;     // путь к программе
        public final boolean targetMissing;
        public final boolean systemHint;

        public Entry(String kind, String name, String command, String hive, String subKey, String regPath,
                     String valueName, String filePath, String taskPath, String source,
                     String target, boolean targetMissing, boolean systemHint) {
            this.kind = kind;
            this.name = name;
            this.command = command;
            this.hive = hive;
            this.subKey = subKey;
            this.regPath = regPath;
            this.valueName = valueName;
            this.filePath = filePath;
            this.taskPath = taskPath;
            this.source = source;
            this.target = target;
            this.targetMissing = targetMissing;
            this.systemHint = systemHint;
        }

        /** Устойчивый ключ для сохранения отметок при фильтрации. */
        public String key() {
            return kind + "|" + name + "|" + nz(regPath) + "|" + nz(filePath) + "|" + nz(taskPath);
        }

        private static String nz(String s) { return s == null ? "" : s; }
    }

    private static final String PS_REG = """
            $keys = @(
              'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run',
              'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce',
              'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run',
              'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce',
              'HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run',
              'HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\RunOnce',
              'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Policies\\Explorer\\Run',
              'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Policies\\Explorer\\Run'
            )
            foreach ($k in $keys) {
              try {
                if (Test-Path $k) {
                  $props = Get-ItemProperty -Path $k -ErrorAction Stop
                  foreach ($p in $props.PSObject.Properties) {
                    if ($p.Name -like 'PS*') { continue }
                    if ($null -eq $p.Value) { continue }
                    $v = [string]$p.Value
                    $v = $v -replace "`r", " " -replace "`n", " "
                    Write-Output ("R`t" + $p.Name + "`t" + $v + "`t" + $k.Substring(0,4) + "`t" + $k.Substring(5))
                  }
                }
              } catch {}
            }
            """;

    private static final String PS_WINLOGON = """
            $keys = @('HKLM:\\SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\Winlogon','HKLM:\\SOFTWARE\\WOW6432Node\\Microsoft\\Windows NT\\CurrentVersion\\Winlogon','HKCU:\\Software\\Microsoft\\Windows NT\\CurrentVersion\\Winlogon')
            foreach ($k in $keys) {
              try {
                if (Test-Path $k) {
                  $props = Get-ItemProperty -Path $k -ErrorAction Stop
                  foreach ($vn in @('Shell','Userinit')) {
                    $val = $props.$vn
                    if ($null -ne $val -and -not [string]::IsNullOrWhiteSpace([string]$val)) {
                      $v = [string]$val -replace "`r", " " -replace "`n", " "
                      Write-Output ("W`t" + $vn + "`t" + $v + "`t" + $k.Substring(0,4) + "`t" + $k.Substring(5))
                    }
                  }
                }
              } catch {}
            }
            """;

    private static final String PS_TASKS = """
            try {
              Get-ScheduledTask -ErrorAction SilentlyContinue | ForEach-Object {
                try {
                  if ([string]$_.State -eq 'Disabled') { return }
                  $trig = $false
                  foreach ($x in $_.Triggers) {
                    $cn = [string]$x.CimClass.CimClassName
                    if ($cn -match 'LogonTrigger|BootTrigger|StartupTrigger') { $trig = $true; break }
                  }
                  $act = $_.Actions | Select-Object -First 1
                  $ex = ''; $ar = ''
                  if ($null -ne $act) {
                    if ($null -ne $act.Execute) { $ex = [string]$act.Execute }
                    if ($null -ne $act.Arguments) { $ar = [string]$act.Arguments }
                  }
                  if ($ex -eq '' -and $null -ne $act -and $null -ne $act.ClassId) { $ex = 'COM:' + [string]$act.ClassId }
                  $cmd = ($ex + ' ' + $ar).Trim()
                  $cmd = $cmd -replace "`r", " " -replace "`n", " "
                  if (-not $trig) {
                    $l = $cmd.ToLower()
                    $u = $l.Contains('\\appdata\\') -or $l.Contains('\\programdata\\') -or $l.Contains('\\temp\\') -or $l.Contains('\\users\\public\\')
                    $s = $false
                    foreach ($sx in @('.cmd', '.bat', '.vbs', '.vbe', '.jse', '.wsf', '.hta', '.ps1')) { if ($l.Contains($sx)) { $s = $true; break } }
                    if (-not $s -and ($l.EndsWith('.js') -or $l.Contains('.js ') -or $l.Contains('.js"'))) { $s = $true }
                    if (-not ($u -and $s)) { return }
                  }
                  Write-Output ("T`t" + $_.TaskName + "`t" + $_.TaskPath + "`t" + [string]$_.State + "`t" + $cmd)
                } catch {}
              }
            } catch {}
            """;

    private static final String PS_SERVICES = """
            try {
              Get-CimInstance Win32_Service -Filter "StartMode='Auto'" -ErrorAction SilentlyContinue | ForEach-Object {
                $p = [string]$_.PathName
                if ($p -match '(?i)\\\\Windows\\\\|System32|SysWOW64|SystemRoot') { return }
                $p = $p -replace "`r", " " -replace "`n", " "
                $dn = ([string]$_.DisplayName) -replace "`t", " "
                Write-Output ("S`t" + $_.Name + "`t" + $dn + "`t" + [string]$_.State + "`t" + $p)
              }
            } catch {}
            """;

    /** Выделяет путь к программе из командной строки. */
    public static String parseExePath(String command) {
        if (command == null) return null;
        String c = Utils.expandEnv(command.trim());
        if (c.isEmpty()) return null;
        String cand;
        if (c.startsWith("\"")) {
            int q = c.indexOf('"', 1);
            cand = q > 0 ? c.substring(1, q) : c.substring(1);
        } else {
            try { if (Files.isRegularFile(Path.of(c))) return c; } catch (Exception ignored) {}
            int sp = c.indexOf(' ');
            cand = sp > 0 ? c.substring(0, sp) : c;
            if (!pathExists(cand)) {
                int e = c.toLowerCase(Locale.ROOT).indexOf(".exe");
                if (e > 0) {
                    String cut = c.substring(0, e + 4);
                    if (pathExists(cut)) return cut;
                }
            }
        }
        if (cand.startsWith("\\??\\")) cand = cand.substring(4);
        cand = cand.replaceAll("[,;]+$", "").trim();
        return cand.isEmpty() ? null : cand;
    }

    private static boolean pathExists(String p) {
        if (p == null) return false;
        String t = Utils.expandEnv(p.trim().replace("\"", ""));
        if (t.isEmpty()) return false;
        if (!t.contains("\\") && !t.contains("/") && !t.contains(":")) return true;
        try { return Files.exists(Path.of(t)); } catch (Exception e) { return true; }
    }

    private static boolean isSystemHint(String name, String value) {
        String s = (name + " " + value).toLowerCase(Locale.ROOT);
        return s.contains("securityhealth") || s.contains("windows defender") || s.contains("\\system32\\")
                || s.contains("onedrive");
    }

    /** Собирает все элементы автозагрузки. */
    public static List<Entry> list() {
        List<Entry> res = new ArrayList<>();

        // 1) реестр Run / RunOnce
        Utils.Proc p = Utils.ps(PS_REG, 45);
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("R\t")) continue;
            String[] f = Utils.tabs(line, 5);
            String name = f[1].trim(), value = f[2].trim(), hive = f[3].trim(), sub = f[4].trim();
            if (name.isEmpty() || hive.isEmpty() || sub.isEmpty()) continue;
            String regPath = hive + sub;
            String target = parseExePath(value);
            boolean missing = target != null && !pathExists(target);
            boolean sys = hive.equals("HKLM") || isSystemHint(name, value);
            String src = hive.equals("HKCU") ? "Реестр · HKCU" : "Реестр · HKLM (все пользователи)";
            if (sub.endsWith("RunOnce")) src += " · RunOnce";
            if (sub.contains("Policies")) src += " · политики";
            res.add(new Entry("run", name, value, hive, sub, regPath, name, null, null, src, target, missing, sys));
        }

        // 2) Winlogon: Shell / Userinit (только просмотр; одинаковые значения из WOW6432Node пропускаем)
        Utils.Proc w = Utils.ps(PS_WINLOGON, 45);
        Set<String> winlogonSeen = new LinkedHashSet<>();
        for (String line : Utils.lines(w.out())) {
            if (!line.startsWith("W\t")) continue;
            String[] f = Utils.tabs(line, 5);
            String vn = f[1].trim(), val = f[2].trim(), hive = f[3].trim(), sub = f[4].trim();
            if (vn.isEmpty() || val.isEmpty()) continue;
            if (!winlogonSeen.add(vn + "|" + val.toLowerCase(Locale.ROOT))) continue;
            String regPath = hive + sub;
            String target = parseExePath(val);
            boolean missing = target != null && !pathExists(target);
            res.add(new Entry("winlogon", "Winlogon · " + vn, val, hive, sub, regPath, vn, null, null,
                    "Winlogon (" + (sub.contains("WOW6432Node") ? "HKLM 32-бит" : hive) + ") · запись входа в систему",
                    target, missing, true));
        }

        // 3) папки автозагрузки
        String appdata = Windows.env("APPDATA", "");
        String programdata = Windows.env("ProgramData", "");
        if (!appdata.isEmpty()) {
            addFolder(res, Path.of(appdata, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"),
                    "Папка автозагрузки (пользователь)", false);
        }
        if (!programdata.isEmpty()) {
            addFolder(res, Path.of(programdata, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"),
                    "Папка автозагрузки (все пользователи)", true);
        }

        // 4) задачи планировщика с триггером входа/загрузки
        Utils.Proc t = Utils.ps(PS_TASKS, 90);
        for (String line : Utils.lines(t.out())) {
            if (!line.startsWith("T\t")) continue;
            String[] f = Utils.tabs(line, 5);
            String tname = f[1].trim(), tpath = f[2].trim(), state = f[3].trim(), cmd = f[4].trim();
            if (tname.isEmpty()) continue;
            String target = cmd.isEmpty() ? null : parseExePath(cmd);
            boolean missing = target != null && !pathExists(target);
            boolean sys = tpath.toLowerCase(Locale.ROOT).startsWith("\\microsoft\\windows");
            res.add(new Entry("task", tname, cmd, null, null, null, tname, null, tpath,
                    "Планировщик · " + tpath + " · " + state, target, missing, sys));
        }

        // 5) сторонние службы с автоматическим запуском
        Utils.Proc s = Utils.ps(PS_SERVICES, 90);
        for (String line : Utils.lines(s.out())) {
            if (!line.startsWith("S\t")) continue;
            String[] f = Utils.tabs(line, 5);
            String sname = f[1].trim(), dname = f[2].trim(), state = f[3].trim(), cmd = f[4].trim();
            if (sname.isEmpty()) continue;
            String target = cmd.isEmpty() ? null : parseExePath(cmd);
            boolean missing = target != null && !pathExists(target);
            String display = dname.isEmpty() || dname.equalsIgnoreCase(sname) ? sname : dname + " [" + sname + "]";
            res.add(new Entry("service", display, cmd, null, null, null, sname, null, null,
                    "Служба · автозапуск" + (state.isEmpty() ? "" : " · " + state), target, missing, true));
        }
        return res;
    }

    private static void addFolder(List<Entry> res, Path dir, String source, boolean system) {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path f : ds) {
                if (!Files.isRegularFile(f)) continue;
                String n = f.getFileName().toString();
                if (n.equalsIgnoreCase("desktop.ini")) continue;
                res.add(new Entry("file", n, f.toString(), null, null, null, null, f.toString(), null,
                        source, f.toString(), false, system));
            }
        } catch (Exception ignored) {}
    }

    /** Отключает элемент автозагрузки (с резервной копией). null = успех, иначе текст ошибки. */
    public static String disable(Entry e, Path session) {
        try {
            switch (e.kind) {
                case "run": {
                    Path backup = session.resolve("autostart-reg-" + sanitize(e.name) + ".reg");
                    Utils.Proc ex = Utils.run(List.of("reg.exe", "export", e.regPath, backup.toString(), "/y"), 20);
                    if (!ex.ok() || !Files.exists(backup)) {
                        return "не удалось создать резервную копию — запись оставлена без изменений";
                    }
                    String script = "try { Remove-ItemProperty -Path " + Utils.psq(Utils.psPath(e.regPath))
                            + " -Name " + Utils.psq(e.valueName)
                            + " -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
                    String o = Utils.ps(script, 30).out().trim();
                    if (!o.startsWith("OK")) return o.isEmpty() ? "ошибка удаления записи реестра" : o;
                    AppData.history("Автозагрузка: убрана запись реестра " + e.name + " = " + e.command);
                    Utils.appendLog(session, "Убрана автозагрузка (реестр): " + e.name + " = " + e.command);
                    return null;
                }
                case "file": {
                    Path f = Path.of(e.filePath);
                    Path dir = session.resolve("startup-files");
                    Files.createDirectories(dir);
                    Path dst = dir.resolve(f.getFileName().toString());
                    Files.copy(f, dst, StandardCopyOption.REPLACE_EXISTING);
                    Files.writeString(session.resolve("startup-restore.txt"),
                            f + "\t" + dst.toAbsolutePath() + System.lineSeparator(),
                            StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    Files.delete(f);
                    AppData.history("Автозагрузка: убран файл " + f);
                    Utils.appendLog(session, "Убран файл автозагрузки: " + f);
                    return null;
                }
                case "task": {
                    String xml = Utils.ps("try { Export-ScheduledTask -TaskName " + Utils.psq(e.valueName)
                            + " -TaskPath " + Utils.psq(e.taskPath) + " -ErrorAction Stop } catch { }", 30).out();
                    if (xml.isBlank()) return "не удалось сохранить XML задачи — задача оставлена без изменений";
                    Path dir = session.resolve("tasks");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve(sanitize(e.valueName) + ".xml"), xml, StandardCharsets.UTF_8);
                    Files.writeString(session.resolve("tasks-restore.txt"),
                            e.valueName + "\t" + e.taskPath + System.lineSeparator(),
                            StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    String o = Utils.ps("try { Disable-ScheduledTask -TaskName " + Utils.psq(e.valueName)
                            + " -TaskPath " + Utils.psq(e.taskPath)
                            + " -ErrorAction Stop | Out-Null; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 30).out().trim();
                    if (!o.startsWith("OK")) return o.isEmpty() ? "не удалось отключить задачу" : o;
                    AppData.history("Автозагрузка: отключена задача планировщика " + e.taskPath + e.name);
                    Utils.appendLog(session, "Отключена задача планировщика: " + e.taskPath + e.name);
                    return null;
                }
                case "service": {
                    String svc = e.valueName;
                    String mode = Utils.ps("try { Write-Output ([string](Get-CimInstance Win32_Service -Filter "
                            + Utils.psq("Name='" + svc + "'") + " -ErrorAction Stop).StartMode) } catch { Write-Output '' }", 30).out().trim();
                    if (mode.isEmpty()) return "не удалось определить текущий тип запуска — служба не изменена";
                    String restoreType = mode.equalsIgnoreCase("Manual") ? "Manual" : "Automatic";
                    Files.writeString(session.resolve("services-restore.txt"),
                            svc + "\t" + restoreType + System.lineSeparator(),
                            StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    String o = Utils.ps("try { Set-Service -Name " + Utils.psq(svc)
                            + " -StartupType Disabled -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 30).out().trim();
                    if (!o.startsWith("OK")) return o.isEmpty() ? "не удалось отключить службу" : o;
                    AppData.history("Автозагрузка: отключена служба " + svc);
                    Utils.appendLog(session, "Отключена служба (автозапуск): " + svc);
                    return null;
                }
                default:
                    return "этот элемент отключить нельзя";
            }
        } catch (Exception ex) {
            return "ошибка: " + ex.getMessage();
        }
    }

    // ---------------------------------------------------------------- восстановление

    public static int restoreStartupFiles(Path session) {
        Path map = session.resolve("startup-restore.txt");
        if (!Files.exists(map)) return 0;
        int n = 0;
        try {
            for (String line : Files.readAllLines(map, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                String[] f = Utils.tabs(line, 2);
                try {
                    Path orig = Path.of(f[0].trim());
                    Path bak = Path.of(f[1].trim());
                    if (orig.getParent() != null) Files.createDirectories(orig.getParent());
                    Files.copy(bak, orig, StandardCopyOption.REPLACE_EXISTING);
                    n++;
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return n;
    }

    public static int restoreTasks(Path session) {
        Path map = session.resolve("tasks-restore.txt");
        if (!Files.exists(map)) return 0;
        List<String> lines;
        try { lines = Files.readAllLines(map, StandardCharsets.UTF_8); } catch (Exception e) { return 0; }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (line.isBlank()) continue;
            String[] f = Utils.tabs(line, 2);
            sb.append("try { Enable-ScheduledTask -TaskName ").append(Utils.psq(f[0].trim()))
                    .append(" -TaskPath ").append(Utils.psq(f[1].trim()))
                    .append(" -ErrorAction Stop | Out-Null; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }\n");
        }
        if (sb.length() == 0) return 0;
        String out = Utils.ps(sb.toString(), 120).out();
        int n = 0;
        for (String l : Utils.lines(out)) if (l.trim().equals("OK")) n++;
        return n;
    }

    public static int restoreServices(Path session) {
        Path map = session.resolve("services-restore.txt");
        if (!Files.exists(map)) return 0;
        List<String> lines;
        try { lines = Files.readAllLines(map, StandardCharsets.UTF_8); } catch (Exception e) { return 0; }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (line.isBlank()) continue;
            String[] f = Utils.tabs(line, 2);
            String type = f[1].trim();
            if (!type.equals("Automatic") && !type.equals("Manual") && !type.equals("Disabled")) type = "Automatic";
            sb.append("try { Set-Service -Name ").append(Utils.psq(f[0].trim()))
                    .append(" -StartupType ").append(type)
                    .append(" -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }\n");
        }
        if (sb.length() == 0) return 0;
        String out = Utils.ps(sb.toString(), 120).out();
        int n = 0;
        for (String l : Utils.lines(out)) if (l.trim().equals("OK")) n++;
        return n;
    }

    public static boolean hasAutostartBackup(Path session) {
        return Files.exists(session.resolve("startup-restore.txt"))
                || Files.exists(session.resolve("tasks-restore.txt"))
                || Files.exists(session.resolve("services-restore.txt"));
    }

    /** Возвращает файлы автозагрузки, включает отключённые задачи и службы. Возвращает текст-отчёт. */
    public static String restoreAutostart(Path session) {
        int files = restoreStartupFiles(session);
        int tasks = restoreTasks(session);
        int services = restoreServices(session);
        return "Файлы автозагрузки возвращены: " + files
                + "\nЗадачи планировщика включены: " + tasks
                + "\nСлужбы возвращены в автозапуск: " + services;
    }

    /** Описание содержимого папки резервной копии. */
    public static String describeBackup(Path session) {
        Set<String> parts = new LinkedHashSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(session)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                if (n.equals("log.txt") || n.equals("output.txt")) continue;
                if (n.equals("hosts-backup.txt")) parts.add("hosts");
                else if (n.startsWith("autostart-reg-")) parts.add("автозагрузка (реестр)");
                else if (n.endsWith(".reg")) parts.add("реестр");
                else if (n.equals("startup-restore.txt") || n.equals("startup-files")) parts.add("файлы автозагрузки");
                else if (n.equals("tasks-restore.txt") || n.equals("tasks")) parts.add("задачи планировщика");
                else if (n.equals("services-restore.txt")) parts.add("службы");
                else if (n.equals("removed-apps.txt")) parts.add("список приложений");
                else if (n.equals("user-path-backup.txt")) parts.add("PATH");
            }
        } catch (Exception ignored) {}
        if (parts.isEmpty()) return "файлов для восстановления нет";
        return String.join(", ", parts);
    }

    static String sanitize(String s) {
        if (s == null) return "item";
        String r = s.replaceAll("[^a-zA-Zа-яА-Я0-9 _-]", "_").trim();
        if (r.length() > 40) r = r.substring(0, 40);
        return r.isEmpty() ? "item" : r;
    }
}

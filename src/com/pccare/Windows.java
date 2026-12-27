package com.pccare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Вся работа с Windows: очистка мусора, автозагрузка, hosts, реестр, приложения, обслуживание.
 * Ничего не удаляется без резервной копии и подтверждения (подтверждение — на стороне UI).
 */
public final class Windows {
    private Windows() {}

    public static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }

    private static String sanitize(String s) {
        if (s == null) return "item";
        String r = s.replaceAll("[^a-zA-Zа-яА-Я0-9 _-]", "_").trim();
        if (r.length() > 40) r = r.substring(0, 40);
        return r.isEmpty() ? "item" : r;
    }

    // =====================================================================
    //  ОЧИСТКА МУСОРА
    // =====================================================================

    public static final class JunkCategory {
        public final String id, title, note;
        public final List<Path> roots;
        public final boolean defaultChecked, needsAdmin, recycle;
        public final String[] namePrefixes;
        public long size;
        public int files;

        public JunkCategory(String id, String title, String note, List<Path> roots,
                            boolean defaultChecked, boolean needsAdmin, boolean recycle, String... namePrefixes) {
            this.id = id;
            this.title = title;
            this.note = note;
            this.roots = roots;
            this.defaultChecked = defaultChecked;
            this.needsAdmin = needsAdmin;
            this.recycle = recycle;
            this.namePrefixes = namePrefixes;
        }
    }

    public record CleanResult(long freed, int deleted, int skipped, String message) {}

    public static List<JunkCategory> junkCategories() {
        String sys = env("SystemRoot", "C:\\Windows");
        String local = env("LOCALAPPDATA", System.getProperty("user.home") + "\\AppData\\Local");
        List<JunkCategory> list = new ArrayList<>();
        list.add(new JunkCategory("user-temp", "Временные файлы пользователя",
                "Папка %TEMP%. Временные файлы программ. Занятые файлы будут пропущены — это безопасно.",
                List.of(Path.of(local, "Temp")), true, false, false));
        list.add(new JunkCategory("win-temp", "Временные файлы Windows",
                "Папка Windows\\Temp. Системный мусор. Нужны права администратора.",
                List.of(Path.of(sys, "Temp")), true, true, false));
        list.add(new JunkCategory("thumb-cache", "Кэш миниатюр Проводника",
                "Миниатюры и значки, которые Проводник хранит для быстрого показа. Пересоздаются автоматически.",
                List.of(Path.of(local, "Microsoft", "Windows", "Explorer")), true, false, false,
                "thumbcache_", "iconcache_"));
        list.add(new JunkCategory("chrome-cache", "Кэш Google Chrome",
                "Файлы кэша браузера. Безопасно: страницы просто загрузятся заново. Закройте Chrome перед очисткой.",
                List.of(Path.of(local, "Google", "Chrome", "User Data", "Default", "Cache"),
                        Path.of(local, "Google", "Chrome", "User Data", "Default", "Code Cache")),
                false, false, false));
        list.add(new JunkCategory("edge-cache", "Кэш Microsoft Edge",
                "Файлы кэша браузера Edge. Закройте Edge перед очисткой.",
                List.of(Path.of(local, "Microsoft", "Edge", "User Data", "Default", "Cache"),
                        Path.of(local, "Microsoft", "Edge", "User Data", "Default", "Code Cache")),
                false, false, false));
        list.add(new JunkCategory("wu-cache", "Кэш загрузок Windows Update",
                "Загруженные пакеты обновлений (SoftwareDistribution\\Download). Безопасно, но не запускайте во время установки обновлений. Нужны права администратора.",
                List.of(Path.of(sys, "SoftwareDistribution", "Download")), false, true, false));
        list.add(new JunkCategory("prefetch", "Кэш Prefetch",
                "Файлы ускорения запуска программ. Очистка безопасна, но первые запуски будут чуть медленнее. Нужны права администратора.",
                List.of(Path.of(sys, "Prefetch")), false, true, false));
        list.add(new JunkCategory("recycle", "Корзина",
                "Безвозвратно очищает корзину. Убедитесь, что в ней нет нужных файлов.",
                List.of(), false, false, true));
        return list;
    }

    private static boolean matches(JunkCategory c, Path p) {
        if (c.namePrefixes == null || c.namePrefixes.length == 0) return true;
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String pre : c.namePrefixes) if (n.startsWith(pre)) return true;
        return false;
    }

    /** Считает размер и количество файлов категории. */
    public static void measure(JunkCategory c) {
        if (c.recycle) { measureRecycle(c); return; }
        long total = 0;
        int files = 0;
        for (Path root : c.roots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> s = Files.walk(root)) {
                List<Path> fs = s.filter(Files::isRegularFile).filter(p -> matches(c, p)).toList();
                for (Path p : fs) {
                    try { total += Files.size(p); files++; } catch (IOException ignored) {}
                }
            } catch (Exception ignored) {}
        }
        c.size = total;
        c.files = files;
    }

    private static void measureRecycle(JunkCategory c) {
        String script = "try { $s = (Get-ChildItem -LiteralPath ($env:SystemDrive + '\\$Recycle.Bin') -Force -Recurse -File -ErrorAction SilentlyContinue | Measure-Object -Property Length -Sum).Sum; if ($s) { Write-Output ([string]$s) } else { Write-Output '0' } } catch { Write-Output '0' }";
        Utils.Proc r = Utils.ps(script, 25);
        long v = 0;
        try { v = Long.parseLong(r.out().trim().split("\\s+")[0]); } catch (Exception ignored) {}
        c.size = v;
        c.files = 0;
    }

    /** Удаляет мусор в категории. Возвращает освобождённый объём, число удалённых/пропущенных файлов. */
    public static CleanResult clean(JunkCategory c) {
        if (c.recycle) {
            String script = "try { Clear-RecycleBin -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
            Utils.Proc r = Utils.ps(script, 180);
            String o = r.out().trim();
            if (o.startsWith("OK")) return new CleanResult(c.size, 0, 0, "Корзина очищена");
            return new CleanResult(0, 0, 0, o.isEmpty() ? "Не удалось очистить корзину" : o);
        }
        long freed = 0;
        int deleted = 0, skipped = 0;
        for (Path root : c.roots) {
            if (!Files.isDirectory(root)) continue;
            List<Path> toDelete = new ArrayList<>();
            try (Stream<Path> s = Files.walk(root)) {
                s.filter(Files::isRegularFile).filter(p -> matches(c, p)).forEach(toDelete::add);
            } catch (Exception ignored) {}
            for (Path p : toDelete) {
                try {
                    long sz = 0;
                    try { sz = Files.size(p); } catch (IOException ignored) {}
                    Files.delete(p);
                    freed += sz;
                    deleted++;
                } catch (Exception e) {
                    skipped++;
                }
            }
            // удаляем опустевшие подпапки (кроме корневой)
            if (c.namePrefixes == null || c.namePrefixes.length == 0) {
                try (Stream<Path> s = Files.walk(root)) {
                    List<Path> dirs = s.filter(Files::isDirectory).sorted((a, b) -> b.compareTo(a)).toList();
                    for (Path d : dirs) {
                        if (d.equals(root)) continue;
                        try (DirectoryStream<Path> ds = Files.newDirectoryStream(d)) {
                            if (!ds.iterator().hasNext()) Files.deleteIfExists(d);
                        } catch (Exception ignored) {}
                    }
                } catch (Exception ignored) {}
            }
        }
        return new CleanResult(freed, deleted, skipped, null);
    }

    // =====================================================================
    //  ФАЙЛ HOSTS
    // =====================================================================

    public record HostEntry(int lineIndex, String content, boolean standard) {}

    public static final class HostsFile {
        public final List<String> rawLines = new ArrayList<>();
        public final List<HostEntry> entries = new ArrayList<>();
        public final String rawText;
        public final String error;

        HostsFile(String rawText, String error) { this.rawText = rawText; this.error = error; }
    }

    public static Path hostsPath() {
        return Path.of(env("SystemRoot", "C:\\Windows"), "System32", "drivers", "etc", "hosts");
    }

    public static HostsFile readHosts() {
        Path p = hostsPath();
        try {
            byte[] bytes = Files.readAllBytes(p);
            String text;
            try {
                text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            } catch (Exception e) {
                text = new String(bytes, java.nio.charset.Charset.forName("windows-1251"));
            }
            HostsFile hf = new HostsFile(text, null);
            String norm = text.replace("\r\n", "\n").replace('\r', '\n');
            for (String l : norm.split("\n", -1)) hf.rawLines.add(l);
            if (!hf.rawLines.isEmpty() && hf.rawLines.get(hf.rawLines.size() - 1).isEmpty()) {
                // оставляем как есть: пустая последняя строка не мешает
            }
            for (int i = 0; i < hf.rawLines.size(); i++) {
                String t = hf.rawLines.get(i).trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                String noComment = t.contains("#") ? t.substring(0, t.indexOf('#')).trim() : t;
                String[] parts = noComment.split("\\s+");
                if (parts.length < 2) continue;
                hf.entries.add(new HostEntry(i, noComment, isStandardHost(noComment)));
            }
            return hf;
        } catch (Exception e) {
            return new HostsFile("", "Не удалось прочитать файл hosts: " + e.getMessage());
        }
    }

    private static boolean isStandardHost(String line) {
        String[] p = line.split("\\s+");
        if (p.length < 2) return false;
        String ip = p[0];
        if (!(ip.equals("127.0.0.1") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1"))) return false;
        for (int i = 1; i < p.length; i++) {
            String h = p[i].toLowerCase(Locale.ROOT);
            if (!(h.equals("localhost") || h.equals("localhost.localdomain"))) return false;
        }
        return true;
    }

    public static String buildHostsContent(List<String> rawLines, Set<Integer> removeIdx, boolean reset) {
        StringBuilder sb = new StringBuilder();
        if (reset) {
            sb.append("# Файл hosts восстановлен утилитой PC Care ").append(Utils.stamp()).append("\r\n");
            sb.append("# Стандартные записи\r\n");
            sb.append("127.0.0.1 localhost\r\n");
            sb.append("::1 localhost\r\n");
            return sb.toString();
        }
        for (int i = 0; i < rawLines.size(); i++) {
            if (removeIdx.contains(i)) continue;
            sb.append(rawLines.get(i)).append("\r\n");
        }
        return sb.toString();
    }

    /** Записывает hosts. Возвращает null при успехе или текст ошибки. */
    public static String writeHosts(String content) {
        Path p = hostsPath();
        try {
            try { p.toFile().setWritable(true); } catch (Exception ignored) {}
            Files.writeString(p, content, StandardCharsets.UTF_8);
            return null;
        } catch (AccessDeniedException e) {
            return "Нет прав на запись файла hosts. Запустите программу от имени администратора (run.bat).";
        } catch (Exception e) {
            return "Не удалось записать hosts: " + e.getMessage();
        }
    }

    // =====================================================================
    //  АВТОЗАГРУЗКА
    // =====================================================================

    public static final class StartupEntry {
        public final String kind;       // "run" (реестр) или "file" (папка автозагрузки)
        public final String name;
        public final String command;
        public final String hive;
        public final String subKey;
        public final String regPath;    // HKCU\Software\...\Run
        public final String filePath;   // для папки автозагрузки
        public final String source;
        public final String target;
        public final boolean targetMissing;
        public final boolean systemHint;

        public StartupEntry(String kind, String name, String command, String hive, String subKey,
                            String regPath, String filePath, String source, String target,
                            boolean targetMissing, boolean systemHint) {
            this.kind = kind;
            this.name = name;
            this.command = command;
            this.hive = hive;
            this.subKey = subKey;
            this.regPath = regPath;
            this.filePath = filePath;
            this.source = source;
            this.target = target;
            this.targetMissing = targetMissing;
            this.systemHint = systemHint;
        }
    }

    private static final String PS_STARTUP = """
            $keys = @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run','HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce','HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run','HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce','HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run')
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

    public static List<StartupEntry> listStartup() {
        List<StartupEntry> res = new ArrayList<>();
        Utils.Proc p = Utils.ps(PS_STARTUP, 45);
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("R\t")) continue;
            String[] f = Utils.tabs(line, 5);
            String name = f[1].trim();
            String value = f[2].trim();
            String hive = f[3].trim();
            String sub = f[4].trim();
            if (name.isEmpty() || hive.isEmpty() || sub.isEmpty()) continue;
            String regPath = hive + sub;
            String target = parseExePath(value);
            boolean missing = target != null && !pathExists(target);
            boolean sys = hive.equals("HKLM") || isSystemHint(name, value);
            res.add(new StartupEntry("run", name, value, hive, sub, regPath, null,
                    hive.equals("HKCU") ? "Реестр · HKCU" : "Реестр · HKLM (все пользователи)",
                    target, missing, sys));
        }
        String appdata = env("APPDATA", "");
        String programdata = env("ProgramData", "");
        if (!appdata.isEmpty()) {
            addStartupFolder(res, Path.of(appdata, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"),
                    "Папка автозагрузки (пользователь)");
        }
        if (!programdata.isEmpty()) {
            addStartupFolder(res, Path.of(programdata, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"),
                    "Папка автозагрузки (все пользователи)");
        }
        return res;
    }

    private static void addStartupFolder(List<StartupEntry> res, Path dir, String source) {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path f : ds) {
                if (!Files.isRegularFile(f)) continue;
                String n = f.getFileName().toString();
                if (n.equalsIgnoreCase("desktop.ini")) continue;
                res.add(new StartupEntry("file", n, f.toString(), null, null, null, f.toString(), source,
                        f.toString(), false, source.contains("все пользователи")));
            }
        } catch (Exception ignored) {}
    }

    private static boolean isSystemHint(String name, String value) {
        String s = (name + " " + value).toLowerCase(Locale.ROOT);
        return s.contains("securityhealth") || s.contains("windows defender") || s.contains("\\system32\\")
                || s.contains("onedrive");
    }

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
        return cand.trim().isEmpty() ? null : cand;
    }

    /** Существует ли путь; имена команд без пути (cmd, rundll32) считаются существующими. */
    private static boolean pathExists(String p) {
        if (p == null) return false;
        String t = Utils.expandEnv(p.trim().replace("\"", ""));
        if (t.isEmpty()) return false;
        if (!t.contains("\\") && !t.contains("/") && !t.contains(":")) return true;
        try { return Files.exists(Path.of(t)); } catch (Exception e) { return true; }
    }

    /** Отключает элемент автозагрузки (с резервной копией). Возвращает null при успехе или текст ошибки. */
    public static String disableStartup(StartupEntry e, Path session) {
        try {
            if ("run".equals(e.kind)) {
                Path backup = session.resolve("autostart-reg-" + sanitize(e.name) + ".reg");
                Utils.Proc ex = Utils.run(List.of("reg.exe", "export", e.regPath, backup.toString(), "/y"), 20);
                if (!ex.ok() || !Files.exists(backup)) {
                    return "не удалось создать резервную копию — запись оставлена без изменений";
                }
                String script = "try { Remove-ItemProperty -Path " + Utils.psq(Utils.psPath(e.regPath))
                        + " -Name " + Utils.psq(e.name)
                        + " -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
                Utils.Proc del = Utils.ps(script, 30);
                String o = del.out().trim();
                if (!o.startsWith("OK")) return o.isEmpty() ? "ошибка удаления записи реестра" : o;
                Utils.appendLog(session, "Отключена автозагрузка (реестр): " + e.name + " = " + e.command);
                return null;
            } else {
                Path f = Path.of(e.filePath);
                Path dir = session.resolve("startup-files");
                Files.createDirectories(dir);
                Path dst = dir.resolve(f.getFileName().toString());
                Files.copy(f, dst, StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(session.resolve("startup-restore.txt"),
                        f + "\t" + dst.toAbsolutePath() + System.lineSeparator(),
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                Files.delete(f);
                Utils.appendLog(session, "Отключён файл автозагрузки: " + f);
                return null;
            }
        } catch (Exception ex) {
            return "ошибка: " + ex.getMessage();
        }
    }

    /** Возвращает файлы автозагрузки из резервной копии. Возвращает число восстановленных файлов. */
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

    // =====================================================================
    //  РЕЕСТР: ПОИСК И УДАЛЕНИЕ «МЁРТВЫХ» ЗАПИСЕЙ
    // =====================================================================

    public static final class OrphanEntry {
        public final String kind;      // "run" или "uninstall"
        public final String name;
        public final String detail;
        public final String location;  // путь в реестре (HKCU\...)
        public final String valueName; // для run
        public final String command;

        public OrphanEntry(String kind, String name, String detail, String location, String valueName, String command) {
            this.kind = kind;
            this.name = name;
            this.detail = detail;
            this.location = location;
            this.valueName = valueName;
            this.command = command;
        }
    }

    public static final class ScanResult {
        public final List<OrphanEntry> orphans;
        public final int checkedCount;
        public final String note;
        public ScanResult(List<OrphanEntry> orphans, int checkedCount, String note) {
            this.orphans = orphans;
            this.checkedCount = checkedCount;
            this.note = note;
        }
    }

    private static final String PS_UNINSTALL = """
            $keys = @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall')
            foreach ($k in $keys) {
              try {
                if (Test-Path $k) {
                  Get-ChildItem -Path $k -ErrorAction SilentlyContinue | ForEach-Object {
                    try {
                      $p = Get-ItemProperty -Path $_.PSPath -ErrorAction Stop
                      $disp = [string]$p.DisplayName
                      if (-not [string]::IsNullOrWhiteSpace($disp)) {
                        $loc = [string]$p.InstallLocation
                        $un = [string]$p.QuietUninstallString
                        if ([string]::IsNullOrWhiteSpace($un)) { $un = [string]$p.UninstallString }
                        $reg = $_.PSPath
                        $reg = $reg -replace '^Microsoft\\.PowerShell\\.Core\\\\Registry::', ''
                        $reg = $reg -replace '^HKEY_CURRENT_USER', 'HKCU'
                        $reg = $reg -replace '^HKEY_LOCAL_MACHINE', 'HKLM'
                        $disp = $disp -replace "`t", " "
                        $loc = $loc -replace "`t", " "
                        $un = $un -replace "`t", " "
                        $pub = ([string]$p.Publisher) -replace "`t", " "
                        Write-Output ("U`t" + $disp + "`t" + $pub + "`t" + $loc + "`t" + $un + "`t" + $reg)
                      }
                    } catch {}
                  }
                }
              } catch {}
            }
            """;

    public static ScanResult scanRegistryOrphans() {
        List<OrphanEntry> orphans = new ArrayList<>();
        int checked = 0;
        for (StartupEntry e : listStartup()) {
            if (!"run".equals(e.kind)) continue;
            checked++;
            if (e.targetMissing && e.target != null) {
                orphans.add(new OrphanEntry("run", e.name,
                        "Автозагрузка указывает на несуществующий файл: " + e.target,
                        e.regPath, e.name, e.command));
            }
        }
        Utils.Proc p = Utils.ps(PS_UNINSTALL, 90);
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("U\t")) continue;
            String[] f = Utils.tabs(line, 6);
            String disp = f[1].trim();
            String pub = f[2].trim();
            String loc = f[3].trim().replace("\"", "");
            String un = f[4].trim();
            String reg = f[5].trim();
            if (disp.isEmpty() || reg.isEmpty()) continue;
            checked++;
            boolean locOk = !loc.isEmpty() && pathExists(loc);
            String exe = parseExePath(un);
            boolean exeOk = exe != null && pathExists(exe);
            if (!locOk && !exeOk) {
                String reason = (loc.isEmpty() ? "Папка установки не указана" : "Папка установки не найдена")
                        + ", деинсталлятор не найден";
                orphans.add(new OrphanEntry("uninstall", disp,
                        (pub.isEmpty() ? "" : shorten(pub, 46) + " · ") + reason, reg, null, un));
            }
        }
        return new ScanResult(orphans, checked, null);
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /** Удаляет «мёртвую» запись реестра, предварительно экспортируя её в .reg. null = успех. */
    public static String removeOrphan(OrphanEntry o, Path session) {
        try {
            Path backup = session.resolve("registry-" + sanitize(o.name) + "-"
                    + Integer.toHexString((int) (System.nanoTime() & 0xffffff)) + ".reg");
            Utils.Proc ex = Utils.run(List.of("reg.exe", "export", o.location, backup.toString(), "/y"), 20);
            if (!ex.ok() || !Files.exists(backup)) {
                return "резервная копия не создана — запись оставлена без изменений";
            }
            String script;
            if ("run".equals(o.kind)) {
                script = "try { Remove-ItemProperty -Path " + Utils.psq(Utils.psPath(o.location))
                        + " -Name " + Utils.psq(o.valueName)
                        + " -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
            } else {
                script = "try { Remove-Item -Path " + Utils.psq(Utils.psPath(o.location))
                        + " -Recurse -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
            }
            Utils.Proc del = Utils.ps(script, 30);
            String out = del.out().trim();
            if (out.startsWith("OK")) {
                Utils.appendLog(session, "Удалена мёртвая запись реестра (" + o.kind + "): " + o.name + " [" + o.location + "]");
                return null;
            }
            return out.isEmpty() ? "ошибка удаления записи" : out;
        } catch (Exception e) {
            return "ошибка: " + e.getMessage();
        }
    }

    // =====================================================================
    //  ВСТРОЕННЫЕ ПРИЛОЖЕНИЯ (APPX)
    // =====================================================================

    public static final class Appx {
        public final String fullName, name, publisher, version, installLocation;
        public final boolean nonRemovable;

        public Appx(String fullName, String name, String publisher, String version, String installLocation, boolean nonRemovable) {
            this.fullName = fullName;
            this.name = name;
            this.publisher = publisher;
            this.version = version;
            this.installLocation = installLocation;
            this.nonRemovable = nonRemovable;
        }
    }

    private static final String PS_APPX = """
            $all = $false
            try {
              $id = [Security.Principal.WindowsIdentity]::GetCurrent()
              $pr = New-Object Security.Principal.WindowsPrincipal($id)
              $all = $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
            } catch {}
            try {
              if ($all) { $pk = Get-AppxPackage -AllUsers -ErrorAction Stop } else { $pk = Get-AppxPackage -ErrorAction Stop }
            } catch { $pk = Get-AppxPackage }
            foreach ($p in $pk) {
              try {
                $nr = 'False'
                if ($p.NonRemovable) { $nr = 'True' }
                $loc = [string]$p.InstallLocation
                $loc = $loc -replace "`t", " "
                Write-Output ("A`t" + $p.PackageFullName + "`t" + $p.Name + "`t" + $p.Publisher + "`t" + $p.Version + "`t" + $nr + "`t" + $loc)
              } catch {}
            }
            """;

    public static List<Appx> listApps() {
        Map<String, Appx> map = new LinkedHashMap<>();
        Utils.Proc p = Utils.ps(PS_APPX, 120);
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("A\t")) continue;
            String[] f = Utils.tabs(line, 7);
            String full = f[1].trim();
            if (full.isEmpty()) continue;
            String name = f[2].trim();
            // GUID-имена — это служебные framework-пакеты, удалять их нельзя и в списке они не нужны
            if (name.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) continue;
            String publisher = f[3].trim();
            if (publisher.startsWith("CN=")) {
                int comma = publisher.indexOf(',');
                publisher = comma > 0 ? publisher.substring(3, comma) : publisher.substring(3);
            }
            boolean nr = f[5].trim().equalsIgnoreCase("True");
            // у одного пакета может быть несколько архитектур/версий — оставляем первую запись каждого имени
            map.putIfAbsent(name, new Appx(full, name, publisher, f[4].trim(), f[6].trim(), nr));
        }
        List<Appx> list = new ArrayList<>(map.values());
        // сначала приложения, которые можно удалить, затем защищённые системные
        list.sort((a, b) -> {
            int c = Boolean.compare(a.nonRemovable, b.nonRemovable);
            return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
        });
        return list;
    }

    /** Удаляет приложение пакета (только для текущего пользователя). null = успех. */
    public static String removeApp(String fullName) {
        String script = "try { Remove-AppxPackage -Package " + Utils.psq(fullName)
                + " -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }";
        Utils.Proc r = Utils.ps(script, 240);
        String o = r.out().trim();
        return o.startsWith("OK") ? null : (o.isEmpty() ? "не удалось удалить (код " + r.code() + ")" : o);
    }

    /** Пытается переустановить/починить пакет (повторная регистрация манифеста). null = успех. */
    public static String repairApp(String fullName) {
        String script = """
                $p = $null
                try { $p = Get-AppxPackage -AllUsers -ErrorAction SilentlyContinue | Where-Object { $_.PackageFullName -eq %s } | Select-Object -First 1 } catch {}
                if (-not $p) { try { $p = Get-AppxPackage -ErrorAction SilentlyContinue | Where-Object { $_.PackageFullName -eq %s } | Select-Object -First 1 } catch {} }
                if (-not $p) { Write-Output 'ERR: пакет не найден'; exit }
                $manifest = Join-Path $p.InstallLocation 'AppXManifest.xml'
                if (-not (Test-Path $manifest)) { Write-Output 'ERR: не найден AppXManifest.xml (пакет защищён системой)'; exit }
                try { Add-AppxPackage -Register $manifest -DisableDevelopmentMode -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }
                """.formatted(Utils.psq(fullName), Utils.psq(fullName));
        Utils.Proc r = Utils.ps(script, 240);
        String o = r.out().trim();
        return o.startsWith("OK") ? null : o;
    }

    // =====================================================================
    //  ОБСЛУЖИВАНИЕ СИСТЕМЫ
    // =====================================================================

    public record OpResult(boolean ok, String output) {}

    public static OpResult runOp(String id) {
        switch (id) {
            case "sfc": {
                Utils.Proc r = Utils.run(List.of("sfc.exe", "/scannow"), 1800);
                return new OpResult(r.code() == 0, r.out());
            }
            case "dism": {
                Utils.Proc r = Utils.run(List.of("dism.exe", "/Online", "/Cleanup-Image", "/RestoreHealth"), 1800);
                return new OpResult(r.code() == 0, r.out());
            }
            case "wsreset": {
                Utils.Proc r = Utils.run(List.of("wsreset.exe"), 180);
                String o = r.out().trim();
                return new OpResult(r.code() == 0, o.isEmpty() ? "Кэш Microsoft Store сброшен. Окно магазина может открыться автоматически." : o);
            }
            case "flushdns": {
                Utils.Proc r = Utils.run(List.of("ipconfig.exe", "/flushdns"), 60);
                return new OpResult(r.code() == 0, r.out());
            }
            case "optimize": {
                Utils.Proc r = Utils.ps("try { Optimize-Volume -DriveLetter C -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 1800);
                return new OpResult(r.out().contains("OK") && !r.out().contains("ERR"), r.out());
            }
            case "recycle": {
                Utils.Proc r = Utils.ps("try { Clear-RecycleBin -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 240);
                return new OpResult(r.out().contains("OK") && !r.out().contains("ERR"), r.out());
            }
            default:
                return new OpResult(false, "Неизвестная операция: " + id);
        }
    }

    /** Время работы системы (для дашборда). */
    public static String uptime() {
        Utils.Proc r = Utils.ps("try { $b = (Get-CimInstance Win32_OperatingSystem -ErrorAction Stop).LastBootUpTime; $u = (Get-Date) - $b; Write-Output ('{0} д {1} ч {2} мин' -f $u.Days, $u.Hours, $u.Minutes) } catch { Write-Output '' }", 20);
        return r.out().trim();
    }

    // =====================================================================
    //  РЕЗЕРВНЫЕ КОПИИ
    // =====================================================================

    public static Path backupHosts(Path session) throws IOException {
        Files.createDirectories(session);
        Path src = hostsPath();
        Path dst = session.resolve("hosts-backup.txt");
        if (Files.exists(src)) Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
        return dst;
    }

    public static List<Path> regFiles(Path session) {
        List<Path> res = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(session, "*.reg")) {
            for (Path p : ds) res.add(p);
        } catch (Exception ignored) {}
        res.sort(null);
        return res;
    }

    /** Импорт всех .reg-файлов из папки резервной копии. Возвращает число успешно применённых. */
    public static int importRegFiles(Path session) {
        int n = 0;
        for (Path p : regFiles(session)) {
            Utils.Proc r = Utils.run(List.of("reg.exe", "import", p.toString()), 30);
            if (r.ok()) n++;
        }
        return n;
    }

    /** Восстанавливает hosts из резервной копии сессии. null = успех. */
    public static String restoreHosts(Path session) {
        Path bak = session.resolve("hosts-backup.txt");
        if (!Files.exists(bak)) return "в этой резервной копии нет файла hosts-backup.txt";
        try {
            String content = Files.readString(bak, StandardCharsets.UTF_8);
            return writeHosts(content);
        } catch (Exception e) {
            return "ошибка чтения резервной копии: " + e.getMessage();
        }
    }

    /** Список папок-сессий резервных копий (новые первыми). */
    public static List<Path> backupSessions() {
        List<Path> res = new ArrayList<>();
        Path root = Utils.backupRoot();
        if (!Files.isDirectory(root)) return res;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
            for (Path p : ds) if (Files.isDirectory(p)) res.add(p);
        } catch (Exception ignored) {}
        res.sort((a, b) -> b.getFileName().toString().compareToIgnoreCase(a.getFileName().toString()));
        return res;
    }

    /** Описание содержимого папки резервной копии. */
    public static String describeBackup(Path session) {
        List<String> parts = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(session)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                if (n.equals("log.txt")) continue;
                if (n.equals("hosts-backup.txt")) parts.add("hosts");
                else if (n.endsWith(".reg")) parts.add("реестр");
                else if (n.equals("startup-restore.txt") || n.equals("startup-files")) parts.add("автозагрузка");
                else if (n.equals("removed-apps.txt")) parts.add("список приложений");
            }
        } catch (Exception ignored) {}
        if (parts.isEmpty()) return "файлов для восстановления нет";
        Map<String, Boolean> uniq = new HashMap<>();
        for (String p : parts) uniq.put(p, true);
        return String.join(", ", uniq.keySet());
    }
}

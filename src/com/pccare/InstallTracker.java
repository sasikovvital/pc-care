package com.pccare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Модуль «Установка с отслеживанием»: снимок системы до установки программы и после неё,
 * запись всех появившихся папок, файлов, ярлыков, ключей реестра, служб и задач в data\installs,
 * а затем полное удаление программы по этой записи (с экспортом ключей реестра в data\backups).
 */
public final class InstallTracker {
    private InstallTracker() {}

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public static final class Snapshot {
        public String created = "";
        public final Set<String> dirs = new HashSet<>();           // папки верхнего уровня в наблюдаемых местах
        public final Set<String> topFiles = new HashSet<>();       // файлы верхнего уровня
        public final Set<String> shortcuts = new HashSet<>();      // .lnk/.url в «Пуск» и на рабочем столе
        public final Set<String> softwareKeys = new HashSet<>();   // HKLM\Software\X, HKCU\Software\X, WOW6432Node
        public final Set<String> uninstallKeys = new HashSet<>();  // ключи «Программы и компоненты»
        public final Map<String, String> uninstallNames = new HashMap<>();
        public final Set<String> runValues = new HashSet<>();      // hive|subkey|valueName
        public final Map<String, String> runCommands = new HashMap<>();
        public final Set<String> services = new HashSet<>();
        public final Set<String> tasks = new HashSet<>();
    }

    public static final class Record {
        public String id;               // имя файла без .txt
        public String programName = "";
        public String installer = "";
        public String created = "";
        public final List<String> dirs = new ArrayList<>();
        public final List<String> files = new ArrayList<>();
        public final List<String> shortcuts = new ArrayList<>();
        public final List<String> regKeys = new ArrayList<>();
        public final List<String> uninstallKeys = new ArrayList<>();
        public final List<String> runValues = new ArrayList<>();   // hive|subkey|name
        public final List<String> services = new ArrayList<>();
        public final List<String> tasks = new ArrayList<>();

        public String title() {
            String n = programName == null || programName.isBlank() ? "Установка" : programName;
            return n + "  ·  " + created;
        }

        public String summary() {
            int objects = dirs.size() + files.size() + shortcuts.size() + regKeys.size() + uninstallKeys.size() + runValues.size() + services.size() + tasks.size();
            return "папок: " + dirs.size() + ", файлов: " + files.size() + ", ярлыков: " + shortcuts.size()
                    + ", ключей реестра: " + (regKeys.size() + uninstallKeys.size())
                    + ", автозагрузки: " + runValues.size() + ", служб: " + services.size() + ", задач: " + tasks.size()
                    + " (всего объектов: " + objects + ")";
        }
    }

    private static Path installsDir() {
        return AppData.dataDir().resolve("installs");
    }

    private static List<Path> fileRoots() {
        List<Path> roots = new ArrayList<>();
        addRoot(roots, Windows.env("ProgramFiles", ""));
        addRoot(roots, Windows.env("ProgramFiles(x86)", ""));
        addRoot(roots, Windows.env("ProgramW6432", ""));
        addRoot(roots, Windows.env("ProgramData", ""));
        String local = Windows.env("LOCALAPPDATA", "");
        addRoot(roots, local);
        if (!local.isEmpty()) addRoot(roots, Path.of(local, "Programs").toString());
        addRoot(roots, Windows.env("APPDATA", ""));
        String appdata = Windows.env("APPDATA", "");
        addRoot(roots, Windows.env("PUBLIC", "C:\\Users\\Public") + "\\Desktop");
        addRoot(roots, System.getProperty("user.home") + "\\Desktop");
        if (!appdata.isEmpty()) addRoot(roots, Path.of(appdata, "Microsoft", "Windows", "Start Menu", "Programs").toString());
        addRoot(roots, Windows.env("ProgramData", "") + "\\Microsoft\\Windows\\Start Menu\\Programs");
        return roots;
    }

    private static void addRoot(List<Path> roots, String s) {
        if (s == null || s.isBlank()) return;
        try {
            Path p = Path.of(s);
            if (Files.isDirectory(p) && !roots.contains(p)) roots.add(p);
        } catch (Exception ignored) {}
    }

    private static boolean isShortcut(Path f) {
        String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".lnk") || n.endsWith(".url");
    }

    private static boolean isMenuOrDesktop(Path root) {
        String s = root.toString().toLowerCase(Locale.ROOT);
        return s.endsWith("\\desktop") || s.contains("\\start menu\\");
    }

    private static final String PS_SNAPSHOT = """
            $roots = @(
              @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall'),
              @('HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall'),
              @('HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall')
            )
            foreach ($r in $roots) {
              try {
                if (Test-Path $r[0]) {
                  Get-ChildItem -Path $r[0] -ErrorAction SilentlyContinue | ForEach-Object {
                    $dn = ''
                    try { $dn = [string](Get-ItemProperty -Path $_.PSPath -ErrorAction Stop).DisplayName } catch {}
                    Write-Output ("U`t" + $r[1] + "\\" + $_.PSChildName + "`t" + ($dn -replace "`t", " "))
                  }
                }
              } catch {}
            }
            $sk = @(
              @('HKCU:\\Software','HKCU\\Software'),
              @('HKLM:\\Software','HKLM\\Software'),
              @('HKLM:\\Software\\WOW6432Node','HKLM\\Software\\WOW6432Node')
            )
            foreach ($r in $sk) {
              try {
                if (Test-Path $r[0]) {
                  Get-ChildItem -Path $r[0] -ErrorAction SilentlyContinue | ForEach-Object { Write-Output ("K`t" + $r[1] + "\\" + $_.PSChildName) }
                }
              } catch {}
            }
            $rv = @(
              @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run','HKCU','Software\\Microsoft\\Windows\\CurrentVersion\\Run'),
              @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce','HKCU','Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce'),
              @('HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run','HKLM','Software\\Microsoft\\Windows\\CurrentVersion\\Run'),
              @('HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce','HKLM','Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce'),
              @('HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run','HKLM','Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run')
            )
            foreach ($r in $rv) {
              try {
                if (Test-Path $r[0]) {
                  $item = Get-ItemProperty -Path $r[0] -ErrorAction Stop
                  $item.PSObject.Properties | Where-Object { $_.Name -notlike 'PS*' } | ForEach-Object {
                    Write-Output ("R`t" + $r[1] + "`t" + $r[2] + "`t" + $_.Name + "`t" + (([string]$_.Value) -replace "`t", " "))
                  }
                }
              } catch {}
            }
            try { Get-Service -ErrorAction SilentlyContinue | ForEach-Object { Write-Output ("S`t" + $_.Name) } } catch {}
            try { Get-ScheduledTask -ErrorAction SilentlyContinue | ForEach-Object { Write-Output ("T`t" + $_.TaskPath + $_.TaskName) } } catch {}
            """;

    /** Снимок системы: файловые места, ярлыки, реестр, службы, задачи. */
    public static Snapshot capture() {
        Snapshot s = new Snapshot();
        s.created = LocalDateTime.now().format(TIME_FMT);
        for (Path root : fileRoots()) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path p : ds) {
                    try {
                        if (Files.isDirectory(p)) s.dirs.add(p.toString());
                        else s.topFiles.add(p.toString());
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
            if (isMenuOrDesktop(root)) {
                try (Stream<Path> w = Files.walk(root, 4)) {
                    for (Path p : w.toList()) {
                        try { if (Files.isRegularFile(p) && isShortcut(p)) s.shortcuts.add(p.toString()); } catch (Exception ignored) {}
                    }
                } catch (Exception ignored) {}
            }
        }
        Utils.Proc ps = Utils.ps(PS_SNAPSHOT, 90);
        for (String line : Utils.lines(ps.out())) {
            String[] f = line.split("\t", -1);
            if (f.length < 2) continue;
            switch (f[0]) {
                case "U" -> {
                    if (f.length >= 2) {
                        s.uninstallKeys.add(f[1]);
                        if (f.length >= 3) s.uninstallNames.put(f[1], f[2].trim());
                    }
                }
                case "K" -> { if (f.length >= 2) s.softwareKeys.add(f[1]); }
                case "R" -> {
                    if (f.length >= 5) {
                        String key = f[1] + "|" + f[2] + "|" + f[3];
                        s.runValues.add(key);
                        s.runCommands.put(key, f[4]);
                    }
                }
                case "S" -> { if (f.length >= 2) s.services.add(f[1]); }
                case "T" -> { if (f.length >= 2) s.tasks.add(f[1]); }
                default -> {}
            }
        }
        return s;
    }

    /** Разница между снимками: что появилось после установки. */
    public static Record diff(Snapshot before, Snapshot after, String installerPath, String programHint) {
        Record r = new Record();
        r.installer = installerPath == null ? "" : installerPath;
        r.created = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        for (String d : after.dirs) if (!before.dirs.contains(d)) r.dirs.add(d);
        for (String f : after.topFiles) if (!before.topFiles.contains(f)) r.files.add(f);
        for (String l : after.shortcuts) if (!before.shortcuts.contains(l)) r.shortcuts.add(l);
        for (String k : after.softwareKeys) if (!before.softwareKeys.contains(k)) r.regKeys.add(k);
        for (String u : after.uninstallKeys) if (!before.uninstallKeys.contains(u)) r.uninstallKeys.add(u);
        for (String v : after.runValues) if (!before.runValues.contains(v)) r.runValues.add(v);
        for (String s : after.services) if (!before.services.contains(s)) r.services.add(s);
        for (String t : after.tasks) if (!before.tasks.contains(t)) r.tasks.add(t);
        String name = "";
        for (String u : r.uninstallKeys) {
            String dn = after.uninstallNames.get(u);
            if (dn != null && !dn.isBlank()) { name = dn; break; }
        }
        if (name.isEmpty()) {
            if (programHint != null && !programHint.isBlank()) name = programHint;
            else if (installerPath != null && !installerPath.isBlank()) {
                String fn = Path.of(installerPath).getFileName().toString();
                int dot = fn.lastIndexOf('.');
                name = dot > 0 ? fn.substring(0, dot) : fn;
            } else name = "Установка";
        }
        r.programName = name;
        return r;
    }

    public static boolean isEmpty(Record r) {
        return r.dirs.isEmpty() && r.files.isEmpty() && r.shortcuts.isEmpty() && r.regKeys.isEmpty()
                && r.uninstallKeys.isEmpty() && r.runValues.isEmpty() && r.services.isEmpty() && r.tasks.isEmpty();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\t", " ").replace("\r", " ").replace("\n", " ").trim();
    }

    public static Record save(Record r) throws IOException {
        Path dir = installsDir();
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String base = (stamp + " " + clean(r.programName)).replaceAll("[\\\\/:*?\"<>|]", "_");
        if (base.length() > 70) base = base.substring(0, 70);
        r.id = base;
        StringBuilder sb = new StringBuilder();
        sb.append("program=").append(clean(r.programName)).append('\n');
        sb.append("installer=").append(clean(r.installer)).append('\n');
        sb.append("created=").append(clean(r.created)).append('\n');
        for (String p : r.dirs) sb.append("D\t").append(clean(p)).append('\n');
        for (String p : r.files) sb.append("F\t").append(clean(p)).append('\n');
        for (String p : r.shortcuts) sb.append("L\t").append(clean(p)).append('\n');
        for (String p : r.regKeys) sb.append("K\t").append(clean(p)).append('\n');
        for (String p : r.uninstallKeys) sb.append("U\t").append(clean(p)).append('\n');
        for (String p : r.runValues) sb.append("R\t").append(clean(p)).append('\n');
        for (String p : r.services) sb.append("S\t").append(clean(p)).append('\n');
        for (String p : r.tasks) sb.append("T\t").append(clean(p)).append('\n');
        Files.writeString(dir.resolve(base + ".txt"), sb.toString(), StandardCharsets.UTF_8);
        return r;
    }

    private static Record load(Path f) throws IOException {
        Record r = new Record();
        r.id = f.getFileName().toString().replaceFirst("\\.txt$", "");
        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            if (line.startsWith("program=")) r.programName = line.substring(8);
            else if (line.startsWith("installer=")) r.installer = line.substring(10);
            else if (line.startsWith("created=")) r.created = line.substring(8);
            else if (line.length() > 2 && line.charAt(1) == '\t') {
                String v = line.substring(2);
                switch (line.charAt(0)) {
                    case 'D' -> r.dirs.add(v);
                    case 'F' -> r.files.add(v);
                    case 'L' -> r.shortcuts.add(v);
                    case 'K' -> r.regKeys.add(v);
                    case 'U' -> r.uninstallKeys.add(v);
                    case 'R' -> r.runValues.add(v);
                    case 'S' -> r.services.add(v);
                    case 'T' -> r.tasks.add(v);
                    default -> {}
                }
            }
        }
        return r;
    }

    public static List<Record> list() {
        List<Record> res = new ArrayList<>();
        Path dir = installsDir();
        if (!Files.isDirectory(dir)) return res;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.txt")) {
            for (Path f : ds) {
                try { res.add(load(f)); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        res.sort(Comparator.comparing((Record r) -> r.id == null ? "" : r.id).reversed());
        return res;
    }

    private static Path fileOf(Record r) {
        return installsDir().resolve(r.id + ".txt");
    }

    public static void deleteRecord(Record r) {
        try { if (r.id != null) Files.deleteIfExists(fileOf(r)); } catch (Exception ignored) {}
    }

    public static Path exportDir() {
        return installsDir();
    }

    // ------------------------------------------------------------ запомненный снимок ПК

    private static Path snapshotsDir() {
        return AppData.dataDir().resolve("snapshots");
    }

    public static Path snapshotDir() {
        return snapshotsDir();
    }

    /** Файл сохранённого исходного снимка ПК для сравнения «было → стало». */
    public static Path snapshotFile() {
        return snapshotsDir().resolve("pc-snapshot.txt");
    }

    public static boolean hasSnapshot() {
        return Files.isRegularFile(snapshotFile());
    }

    /** Сохраняет снимок ПК (исходную точку) в data\snapshots\pc-snapshot.txt. */
    public static Path saveSnapshot(Snapshot s) throws IOException {
        Path dir = snapshotsDir();
        Files.createDirectories(dir);
        if (s.created == null || s.created.isBlank()) s.created = LocalDateTime.now().format(TIME_FMT);
        StringBuilder sb = new StringBuilder();
        sb.append("created=").append(clean(s.created)).append('\n');
        for (String p : s.dirs) sb.append("D\t").append(clean(p)).append('\n');
        for (String p : s.topFiles) sb.append("F\t").append(clean(p)).append('\n');
        for (String p : s.shortcuts) sb.append("L\t").append(clean(p)).append('\n');
        for (String p : s.softwareKeys) sb.append("K\t").append(clean(p)).append('\n');
        for (String p : s.uninstallKeys) sb.append("U\t").append(clean(p)).append('\t')
                .append(clean(s.uninstallNames.getOrDefault(p, ""))).append('\n');
        for (String p : s.runValues) sb.append("R\t").append(clean(p)).append('\t')
                .append(clean(s.runCommands.getOrDefault(p, ""))).append('\n');
        for (String p : s.services) sb.append("S\t").append(clean(p)).append('\n');
        for (String p : s.tasks) sb.append("T\t").append(clean(p)).append('\n');
        Path tmp = dir.resolve("pc-snapshot.tmp");
        Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
        Path f = snapshotFile();
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
        return f;
    }

    /** Загружает сохранённый снимок ПК из data\snapshots\pc-snapshot.txt. */
    public static Snapshot loadSnapshot() throws IOException {
        Path f = snapshotFile();
        if (!Files.isRegularFile(f)) throw new IOException("Снимок ПК ещё не сделан");
        Snapshot s = new Snapshot();
        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            if (line.startsWith("created=")) { s.created = line.substring(8).trim(); continue; }
            if (line.length() < 3 || line.charAt(1) != '\t') continue;
            String[] f2 = line.split("\t", -1);
            String v = f2.length >= 2 ? f2[1] : "";
            switch (line.charAt(0)) {
                case 'D' -> s.dirs.add(v);
                case 'F' -> s.topFiles.add(v);
                case 'L' -> s.shortcuts.add(v);
                case 'K' -> s.softwareKeys.add(v);
                case 'U' -> {
                    s.uninstallKeys.add(v);
                    if (f2.length >= 3) s.uninstallNames.put(v, f2[2]);
                }
                case 'R' -> {
                    s.runValues.add(v);
                    if (f2.length >= 3) s.runCommands.put(v, f2[2]);
                }
                case 'S' -> s.services.add(v);
                case 'T' -> s.tasks.add(v);
                default -> {}
            }
        }
        return s;
    }

    /** Короткое описание сохранённого снимка для интерфейса; пустая строка — снимка нет. */
    public static String snapshotInfo() {
        try {
            Snapshot s = loadSnapshot();
            String when = s.created == null || s.created.isBlank() ? "—" : s.created;
            return "снимок от " + when
                    + " · папок: " + s.dirs.size() + ", файлов: " + s.topFiles.size()
                    + ", ярлыков: " + s.shortcuts.size() + ", программ: " + s.uninstallKeys.size()
                    + ", ключей: " + s.softwareKeys.size() + ", автозагрузки: " + s.runValues.size()
                    + ", служб: " + s.services.size() + ", задач: " + s.tasks.size();
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------ запуск установщика

    /** Запускает установщик и ждёт его завершения. Для .msi используется msiexec /i. */
    public static String runInstaller(String installerPath) {
        String low = installerPath.toLowerCase(Locale.ROOT);
        List<String> cmd = low.endsWith(".msi")
                ? List.of("msiexec.exe", "/i", installerPath)
                : List.of(installerPath);
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            Process p = pb.start();
            int code = p.waitFor();
            return "Установщик завершился (код " + code + ").";
        } catch (Exception e) {
            String msg = String.valueOf(e.getMessage());
            String lowMsg = msg.toLowerCase(Locale.ROOT);
            if (lowMsg.contains("740") || lowMsg.contains("elevation") || lowMsg.contains("admin") || lowMsg.contains("от имени администратора")) {
                // установщику нужны права администратора — запускаем через UAC-запрос
                String script = "$p = Start-Process -FilePath " + Utils.psq(installerPath) + " -Verb RunAs -PassThru -Wait; "
                        + "if ($p -ne $null) { Write-Output ('OK ' + $p.ExitCode) } else { Write-Output 'CANCEL' }";
                Utils.Proc r = Utils.ps(script, 3600);
                String o = r.out().trim();
                if (o.startsWith("OK")) return "Установщик завершился (код " + o.substring(3).trim() + ").";
                return "Установщик не запущен (запрос прав администратора отклонён или окно закрыто).";
            }
            return "Не удалось запустить установщик: " + msg;
        }
    }

    // ------------------------------------------------------------ полное удаление по записи

    private static final Set<String> PROTECTED_DIRS = new HashSet<>();

    private static void initProtected() {
        if (!PROTECTED_DIRS.isEmpty()) return;
        for (String s : new String[]{
                Windows.env("SystemRoot", "C:\\Windows"),
                Windows.env("ProgramFiles", "C:\\Program Files"),
                Windows.env("ProgramFiles(x86)", ""),
                Windows.env("ProgramData", ""),
                Windows.env("LOCALAPPDATA", ""),
                Windows.env("APPDATA", ""),
                Windows.env("USERPROFILE", ""),
                Windows.env("PUBLIC", ""),
                AppData.home().toString(),
                AppData.dataDir().toString()
        }) {
            if (s != null && !s.isBlank()) {
                try { PROTECTED_DIRS.add(Path.of(s).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT)); }
                catch (Exception ignored) {}
            }
        }
        String appdata = Windows.env("APPDATA", "");
        if (!appdata.isBlank()) {
            PROTECTED_DIRS.add(Path.of(appdata, "Microsoft", "Windows", "Start Menu", "Programs").toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT));
        }
        String local = Windows.env("LOCALAPPDATA", "");
        if (!local.isBlank()) PROTECTED_DIRS.add(Path.of(local, "Programs").toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT));
        PROTECTED_DIRS.add(Windows.env("PUBLIC", "C:\\Users\\Public") + "\\Desktop");
    }

    private static boolean safeDirToDelete(String dir) {
        initProtected();
        try {
            Path p = Path.of(dir).toAbsolutePath().normalize();
            String sp = p.toString().toLowerCase(Locale.ROOT);
            if (ProtectIsBad(sp, p)) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean ProtectIsBad(String sp, Path p) {
        if (PROTECTED_DIRS.contains(sp)) return true;
        if (p.getParent() == null) return true;
        for (String prot : PROTECTED_DIRS) {
            if (prot.startsWith(sp + "\\")) return true; // папка содержит защищённую (например, корень диска)
        }
        // не трогаем папку, в которой лежит сама программа PC Care
        String home = AppData.home().toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        if (home.equals(sp) || home.startsWith(sp + "\\")) return true;
        return false;
    }

    private static void deleteRegKey(String regPath, Path session, StringBuilder log) {
        try {
            if (regPath.startsWith("HKLM") && !Utils.isAdmin()) {
                log.append("[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Ключ реестра не удалён: ").append(regPath).append("\n");
                return;
            }
            Path bak = session.resolve("install-reg-" + Integer.toHexString((regPath + System.nanoTime()).hashCode()) + ".reg");
            Utils.Proc ex = Utils.run(List.of("reg.exe", "export", regPath, bak.toString(), "/y"), 25);
            if (!ex.ok() || !Files.exists(bak)) {
                String eo = ex.out().toLowerCase(Locale.ROOT);
                if (eo.contains("отказано") || eo.contains("denied") || eo.contains("access")) {
                    log.append("[ОШИБКА] Ключ реестра защищён или недоступен: ").append(regPath).append("\n");
                } else {
                    // ключа уже нет
                    log.append("[НЕТ] Ключ реестра отсутствует: ").append(regPath).append("\n");
                }
                return;
            }
            Utils.Proc del = Utils.run(List.of("reg.exe", "delete", regPath, "/f"), 25);
            if (del.ok()) log.append("[OK] Ключ реестра удалён (копия .reg сохранена): ").append(regPath).append("\n");
            else log.append("[ОШИБКА] Ключ реестра не удалён: ").append(regPath).append(" — ").append(del.out().trim()).append("\n");
        } catch (Exception e) {
            log.append("[ОШИБКА] ").append(regPath).append(" — ").append(e.getMessage()).append("\n");
        }
    }

    /** Полное удаление по записи об установке: реестр, автозагрузка, службы, задачи, ярлыки, файлы, папки. */
    public static String uninstallByRecord(Record r, Path session) {
        return uninstallByRecord(r, session, null);
    }

    /** То же с сообщениями о ходе: какой объект удаляется сейчас. */
    public static String uninstallByRecord(Record r, Path session, ProgressSink sink) {
        StringBuilder log = new StringBuilder();
        log.append("=== Полное удаление по записи: ").append(r.programName).append(" ===\n");
        if (r.dirs.isEmpty() && r.files.isEmpty() && r.shortcuts.isEmpty() && r.regKeys.isEmpty()
                && r.uninstallKeys.isEmpty() && r.runValues.isEmpty() && r.services.isEmpty() && r.tasks.isEmpty()) {
            log.append("В записи нет объектов для удаления.\n");
            if (sink != null) sink.info("В записи нет объектов для удаления.");
            deleteRecord(r);
            return log.toString();
        }
        int total = r.services.size() + r.tasks.size() + r.runValues.size()
                + r.uninstallKeys.size() + r.regKeys.size()
                + r.shortcuts.size() + r.files.size() + r.dirs.size();
        int done = 0;
        // 1. Службы: остановить и удалить
        for (String sv : r.services) {
            if (sink != null) sink.step(++done, total, "Удаляется служба: " + sv);
            if (!Utils.isAdmin()) { log.append("[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Служба не удалена: ").append(sv).append("\n"); continue; }
            Utils.run(List.of("sc.exe", "stop", sv), 30);
            Utils.Proc d = Utils.run(List.of("sc.exe", "delete", sv), 30);
            log.append(d.ok() ? "[OK] Служба удалена: " + sv + "\n" : "[ОШИБКА] Служба не удалена: " + sv + " — " + d.out().trim() + "\n");
        }
        // 2. Задачи планировщика
        for (String t : r.tasks) {
            if (sink != null) sink.step(++done, total, "Удаляется задача планировщика: " + t);
            Utils.Proc d = Utils.run(List.of("schtasks.exe", "/delete", "/tn", t, "/f"), 30);
            log.append(d.ok() ? "[OK] Задача планировщика удалена: " + t + "\n" : "[ОШИБКА] Задача не удалена: " + t + " — " + d.out().trim() + "\n");
        }
        // 3. Автозагрузка (значения Run)
        for (String rv : r.runValues) {
            String[] f = rv.split("\\|", 3);
            if (f.length < 3) continue;
            if (sink != null) sink.step(++done, total, "Удаляется автозагрузка: " + f[2]);
            String keyPath = f[0] + "\\" + f[1];
            if (f[0].equalsIgnoreCase("HKLM") && !Utils.isAdmin()) { log.append("[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Автозагрузка не удалена: ").append(rv).append("\n"); continue; }
            Utils.run(List.of("reg.exe", "export", keyPath, session.resolve("install-run-" + Integer.toHexString(rv.hashCode()) + ".reg").toString(), "/y"), 25);
            Utils.Proc d = Utils.run(List.of("reg.exe", "delete", keyPath, "/v", f[2], "/f"), 25);
            log.append(d.ok() ? "[OK] Автозагрузка удалена: " + f[2] + "\n" : "[ОШИБКА] Автозагрузка не удалена: " + f[2] + " — " + d.out().trim() + "\n");
        }
        // 4. Ключи Uninstall и Software
        for (String u : r.uninstallKeys) {
            if (sink != null) sink.step(++done, total, "Удаляется запись «Программы и компоненты»: " + u);
            deleteRegKey(u, session, log);
        }
        for (String k : r.regKeys) {
            if (sink != null) sink.step(++done, total, "Удаляется ключ реестра: " + k);
            deleteRegKey(k, session, log);
        }
        // 5. Ярлыки
        for (String l : r.shortcuts) {
            if (sink != null) sink.step(++done, total, "Удаляется ярлык: " + l);
            try {
                Path lp = Path.of(l);
                if (!Files.exists(lp)) { log.append("[НЕТ] Ярлык отсутствует: ").append(l).append("\n"); continue; }
                UnlockDelete.Result dr = UnlockDelete.deleteFile(lp, sink, log);
                if (dr.deleted > 0) {
                    log.append("[OK] Ярлык удалён: ").append(l).append("\n");
                    AppData.history("Удалён ярлык: " + l);
                } else if (dr.hasDeferred()) {
                    log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] Ярлык ").append(l).append(" — будет удалён после перезагрузки\n");
                    AppData.history("Удаление ярлыка после перезагрузки: " + l);
                } else if (dr.failed > 0) {
                    log.append("[ОШИБКА] Ярлык: ").append(l).append(" — не удалось удалить (занят или нет прав)\n");
                } else {
                    log.append("[НЕТ] Ярлык отсутствует: ").append(l).append("\n");
                }
            } catch (Exception e) { log.append("[ОШИБКА] Ярлык: ").append(l).append(" — ").append(e.getMessage()).append("\n"); }
        }
        // 6. Файлы верхнего уровня
        for (String f : r.files) {
            if (sink != null) sink.step(++done, total, "Удаляется файл: " + f);
            try {
                Path fp = Path.of(f);
                if (!Files.exists(fp)) { log.append("[НЕТ] Файл отсутствует: ").append(f).append("\n"); continue; }
                UnlockDelete.Result dr = UnlockDelete.deleteFile(fp, sink, log);
                if (dr.deleted > 0) {
                    log.append("[OK] Файл удалён: ").append(f).append("\n");
                    AppData.history("Удалён файл установки: " + f);
                } else if (dr.hasDeferred()) {
                    log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] Файл ").append(f).append(" — будет удалён после перезагрузки\n");
                    AppData.history("Удаление файла после перезагрузки: " + f);
                } else if (dr.failed > 0) {
                    log.append("[ОШИБКА] Файл: ").append(f).append(" — не удалось удалить (занят или нет прав)\n");
                } else {
                    log.append("[НЕТ] Файл отсутствует: ").append(f).append("\n");
                }
            } catch (Exception e) { log.append("[ОШИБКА] Файл: ").append(f).append(" — ").append(e.getMessage()).append("\n"); }
        }
        // 7. Папки (рекурсивно)
        for (String d : r.dirs) {
            if (sink != null) sink.step(++done, total, "Удаляется папка: " + d);
            try {
                Path dir = Path.of(d);
                if (!Files.exists(dir)) { log.append("[НЕТ] Папка уже отсутствует: ").append(d).append("\n"); continue; }
                if (!safeDirToDelete(d)) {
                    log.append("[ПРОПУЩЕНО] Папка защищена или содержит важные данные: ").append(d).append("\n");
                    continue;
                }
                UnlockDelete.Result dr = UnlockDelete.deleteTree(dir, sink, log);
                if (dr.handledAll()) {
                    log.append("[OK] Папка удалена (").append(dr.deleted).append(" объектов): ").append(d).append("\n");
                    if (dr.hasDeferred()) {
                        log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] ").append(dr.deferred())
                                .append(" объектов папки будут удалены после перезагрузки: ").append(d).append("\n");
                    }
                    AppData.history("Удалена папка установки: " + d);
                } else {
                    log.append("[ОШИБКА] Папка: ").append(d).append(" — удалено ").append(dr.deleted)
                            .append(", не удалось ").append(dr.failed).append(" объектов\n");
                }
            } catch (Exception e) {
                log.append("[ОШИБКА] Папка: ").append(d).append(" — ").append(e.getMessage()).append("\n");
            }
        }
        if (uninstallLogHasFailures(log.toString())) {
            if (r.id != null && !r.id.isBlank()) {
                log.append("Удалено не всё: запись об установке сохранена в data\\installs для повтора. Запустите PC Care от администратора и повторите удаление.\n");
            } else {
                log.append("Удалено не всё: часть объектов осталась (нужны права администратора или объект занят/защищён). Запустите PC Care от администратора и повторите.\n");
            }
        } else {
            deleteRecord(r);
            if (r.id != null && !r.id.isBlank()) log.append("Запись об установке удалена.\n");
            else log.append("Все записанные объекты удалены.\n");
        }
        return log.toString();
    }

    /** Есть ли в отчёте об удалении неудачные или пропущенные операции. */
    public static boolean uninstallLogHasFailures(String log) {
        return log != null && (log.contains("[ОШИБКА]") || log.contains("[НУЖНЫ ПРАВА АДМИНИСТРАТОРА]") || log.contains("[ПРОПУЩЕНО]"));
    }

    /** Если программа удаляется другим способом — снести и её запись установки, если она есть. */
    public static String removeByProgram(WinSoftware.Program p, Path session) {
        StringBuilder log = new StringBuilder();
        for (Record r : list()) {
            boolean match = r.programName != null && r.programName.equalsIgnoreCase(p.name);
            if (!match && p.installLocation != null && !p.installLocation.isBlank()) {
                String loc = p.installLocation.trim().toLowerCase(Locale.ROOT);
                for (String d : r.dirs) {
                    if (d.toLowerCase(Locale.ROOT).equals(loc)) { match = true; break; }
                }
            }
            if (match) {
                log.append("Удаление по записи об установке:\n");
                log.append(uninstallByRecord(r, session));
            }
        }
        return log.toString();
    }
}

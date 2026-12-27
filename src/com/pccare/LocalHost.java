package com.pccare;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * «Локальный хост» (localhost): кто работает на компьютере, какие программы слушают порты
 * и держат соединения на localhost, история localhost, карантин файлов и запрет входа
 * через брандмауэр Windows. Все журналы и карантин хранятся только в data.
 */
public final class LocalHost {
    private LocalHost() {}

    public static final class Conn {
        public final String proto, localAddr, remoteAddr, state;
        public final int localPort, remotePort, pid;
        public final String procName, path, company, cmdline;

        public Conn(String proto, String localAddr, int localPort, String remoteAddr, int remotePort,
                    String state, int pid, String procName, String path, String company, String cmdline) {
            this.proto = proto;
            this.localAddr = localAddr;
            this.localPort = localPort;
            this.remoteAddr = remoteAddr;
            this.remotePort = remotePort;
            this.state = state;
            this.pid = pid;
            this.procName = procName == null ? "" : procName;
            this.path = path == null ? "" : path;
            this.company = company == null ? "" : company;
            this.cmdline = cmdline == null ? "" : cmdline;
        }

        public boolean listening() { return "Listen".equalsIgnoreCase(state); }
        public boolean loopbackLocal() { return isLoopback(localAddr); }
        public boolean loopbackRemote() { return isLoopback(remoteAddr); }
        public boolean allInterfaces() { return "0.0.0.0".equals(localAddr) || "::".equals(localAddr) || "*".equals(localAddr); }

        public String localText() {
            return (loopbackLocal() ? "localhost" : (allInterfaces() ? "все интерфейсы" : localAddr)) + ":" + localPort;
        }

        public String stateText() {
            if (listening()) return "слушает";
            if ("Established".equalsIgnoreCase(state)) return "подключено";
            if ("TimeWait".equalsIgnoreCase(state) || "CloseWait".equalsIgnoreCase(state)) return "закрывается";
            return state == null || state.isEmpty() ? "" : state;
        }

        public String key() {
            return proto + "|" + localAddr + "|" + localPort + "|" + remoteAddr + "|" + remotePort + "|" + state + "|" + pid;
        }
    }

    public static final class UserRow {
        public final String name, lastLogon;
        public final boolean enabled;

        public UserRow(String name, boolean enabled, String lastLogon) {
            this.name = name;
            this.enabled = enabled;
            this.lastLogon = lastLogon == null ? "" : lastLogon;
        }
    }

    public static final class Info {
        public String currentUser = "";
        public final List<UserRow> accounts = new ArrayList<>();
        public final List<String> sessions = new ArrayList<>();
        public final List<Conn> connections = new ArrayList<>();
    }

    public static final class HistItem {
        public final String proto, process, path, first, last;
        public final int port, count;

        public HistItem(String proto, int port, String process, String path, String first, String last, int count) {
            this.proto = proto;
            this.port = port;
            this.process = process == null ? "" : process;
            this.path = path == null ? "" : path;
            this.first = first;
            this.last = last;
            this.count = count;
        }
    }

    public static final class QuarantineItem {
        public final String quarantined;  // имя файла в папке карантина
        public final Path file;
        public final String original, when;
        public final long size;

        public QuarantineItem(String quarantined, Path file, String original, String when, long size) {
            this.quarantined = quarantined;
            this.file = file;
            this.original = original;
            this.when = when;
            this.size = size;
        }
    }

    private static boolean isLoopback(String addr) {
        if (addr == null) return false;
        String a = addr.trim().toLowerCase(Locale.ROOT);
        return a.startsWith("127.") || a.equals("::1") || a.equals("localhost");
    }

    private static final Set<String> PROTECTED_PROCS = Set.of(
            "system", "smss", "csrss", "wininit", "services", "lsass", "winlogon", "svchost", "spoolsv",
            "dashost", "wudfhost", "msmpeng", "mpdefendercoreservice", "securityhealthservice", "lsaiso", "registry");

    /** Системный процесс, который нельзя завершать и удалять из этого раздела. */
    public static boolean protectedConn(Conn c) {
        if (c.pid <= 4) return true;
        String n = c.procName.toLowerCase(Locale.ROOT);
        if (n.endsWith(".exe")) n = n.substring(0, n.length() - 4);
        return PROTECTED_PROCS.contains(n);
    }

    private static final String PS_LOCALHOST = """
            function Clean($x) { return ((([string]$x) -replace "`t", " ") -replace "`r", " ") -replace "`n", " " }
            $info = @{}
            try {
              Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | ForEach-Object {
                try {
                  $pr = $_
                  $pth = [string]$pr.ExecutablePath
                  $co = ''
                  if ($pth -ne '') { try { $co = [string]([System.Diagnostics.FileVersionInfo]::GetVersionInfo($pth)).CompanyName } catch {} }
                  $info[[int]$pr.ProcessId] = @{ name = [string]$pr.Name; path = $pth; cmd = [string]$pr.CommandLine; co = $co }
                } catch {}
              }
            } catch {}
            try { Write-Output ("ME`t" + (Clean ([Security.Principal.WindowsIdentity]::GetCurrent().Name))) } catch {}
            try {
              Get-LocalUser -ErrorAction SilentlyContinue | ForEach-Object {
                $ll = ''
                try { if ($_.LastLogon -ne $null) { $ll = ([datetime]$_.LastLogon).ToString('dd.MM.yyyy HH:mm') } } catch {}
                Write-Output ("U`t" + (Clean $_.Name) + "`t" + [string]$_.Enabled + "`t" + $ll)
              }
            } catch {}
            try { query user 2>$null | ForEach-Object { Write-Output ("S`t" + (Clean $_)) } } catch {}
            try {
              Get-NetTCPConnection -ErrorAction SilentlyContinue | ForEach-Object {
                $c = $_
                $p2 = [int]$c.OwningProcess
                $nm = ''; $pth = ''; $co = ''; $cm = ''
                if ($info.ContainsKey($p2)) { $x = $info[$p2]; $nm = $x.name; $pth = $x.path; $co = $x.co; $cm = $x.cmd }
                Write-Output ("C`tTCP`t" + (Clean $c.LocalAddress) + "`t" + $c.LocalPort + "`t" + (Clean $c.RemoteAddress) + "`t" + $c.RemotePort + "`t" + (Clean $c.State) + "`t" + $p2 + "`t" + (Clean $nm) + "`t" + (Clean $pth) + "`t" + (Clean $co) + "`t" + (Clean $cm))
              }
            } catch {}
            try {
              Get-NetUDPEndpoint -ErrorAction SilentlyContinue | ForEach-Object {
                $c = $_
                $p2 = [int]$c.OwningProcess
                $nm = ''; $pth = ''; $co = ''; $cm = ''
                if ($info.ContainsKey($p2)) { $x = $info[$p2]; $nm = $x.name; $pth = $x.path; $co = $x.co; $cm = $x.cmd }
                Write-Output ("C`tUDP`t" + (Clean $c.LocalAddress) + "`t" + $c.LocalPort + "`t`t0`tListen`t" + $p2 + "`t" + (Clean $nm) + "`t" + (Clean $pth) + "`t" + (Clean $co) + "`t" + (Clean $cm))
              }
            } catch {}
            """;

    /** Опрос: пользователи, сессии, слушатели и соединения localhost. */
    public static Info scan() {
        Info info = new Info();
        Set<String> seen = new LinkedHashSet<>();
        Utils.Proc r = Utils.ps(PS_LOCALHOST, 45);
        for (String line : Utils.lines(r.out())) {
            if (line.startsWith("ME\t")) {
                info.currentUser = line.substring(3).trim();
            } else if (line.startsWith("U\t")) {
                String[] f = Utils.tabs(line, 4);
                String nm = f[1].trim();
                if (nm.isEmpty()) continue;
                info.accounts.add(new UserRow(nm, "True".equalsIgnoreCase(f[2].trim()), f[3].trim()));
            } else if (line.startsWith("S\t")) {
                String s = line.substring(2).replace(">", " ").replaceAll("\\s+", " ").trim();
                if (s.isEmpty()) continue;
                String up = s.toUpperCase(Locale.ROOT);
                if (up.startsWith("USERNAME") || up.contains("SESSIONNAME") || up.contains("IDLE TIME")) continue;
                info.sessions.add(s);
            } else if (line.startsWith("C\t")) {
                String[] f = Utils.tabs(line, 12);
                String proto = f[1].trim();
                String laddr = f[2].trim();
                int lport = parseInt(f[3].trim());
                String raddr = f[4].trim();
                int rport = parseInt(f[5].trim());
                String state = f[6].trim();
                int pid = parseInt(f[7].trim());
                String nm = f[8].trim(), path = f[9].trim(), co = f[10].trim(), cmd = f[11].trim();
                Conn c = new Conn(proto, laddr, lport, raddr, rport, state, pid, nm, path, co, cmd);
                // показываем слушателей и соединения, где хотя бы один конец — localhost
                boolean show = c.listening() || c.loopbackLocal() || c.loopbackRemote() || c.allInterfaces();
                if (!show) continue;
                if (seen.add(c.key())) info.connections.add(c);
            }
        }
        info.connections.sort(Comparator
                .comparing((Conn c) -> !c.listening())
                .thenComparing(c -> !c.loopbackLocal() && !c.loopbackRemote())
                .thenComparing(c -> c.localPort)
                .thenComparing(c -> c.procName.toLowerCase(Locale.ROOT)));
        return info;
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    // ------------------------------------------------------------ история localhost

    public static Path historyFile() {
        return AppData.dataDir().resolve("localhost-history.log");
    }

    private static final DateTimeFormatter HIST_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Записывает слушателей в историю localhost (одна строка на слушателя за скан). */
    public static void recordHistory(List<Conn> conns) {
        StringBuilder add = new StringBuilder();
        String now = LocalDateTime.now().format(HIST_FMT);
        Set<String> once = new LinkedHashSet<>();
        for (Conn c : conns) {
            if (!c.listening()) continue;
            if (c.localPort <= 0) continue;
            String proc = c.procName.isEmpty() ? "неизвестный процесс" : c.procName;
            String key = c.proto + "|" + c.localPort + "|" + proc + "|" + c.path;
            if (!once.add(key)) continue;
            add.append(now).append('\t').append(c.proto).append('\t').append(c.localPort).append('\t')
                    .append(proc.replace('\t', ' ')).append('\t').append(c.path.replace('\t', ' ')).append('\n');
        }
        if (add.length() == 0) return;
        try {
            Path f = historyFile();
            Files.createDirectories(f.getParent());
            Files.writeString(f, add.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            trimHistory(f, 4000);
        } catch (Exception ignored) {}
    }

    private static void trimHistory(Path f, int max) {
        try {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            if (lines.size() > max) {
                Files.writeString(f, String.join("\n", lines.subList(lines.size() - max, lines.size())) + "\n", StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
    }

    /** История localhost: сгруппировано по программе/порту, с первой и последней датой. */
    public static List<HistItem> history() {
        Map<String, HistItem> map = new LinkedHashMap<>();
        Map<String, String[]> acc = new LinkedHashMap<>();
        try {
            Path f = historyFile();
            if (!Files.isRegularFile(f)) return new ArrayList<>();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                String when = p[0].trim(), proto = p[1].trim(), port = p[2].trim(), proc = p[3].trim(), path = p[4].trim();
                String key = proto + "|" + port + "|" + proc + "|" + path;
                String[] a = acc.get(key);
                if (a == null) acc.put(key, new String[]{when, when, "1"});
                else { a[1] = when; a[2] = String.valueOf(Integer.parseInt(a[2]) + 1); }
            }
        } catch (Exception ignored) {}
        for (Map.Entry<String, String[]> en : acc.entrySet()) {
            String[] k = en.getKey().split("\\|", -1);
            String[] a = en.getValue();
            if (k.length < 4) continue;
            map.put(en.getKey(), new HistItem(k[0], parseInt(k[1]), k[2], k[3], a[0], a[1], parseInt(a[2])));
        }
        List<HistItem> res = new ArrayList<>(map.values());
        res.sort((x, y) -> y.last.compareTo(x.last));
        return res;
    }

    public static boolean clearHistory() {
        try { return Files.deleteIfExists(historyFile()) || true; }
        catch (Exception e) { return false; }
    }

    /** Очистить журнал действий PC Care (history.log). */
    public static boolean clearJournal() {
        try {
            Path f = AppData.historyFile();
            if (!Files.exists(f)) return true;
            Files.writeString(f, "", StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ карантин

    public static Path quarantineDir() {
        Path p = AppData.dataDir().resolve("quarantine");
        try { Files.createDirectories(p); } catch (Exception ignored) {}
        return p;
    }

    private static Path quarantineManifest() {
        return quarantineDir().resolve("manifest.txt");
    }

    /** Перемещает файлы в карантин (папка data\quarantine). Возвращает текстовый отчёт. */
    public static String quarantineFiles(List<String> paths, String reason) {
        StringBuilder log = new StringBuilder();
        Path qdir = quarantineDir();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        for (String s : paths) {
            try {
                Path src = Path.of(s);
                if (!Files.isRegularFile(src)) { log.append("[НЕТ] Файл не найден: ").append(s).append("\n"); continue; }
                if (s.toLowerCase(Locale.ROOT).startsWith(qdir.toString().toLowerCase(Locale.ROOT))) { log.append("[ПРОПУСК] Файл уже в карантине.\n"); continue; }
                String base = src.getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
                String qname = stamp + "_" + base;
                Path dst = qdir.resolve(qname);
                int n = 1;
                while (Files.exists(dst)) dst = qdir.resolve(stamp + "_" + (n++) + "_" + base);
                try {
                    Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception ex) {
                    Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                    Files.deleteIfExists(src);
                }
                String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
                Files.writeString(quarantineManifest(),
                        dst.getFileName() + "\t" + s.replace("\t", " ") + "\t" + now + "\n",
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                AppData.history("Файл в карантин: " + s + (reason == null || reason.isBlank() ? "" : " (" + reason + ")"));
                log.append("[OK] В карантин: ").append(s).append(" → ").append(dst.getFileName()).append("\n");
            } catch (Exception e) {
                log.append("[ОШИБКА] ").append(s).append(" — ").append(e.getMessage()).append("\n");
            }
        }
        return log.toString();
    }

    public static List<QuarantineItem> quarantineList() {
        List<QuarantineItem> res = new ArrayList<>();
        Path man = quarantineManifest();
        if (!Files.isRegularFile(man)) return res;
        try {
            for (String line : Files.readAllLines(man, StandardCharsets.UTF_8)) {
                String[] f = line.split("\t", -1);
                if (f.length < 3) continue;
                Path file = quarantineDir().resolve(f[0]);
                if (!Files.isRegularFile(file)) continue;
                long size = 0;
                try { size = Files.size(file); } catch (Exception ignored) {}
                res.add(new QuarantineItem(f[0], file, f[1], f[2], size));
            }
        } catch (Exception ignored) {}
        return res;
    }

    private static void rewriteManifest(List<QuarantineItem> keep) {
        StringBuilder sb = new StringBuilder();
        for (QuarantineItem q : keep) {
            sb.append(q.quarantined).append('\t').append(q.original).append('\t').append(q.when).append('\n');
        }
        try { Files.writeString(quarantineManifest(), sb.toString(), StandardCharsets.UTF_8); } catch (Exception ignored) {}
    }

    public static String restoreQuarantine(QuarantineItem item) {
        try {
            Path target = Path.of(item.original);
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            if (Files.exists(target)) return "Файл уже существует по исходному пути: " + item.original;
            Files.move(item.file, target, StandardCopyOption.REPLACE_EXISTING);
            rewriteManifest(without(item));
            AppData.history("Файл возвращён из карантина: " + item.original);
            return "Файл возвращён: " + item.original;
        } catch (Exception e) {
            return "Не удалось вернуть файл: " + e.getMessage();
        }
    }

    public static String deleteQuarantine(QuarantineItem item) {
        try {
            Files.deleteIfExists(item.file);
            rewriteManifest(without(item));
            AppData.history("Файл удалён из карантина: " + item.original);
            return "Файл удалён из карантина: " + item.original;
        } catch (Exception e) {
            return "Не удалось удалить файл из карантина: " + e.getMessage();
        }
    }

    private static List<QuarantineItem> without(QuarantineItem item) {
        List<QuarantineItem> res = new ArrayList<>();
        for (QuarantineItem q : quarantineList()) {
            if (!q.quarantined.equals(item.quarantined)) res.add(q);
        }
        return res;
    }

    // ------------------------------------------------------------ запрет входа (брандмауэр Windows)

    private static Path blocksFile() {
        return AppData.dataDir().resolve("localhost-blocks.txt");
    }

    /** Правило брандмауэра без пробелов в имени (так надёжнее для netsh). */
    private static String ruleNameForPort(String proto, int port) {
        return "PCCare_Block_" + proto + "_" + port;
    }

    private static String ruleNameForProgram(String path) {
        String base = Path.of(path).getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        String hash = Integer.toHexString(path.toLowerCase(Locale.ROOT).hashCode());
        if (base.length() > 40) base = base.substring(0, 40);
        return "PCCare_Block_Program_" + base + "_" + hash;
    }

    private static void addRuleRecord(String name, String desc) {
        try {
            String content = "";
            Path f = blocksFile();
            if (Files.isRegularFile(f)) content = Files.readString(f, StandardCharsets.UTF_8);
            for (String line : content.split("\n")) {
                if (line.startsWith(name + "\t")) return;
            }
            Files.writeString(f, name + "\t" + desc.replace("\n", " ") + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {}
    }

    public static final class BlockRule {
        public final String name, desc;

        public BlockRule(String name, String desc) {
            this.name = name;
            this.desc = desc;
        }
    }

    public static List<BlockRule> blockedRules() {
        List<BlockRule> res = new ArrayList<>();
        try {
            Path f = blocksFile();
            if (!Files.isRegularFile(f)) return res;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", -1);
                if (p.length >= 1 && !p[0].isBlank()) res.add(new BlockRule(p[0].trim(), p.length >= 2 ? p[1].trim() : ""));
            }
        } catch (Exception ignored) {}
        return res;
    }

    private static String netshRuleAdd(String name, List<String> extra) {
        List<String> cmd = new ArrayList<>(List.of("netsh.exe", "advfirewall", "firewall", "add", "rule",
                "name=" + name, "dir=in", "action=block"));
        cmd.addAll(extra);
        Utils.Proc r = Utils.run(cmd, 25);
        return r.ok() ? null : (r.out().isBlank() ? "код " + r.code() : r.out().trim());
    }

    /**
     * Запретить входящие подключения к порту через брандмауэр Windows (нужны права администратора).
     * Примечание: Windows Firewall не фильтрует петлевые соединения 127.0.0.1 — для закрытия localhost
     * нужно также остановить программу-слушатель.
     */
    public static String blockPort(String proto, int port) {
        if (port <= 0) return "Некорректный порт.\n";
        if (!Utils.isAdmin()) return "[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Правило брандмауэра для порта " + proto + " " + port + " не создано.\n";
        String p = proto.equalsIgnoreCase("UDP") ? "UDP" : "TCP";
        String name = ruleNameForPort(p, port);
        String err = netshRuleAdd(name, List.of("protocol=" + p, "localport=" + port));
        if (err != null) return "[ОШИБКА] Порт " + p + " " + port + ": " + err + "\n";
        addRuleRecord(name, "Входящие " + p + " " + port);
        AppData.history("Запрет входа: брандмауэр блокирует порт " + p + " " + port);
        return "[OK] Запрещён вход (брандмауэр): порт " + p + " " + port + "\n";
    }

    public static String blockProgram(String path) {
        if (path == null || path.isBlank()) return "";
        try { if (!Files.isRegularFile(Path.of(path))) return ""; } catch (Exception e) { return ""; }
        if (!Utils.isAdmin()) return "[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Правило брандмауэра для программы " + path + " не создано.\n";
        String name = ruleNameForProgram(path);
        String err = netshRuleAdd(name, List.of("program=" + path, "protocol=any"));
        if (err != null) return "[ОШИБКА] Программа " + path + ": " + err + "\n";
        addRuleRecord(name, "Программа " + Path.of(path).getFileName());
        AppData.history("Запрет входа: брандмауэр блокирует программу " + path);
        return "[OK] Запрещён вход (брандмауэр): программа " + Path.of(path).getFileName() + "\n";
    }

    /** Запретить вход всем перечисленным слушателям (правила на порты и программы). */
    public static String blockConnections(List<Conn> conns) {
        StringBuilder log = new StringBuilder();
        Set<String> ports = new LinkedHashSet<>();
        Set<String> programs = new LinkedHashSet<>();
        for (Conn c : conns) {
            if (!c.listening() || protectedConn(c)) continue;
            ports.add(c.proto.equalsIgnoreCase("UDP") ? "UDP|" + c.localPort : "TCP|" + c.localPort);
            if (!c.path.isBlank()) programs.add(c.path);
        }
        if (ports.isEmpty() && programs.isEmpty()) return "Нет слушателей для запрета (или только системные).\n";
        for (String pk : ports) {
            String[] p = pk.split("\\|", 2);
            log.append(blockPort(p[0], parseInt(p[1])));
        }
        for (String path : programs) log.append(blockProgram(path));
        return log.toString();
    }

    /** Снять все запреты, созданные PC Care. */
    public static String unblockAll() {
        StringBuilder log = new StringBuilder();
        List<BlockRule> rules = blockedRules();
        if (rules.isEmpty()) return "Запретов PC Care нет.\n";
        if (!Utils.isAdmin()) return "[НУЖНЫ ПРАВА АДМИНИСТРАТОРА] Снять запреты нельзя: запустите программу от имени администратора.\n";
        for (BlockRule r : rules) {
            Utils.Proc res = Utils.run(List.of("netsh.exe", "advfirewall", "firewall", "delete", "rule", "name=" + r.name), 25);
            if (res.ok()) {
                log.append("[OK] Запрет снят: ").append(r.desc.isEmpty() ? r.name : r.desc).append("\n");
                AppData.history("Снят запрет входа: " + (r.desc.isEmpty() ? r.name : r.desc));
            } else {
                log.append("[ОШИБКА] ").append(r.name).append(" — ").append(res.out().trim()).append("\n");
            }
        }
        try { Files.writeString(blocksFile(), "", StandardCharsets.UTF_8); } catch (Exception ignored) {}
        return log.toString();
    }
}

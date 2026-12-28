package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Удаление файлов и папок с обходом блокировок:
 * при неудаче находит процессы, которые держат файл/папку, завершает их и повторяет удаление;
 * если удалить всё равно нельзя — помечает объект на удаление после перезагрузки Windows.
 */
public final class UnlockDelete {
    private UnlockDelete() {}

    private static final Set<String> PROTECTED = Set.of(
            "system", "system idle process", "registry", "memory compression",
            "smss.exe", "csrss.exe", "wininit.exe", "winlogon.exe", "services.exe", "lsass.exe",
            "svchost.exe", "explorer.exe", "dwm.exe", "fontdrvhost.exe", "sihost.exe",
            "taskhostw.exe", "ctfmon.exe", "searchhost.exe", "searchindexer.exe",
            "startmenuexperiencehost.exe", "shellexperiencehost.exe", "runtimebroker.exe",
            "applicationframehost.exe", "pc care.exe"
    );

    public static final class Result {
        public int deleted;
        public int killed;
        public int scheduled;
        public int pending;
        public int failed;
        public boolean existed;

        /** Всё, что было, либо удалено, либо помечено на удаление после перезагрузки. */
        public boolean handledAll() { return failed == 0; }
        public boolean hasDeferred() { return scheduled + pending > 0; }
        public int deferred() { return scheduled + pending; }

        void merge(Result o) {
            if (o == null) return;
            deleted += o.deleted;
            killed += o.killed;
            scheduled += o.scheduled;
            pending += o.pending;
            failed += o.failed;
        }
    }

    private static final class ProcRef {
        final int pid;
        final String name;
        ProcRef(int pid, String name) {
            this.pid = pid;
            this.name = name == null || name.isBlank() ? ("PID " + pid) : name;
        }
    }

    private static final class ScheduleResult {
        int ok;
        final List<Path> failedPaths = new ArrayList<>();
    }

    // ------------------------------------------------------------ удаление

    /** Удаляет файл; при блокировке завершает мешающий процесс и повторяет; иначе планирует удаление после перезагрузки. */
    public static Result deleteFile(Path file, ProgressSink sink, StringBuilder log) {
        Result res = new Result();
        if (file == null) return res;
        if (!exists(file)) return res;
        res.existed = true;
        if (tryDelete(file)) { res.deleted = 1; return res; }

        if (sink != null) sink.info("Файл занят или защищён: " + file + " — ищу процесс, который мешает удалить…");
        if (log != null) log.append("[БЛОКИРОВКА] Не удалось удалить файл: ").append(file).append("\n");
        res.killed += terminateLockers(findLockers(List.of(file), null), file, sink, log);
        if (retryDelete(file)) {
            res.deleted = 1;
            return res;
        }
        ScheduleResult sr = scheduleAfterReboot(List.of(file), sink, log);
        res.scheduled += sr.ok;
        for (Path p : sr.failedPaths) {
            if (addPending(p)) {
                res.pending++;
                if (log != null) log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] ").append(p)
                        .append(" — удалить сейчас нельзя; путь сохранён в data\\pending-delete.txt\n").append('\n');
                if (sink != null) sink.info("Файл " + p + " помечен на удаление после перезагрузки (список PC Care).");
            } else {
                res.failed++;
                if (log != null) log.append("[ОШИБКА] Не удалось пометить файл на удаление: ").append(p).append("\n");
            }
        }
        return res;
    }

    /** Удаляет папку рекурсивно; заблокированные файлы освобождает или планирует на удаление после перезагрузки. */
    public static Result deleteTree(Path root, ProgressSink sink, StringBuilder log) {
        Result res = new Result();
        if (root == null) return res;
        if (!exists(root)) return res;
        res.existed = true;

        List<Path> all;
        try (Stream<Path> s = Files.walk(root)) {
            all = s.sorted(Comparator.reverseOrder()).toList();
        } catch (Exception e) {
            all = new ArrayList<>(List.of(root));
        }

        List<Path> failedFiles = new ArrayList<>();
        List<Path> failedDirs = new ArrayList<>();
        for (Path p : all) {
            boolean dir = Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS);
            if (tryDelete(p)) {
                res.deleted++;
            } else if (dir) {
                failedDirs.add(p);
            } else {
                failedFiles.add(p);
            }
        }
        if (failedFiles.isEmpty() && failedDirs.isEmpty()) return res;

        if (sink != null) sink.info("Часть файлов папки занята — ищу процессы, которые мешают удалить…");
        if (log != null) log.append("[БЛОКИРОВКА] Не удалось удалить объектов в папке: ").append(root)
                .append(" (файлов: ").append(failedFiles.size())
                .append(", папок: ").append(failedDirs.size()).append(")\n");
        res.killed += terminateLockers(findLockers(failedFiles, root), root, sink, log);

        // Повторяем удаление файлов, затем пустых папок (от глубоких к корню).
        List<Path> stillFiles = new ArrayList<>();
        for (Path f : failedFiles) {
            if (!exists(f)) continue;
            if (tryDelete(f)) res.deleted++;
            else stillFiles.add(f);
        }
        failedDirs.sort((a, b) -> Integer.compare(b.getNameCount(), a.getNameCount()));
        List<Path> stillDirs = new ArrayList<>();
        for (Path d : failedDirs) {
            if (!exists(d)) continue;
            if (tryDelete(d)) res.deleted++;
            else stillDirs.add(d);
        }
        if (stillFiles.isEmpty() && stillDirs.isEmpty()) return res;

        // Собираем всё, что осталось, на удаление после перезагрузки: сначала файлы, потом папки.
        LinkedHashSet<Path> toSchedule = new LinkedHashSet<>(stillFiles);
        for (Path d : stillDirs) {
            if (!exists(d)) continue;
            try (Stream<Path> s = Files.walk(d)) {
                List<Path> sub = s.sorted(Comparator.reverseOrder()).toList();
                for (Path p : sub) if (!Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) toSchedule.add(p);
                for (Path p : sub) if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) toSchedule.add(p);
            } catch (Exception ignored) {
                toSchedule.add(d);
            }
        }
        if (sink != null) sink.info("Часть файлов удалить сейчас нельзя — помечаю после перезагрузки…");
        ScheduleResult sr = scheduleAfterReboot(new ArrayList<>(toSchedule), sink, log);
        res.scheduled += sr.ok;
        for (Path p : sr.failedPaths) {
            if (addPending(p)) {
                res.pending++;
                if (log != null) log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] ").append(p)
                        .append(" — удалить сейчас нельзя; путь сохранён в data\\pending-delete.txt\n");
            } else {
                res.failed++;
                if (log != null) log.append("[ОШИБКА] Не удалось пометить на удаление: ").append(p).append("\n");
            }
        }
        return res;
    }

    private static boolean exists(Path p) {
        try { return Files.exists(p, LinkOption.NOFOLLOW_LINKS); } catch (Exception e) { return false; }
    }

    private static boolean tryDelete(Path p) {
        try {
            return Files.deleteIfExists(p);
        } catch (Exception e) {
            // Частая причина отказа — атрибут «Только чтение» (например, файлы из песочницы
            // или из кэша приложений): снимаем его и пробуем ещё раз.
            try {
                if (!Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    Files.setAttribute(p, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
                }
            } catch (Exception ignored) {}
            try {
                return Files.deleteIfExists(p);
            } catch (Exception e2) {
                return false;
            }
        }
    }

    private static boolean retryDelete(Path p) {
        if (!exists(p)) return true;
        for (int i = 0; i < 5; i++) {
            if (tryDelete(p)) return true;
            if (!exists(p)) return true;
            try { Thread.sleep(i == 0 ? 250 : 350); } catch (InterruptedException e) { break; }
        }
        return !exists(p);
    }

    // ------------------------------------------------------------ поиск и завершение процессов

    private static List<ProcRef> findLockers(List<Path> files, Path folder) {
        Map<Integer, ProcRef> out = new LinkedHashMap<>();
        if (folder != null) {
            for (ProcRef p : processesUnder(folder)) out.put(p.pid, p);
        }
        if (files != null && !files.isEmpty()) {
            for (ProcRef p : restartManagerLockers(files)) out.putIfAbsent(p.pid, p);
        }
        return new ArrayList<>(out.values());
    }

    /** Процессы, чей исполняемый файл находится внутри удаляемой папки. */
    private static List<ProcRef> processesUnder(Path root) {
        List<ProcRef> res = new ArrayList<>();
        try {
            String prefix = root.toAbsolutePath().normalize().toString();
            String script = "Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | ForEach-Object {\n"
                    + "  $p = $_.ExecutablePath\n"
                    + "  if ($p -and ($p -ieq " + Utils.psq(prefix) + " -or $p.StartsWith(" + Utils.psq(prefix + "\\")
                    + ", [System.StringComparison]::OrdinalIgnoreCase))) {\n"
                    + "    Write-Output ('P' + [char]9 + $_.ProcessId + [char]9 + $_.Name + [char]9 + $p)\n"
                    + "  }\n"
                    + "}\n";
            Utils.Proc r = Utils.ps(script, 35);
            for (String line : Utils.lines(r.out())) {
                if (!line.startsWith("P\t")) continue;
                String[] f = Utils.tabs(line, 4);
                int pid = parseInt(f[1]);
                if (pid > 0) res.add(new ProcRef(pid, processName(pid, f[2].trim())));
            }
        } catch (Exception ignored) {}
        return res;
    }

    /** Процессы, удерживающие указанные файлы (Windows Restart Manager). */
    private static List<ProcRef> restartManagerLockers(List<Path> files) {
        List<ProcRef> res = new ArrayList<>();
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("$code = @'\n").append(RM_CS).append("\n'@\n");
            sb.append("try { Add-Type -TypeDefinition $code -ErrorAction Stop } catch { exit 0 }\n");
            sb.append("try {\n  $files = @(\n");
            int limit = Math.min(files.size(), 80);
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append(",\n");
                sb.append("    ").append(Utils.psq(files.get(i).toString()));
            }
            sb.append("\n  )\n  $res = [PcCareRm]::Find($files)\n  if ($res) { Write-Output $res }\n} catch {}\n");
            Utils.Proc r = Utils.ps(sb.toString(), 45);
            for (String line : Utils.lines(r.out())) {
                if (!line.startsWith("RM\t")) continue;
                String[] f = Utils.tabs(line, 3);
                int pid = parseInt(f[1]);
                if (pid > 0) res.add(new ProcRef(pid, processName(pid, f[2].trim())));
            }
        } catch (Exception ignored) {}
        return res;
    }

    private static int terminateLockers(List<ProcRef> lockers, Path target, ProgressSink sink, StringBuilder log) {
        int killed = 0;
        long self = ProcessHandle.current().pid();
        Set<Integer> seen = new LinkedHashSet<>();
        for (ProcRef p : lockers) {
            if (p == null || p.pid <= 4 || p.pid == self || !seen.add(p.pid)) continue;
            String lname = p.name.toLowerCase(Locale.ROOT);
            if (!lname.endsWith(".exe") && PROTECTED.contains(lname)) {
                if (log != null) log.append("[ПРОЦЕСС] Не завершаю системный процесс ").append(p.name)
                        .append(" (PID ").append(p.pid).append(")\n");
                continue;
            }
            if (PROTECTED.contains(lname)) {
                if (log != null) log.append("[ПРОЦЕСС] Не завершаю системный процесс ").append(p.name)
                        .append(" (PID ").append(p.pid).append(")\n");
                continue;
            }
            if (sink != null) sink.info("Процесс " + p.name + " (PID " + p.pid + ") мешает удалить — завершаю…");
            if (log != null) log.append("[ПРОЦЕСС] Завершаю ").append(p.name).append(" (PID ").append(p.pid)
                    .append("), который мешает удалить: ").append(target).append("\n");
            Utils.Proc r = Utils.run(List.of("taskkill.exe", "/PID", String.valueOf(p.pid), "/T", "/F"), 25, Utils.OEM);
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
            boolean alive = ProcessHandle.of(p.pid).map(ProcessHandle::isAlive).orElse(false);
            if (!alive) {
                killed++;
                if (log != null) log.append("[OK] Процесс завершён: ").append(p.name).append(" (PID ").append(p.pid).append(")\n");
                if (sink != null) sink.info("Процесс " + p.name + " завершён — повторяю удаление…");
                try { AppData.history("Завершён процесс, мешавший удалению: " + p.name + " (PID " + p.pid + ")"); } catch (Throwable ignored) {}
            } else {
                String why = r.out() == null ? "" : r.out().trim().replace('\n', ' ');
                if (why.length() > 180) why = why.substring(0, 180) + "…";
                if (log != null) log.append("[ПРОЦЕСС] Не удалось завершить ").append(p.name).append(" (PID ").append(p.pid)
                        .append(")").append(why.isEmpty() ? "" : " — " + why).append("\n");
                if (sink != null) sink.info("Не удалось завершить процесс " + p.name + " — пробую удалить после перезагрузки.");
            }
        }
        return killed;
    }

    private static String processName(int pid, String fallback) {
        try {
            return ProcessHandle.of(pid)
                    .flatMap(ph -> ph.info().command())
                    .map(s -> {
                        int i = Math.max(s.lastIndexOf('\\'), s.lastIndexOf('/'));
                        return i >= 0 ? s.substring(i + 1) : s;
                    })
                    .filter(s -> !s.isBlank())
                    .orElse(fallback == null || fallback.isBlank() ? ("PID " + pid) : fallback);
        } catch (Exception e) {
            return fallback == null || fallback.isBlank() ? ("PID " + pid) : fallback;
        }
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
    }

    /** C#-обёртка над Windows Restart Manager: какие процессы держат файлы. */
    private static final String RM_CS = """
            using System;
            using System.Runtime.InteropServices;
            using System.Text;
            public static class PcCareRm {
                [StructLayout(LayoutKind.Sequential)]
                public struct FILETIME { public uint dwLowDateTime; public uint dwHighDateTime; }
                [StructLayout(LayoutKind.Sequential)]
                public struct RM_UNIQUE_PROCESS { public int dwProcessId; public FILETIME ProcessStartTime; }
                [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
                public struct RM_PROCESS_INFO {
                    public RM_UNIQUE_PROCESS Process;
                    [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 256)] public string strAppName;
                    [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 64)] public string strServiceShortName;
                    public int ApplicationType;
                    public uint AppStatus;
                    public uint TSSessionId;
                    [MarshalAs(UnmanagedType.Bool)] public bool bRestartable;
                }
                [DllImport("rstrtmgr.dll", CharSet = CharSet.Unicode)]
                static extern int RmStartSession(out uint pSessionHandle, int dwSessionFlags, StringBuilder strSessionKey);
                [DllImport("rstrtmgr.dll")]
                static extern int RmEndSession(uint pSessionHandle);
                [DllImport("rstrtmgr.dll", CharSet = CharSet.Unicode)]
                static extern int RmRegisterResources(uint pSessionHandle, uint nFiles, string[] rgsFilenames,
                    uint nApplications, RM_UNIQUE_PROCESS[] rgApplications, uint nServices, string[] rgsServiceNames);
                [DllImport("rstrtmgr.dll")]
                static extern int RmGetList(uint dwSessionHandle, out uint pnProcInfoNeeded, ref uint pnProcInfo,
                    [In, Out] RM_PROCESS_INFO[] rgAffectedApps, ref uint lpdwRebootReasons);
                public static string Find(string[] files) {
                    StringBuilder sb = new StringBuilder();
                    uint handle = 0;
                    StringBuilder key = new StringBuilder(64);
                    int res = RmStartSession(out handle, 0, key);
                    if (res != 0) return "";
                    try {
                        res = RmRegisterResources(handle, (uint)files.Length, files, 0, null, 0, null);
                        if (res != 0) return "";
                        uint needed = 0, count = 0, reasons = 0;
                        res = RmGetList(handle, out needed, ref count, null, ref reasons);
                        if (res == 0 && needed == 0) return "";
                        if (res != 234) return "";
                        count = needed;
                        RM_PROCESS_INFO[] info = new RM_PROCESS_INFO[count];
                        res = RmGetList(handle, out needed, ref count, info, ref reasons);
                        if (res != 0) return "";
                        for (int i = 0; i < count; i++) {
                            sb.Append("RM\\t").Append(info[i].Process.dwProcessId).Append("\\t")
                              .Append(info[i].strAppName).Append("\\n");
                        }
                    } finally { RmEndSession(handle); }
                    return sb.ToString();
                }
            }
            """;

    // ------------------------------------------------------------ удаление после перезагрузки

    private static ScheduleResult scheduleAfterReboot(List<Path> paths, ProgressSink sink, StringBuilder log) {
        ScheduleResult res = new ScheduleResult();
        if (paths == null || paths.isEmpty()) return res;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("$code = @'\n")
              .append("using System;\n")
              .append("using System.Runtime.InteropServices;\n")
              .append("public static class PcCareRebootDelete {\n")
              .append("    [DllImport(\"kernel32.dll\", SetLastError = true, CharSet = CharSet.Unicode)]\n")
              .append("    [return: MarshalAs(UnmanagedType.Bool)]\n")
              .append("    public static extern bool MoveFileEx(string existing, string newName, int flags);\n")
              .append("    public static bool Del(string path) { return MoveFileEx(path, null, 4); }\n")
              .append("}\n'@\n")
              .append("try { Add-Type -TypeDefinition $code -ErrorAction Stop } catch { Write-Output ('ERR' + [char]9 + '' + [char]9 + $_.Exception.Message); exit 0 }\n")
              .append("$paths = @(\n");
            for (int i = 0; i < paths.size(); i++) {
                if (i > 0) sb.append(",\n");
                sb.append("  ").append(Utils.psq(paths.get(i).toString()));
            }
            sb.append("\n)\n");
            sb.append("foreach ($p in $paths) {\n")
              .append("  if (-not (Test-Path -LiteralPath $p)) { Write-Output ('DONE' + [char]9 + $p); continue }\n")
              .append("  try {\n")
              .append("    if ([PcCareRebootDelete]::Del($p)) { Write-Output ('OK' + [char]9 + $p) }\n")
              .append("    else { Write-Output ('ERR' + [char]9 + $p + [char]9 + [Runtime.InteropServices.Marshal]::GetLastWin32Error()) }\n")
              .append("  } catch { Write-Output ('ERR' + [char]9 + $p + [char]9 + $_.Exception.Message) }\n")
              .append("}\n");
            Utils.Proc r = Utils.ps(sb.toString(), 60);
            List<String> out = Utils.lines(r.out());
            Set<Path> ok = new LinkedHashSet<>();
            Set<Path> done = new LinkedHashSet<>();
            Set<Path> failed = new LinkedHashSet<>();
            for (String line : out) {
                String[] f = Utils.tabs(line, 3);
                if (f.length < 2) continue;
                String tag = f[0].trim();
                try {
                    Path p = Path.of(f[1]);
                    if ("OK".equals(tag)) ok.add(p);
                    else if ("DONE".equals(tag)) done.add(p);
                    else if ("ERR".equals(tag)) failed.add(p);
                } catch (Exception ignored) {}
            }
            for (Path p : paths) {
                Path norm = normalize(p);
                boolean found = false;
                for (Path x : ok) if (normalize(x).equals(norm)) { found = true; break; }
                if (found) { res.ok++; continue; }
                boolean wasDone = false;
                for (Path x : done) if (normalize(x).equals(norm)) { wasDone = true; break; }
                if (wasDone) continue;
                res.failedPaths.add(p);
            }
            if (!res.failedPaths.isEmpty() && log != null) {
                String errLine = out.isEmpty() ? "нет ответа PowerShell" : out.get(0).trim();
                log.append("[ПРЕДУПРЕЖДЕНИЕ] Не удалось запланировать удаление после перезагрузки для ")
                        .append(res.failedPaths.size()).append(" объектов")
                        .append(errLine.isEmpty() ? "" : " (" + (errLine.length() > 160 ? errLine.substring(0, 160) : errLine) + ")")
                        .append("\n");
            }
            if (res.ok > 0 && sink != null) {
                sink.info("Удаление после перезагрузки запланировано: " + res.ok + " объектов" + (res.failedPaths.isEmpty() ? " (Windows удалит их при следующей загрузке)." : "."));
            }
        } catch (Exception e) {
            res.failedPaths.addAll(paths);
        }
        return res;
    }

    private static Path normalize(Path p) {
        try { return p.toAbsolutePath().normalize(); } catch (Exception e) { return p; }
    }

    // ------------------------------------------------------------ резервный список PC Care

    private static Path pendingFile() {
        return AppData.dataDir().resolve("pending-delete.txt");
    }

    private static boolean addPending(Path p) {
        try {
            Files.createDirectories(AppData.dataDir());
            String line = p.toAbsolutePath().normalize().toString();
            // не дублируем уже сохранённые пути
            if (Files.exists(pendingFile())) {
                for (String s : Files.readAllLines(pendingFile(), StandardCharsets.UTF_8)) {
                    if (s.trim().equalsIgnoreCase(line)) return true;
                }
            }
            Files.writeString(pendingFile(), line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** При следующем запуске PC Care пробует удалить отложенные пути (в фоне). */
    public static void retryPendingAsync() {
        Thread t = new Thread(UnlockDelete::retryPending, "pc-care-pending-delete");
        t.setDaemon(true);
        t.start();
    }

    public static int retryPending() {
        Path pf = pendingFile();
        if (!Files.exists(pf)) return 0;
        List<String> lines;
        try { lines = Files.readAllLines(pf, StandardCharsets.UTF_8); }
        catch (Exception e) { return 0; }
        List<String> keep = new ArrayList<>();
        int removed = 0;
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            Path p;
            try { p = Path.of(s); } catch (Exception e) { keep.add(s); continue; }
            if (!exists(p)) { removed++; continue; }
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) deleteTree(p, null, null);
            else deleteFile(p, null, null);
            if (!exists(p)) removed++;
            else keep.add(s);
        }
        try {
            if (keep.isEmpty()) Files.deleteIfExists(pf);
            else Files.writeString(pf, String.join(System.lineSeparator(), keep) + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
        return removed;
    }
}

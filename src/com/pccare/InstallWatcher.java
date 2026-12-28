package com.pccare;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Фоновый наблюдатель установки: пока открыта PC Care, следит за запуском новых установщиков
 * (setup/install/msiexec /i). При обнаружении делает снимок системы, ждёт завершения установщика,
 * сравнивает изменения и передаёт анализ в «Программы» (диалог с выбором «оставить / откатить»).
 * Полноценно перехватить и заблокировать запуск установщика средствами Java нельзя — это автоматическое
 * обнаружение и анализ; режим «Песочница» в «Программах» даёт откат всех записанных изменений.
 */
public final class InstallWatcher {
    private InstallWatcher() {}

    private static volatile boolean started = false;
    private static volatile boolean manualBusy = false;
    /** Режим нагрузочного теста перехвата: только остановка процесса, без запуска сценария песочницы. */
    private static volatile boolean stressInterceptOnly = false;
    private static final java.util.concurrent.atomic.AtomicInteger STRESS_INTERCEPTED = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile Consumer<InstallTracker.Record> listener = null;
    private static final Object QUEUE_LOCK = new Object();
    private static final java.util.concurrent.ConcurrentLinkedQueue<String> SANDBOX_QUEUE = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean guideActive = false;
    /** Недавно созданные/обновлённые программы в пользовательских папках считаем потенциально опасными. */
    private static final long FRESH_FILE_MS = 7L * 24 * 60 * 60 * 1000;
    /** Пользователь одобрил установку в систему: пропускаем только этот конкретный установщик, а не все процессы. */
    private static volatile String approvedInstallerPath = null;
    /** Уже отслеживаемые пути: не запускаем параллельное отслеживание одного и того же установщика. */
    private static final Set<String> TRACKING_PATHS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Кэш PID процессов в песочнице PCCareSandbox: обновляется в фоне, чтобы не тормозить перехват запуском Start.exe. */
    private static volatile Set<Integer> BOX_PIDS = Set.of();

    /** Сведения об установщике, снятые в момент обнаружения (процесс может успеть завершиться). */
    private static final class Detected {
        final ProcessHandle ph;
        final String path, cmdline, name;

        Detected(ProcessHandle ph, String path, String cmdline, String name) {
            this.ph = ph;
            this.path = path == null ? "" : path;
            this.cmdline = cmdline == null ? "" : cmdline;
            this.name = name == null ? "" : name;
        }
    }

    private static Path settingsFile() {
        return AppData.dataDir().resolve("settings.properties");
    }

    public static boolean autoEnabled() {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return true;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith("watch.install=")) {
                    return !line.substring("watch.install=".length()).trim().equalsIgnoreCase("false");
                }
            }
        } catch (Exception ignored) {}
        return true;
    }

    public static void setAutoEnabled(boolean on) {
        setSetting("watch.install", on ? "true" : "false");
    }

    /** Автоматически перехватывать новые установщики и сначала запускать их в песочнице (по умолчанию включено). */
    public static boolean autoSandboxEnabled() {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return true;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith("watch.sandbox=")) {
                    return !line.substring("watch.sandbox=".length()).trim().equalsIgnoreCase("false");
                }
            }
        } catch (Exception ignored) {}
        return true;
    }

    public static void setAutoSandboxEnabled(boolean on) {
        setSetting("watch.sandbox", on ? "true" : "false");
    }

    /** Публичная проверка для SandboxGuide: процесс похож на установщик. */
    public static boolean isInstallerProcess(ProcessHandle ph) {
        return isInstaller(ph);
    }

    /** Нагрузочный тест (SandboxStressTest): перехват = остановка процесса без GUI-сценария песочницы. */
    public static void setStressInterceptOnly(boolean on) { stressInterceptOnly = on; }

    /** Сколько процессов остановлено в режиме нагрузочного теста. */
    public static int stressInterceptedCount() { return STRESS_INTERCEPTED.get(); }

    private static void setSetting(String key, String value) {
        try {
            Path f = settingsFile();
            Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<>();
            boolean found = false;
            if (Files.isRegularFile(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (line.startsWith(key + "=")) { found = true; lines.add(key + "=" + value); }
                    else lines.add(line);
                }
            }
            if (!found) lines.add(key + "=" + value);
            Files.writeString(f, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static void setListener(Consumer<InstallTracker.Record> l) { listener = l; }

    /** Ручные операции установки/песочницы: на это время автоперехват не вмешивается. */
    public static void setManualTracking(boolean b) { manualBusy = b; }

    /** Идёт удаление программы: на это время авто-песочница не перехватывает деинсталлятор и его дочерние процессы. */
    private static final java.util.concurrent.atomic.AtomicInteger UNINSTALL_DEPTH = new java.util.concurrent.atomic.AtomicInteger();

    public static void beginUninstall() { UNINSTALL_DEPTH.incrementAndGet(); }

    public static void endUninstall() { UNINSTALL_DEPTH.updateAndGet(v -> Math.max(0, v - 1)); }

    private static boolean isUninstalling() { return UNINSTALL_DEPTH.get() > 0; }

    /** Пользователь одобрил установку в систему: пропускаем только этот конкретный установщик. */
    public static void setApprovedInstaller(String installerPath) {
        try {
            approvedInstallerPath = (installerPath == null || installerPath.isBlank()) ? null
                    : Path.of(installerPath).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            approvedInstallerPath = null;
        }
    }

    public static void clearApprovedInstaller() { approvedInstallerPath = null; }

    private static boolean isApprovedInstaller(ProcessHandle ph) {
        String approved = approvedInstallerPath;
        if (approved == null) return false;
        try {
            String cmd = ph.info().command().orElse("");
            if (cmd.isEmpty()) return false;
            String p = Path.of(cmd).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
            return p.equals(approved);
        } catch (Exception e) {
            return false;
        }
    }

    public static void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(InstallWatcher::loop, "pc-care-install-watch");
        t.setDaemon(true);
        t.start();
        // Фоновое обновление списка процессов песочницы: горячий цикл не должен ждать Start.exe.
        Thread bp = new Thread(() -> {
            while (true) {
                try {
                    if (autoSandboxEnabled() && SandboxBridge.sandboxieAvailable() && SandboxBridge.sandboxieDriverRunning()) {
                        List<Integer> ids = SandboxBridge.boxProcessIds();
                        BOX_PIDS = new HashSet<>(ids);
                    }
                    Thread.sleep(1500);
                } catch (Throwable ignored) {
                    try { Thread.sleep(1500); } catch (InterruptedException ie) { return; }
                }
            }
        }, "pc-care-box-pids");
        bp.setDaemon(true);
        bp.start();
    }

    private static void markAllSeen(Set<Long> seen) {
        try {
            for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) seen.add(ph.pid());
        } catch (Exception ignored) {}
    }

    private static String fileNameOf(String path) {
        if (path == null || path.isBlank()) return "";
        try {
            Path p = Path.of(path);
            if (p.getFileName() != null) return p.getFileName().toString();
        } catch (Exception ignored) {}
        int i = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
        return i >= 0 && i + 1 < path.length() ? path.substring(i + 1) : path;
    }

    private static String normKey(String path) {
        if (path == null || path.isBlank()) return "";
        try { return Path.of(path).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
        catch (Exception e) { return path.trim().toLowerCase(Locale.ROOT); }
    }

    private static void loop() {
        Set<Long> seen = new HashSet<>();
        markAllSeen(seen);
        while (true) {
            try {
                Thread.sleep(autoSandboxEnabled() ? 150 : 1200);
                if (!autoEnabled()) {
                    markAllSeen(seen);
                    continue;
                }
                if (isUninstalling() || manualBusy) {
                    markAllSeen(seen);
                    continue;
                }
                List<Detected> fresh = new ArrayList<>();
                for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                    long pid = ph.pid();
                    if (!seen.add(pid)) continue;
                    if (!isInstaller(ph)) continue;
                    // Снимаем путь/командную строку сразу: короткоживущий процесс может исчезнуть до track().
                    String cmd = "", full = "";
                    try {
                        cmd = ph.info().command().orElse("");
                        full = ph.info().commandLine().orElse(cmd);
                    } catch (Throwable ignored) {}
                    if (cmd.isBlank()) continue; // без пути это ложное/неуловимое срабатывание — не показываем пустое уведомление
                    String name = fileNameOf(cmd);
                    if (name.isBlank()) continue;
                    fresh.add(new Detected(ph, cmd, full, name));
                }
                for (Detected d : fresh) {
                    try {
                        if (isUninstalling() || manualBusy) break;
                        if (isApprovedInstaller(d.ph)) continue;
                        if (autoSandboxEnabled()) {
                            if (!isBoxProcess(d.ph.pid())) interceptToSandbox(d.ph, d);
                        } else {
                            trackOnce(d);
                        }
                    } catch (Throwable ignored) {}
                }
                markAllSeen(seen);
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isInstaller(ProcessHandle ph) {
        if (isUninstalling()) return false;
        try {
            String cmd = ph.info().command().orElse("");
            if (cmd.isEmpty()) return false;
            String full = ph.info().commandLine().orElse(cmd);
            String all = full.toLowerCase(Locale.ROOT);

            Path exe;
            try {
                exe = Path.of(cmd).toAbsolutePath().normalize();
            } catch (Exception e) {
                return false;
            }
            String low = exe.toString().toLowerCase(Locale.ROOT);
            String base = exe.getFileName() == null ? "" : exe.getFileName().toString().toLowerCase(Locale.ROOT);

            String pcHome = AppData.home().toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
            if (low.equals(pcHome) || low.startsWith(pcHome + "\\")) return false;
            if (base.startsWith("pc care")) return false; // собственные лаунчеры PC Care
            if (low.contains("\\pccare-test")) return false;
            if (base.startsWith("sandboxie")) return false;
            if (base.equals("start.exe") && all.contains("pccaresandbox")) return false;
            // MultiTool — наш рабочий инструмент; его свежие обновления не являются установщиками
            if (base.equals("multitool.exe") || low.contains("\\programs\\multitool\\")) return false;
            // Пользователь нажал «Разрешить и больше не спрашивать» — пропускаем такую программу
            if (AllowedPrograms.isAllowed(exe)) return false;
            // Пользователь заблокировал программу из уведомления — больше не показываем и не отслеживаем
            if (BlockedPrograms.isBlocked(exe)) return false;

            // MSI-установщик: сам msiexec.exe системный, но /i запускает установку
            if (base.equals("msiexec.exe")) {
                return all.contains(" /i ") || all.contains(" /i\"") || all.endsWith(" /i") || all.contains(" /package ");
            }

            String windir = envPath("WINDIR", envPath("SystemRoot", "C:\\Windows"));
            if (startsWithDir(low, windir)) return false; // системные процессы Windows не трогаем

            boolean userExecutable = base.endsWith(".exe") || base.endsWith(".tmp")
                    || base.endsWith(".com") || base.endsWith(".scr") || base.endsWith(".pif");
            if (!userExecutable || !Files.isRegularFile(exe)) return false;

            // Деинсталляторы никогда не перехватываем в песочницу — даже из Temp/Загрузок.
            if (base.contains("unins") || base.contains("uninstall")) return false;

            String user = userProfile();
            String temp = envPath("TEMP", "");
            String localAppData = envPath("LOCALAPPDATA", "");
            String appData = envPath("APPDATA", "");
            String publicDir = envPath("PUBLIC", "C:\\Users\\Public");
            String programData = envPath("ProgramData", "C:\\ProgramData");
            String pf = envPath("ProgramFiles", "C:\\Program Files");
            String pf86 = envPath("ProgramFiles(x86)", "C:\\Program Files (x86)");
            String downloads = user.isEmpty() ? "" : Path.of(user, "Downloads").toString();
            String desktop = user.isEmpty() ? "" : Path.of(user, "Desktop").toString();
            String localTemp = localAppData.isEmpty() ? "" : Path.of(localAppData, "Temp").toString();

            // Temp / Загрузки / рабочий стол / Общие папки: перехватываем любой исполняемый файл
            if ((!temp.isEmpty() && startsWithDir(low, temp))
                    || (!localTemp.isEmpty() && startsWithDir(low, localTemp))
                    || (!downloads.isEmpty() && startsWithDir(low, downloads))
                    || (!desktop.isEmpty() && startsWithDir(low, desktop))
                    || (!publicDir.isEmpty() && startsWithDir(low, publicDir + "\\Downloads"))
                    || (!publicDir.isEmpty() && startsWithDir(low, publicDir + "\\Desktop"))) {
                return true;
            }

            // Общие признаки установщика — без привязки к названиям конкретных программ
            boolean installerName = base.contains("setup") || base.contains("install") || base.contains("установ");

            boolean inAppData = (!localAppData.isEmpty() && startsWithDir(low, localAppData))
                    || (!appData.isEmpty() && startsWithDir(low, appData));
            if (inAppData) return installerName || isFreshFile(exe);

            boolean inUserProfile = !user.isEmpty() && (startsWithDir(low, user) || startsWithDir(low, publicDir));
            if (inUserProfile) return installerName || isFreshFile(exe);

            boolean inProgramDirs = startsWithDir(low, pf) || startsWithDir(low, pf86)
                    || (!programData.isEmpty() && startsWithDir(low, programData));
            if (inProgramDirs) return installerName || isFreshFile(exe);

            // Прочие папки/диски: новые файлы или имена установщиков
            return installerName || isFreshFile(exe);
        } catch (Exception e) {
            return false;
        }
    }

    private static String userProfile() {
        String user = System.getenv("USERPROFILE");
        if (user == null || user.isEmpty()) {
            try { user = Path.of(System.getProperty("user.home")).toAbsolutePath().toString(); } catch (Exception ignored) {}
        }
        return user == null ? "" : user.replace('/', '\\');
    }

    private static String envPath(String name, String fallback) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) v = fallback;
        if (v == null) return "";
        v = v.replace('/', '\\');
        while (v.endsWith("\\")) v = v.substring(0, v.length() - 1);
        return v;
    }

    private static boolean startsWithDir(String path, String dir) {
        if (dir == null || dir.isEmpty()) return false;
        String d = dir.replace('/', '\\').toLowerCase(Locale.ROOT);
        while (d.endsWith("\\")) d = d.substring(0, d.length() - 1);
        if (d.isEmpty()) return false;
        return path.equals(d) || path.startsWith(d + "\\");
    }

    private static boolean isFreshFile(Path exe) {
        try {
            long now = System.currentTimeMillis();
            long last = Files.getLastModifiedTime(exe).toMillis();
            long created = last;
            try {
                created = Files.readAttributes(exe, java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();
            } catch (Exception ignored) {}
            long newest = Math.max(last, created);
            return newest > 0 && now - newest <= FRESH_FILE_MS;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isBoxProcess(long pid) {
        try {
            Set<Integer> cache = BOX_PIDS;
            if (cache.contains((int) pid)) return true;
            // Процесс, порождённый процессом из песочницы, тоже считаем процессом песочницы.
            ProcessHandle ph = ProcessHandle.of(pid).orElse(null);
            for (int depth = 0; ph != null && depth < 6; depth++) {
                ProcessHandle parent = ph.parent().orElse(null);
                if (parent == null) break;
                if (cache.contains((int) parent.pid())) return true;
                ph = parent;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Авто-перехват: остановить подозрительную программу/установщик и отправить копию в PCCareSandbox. */
    private static void interceptToSandbox(ProcessHandle ph, Detected d) {
        if (isUninstalling() || isApprovedInstaller(ph)) return;
        long pid = ph.pid();
        String cmd = d.path;
        String base = d.name;
        if (stressInterceptOnly) {
            if (cmd.isEmpty() || isBoxProcess(pid)) return;
            boolean killed = killTree(ph);
            if (killed) {
                STRESS_INTERCEPTED.incrementAndGet();
                AppData.history("Стресс-тест перехвата: " + base + " (PID " + pid + ") остановлен");
            } else {
                AppData.history("Стресс-тест перехвата: " + base + " (PID " + pid + ") не удалось остановить");
            }
            return;
        }
        if (!SandboxBridge.sandboxieAvailable() || cmd.isEmpty()) {
            trackOnce(d);
            return;
        }
        try {
            if (!Files.isRegularFile(Path.of(cmd))) { trackOnce(d); return; }
        } catch (Exception e) { trackOnce(d); return; }
        if (isBoxProcess(pid)) return;

        AppData.history("Авто-песочница: перехвачена программа " + base + " (PID " + pid + ") — остановка и запуск в PCCareSandbox");
        boolean killed = killTree(ph);
        if (!killed) {
            AppData.history("Авто-песочница: не удалось остановить " + base + " (PID " + pid + ") — нужны права администратора; включаю обычное отслеживание");
            TraySupport.danger("не удалось остановить " + base);
            trackOnce(d);
            return;
        }
        if (!SANDBOX_QUEUE.contains(cmd)) SANDBOX_QUEUE.add(cmd);
        startNextSandbox();
    }

    /** Запускает следующий сценарий песочницы; установщики, запущенные во время текущего отчёта, ждут в очереди. */
    private static void startNextSandbox() {
        final String path;
        synchronized (QUEUE_LOCK) {
            if (guideActive) return;
            path = SANDBOX_QUEUE.poll();
            if (path == null) return;
            guideActive = true;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                SandboxGuide.startAuto(null, path, s -> AppData.history("Авто-песочница: " + s));
            } catch (Throwable t) {
                AppData.history("Авто-песочница: ошибка запуска сценария песочницы — " + t.getMessage());
                TraySupport.danger("ошибка песочницы: " + t.getMessage());
            } finally {
                synchronized (QUEUE_LOCK) { guideActive = false; }
                if (!SANDBOX_QUEUE.isEmpty()) {
                    javax.swing.Timer t = new javax.swing.Timer(1200, e -> startNextSandbox());
                    t.setRepeats(false);
                    t.start();
                }
            }
        });
    }

    /** Останавливает установщик и его дочерние процессы; возвращает true, если процесс завершён. */
    private static boolean killTree(ProcessHandle ph) {
        try { ph.descendants().forEach(d -> { try { d.destroyForcibly(); } catch (Throwable ignored) {} }); } catch (Throwable ignored) {}
        try { ph.destroyForcibly(); } catch (Throwable ignored) {}
        long deadline = System.currentTimeMillis() + 1500L;
        while (System.currentTimeMillis() < deadline && ph.isAlive()) {
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        return !ph.isAlive();
    }

    private static void trackOnce(Detected d) {
        if (d == null || d.path.isBlank()) return;
        String key = normKey(d.path);
        if (key.isEmpty() || !TRACKING_PATHS.add(key)) return;
        try {
            track(d.ph, d.path, d.cmdline, d.name);
        } finally {
            TRACKING_PATHS.remove(key);
        }
    }

    private static void track(ProcessHandle ph, String cmd, String cmdline, String base) {
        if (cmd == null || cmd.isBlank()) return;
        if (base == null || base.isBlank()) base = fileNameOf(cmd);
        if (base.isBlank()) return;
        long pid = ph.pid();
        TraySupport.beginBusy("установка: " + base);
        try {
            AppData.history("Автоперехват установки: обнаружен установщик " + base + " (PID " + pid + "): " + cmd);
            // Одно уведомление на файл; клик открывает окно с описанием процесса и выбором действия.
            InstallerAlert.toast(InstallerAlert.capture(pid, cmd, base, cmdline));
            // снимок «до» делается в момент обнаружения установщика (установщик уже стартовал)
            InstallTracker.Snapshot before = InstallTracker.capture();
            try { ph.onExit().get(40, TimeUnit.MINUTES); } catch (Exception ignored) {}
            boolean decided = BlockedPrograms.isBlocked(cmd) || AllowedPrograms.isAllowed(cmd);
            InstallTracker.Record rec = null;
            if (!decided) {
                for (int i = 0; i < 5; i++) {
                    try { Thread.sleep(i == 0 ? 4000 : 3000); } catch (InterruptedException ignored) {}
                    InstallTracker.Snapshot after = InstallTracker.capture();
                    rec = InstallTracker.diff(before, after, cmd, base);
                    if (!InstallTracker.isEmpty(rec)) break;
                }
            }
            if (decided) {
                AppData.history("Автоперехват установки: " + base + " — пользователь выбрал действие, дальнейшие уведомления отключены");
                return;
            }
            if (rec == null || InstallTracker.isEmpty(rec)) {
                AppData.history("Автоперехват установки: " + base + " завершился без заметных изменений");
                Toasts.muted("Установщик завершён", base + " — без заметных изменений");
                return;
            }
            try { InstallTracker.save(rec); } catch (Exception ignored) {}
            AppData.history("Автоперехват установки: " + rec.programName + " — " + rec.summary());
            Toasts.info("Установка отслежена", rec.programName + " — " + rec.summary()
                    + ". Откройте PC Care, чтобы оставить установленной или откатить изменения.");
            Consumer<InstallTracker.Record> l = listener;
            if (l != null) {
                final InstallTracker.Record fr = rec;
                SwingUtilities.invokeLater(() -> l.accept(fr));
            }
        } finally {
            TraySupport.endBusy();
        }
    }
}

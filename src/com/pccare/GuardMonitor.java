package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Фоновый монитор нежелательных программ (PUA), автозагрузки и установщиков.
 * Работает в потоке-демоне, пока открыта PC Care: периодически проверяет систему через
 * {@link PuaScanner} и {@link WinAuto}, а также следит за запуском новых установщиков.
 * Ничего не удаляет и не блокирует — только показывает всплывающее уведомление
 * {@link Toasts} и пишет запись в журнал {@link AppData#history(String)}.
 * Настройка хранится в data\settings.properties: guard.monitor=true/false (по умолчанию true).
 */
public final class GuardMonitor {
    private GuardMonitor() {}

    private static final String SETTINGS_KEY = "guard.monitor";
    private static final long INTERVAL_MS = 30000L;

    private static final Object LOCK = new Object();
    private static volatile Thread worker;
    private static volatile boolean stopRequested = false;

    private static Path settingsFile() {
        return AppData.dataDir().resolve("settings.properties");
    }

    /** Включён ли фоновый монитор (по умолчанию — да). */
    public static boolean enabled() {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return true;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith(SETTINGS_KEY + "=")) {
                    return !line.substring(SETTINGS_KEY.length() + 1).trim().equalsIgnoreCase("false");
                }
            }
        } catch (Exception ignored) {}
        return true;
    }

    /**
     * Включает или выключает фоновый монитор и сохраняет настройку.
     * Включение запускает поток (если он ещё не работает), выключение — останавливает.
     */
    public static void setEnabled(boolean on) {
        setSetting(SETTINGS_KEY, on ? "true" : "false");
        if (on) start();
        else stop();
    }

    private static synchronized void setSetting(String key, String value) {
        try {
            Path f = settingsFile();
            Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<>();
            boolean found = false;
            if (Files.isRegularFile(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (line.startsWith(key + "=")) {
                        found = true;
                        lines.add(key + "=" + value);
                    } else {
                        lines.add(line);
                    }
                }
            }
            if (!found) lines.add(key + "=" + value);
            Files.writeString(f, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static boolean isRunning() {
        Thread t = worker;
        return t != null && t.isAlive();
    }

    /** Запускает фоновый поток один раз, только если монитор включён в настройках. */
    public static void start() {
        synchronized (LOCK) {
            if (!enabled()) return;
            Thread cur = worker;
            if (cur != null && cur.isAlive()) return;
            stopRequested = false;
            Thread t = new Thread(GuardMonitor::run, "pc-care-guard-monitor");
            t.setDaemon(true);
            worker = t;
            t.start();
        }
    }

    /** Останавливает фоновый поток (флаг + interrupt). Повторный start() после stop() возможен. */
    public static void stop() {
        Thread t;
        synchronized (LOCK) {
            stopRequested = true;
            t = worker;
            worker = null;
        }
        if (t != null) {
            t.interrupt();
            if (t != Thread.currentThread()) {
                try { t.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }
    }

    /** Текст для интерфейса и подсказок. */
    public static String statusText() {
        if (isRunning()) return "Фоновый монитор активен";
        if (!enabled()) return "Фоновый монитор выключен";
        return "Фоновый монитор остановлен";
    }

    // ---------------------------------------------------------------- поток

    private static void run() {
        Thread self = Thread.currentThread();
        Set<String> seenFindings = new HashSet<>();
        Set<String> seenAutostart = new HashSet<>();
        Set<Long> seenInstallers = new HashSet<>();
        try {
            buildBaseline(self, seenFindings, seenAutostart, seenInstallers);
            while (!stopRequested && worker == self) {
                try {
                    if (!stopRequested && worker == self) checkFindings(seenFindings);
                    if (!stopRequested && worker == self) checkInstallers(seenInstallers);
                } catch (Throwable ignored) {}
                if (stopRequested || worker != self) break;
                try {
                    pause(self, INTERVAL_MS);
                } catch (InterruptedException e) {
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            synchronized (LOCK) {
                if (worker == self) worker = null;
            }
        }
    }

    /** Запоминает текущее состояние, чтобы не оповещать о том, что уже было до запуска монитора. */
    private static void buildBaseline(Thread self, Set<String> seenFindings, Set<String> seenAutostart,
                                      Set<Long> seenInstallers) {
        if (!stopRequested && worker == self) {
            try {
                for (PuaScanner.Finding f : PuaScanner.scan()) {
                    if (f == null) continue;
                    seenFindings.add(findingKey(f));
                }
            } catch (Throwable ignored) {}
        }
        if (!stopRequested && worker == self) {
            try {
                for (WinAuto.Entry e : WinAuto.list()) {
                    if (e == null) continue;
                    String k = e.key();
                    if (k != null && !k.isEmpty()) seenAutostart.add(k);
                }
            } catch (Throwable ignored) {}
        }
        if (!stopRequested && worker == self) {
            try {
                for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                    try { seenInstallers.add(ph.pid()); } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void pause(Thread self, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!stopRequested && worker == self) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            Thread.sleep(Math.min(250L, left));
        }
    }

    // ---------------------------------------------------------------- проверки

    private static void checkFindings(Set<String> seen) {
        List<PuaScanner.Finding> list;
        try {
            list = PuaScanner.scan();
        } catch (Throwable e) {
            return;
        }
        if (list == null) return;
        for (PuaScanner.Finding f : list) {
            try {
                if (f == null) continue;
                String key = findingKey(f);
                if (key.isEmpty() || !seen.add(key)) continue;
                String name = nz(f.name).isBlank() ? "неизвестная программа" : f.name.trim();
                String reason = nz(f.reason).isBlank() ? "признаки нежелательной программы" : f.reason.trim();
                Toasts.warn("PUA-монитор", "Обнаружено: " + name + " — " + reason);
                TraySupport.danger("PUA: " + name);
                AppData.history("Фоновый монитор PUA: обнаружено — " + name + " — " + reason);
            } catch (Throwable ignored) {}
        }
    }

    private static void checkAutostart(Set<String> seen) {
        List<WinAuto.Entry> list;
        try {
            list = WinAuto.list();
        } catch (Throwable e) {
            return;
        }
        if (list == null) return;
        for (WinAuto.Entry e : list) {
            try {
                if (e == null) continue;
                String key = e.key();
                if (key == null || key.isEmpty() || !seen.add(key)) continue;
                String probe = nz(e.name) + " " + nz(e.command) + " " + nz(e.source);
                boolean suspicious;
                try {
                    suspicious = PuaScanner.isPuaText(probe);
                } catch (Throwable t) {
                    suspicious = false;
                }
                if (!suspicious) continue;
                String name = nz(e.name).isBlank() ? "без названия" : e.name.trim();
                Toasts.warn("PUA-монитор", "Новая подозрительная автозагрузка: " + name);
                TraySupport.danger("подозрительная автозагрузка: " + name);
                AppData.history("Фоновый монитор PUA: новая подозрительная автозагрузка — " + name
                        + " (" + nz(e.source) + "): " + nz(e.command));
            } catch (Throwable ignored) {}
        }
    }

    private static void checkInstallers(Set<Long> seen) {
        if (InstallWatcher.autoSandboxEnabled()) return;
        List<ProcessHandle> procs;
        try {
            procs = ProcessHandle.allProcesses().toList();
        } catch (Throwable e) {
            return;
        }
        for (ProcessHandle ph : procs) {
            try {
                long pid = ph.pid();
                if (!seen.add(pid)) continue;
                if (!isInstaller(ph)) continue;
                String cmd = ph.info().command().orElse("");
                if (cmd.isBlank()) continue;
                if (AllowedPrograms.isAllowed(cmd) || BlockedPrograms.isBlocked(cmd)) continue;
                String full = ph.info().commandLine().orElse(cmd);
                String base = baseName(ph);
                if (base.isBlank()) base = "установщик";
                InstallerAlert.toast(InstallerAlert.capture(pid, cmd, base, full));
                AppData.history("Фоновый монитор: запущен установщик " + base + " (PID " + pid + "): " + cmd);
            } catch (Throwable ignored) {}
        }
    }

    // ---------------------------------------------------------------- установщики

    private static boolean isInstaller(ProcessHandle ph) {
        try {
            String cmd = ph.info().command().orElse("");
            String full = ph.info().commandLine().orElse(cmd);
            String lowCmd = cmd.toLowerCase(Locale.ROOT);
            String lowFull = full.toLowerCase(Locale.ROOT);
            String base = baseName(ph).toLowerCase(Locale.ROOT);
            if (base.isEmpty()) return false;
            if (!cmd.isEmpty()) {
                try {
                    if (AllowedPrograms.isAllowed(cmd) || BlockedPrograms.isBlocked(cmd)) return false;
                } catch (Throwable ignored) {}
            }

            String home = "";
            try { home = AppData.home().toAbsolutePath().toString().toLowerCase(Locale.ROOT); } catch (Throwable ignored) {}
            if (!home.isEmpty() && !lowCmd.isEmpty() && lowCmd.startsWith(home)) return false;
            String probe = lowCmd + " " + lowFull + " " + base;
            if (probe.contains("pc-care") || probe.contains("pccare-test")) return false;

            if (base.equals("msiexec.exe") || base.equals("msiexec")) {
                return lowFull.contains(" /i ") || lowFull.contains(" /i\"") || lowFull.endsWith(" /i")
                        || lowFull.contains(" /package ") || lowFull.contains(" /package\"") || lowFull.endsWith(" /package");
            }
            if (base.contains("unins") || base.contains("uninstall")
                    || base.contains("update") || base.contains("updater")) return false;
            boolean setupLike = base.contains("setup") || base.contains("install") || base.contains("установ");
            if (!setupLike) return false;
            if (lowCmd.contains("\\windows\\system32\\") && !base.startsWith("setup")) return false;
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static String baseName(ProcessHandle ph) {
        try {
            String cmd = ph.info().command().orElse("");
            if (cmd.isEmpty()) {
                String full = ph.info().commandLine().orElse("");
                if (!full.isEmpty()) {
                    String s = full.trim();
                    if (s.startsWith("\"")) {
                        int q = s.indexOf('"', 1);
                        cmd = q > 0 ? s.substring(1, q) : s.substring(1);
                    } else {
                        int sp = s.indexOf(' ');
                        cmd = sp > 0 ? s.substring(0, sp) : s;
                    }
                }
            }
            if (cmd.isEmpty()) return "";
            String c = cmd.replace('/', '\\');
            int i = c.lastIndexOf('\\');
            return (i >= 0 ? c.substring(i + 1) : c).trim();
        } catch (Throwable e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- утилиты

    private static String findingKey(PuaScanner.Finding f) {
        String k = nz(f.key);
        if (!k.isBlank()) return k.trim();
        return (nz(f.name) + "|" + nz(f.location)).trim();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}

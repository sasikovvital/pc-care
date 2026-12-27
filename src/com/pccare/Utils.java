package com.pccare;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Общие утилиты: запуск процессов, форматирование, резервные копии. */
public final class Utils {
    public static final Charset OEM = Charset.forName("IBM866");
    private Utils() {}

    public record Proc(int code, String out) {
        public boolean ok() { return code == 0; }
    }

    public static Proc run(List<String> cmd, long timeoutSec) {
        return run(cmd, timeoutSec, OEM);
    }

    public static Proc run(Charset cs, long timeoutSec, String... cmd) {
        return run(List.of(cmd), timeoutSec, cs);
    }

    private static Thread streamReader(InputStream in, StringBuilder sb, Charset cs) {
        Thread t = new Thread(() -> {
            try (InputStream s = in) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                s.transferTo(bos);
                synchronized (sb) { sb.append(bos.toString(cs)); }
            } catch (IOException ignored) {}
        }, "pc-care-proc-reader");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /**
     * Запускает процесс и собирает stdout. stderr читается отдельно и попадает в результат
     * только если stdout пуст (чтобы служебный вывод PowerShell не ломал разбор).
     */
    public static Proc run(List<String> cmd, long timeoutSec, Charset cs) {
        StringBuilder outBuf = new StringBuilder();
        StringBuilder errBuf = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(false);
            Process p = pb.start();
            try { p.getOutputStream().close(); } catch (IOException ignored) {}
            Thread outReader = streamReader(p.getInputStream(), outBuf, cs);
            Thread errReader = streamReader(p.getErrorStream(), errBuf, cs);
            boolean fin = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!fin) p.destroyForcibly();
            outReader.join(2000);
            errReader.join(2000);
            int code = fin ? p.exitValue() : -1;
            String out, err;
            synchronized (outBuf) { out = outBuf.toString(); }
            synchronized (errBuf) { err = errBuf.toString(); }
            if (!fin) out = out + "\n[Операция не завершилась за " + timeoutSec + " с и была остановлена]";
            if (out.isBlank() && !err.isBlank()) out = err;
            return new Proc(code, out);
        } catch (Exception e) {
            return new Proc(-1, "Не удалось запустить команду: " + e.getMessage());
        }
    }

    /**
     * Запуск PowerShell-скрипта (вывод в UTF-8).
     * Скрипт передаётся через -EncodedCommand (Base64 UTF-16LE), чтобы Windows не искажала кавычки
     * и спецсимволы в командной строке.
     */
    public static Proc ps(String script, long timeoutSec) {
        String full = "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8\n"
                + "$OutputEncoding = [System.Text.Encoding]::UTF8\n"
                + "$ProgressPreference = 'SilentlyContinue'\n"
                + "$ErrorActionPreference = 'Continue'\n" + script;
        String encoded = java.util.Base64.getEncoder().encodeToString(full.getBytes(StandardCharsets.UTF_16LE));
        return run(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                "-EncodedCommand", encoded), timeoutSec, StandardCharsets.UTF_8);
    }

    public static boolean isAdmin() {
        try {
            Process p = new ProcessBuilder("net", "session").redirectErrorStream(true).start();
            try { p.getOutputStream().close(); } catch (IOException ignored) {}
            boolean fin = p.waitFor(8, TimeUnit.SECONDS);
            if (!fin) p.destroyForcibly();
            return fin && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static String bytes(long n) {
        if (n < 0) n = 0;
        if (n < 1024) return n + " Б";
        double v = n;
        String[] u = {"КБ", "МБ", "ГБ", "ТБ"};
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(Locale.ROOT, "%.1f %s", v, u[i]);
    }

    public static String stamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"));
    }

    /** Корневая папка резервных копий: <папка программы>\data\backups (портативно, без следов в системе). */
    public static Path backupRoot() {
        return AppData.backupsDir();
    }

    /** Новая папка-сессия резервных копий. */
    public static Path newBackupSession(String label) {
        String safe = label.replaceAll("[^a-zA-Zа-яА-Я0-9 _-]", "").trim();
        if (safe.isEmpty()) safe = "backup";
        Path dir = backupRoot().resolve(stamp() + " " + safe);
        try { Files.createDirectories(dir); } catch (IOException ignored) {}
        return dir;
    }

    public static void appendLog(Path sessionDir, String line) {
        try {
            Files.createDirectories(sessionDir);
            Files.writeString(sessionDir.resolve("log.txt"),
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
    }

    /** Экранирование строки для одинарных кавычек PowerShell. */
    public static String psq(String s) {
        return "'" + (s == null ? "" : s.replace("'", "''")) + "'";
    }

    /** HKCU\Software\... → HKCU:\Software\... (путь для PowerShell). */
    public static String psPath(String regPath) {
        int i = regPath.indexOf('\\');
        if (i < 0) return regPath;
        return regPath.substring(0, i) + ":" + regPath.substring(i);
    }

    public static String expandEnv(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            int a = s.indexOf('%', i);
            if (a < 0) { out.append(s.substring(i)); break; }
            int b = s.indexOf('%', a + 1);
            if (b < 0) { out.append(s.substring(i)); break; }
            String name = s.substring(a + 1, b);
            String val = (name.isEmpty() || name.contains(" ") || name.contains("%")) ? null : System.getenv(name);
            out.append(s, i, a);
            out.append(val != null ? val : s.substring(a, b + 1));
            i = b + 1;
        }
        return out.toString();
    }

    /** Делит вывод PowerShell на строки (пустые отбрасываются). */
    public static List<String> lines(String out) {
        List<String> res = new ArrayList<>();
        if (out == null) return res;
        for (String l : out.replace("\r", "").split("\n")) {
            if (!l.isBlank()) res.add(l);
        }
        return res;
    }

    /** Разбивает строку по табуляции на части (до limit частей; последняя — всё остальное). */
    public static String[] tabs(String line, int parts) {
        String[] res = new String[parts];
        int from = 0;
        for (int i = 0; i < parts - 1; i++) {
            int t = line.indexOf('\t', from);
            if (t < 0) { res[i] = line.substring(from); from = line.length(); }
            else { res[i] = line.substring(from, t); from = t + 1; }
        }
        res[parts - 1] = line.substring(Math.min(from, line.length()));
        return res;
    }

    public static String trim(String s) { return s == null ? "" : s.trim(); }
}

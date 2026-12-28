package com.pccare;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Обнаружение и закрытие браузеров, которые держат файлы Cookies.
 * Закрытие выполняется только после явного подтверждения пользователя в диалоге.
 */
public final class BrowserProcessControl {
    private BrowserProcessControl() {}

    public static final class Running {
        public final long pid;
        public final String browser, exe, path;
        Running(long pid, String browser, String exe, String path) {
            this.pid = pid; this.browser = browser; this.exe = exe; this.path = path;
        }
    }

    public static final class CloseResult {
        public final int closed, remaining;
        public final String message;
        CloseResult(int closed, int remaining, String message) {
            this.closed = closed; this.remaining = remaining; this.message = message == null ? "" : message;
        }
    }

    private static String browserForExe(String exe, String path) {
        String e = exe == null ? "" : exe.toLowerCase(Locale.ROOT);
        String p = path == null ? "" : path.toLowerCase(Locale.ROOT);
        switch (e) {
            case "chrome.exe": return "Google Chrome";
            case "msedge.exe": return "Microsoft Edge";
            case "browser.exe":
            case "yandexbrowser.exe":
                // browser.exe бывает и у других программ — считаем браузером только файл из папки Яндекса.
                if (e.equals("yandexbrowser.exe") || p.contains("yandex")) return "Яндекс Браузер";
                return "";
            case "opera.exe": return "Opera";
            case "brave.exe": return "Brave";
            case "vivaldi.exe": return "Vivaldi";
            case "chromium.exe": return "Chromium";
            case "firefox.exe": return "Firefox";
            default: return "";
        }
    }

    /** Запущенные браузеры из поддерживаемых семейств (без PC Care и посторонних процессов). */
    public static List<Running> runningBrowsers() {
        List<Running> res = new ArrayList<>();
        try {
            for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                try {
                    String cmd = ph.info().command().orElse("");
                    if (cmd.isBlank()) continue;
                    String exe;
                    try {
                        PathName pn = pathInfo(cmd);
                        exe = pn.name;
                    } catch (Exception e) { continue; }
                    String browser = browserForExe(exe, cmd);
                    if (browser.isEmpty()) continue;
                    res.add(new Running(ph.pid(), browser, exe, cmd));
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return res;
    }

    private static final class PathName {
        final String name;
        PathName(String name) { this.name = name; }
    }

    private static PathName pathInfo(String cmd) {
        String c = cmd.replace('/', '\\');
        int i = c.lastIndexOf('\\');
        return new PathName(i >= 0 ? c.substring(i + 1) : c);
    }

    private static String describe(List<Running> rs) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Running r : rs) counts.merge(r.browser, 1, Integer::sum);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getKey());
            if (e.getValue() > 1) sb.append(" (").append(e.getValue()).append(" проц.)");
        }
        return sb.toString();
    }

    /**
     * Если браузеры открыты — показывает предупреждение и спрашивает разрешение закрыть их.
     * При согласии принудительно завершает процессы браузеров. Вызывать из потока Swing (EDT).
     */
    public static CloseResult promptCloseIfRunning(Component parent) {
        List<Running> rs = runningBrowsers();
        if (rs.isEmpty()) return new CloseResult(0, 0, "");
        String names = describe(rs);
        String msg = "Сейчас открыты браузеры:<br><b>" + esc(names) + "</b><br><br>"
                + "Пока браузер открыт, он может блокировать файлы Cookies (особенно Яндекс Браузер) — "
                + "тогда cookies не прочитаются.<br><br>"
                + "Закрыть браузеры принудительно и прочитать cookies?<br>"
                + "<span style='color:#F87171'>Все вкладки будут закрыты; несохранённые данные могут потеряться.</span>";
        boolean yes = Theme.confirm(parent, "Браузеры открыты", msg, "Закрыть браузеры", true);
        if (!yes) {
            return new CloseResult(0, rs.size(), "Браузеры оставлены открытыми (" + names + ") — часть Cookies может быть недоступна.");
        }
        CloseResult res = closeAll(rs);
        AppData.history("Закрытие браузеров перед чтением cookies: " + names + " — закрыто процессов: " + res.closed
                + (res.remaining > 0 ? ", осталось: " + res.remaining : ""));
        return res;
    }

    /** Принудительно закрывает переданные процессы браузеров (и их дочерние процессы). */
    public static CloseResult closeAll(List<Running> rs) {
        int requested = 0;
        List<ProcessHandle> targets = new ArrayList<>();
        for (Running r : rs) {
            try {
                ProcessHandle ph = ProcessHandle.of(r.pid).orElse(null);
                if (ph == null || !ph.isAlive()) continue;
                try { ph.descendants().forEach(d -> { try { d.destroyForcibly(); } catch (Throwable ignored) {} }); } catch (Throwable ignored) {}
                ph.destroyForcibly();
                targets.add(ph);
                requested++;
            } catch (Throwable ignored) {}
        }
        long deadline = System.currentTimeMillis() + 3500L;
        while (System.currentTimeMillis() < deadline) {
            boolean any = false;
            for (ProcessHandle ph : targets) if (ph.isAlive()) { any = true; break; }
            if (!any) break;
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        int closed = 0;
        for (ProcessHandle ph : targets) if (!ph.isAlive()) closed++;
        try { Thread.sleep(350); } catch (InterruptedException ignored) {}
        int remaining = runningBrowsers().size();
        String m = remaining > 0
                ? "Закрыто процессов браузеров: " + closed + ", ещё осталось: " + remaining + "."
                : "Браузеры закрыты (процессов: " + closed + ").";
        return new CloseResult(closed, remaining, m);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

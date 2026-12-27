package com.pccare;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Встроенный белый список безопасных процессов и компонентов PC Care.
 * Действует на любом компьютере без ручной настройки и дополняет пользовательский
 * список data\allowed-programs.txt: такие процессы не считаются установщиками и не
 * перехватываются авто-песочницей.
 */
final class SafeProcesses {
    private SafeProcesses() {}

    /** Исполняемые файлы Java: JDK/JRE, OpenJDK, jpackage-runtime PC Care. */
    private static final Set<String> JAVA_TOOLS = Set.of(
            "java.exe", "javaw.exe", "javac.exe", "jshell.exe", "jar.exe", "javadoc.exe", "javap.exe",
            "jpackage.exe", "jlink.exe", "keytool.exe", "jarsigner.exe", "jdeps.exe", "jcmd.exe",
            "jconsole.exe", "jdb.exe", "jps.exe", "jstack.exe", "jstat.exe", "jinfo.exe", "jmap.exe",
            "jfr.exe", "jrunscript.exe", "rmiregistry.exe", "serialver.exe"
    );

    /** Системные процессы Windows (доверяем только внутри папки Windows). */
    private static final Set<String> WINDOWS_SAFE = Set.of(
            "explorer.exe", "svchost.exe", "runtimebroker.exe", "taskhostw.exe", "taskhost.exe",
            "searchhost.exe", "searchindexer.exe", "searchprotocolhost.exe", "searchfilterhost.exe",
            "dllhost.exe", "sihost.exe", "ctfmon.exe", "conhost.exe", "dwm.exe", "fontdrvhost.exe",
            "shellexperiencehost.exe", "startmenuexperiencehost.exe", "textinputhost.exe",
            "applicationframehost.exe", "msedgewebview2.exe", "securityhealthsystray.exe",
            "securityhealthservice.exe", "smartscreen.exe", "backgroundtaskhost.exe",
            "wmiprvse.exe", "spoolsv.exe", "audiodg.exe", "dashost.exe", "unsecapp.exe",
            "taskmgr.exe", "mscorsvw.exe", "wudfhost.exe", "lockapp.exe", "logonui.exe", "winlogon.exe",
            "trustedinstaller.exe", "tiworker.exe", "dismhost.exe", "mousocoreworker.exe",
            "usocoreworker.exe", "usoclient.exe", "wuauclt.exe", "compattelrunner.exe",
            "gamebarpresencewriter.exe"
    );

    /** Известные безопасные программы и среды выполнения. */
    private static final Set<String> SAFE_APPS = Set.of(
            "python.exe", "pythonw.exe", "py.exe", "node.exe", "code.exe", "githubdesktop.exe",
            "git.exe", "windowsterminal.exe", "cmd.exe", "powershell.exe", "pwsh.exe",
            "notepad.exe", "notepad++.exe", "7zfm.exe", "winrar.exe", "vlc.exe",
            "chrome.exe", "msedge.exe", "firefox.exe", "browser.exe", "opera.exe", "brave.exe",
            "vivaldi.exe", "telegram.exe", "skrinshoter.exe", "onedrive.exe",
            "max.exe", "maxmessenger.exe"
    );

    /** Компоненты PC Care: портативный Sandboxie Plus и ClamAV из комплекта. */
    private static final Set<String> BUNDLED_COMPONENTS = Set.of(
            "sandboxie.exe", "sandboxie-plus.exe", "sbiesvc.exe", "sbiectrl.exe", "sbieinjector.exe",
            "sandboxiedcomlaunch.exe", "clamscan.exe", "clamd.exe", "clamav.exe", "freshclam.exe"
    );

    static boolean isTrusted(String filePath) {
        if (filePath == null || filePath.isBlank()) return false;
        try {
            return isTrusted(Path.of(filePath.trim().replace("\"", "")));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isTrusted(Path exe) {
        if (exe == null) return false;
        try {
            Path p = exe.toAbsolutePath().normalize();
            String low = p.toString().toLowerCase(Locale.ROOT).replace('/', '\\');
            String base = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (base.isEmpty()) return false;

            // 1) Сама PC Care и всё, что лежит в её папке (данные, av, runtime, app).
            String home = AppData.home().toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT).replace('/', '\\');
            if (!home.isEmpty() && (low.equals(home) || low.startsWith(home + "\\"))) return true;
            // 2) Лаунчеры рядом с программой: PC Care.exe, PC Care (от администратора).exe.
            if (base.startsWith("pc care") && base.endsWith(".exe")) return true;

            // 3) Java: только настоящие runtime/JDK (рядом java.dll) или Oracle javapath.
            if (JAVA_TOOLS.contains(base) && isJavaRuntime(p, low)) return true;

            // 4) Портативные Sandboxie Plus / ClamAV из комплекта PC Care.
            if (BUNDLED_COMPONENTS.contains(base)
                    && (low.contains("\\sandboxie") || low.contains("\\clamav"))) return true;

            // 5) Системные процессы Windows — только из папки Windows.
            String windir = envPath("WINDIR", envPath("SystemRoot", "C:\\Windows"));
            if (WINDOWS_SAFE.contains(base) && startsWithDir(low, windir)) return true;

            // 6) Известные безопасные программы — только в стандартных папках установки,
            //    не в Temp, Загрузках, на Рабочем столе и в общих папках.
            if (SAFE_APPS.contains(base) && isSafeInstallLocation(low)) return true;
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean isJavaRuntime(Path exe, String low) {
        Path dir = exe.getParent();
        if (dir != null) {
            try {
                if (Files.isRegularFile(dir.resolve("java.dll"))) return true;
            } catch (Exception ignored) {}
        }
        // Oracle javapath: C:\Program Files\Common Files\Oracle\Java\javapath\java.exe
        return low.contains("\\oracle\\java\\javapath\\");
    }

    private static boolean isSafeInstallLocation(String low) {
        String windir = envPath("WINDIR", envPath("SystemRoot", "C:\\Windows"));
        String pf = envPath("ProgramFiles", "C:\\Program Files");
        String pf86 = envPath("ProgramFiles(x86)", "C:\\Program Files (x86)");
        String programData = envPath("ProgramData", "C:\\ProgramData");
        String localAppData = envPath("LOCALAPPDATA", "");
        String appData = envPath("APPDATA", "");
        String temp = envPath("TEMP", "");
        String localTemp = localAppData.isEmpty() ? "" : Path.of(localAppData, "Temp").toString();
        String user = userProfile();
        String downloads = user.isEmpty() ? "" : Path.of(user, "Downloads").toString();
        String desktop = user.isEmpty() ? "" : Path.of(user, "Desktop").toString();
        String publicDir = envPath("PUBLIC", "C:\\Users\\Public");
        String localPrograms = localAppData.isEmpty() ? "" : Path.of(localAppData, "Programs").toString();
        String githubDesktop = localAppData.isEmpty() ? "" : Path.of(localAppData, "GitHubDesktop").toString();

        // Опасные для доверенных имён места — раньше проверки стандартных папок.
        if (inDir(low, temp) || inDir(low, localTemp) || inDir(low, downloads) || inDir(low, desktop)
                || (!publicDir.isEmpty() && (inDir(low, Path.of(publicDir, "Downloads").toString())
                || inDir(low, Path.of(publicDir, "Desktop").toString())))) {
            return false;
        }
        if (inDir(low, pf) || inDir(low, pf86) || inDir(low, programData) || inDir(low, windir)
                || inDir(low, localPrograms) || inDir(low, githubDesktop)) {
            return true;
        }
        // Известные папки браузеров, мессенджеров и OneDrive при установке для пользователя.
        return low.contains("\\google\\chrome\\application\\")
                || low.contains("\\microsoft\\edge\\application\\")
                || low.contains("\\mozilla firefox\\")
                || low.contains("\\yandex\\yandexbrowser\\")
                || low.contains("\\operabrowser\\")
                || low.contains("\\bravesoftware\\")
                || low.contains("\\vivaldi\\application\\")
                || low.contains("\\telegram desktop\\")
                || low.contains("\\microsoft\\onedrive\\");
    }

    private static boolean inDir(String path, String dir) {
        return startsWithDir(path, dir);
    }

    private static boolean startsWithDir(String path, String dir) {
        if (dir == null || dir.isBlank()) return false;
        String d = dir.replace('/', '\\').toLowerCase(Locale.ROOT);
        while (d.endsWith("\\")) d = d.substring(0, d.length() - 1);
        return !d.isEmpty() && (path.equals(d) || path.startsWith(d + "\\"));
    }

    private static String envPath(String name, String fallback) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) v = fallback;
        if (v == null) return "";
        v = v.replace('/', '\\');
        while (v.endsWith("\\")) v = v.substring(0, v.length() - 1);
        return v;
    }

    private static String userProfile() {
        String user = System.getenv("USERPROFILE");
        if (user == null || user.isEmpty()) {
            try { user = Path.of(System.getProperty("user.home")).toAbsolutePath().toString(); } catch (Exception ignored) {}
        }
        return user == null ? "" : user.replace('/', '\\');
    }
}

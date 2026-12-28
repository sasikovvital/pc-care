package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Изолированный запуск установщика в песочницах:
 *   — портативный Sandboxie Plus из комплекта PC Care (папка av\sandboxie, ничего устанавливать не нужно):
 *     службы SbieSvc/SbieDrv поднимаются напрямую через KmdUtil elevated-наблюдателем, который запускается
 *     автоматически при первом использовании песочницы (UAC только если PC Care не запущена от администратора)
 *     и при выходе из PC Care закрывает ящик и снимает службы и драйвер;
 *   — Sandboxie Plus, установленная на компьютере;
 *   — Windows Sandbox (встроенная ВМ Windows Pro/Enterprise/Education; PC Care может включить компонент);
 *   — песочница PC Care (снимок и откат) — всегда доступна.
 */
public final class SandboxBridge {
    private SandboxBridge() {}

    public static final String SANDBOXIE_URL = "https://github.com/sandboxie-plus/Sandboxie";
    public static final String WINDOWS_SANDBOX_FEATURE = "Containers-DisposableClientVM";
    public static final String WINDOWS_SANDBOX_INFO = "https://learn.microsoft.com/windows/security/application-security/application-isolation/windows-sandbox/windows-sandbox-overview";

    private static boolean watcherStarted = false;

    /** Встроенный портативный Sandboxie Plus в папке программы: <папка программы>\av\sandboxie (при необходимости распаковывается из av.pak). */
    public static Path bundledSandboxieDir() {
        AvBundle.ensureExtracted();
        return AppData.home().resolve("av").resolve("sandboxie");
    }

    public static Path bundledSandboxieStart() {
        Path p = bundledSandboxieDir().resolve("Start.exe");
        try { return Files.isRegularFile(p) ? p : null; } catch (Exception e) { return null; }
    }

    /** Путь к WindowsSandbox.exe, если компонент «Песочница Windows» включён. */
    public static Path windowsSandboxExe() {
        String sys = Windows.env("SystemRoot", "C:\\Windows");
        List<Path> cs = new ArrayList<>();
        cs.add(Path.of(sys, "System32", "WindowsSandbox.exe"));
        cs.add(Path.of(sys, "Sysnative", "WindowsSandbox.exe"));
        String local = Windows.env("LOCALAPPDATA", "");
        if (!local.isBlank()) cs.add(Path.of(local, "Microsoft", "WindowsApps", "WindowsSandbox.exe"));
        for (Path p : cs) {
            try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) {}
        }
        return null;
    }

    /** Путь к Start.exe: сначала встроенный портативный Sandboxie из комплекта, затем установленный в системе. */
    public static Path sandboxieStart() {
        Path bundled = bundledSandboxieStart();
        if (bundled != null) return bundled;
        List<Path> cs = new ArrayList<>();
        for (String env : new String[]{"ProgramFiles", "ProgramFiles(x86)"}) {
            String pf = Windows.env(env, "");
            if (pf.isBlank()) continue;
            cs.add(Path.of(pf, "Sandboxie-Plus", "Start.exe"));
            cs.add(Path.of(pf, "Sandboxie", "Start.exe"));
        }
        cs.add(Path.of("C:\\Program Files\\Sandboxie-Plus\\Start.exe"));
        cs.add(Path.of("C:\\Program Files\\Sandboxie\\Start.exe"));
        for (Path p : cs) {
            try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) {}
        }
        return null;
    }

    public static boolean isBundledSandboxie(Path start) {
        if (start == null) return false;
        try {
            return start.toAbsolutePath().normalize().startsWith(bundledSandboxieDir().toAbsolutePath().normalize());
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean windowsSandboxAvailable() { return windowsSandboxExe() != null; }
    public static boolean sandboxieAvailable() { return sandboxieStart() != null; }

    /** Запущена ли текущая PC Care с правами администратора (High/System integrity). */
    public static boolean isElevated() {
        try {
            Utils.Proc r = Utils.run(List.of("whoami.exe", "/groups"), 10);
            String o = r.out() == null ? "" : r.out().toUpperCase(Locale.ROOT);
            return o.contains("S-1-16-12288") || o.contains("S-1-16-16384");
        } catch (Exception e) {
            return false;
        }
    }

    /** Поддерживает ли редакция Windows Windows Sandbox (Pro/Enterprise/Education; Home — нет). */
    public static boolean windowsSandboxEditionSupported() {
        try {
            Utils.Proc r = Utils.run(List.of("reg.exe", "query", "HKLM\\SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "/v", "EditionID"), 10);
            String o = r.out() == null ? "" : r.out().toLowerCase(Locale.ROOT);
            return o.contains("professional") || o.contains("enterprise") || o.contains("education");
        } catch (Exception e) {
            return false;
        }
    }

    public static String windowsSandboxStatus() {
        if (windowsSandboxAvailable()) return "Windows Sandbox: доступна (изолированная копия Windows)";
        if (windowsSandboxEditionSupported()) {
            return "Windows Sandbox: компонент не включён — PC Care может включить его (нужны права администратора и перезагрузка)";
        }
        return "Windows Sandbox: недоступна — поддерживается только в Windows Pro/Enterprise/Education; используйте портативный Sandboxie Plus из комплекта PC Care";
    }

    public static String sandboxieStatus() {
        Path start = sandboxieStart();
        if (start == null) return "Sandboxie Plus: не найдена";
        if (isBundledSandboxie(start)) {
            return "Sandboxie Plus: портативная версия из комплекта PC Care (запускается автоматически при необходимости; "
                    + (isElevated() ? "PC Care уже от администратора — UAC не потребуется"
                    : "если PC Care от администратора — без UAC, иначе один запрос UAC") + ")";
        }
        return "Sandboxie Plus: найдена — " + start;
    }

    public static String statusText() {
        return windowsSandboxStatus() + " · " + sandboxieStatus();
    }

    /** Запущена ли служба Sandboxie (SbieSvc) — без неё Start.exe не может создать ящик. */
    public static boolean sandboxieDriverRunning() {
        try {
            Utils.Proc r = Utils.run(List.of("sc.exe", "query", "SbieSvc"), 10);
            if (r.code() != 0) return false;
            String o = r.out() == null ? "" : r.out().toUpperCase(Locale.ROOT);
            return o.contains("RUNNING") || Pattern.compile(":\\s*4\\s").matcher(o).find();
        } catch (Exception e) {
            return false;
        }
    }

    /** Портативный ли это Sandboxie (встроенный из комплекта или распакованный пользователем со своим Sandboxie.ini). */
    private static boolean isPortableSandboxie(Path start) {
        if (start == null || start.getParent() == null) return false;
        if (isBundledSandboxie(start)) return true;
        Path dir = start.getParent();
        if (!Files.isRegularFile(dir.resolve("Sandboxie.ini"))) return false;
        String p = dir.toAbsolutePath().toString().toLowerCase(Locale.ROOT);
        String pf = Windows.env("ProgramFiles", "").toLowerCase(Locale.ROOT);
        String pf86 = Windows.env("ProgramFiles(x86)", "").toLowerCase(Locale.ROOT);
        if ((!pf.isBlank() && p.startsWith(pf)) || (!pf86.isBlank() && p.startsWith(pf86))) return false;
        return true;
    }

    private static String psQuote(String s) {
        return "'" + (s == null ? "" : s.replace("'", "''")) + "'";
    }

    private static void setIniValue(List<String> lines, String section, String key, String value) {
        int secStart = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().equalsIgnoreCase("[" + section + "]")) { secStart = i; break; }
        }
        if (secStart < 0) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).isBlank()) lines.add("");
            lines.add("[" + section + "]");
            lines.add(key + "=" + value);
            return;
        }
        int end = lines.size();
        for (int i = secStart + 1; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("[") && t.endsWith("]")) { end = i; break; }
        }
        for (int i = secStart + 1; i < end; i++) {
            String t = lines.get(i).trim();
            if (t.toLowerCase(Locale.ROOT).startsWith(key.toLowerCase(Locale.ROOT) + "=")) {
                lines.set(i, key + "=" + value);
                return;
            }
        }
        lines.add(end, key + "=" + value);
    }

    /** Прописывает в Sandboxie.ini рядом со Start.exe путь ящиков и секцию [PCCareSandbox]. */
    private static void ensurePortableConfig(Path start) {
        try {
            Path dir = start.getParent();
            if (dir == null) return;
            Path ini = dir.resolve("Sandboxie.ini");
            Path boxRoot = AppData.home().resolve("av").resolve("Sandbox").resolve("%SANDBOX%");
            List<String> lines = Files.isRegularFile(ini)
                    ? new ArrayList<>(Files.readAllLines(ini, StandardCharsets.UTF_8))
                    : new ArrayList<>();
            setIniValue(lines, "GlobalSettings", "FileRootPath", boxRoot.toString());
            setIniValue(lines, "PCCareSandbox", "Enabled", "y");
            setIniValue(lines, "PCCareSandbox", "ConfigLevel", "10");
            Files.writeString(ini, String.join("\r\n", lines) + "\r\n", StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    /**
     * Сценарий elevated-наблюдателя: ставит и запускает службы SbieSvc/SbieDrv напрямую через KmdUtil,
     * ждёт, пока PC Care работает, а при её выходе завершает ящик, удаляет его содержимое и снимает службы/драйвер.
     */
    private static String buildWatcherScript(Path start) {
        Path dir = start.getParent();
        Path kmd = dir.resolve("KmdUtil.exe");
        Path msg = dir.resolve("SbieMsg.dll");
        Path drv = dir.resolve("SbieDrv.sys");
        Path svc = dir.resolve("SbieSvc.exe");
        Path log = AppData.tempDir().resolve("sandboxie-cleanup.log");
        long pcPid = ProcessHandle.current().pid();
        StringBuilder sb = new StringBuilder();
        sb.append("$ErrorActionPreference = 'SilentlyContinue'\r\n");
        sb.append("$log = ").append(psQuote(log.toString())).append("\r\n");
        sb.append("function Log($m) { $m | Out-File $log -Append -Encoding utf8 }\r\n");
        sb.append("function RunKmd([string]$desc, [string]$argline) {\r\n");
        sb.append("  $psi = New-Object System.Diagnostics.ProcessStartInfo\r\n");
        sb.append("  $psi.FileName = ").append(psQuote(kmd.toString())).append("\r\n");
        sb.append("  $psi.Arguments = $argline\r\n");
        sb.append("  $psi.UseShellExecute = $false\r\n");
        sb.append("  $p = [System.Diagnostics.Process]::Start($psi)\r\n");
        sb.append("  if (-not $p.WaitForExit(15000)) { Log ($desc + ': TIMEOUT'); Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue } else { Log ($desc + ': exit=' + $p.ExitCode) }\r\n");
        sb.append("}\r\n");
        sb.append("Log ('start ' + (Get-Date -Format HH:mm:ss))\r\n");
        sb.append("$q = & sc.exe query SbieDrv 2>$null\r\n");
        sb.append("if ($LASTEXITCODE -ne 0) { RunKmd 'install SbieDrv' ").append(psQuote("install SbieDrv \"" + drv + "\" type=kernel start=demand msgfile=\"" + msg + "\" altitude=86900")).append(" }\r\n");
        sb.append("$q = & sc.exe query SbieSvc 2>$null\r\n");
        sb.append("if ($LASTEXITCODE -ne 0) { RunKmd 'install SbieSvc' ").append(psQuote("install SbieSvc \"" + svc + "\" type=own start=auto msgfile=\"" + msg + "\" \"display=Sandboxie Service\" group=UIGroup")).append(" }\r\n");
        sb.append("RunKmd 'start SbieSvc' 'start SbieSvc'\r\n");
        sb.append("while (Get-Process -Id ").append(pcPid).append(" -ErrorAction SilentlyContinue) { Start-Sleep -Seconds 2 }\r\n");
        sb.append("Log ('pccare exited ' + (Get-Date -Format HH:mm:ss))\r\n");
        sb.append("$psi = New-Object System.Diagnostics.ProcessStartInfo\r\n");
        sb.append("$psi.FileName = ").append(psQuote(start.toString())).append("\r\n");
        sb.append("$psi.UseShellExecute = $false\r\n");
        sb.append("$psi.Arguments = '/box:PCCareSandbox /terminate'\r\n");
        sb.append("$p = [System.Diagnostics.Process]::Start($psi); if (-not $p.WaitForExit(8000)) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }; Start-Sleep -Seconds 1\r\n");
        sb.append("$psi.Arguments = '/box:PCCareSandbox delete_sandbox_silent'\r\n");
        sb.append("$p = [System.Diagnostics.Process]::Start($psi); if (-not $p.WaitForExit(10000)) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }\r\n");
        sb.append("& sc.exe stop SbieSvc 2>&1 | Out-Null; Start-Sleep -Seconds 2; & sc.exe delete SbieSvc 2>&1 | Out-Null\r\n");
        sb.append("$q = & sc.exe query SbieDrv 2>$null\r\n");
        sb.append("if ($LASTEXITCODE -eq 0) {\r\n");
        sb.append("  if (Test-Path ").append(psQuote(kmd.toString())).append(") { RunKmd 'stop SbieDrv' 'stop SbieDrv' }\r\n");
        sb.append("  $q = & sc.exe query SbieDrv 2>$null\r\n");
        sb.append("  if ($LASTEXITCODE -eq 0) { & sc.exe delete SbieDrv 2>&1 | Out-Null }\r\n");
        sb.append("}\r\n");
        sb.append("Get-Process -Name SbieSvc -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue\r\n");
        sb.append("Log 'cleanup done'\r\n");
        return sb.toString();
    }

    /**
     * Запускает elevated-наблюдателя: если PC Care уже от администратора — напрямую (без UAC),
     * иначе автоматически запрашивает права администратора через обычный запрос UAC.
     */
    private static boolean launchWatcher(Path start) {
        try {
            String script = buildWatcherScript(start);
            String enc = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            if (isElevated()) {
                new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-EncodedCommand", enc)
                        .redirectErrorStream(true).start();
                return true;
            }
            String argLine = "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -EncodedCommand " + enc;
            String ps = "$ErrorActionPreference='Stop'; try { Start-Process -FilePath 'powershell.exe' -ArgumentList "
                    + psQuote(argLine) + " -Verb RunAs -WindowStyle Hidden } catch { exit 10 }";
            Utils.Proc r = Utils.run(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps), 90);
            return r.code() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Поднимает портативные службы Sandboxie при необходимости и ждёт их готовности. */
    private static boolean ensurePortableSandboxie(Path start) {
        if (sandboxieDriverRunning() && watcherStarted) return true;
        ensurePortableConfig(start);
        if (!watcherStarted) {
            if (!launchWatcher(start)) return false;
            watcherStarted = true;
        }
        for (int i = 0; i < 45; i++) {
            if (sandboxieDriverRunning()) return true;
            try { Thread.sleep(1000); } catch (InterruptedException e) { break; }
        }
        watcherStarted = sandboxieDriverRunning();
        return watcherStarted;
    }

    /** Папка ящика PCCareSandbox (для установленной Sandboxie — в %LOCALAPPDATA%\\Sandbox). */
    public static Path boxRoot() {
        Path bundled = AppData.home().resolve("av").resolve("Sandbox").resolve("PCCareSandbox");
        Path start = sandboxieStart();
        if (start != null && !isPortableSandboxie(start)) {
            String local = Windows.env("LOCALAPPDATA", "");
            Path inst = local.isBlank() ? bundled : Path.of(local, "Sandbox", "PCCareSandbox");
            if (Files.isDirectory(inst) || !Files.isDirectory(bundled)) return inst;
        }
        return bundled;
    }

    /** Папка пользовательских файлов внутри ящика (то, что установщик создал в профиле). */
    public static Path boxUserRoot() {
        return boxRoot().resolve("user").resolve("current");
    }

    /** Готовит портативный Sandboxie к работе (при необходимости автоматически запрашивает права администратора). */
    public static boolean preparePortableSandboxie() {
        Path start = sandboxieStart();
        if (start == null) return false;
        if (isPortableSandboxie(start)) return ensurePortableSandboxie(start);
        return sandboxieDriverRunning();
    }

    /**
     * Запускает Start.exe с русским языком интерфейса потока (SetThreadPreferredUILanguages ru-RU),
     * чтобы окна Sandboxie («запрашивает права администратора», «Запустить в песочнице») выходили по-русски.
     * PowerShell вызывает WinAPI, затем стартует Start.exe; дочерние процессы наследуют язык.
     */
    private static boolean launchStartRussian(Path start, String arguments, int timeoutSec) {
        try {
            String ps = "$m='[DllImport(\"kernel32.dll\")] public static extern uint SetThreadUILanguage(uint l); "
                    + "[DllImport(\"kernel32.dll\", CharSet=CharSet.Unicode)] public static extern bool SetThreadPreferredUILanguages(uint flags, string langs, out uint count);';"
                    + "Add-Type -Namespace PC -Name UILang -MemberDefinition $m -ErrorAction SilentlyContinue;"
                    + "[uint32]$c=0;"
                    + "[void][PC.UILang]::SetThreadPreferredUILanguages(8, ('ru-RU'+[char]0+[char]0), [ref]$c);"
                    + "[void][PC.UILang]::SetThreadUILanguage(1049);"
                    + "Start-Process -FilePath " + psQuote(start.toString()) + " -ArgumentList " + psQuote(arguments) + " | Out-Null";
            Utils.Proc r = Utils.run(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps), timeoutSec);
            return r.ok();
        } catch (Exception e) {
            return false;
        }
    }

    /** Запускает файл (например, копию установщика) в ящике PCCareSandbox. */
    public static boolean launchInBox(String filePath) {
        Path start = sandboxieStart();
        if (start == null) return false;
        return launchStartRussian(start, "/box:PCCareSandbox \"" + filePath + "\"", 30);
    }

    /** PID процессов, работающих сейчас в ящике PCCareSandbox (пустой список — в ящике никого нет). */
    public static List<Integer> boxProcessIds() {
        List<Integer> res = new ArrayList<>();
        Path start = sandboxieStart();
        if (start == null) return res;
        // Без запущенной службы Sandboxie (SbieSvc) Start.exe показывает модальное окно ошибки
        // «SBIE2331 Service start failed» со звуком — опрашивать процессы ящика в этом состоянии нельзя.
        if (!sandboxieDriverRunning()) return res;
        if (!Files.isDirectory(boxRoot())) return res;
        try {
            Utils.Proc r = Utils.run(List.of(start.toString(), "/box:PCCareSandbox", "/listpids"), 8);
            String o = r.out() == null ? "" : r.out();
            for (String tok : o.split("[\\s,;]+")) {
                try {
                    int v = Integer.parseInt(tok.trim());
                    if (v > 0) res.add(v);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return res;
    }

    public record BoxFile(String relativePath, long size) {}

    /** Все файлы, появившиеся внутри ящика PCCareSandbox (без служебных файлов Sandboxie). */
    public static List<BoxFile> listBoxFiles() {
        List<BoxFile> res = new ArrayList<>();
        Path root = boxRoot();
        if (!Files.isDirectory(root)) return res;
        Path userRoot = boxUserRoot();
        String userPrefix = userRoot.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        try (var stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                try {
                    Path abs = p.toAbsolutePath().normalize();
                    String name = p.getFileName() == null ? "" : p.getFileName().toString();
                    String low = name.toLowerCase(Locale.ROOT);
                    if (low.equals("desktop.ini") || low.equals("dont-use.txt") || low.startsWith("reghive")) return;
                    String rel = root.relativize(p).toString();
                    String absStr = abs.toString();
                    if (absStr.toLowerCase(Locale.ROOT).startsWith(userPrefix + java.io.File.separator)) {
                        rel = absStr.substring(userPrefix.length() + 1);
                    }
                    long size = 0;
                    try { size = Files.size(p); } catch (Exception ignored) {}
                    res.add(new BoxFile(rel, size));
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
        res.sort(Comparator.comparing(BoxFile::relativePath, String.CASE_INSENSITIVE_ORDER));
        return res;
    }

    /**
     * Запускает установщик уже в реальной системе (после одобрения пользователя), с запросом UAC.
     * Возвращает null при успехе или текст ошибки.
     */
    public static String launchInSystem(String filePath) {
        try {
            if (filePath == null || !Files.isRegularFile(Path.of(filePath))) return "Установщик не найден: " + filePath;
            String low = filePath.toLowerCase(Locale.ROOT);
            String ps;
            if (low.endsWith(".msi")) {
                ps = "$ErrorActionPreference='Stop'; try { Start-Process -FilePath 'msiexec.exe' -ArgumentList '/i'," + psQuote(filePath) + " -Verb RunAs } catch { exit 10 }";
            } else {
                ps = "$ErrorActionPreference='Stop'; try { Start-Process -FilePath " + psQuote(filePath) + " -Verb RunAs } catch { exit 10 }";
            }
            Utils.Proc r = Utils.run(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps), 60);
            if (r.code() != 0) return "Не удалось запустить установщик в системе (возможно, отменён запрос прав администратора UAC).";
            return null;
        } catch (Exception e) {
            return "Не удалось запустить установщик: " + e.getMessage();
        }
    }

    private static String xmlEsc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * Создаёт .wsb-файл конфигурации Windows Sandbox: папка установщика подключается только для чтения,
     * при входе в песочницу автоматически запускается установщик (.exe или .msi).
     */
    public static Path writeWsb(String installerPath) throws Exception {
        Path inst = Path.of(installerPath);
        if (!Files.isRegularFile(inst)) throw new IllegalArgumentException("Установщик не найден: " + installerPath);
        Path hostDir = inst.getParent();
        Path dir = AppData.tempDir().resolve("wsb-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
        Files.createDirectories(dir);
        Path wsb = dir.resolve("pccare-sandbox.wsb");
        String name = inst.getFileName().toString();
        String command;
        if (name.toLowerCase(Locale.ROOT).endsWith(".msi")) {
            command = "msiexec.exe /i \"C:\\PC Care Installer\\" + name + "\"";
        } else {
            command = "\"C:\\PC Care Installer\\" + name + "\"";
        }
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<Configuration>\n"
                + "  <MappedFolders>\n"
                + "    <MappedFolder>\n"
                + "      <HostFolder>" + xmlEsc(hostDir.toString()) + "</HostFolder>\n"
                + "      <SandboxFolder>C:\\PC Care Installer</SandboxFolder>\n"
                + "      <ReadOnly>true</ReadOnly>\n"
                + "    </MappedFolder>\n"
                + "  </MappedFolders>\n"
                + "  <Networking>Default</Networking>\n"
                + "  <LogonCommand>\n"
                + "    <Command>" + xmlEsc(command) + "</Command>\n"
                + "  </LogonCommand>\n"
                + "</Configuration>\n";
        Files.writeString(wsb, xml, StandardCharsets.UTF_8);
        return wsb;
    }

    /** Запускает установщик в Windows Sandbox (изолированная копия Windows; изменения исчезают при закрытии окна). */
    public static String runInWindowsSandbox(String installerPath) {
        Path exe = windowsSandboxExe();
        if (exe == null) return "Windows Sandbox недоступна на этом компьютере.\n" + windowsSandboxStatus();
        try {
            Path wsb = writeWsb(installerPath);
            new ProcessBuilder(exe.toString(), wsb.toString()).start();
            return "Windows Sandbox запускается.\nОткроется отдельная изолированная копия Windows; в ней автоматически начнётся установка: "
                    + Path.of(installerPath).getFileName() + ".\nПапка с установщиком подключена только для чтения. Все изменения и файлы внутри песочницы исчезнут при её закрытии — система останется нетронутой.\nКонфигурация: " + wsb;
        } catch (Exception e) {
            return "Не удалось запустить Windows Sandbox: " + e.getMessage();
        }
    }

    /**
     * Включает компонент «Песочница Windows» в Windows Pro/Enterprise/Education через DISM (запрос UAC).
     * После включения нужна перезагрузка компьютера.
     */
    public static String enableWindowsSandbox() {
        if (windowsSandboxAvailable()) return "Windows Sandbox уже включена — выберите её в диалоге «Изолированная песочница».";
        if (!windowsSandboxEditionSupported()) {
            return "Windows Sandbox поддерживается только в Windows Pro, Enterprise и Education. В вашей редакции Windows она недоступна — "
                    + "используйте портативный Sandboxie Plus из комплекта PC Care (кнопка «Sandboxie Plus») или песочницу PC Care (снимок и откат).";
        }
        try {
            String ps = "$ErrorActionPreference='Stop'; try { $p = Start-Process -FilePath 'dism.exe' -ArgumentList '/online','/enable-feature','/featurename:"
                    + WINDOWS_SANDBOX_FEATURE + "','/all','/norestart' -Verb RunAs -Wait -PassThru; exit $p.ExitCode } catch { exit 1 }";
            Utils.Proc r = Utils.run(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps), 900);
            if (r.code() == 0 || r.code() == 3010) {
                return "Компонент «Песочница Windows» включён" + (r.code() == 3010 ? " (Windows требует перезагрузку)." : ".")
                        + "\nПерезагрузите компьютер — после этого Windows Sandbox появится в диалоге «Изолированная песочница».";
            }
            return "Включение «Песочницы Windows» не выполнено (код " + r.code() + "). Возможно, отменён запрос прав администратора (UAC) "
                    + "или компонент не поддерживается системой. Можно использовать портативный Sandboxie Plus из комплекта PC Care.";
        } catch (Exception e) {
            return "Не удалось включить Windows Sandbox: " + e.getMessage();
        }
    }

    /** Запускает установщик в песочнице Sandboxie Plus (ящик PCCareSandbox); портативную версию поднимает автоматически. */
    public static String runInSandboxie(String installerPath) {
        Path start = sandboxieStart();
        if (start == null) return "Sandboxie Plus не найдена.\n" + sandboxieStatus();
        try {
            if (!Files.isRegularFile(Path.of(installerPath))) return "Установщик не найден: " + installerPath;
            boolean portable = isPortableSandboxie(start);
            if (portable) {
                if (!ensurePortableSandboxie(start)) {
                    return "Не удалось автоматически запустить портативный Sandboxie Plus. "
                            + (isElevated() ? "PC Care уже от администратора — посмотрите журнал "
                            + AppData.tempDir().resolve("sandboxie-cleanup.log") + "."
                            : "Если запрос прав администратора (UAC) был отменён, повторите запуск и нажмите «Да». "
                            + "Можно также запустить PC Care через «PC Care (от администратора).exe».")
                            + "\n" + sandboxieStatus();
                }
            } else if (!sandboxieDriverRunning()) {
                return "Служба Sandboxie не запущена. Запустите Sandboxie Plus (SandMan.exe) или перезагрузите компьютер и повторите.";
            }
            if (!launchStartRussian(start, "/box:PCCareSandbox \"" + installerPath + "\"", 30)) {
                return "Не удалось запустить установщик через Sandboxie: Start.exe не запустился.";
            }
            String adminNote = isElevated()
                    ? "PC Care запущена от администратора — права уже есть, запрос UAC не потребовался."
                    : "Права администратора нужны только драйверу песочницы: Windows запросила их автоматически (обычный запрос UAC) при первом использовании песочницы; пока PC Care открыта, повторно UAC не спрашивается.";
            String extra = portable
                    ? "\nПесочница работает в портативном режиме: службы и драйвер Sandboxie загружены из комплекта PC Care и автоматически снимаются при выходе из PC Care."
                    : "";
            return "Установщик запущен в песочнице Sandboxie Plus (ящик PCCareSandbox).\n"
                    + "Изменения установщика останутся внутри песочницы Sandboxie и не затронут систему. "
                    + "Очистить ящик можно в Sandboxie Plus: ящик PCCareSandbox → «Удалить содержимое» (или в PC Care кнопкой «Очистить ящик Sandboxie»).\n"
                    + adminNote + extra;
        } catch (Exception e) {
            return "Не удалось запустить установщик через Sandboxie: " + e.getMessage();
        }
    }

    /**
     * Просит Sandboxie завершить программы в ящике PCCareSandbox и удалить его содержимое.
     * Команда Sandboxie: Start.exe /box:PCCareSandbox delete_sandbox_silent (без слэша; удаление в 2 фазы).
     */
    public static String clearSandboxieBox() {
        Path start = sandboxieStart();
        if (start == null) return "Sandboxie Plus не найдена.";
        Path portableRoot = AppData.home().resolve("av").resolve("Sandbox");
        Path boxDir = portableRoot.resolve("PCCareSandbox");
        boolean drv = sandboxieDriverRunning();
        if (drv) {
            try { Utils.run(List.of(start.toString(), "/box:PCCareSandbox", "/terminate"), 20); } catch (Exception ignored) {}
            try { Utils.run(List.of(start.toString(), "/box:PCCareSandbox", "delete_sandbox_silent"), 30); } catch (Exception ignored) {}
            // удаление идёт в две фазы: первая переименовывает папку в __Delete_…, вторая удаляет её асинхронно
            for (int i = 0; i < 12; i++) {
                if (!Files.exists(boxDir)) break;
                try { Thread.sleep(1000); } catch (InterruptedException e) { break; }
            }
            try { Utils.run(List.of(start.toString(), "/box:PCCareSandbox", "delete_sandbox_silent_phase2"), 60); } catch (Exception ignored) {}
            for (int i = 0; i < 8; i++) {
                if (!hasPendingDelete(portableRoot)) break;
                try { Thread.sleep(1000); } catch (InterruptedException e) { break; }
            }
        }
        List<Path> dirs = new ArrayList<>();
        dirs.add(boxDir);
        String local = Windows.env("LOCALAPPDATA", "");
        if (!local.isBlank()) dirs.add(Path.of(local, "Sandbox", "PCCareSandbox"));
        int n = 0;
        for (Path d : dirs) {
            try { if (Files.isDirectory(d)) n += WinSoftware.deleteTree(d); } catch (Exception ignored) {}
        }
        // остатки от фазы удаления __Delete_…
        try {
            if (Files.isDirectory(portableRoot)) {
                try (var ds = Files.newDirectoryStream(portableRoot, "__Delete_*")) {
                    for (Path p : ds) n += WinSoftware.deleteTree(p);
                }
            }
        } catch (Exception ignored) {}
        boolean left = false;
        for (Path d : dirs) { try { if (Files.exists(d)) left = true; } catch (Exception ignored) {} }
        if (hasPendingDelete(portableRoot)) left = true;
        return "Ящик Sandboxie PCCareSandbox очищен" + (left ? " (не полностью — закройте Sandboxie и повторите)." : " (удалено объектов: " + n + ").");
    }

    private static boolean hasPendingDelete(Path portableRoot) {
        try {
            if (!Files.isDirectory(portableRoot)) return false;
            try (var ds = Files.newDirectoryStream(portableRoot, "__Delete_*")) {
                return ds.iterator().hasNext();
            }
        } catch (Exception e) {
            return false;
        }
    }
}

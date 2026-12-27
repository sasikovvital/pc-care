package com.pccare;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Встроенная антивирусная проверка: Защитник Windows (MpCmdRun.exe) + проверка цифровой подписи
 * файла (Authenticode, работает без сети) + эвристика подозрительных путей.
 * Внешний антивирус не устанавливается: используются только средства самой Windows, пока программа запущена.
 */
public final class Antivirus {
    private Antivirus() {}

    public static final class DefenderStatus {
        public final boolean available;   // MpCmdRun.exe найден и ответил
        public final boolean enabled;     // Защитник включён
        public final boolean realtime;
        public final String signatureVersion, signatureUpdated, note;

        public DefenderStatus(boolean available, boolean enabled, boolean realtime,
                              String signatureVersion, String signatureUpdated, String note) {
            this.available = available;
            this.enabled = enabled;
            this.realtime = realtime;
            this.signatureVersion = signatureVersion == null ? "" : signatureVersion;
            this.signatureUpdated = signatureUpdated == null ? "" : signatureUpdated;
            this.note = note == null ? "" : note;
        }

        public String line() {
            if (!available) return "Защитник Windows недоступен" + (note.isEmpty() ? "" : " — " + note);
            if (!enabled) return "Защитник Windows выключен" + (note.isEmpty() ? "" : " — " + note);
            return "Защитник Windows включён" + (signatureVersion.isEmpty() ? "" : ", подписи " + signatureVersion)
                    + (signatureUpdated.isEmpty() ? "" : " от " + signatureUpdated);
        }
    }

    public static final class SigInfo {
        public final String status;   // Valid | NotSigned | HashMismatch | NotTrusted | UnknownError | ERROR
        public final String signer;

        public SigInfo(String status, String signer) {
            this.status = status == null ? "" : status;
            this.signer = signer == null ? "" : signer;
        }

        public boolean valid() { return "Valid".equalsIgnoreCase(status); }
        public boolean bad() { return "HashMismatch".equalsIgnoreCase(status); }

        public String text() {
            switch (status) {
                case "Valid": return "подпись действительна" + (signer.isEmpty() ? "" : " (" + signer + ")");
                case "NotSigned": return "файл без цифровой подписи";
                case "HashMismatch": return "подпись НЕ СОВПАДАЕТ — файл изменён после подписи";
                case "NotTrusted": return "сертификат подписи не доверенный";
                case "UnknownError": return "не удалось проверить подпись";
                case "ERROR": return "ошибка проверки подписи" + (signer.isEmpty() ? "" : ": " + signer);
                default: return "подпись: " + status + (signer.isEmpty() ? "" : " (" + signer + ")");
            }
        }
    }

    public static final class ScanResult {
        public final boolean threat;      // явная угроза/повреждённая подпись
        public final boolean suspicious;  // стоит проверить (нет подписи, Temp/Downloads)
        public final String shortText;    // короткая метка для строки списка
        public final String fullText;     // полный текст для вывода на вкладке
        public final String color;        // цвет метки (hex)

        public ScanResult(boolean threat, boolean suspicious, String shortText, String fullText, String color) {
            this.threat = threat;
            this.suspicious = suspicious;
            this.shortText = shortText;
            this.fullText = fullText;
            this.color = color;
        }
    }

    private static volatile DefenderStatus defenderCache = null;
    private static volatile String startupLog = "Проверка Защитника Windows ещё не завершена…";
    private static volatile boolean startupStarted = false;

    /** Путь к MpCmdRun.exe (Защитник Windows), если он есть на компьютере. */
    public static Path mpCmdRun() {
        List<Path> cands = new ArrayList<>();
        String pf = Windows.env("ProgramFiles", "C:\\Program Files");
        String pf86 = Windows.env("ProgramFiles(x86)", "");
        String pd = Windows.env("ProgramData", "C:\\ProgramData");
        cands.add(Path.of(pf, "Windows Defender", "MpCmdRun.exe"));
        if (!pf86.isBlank()) cands.add(Path.of(pf86, "Windows Defender", "MpCmdRun.exe"));
        try {
            Path plat = Path.of(pd, "Microsoft", "Windows Defender", "Platform");
            if (Files.isDirectory(plat)) {
                List<Path> dirs = new ArrayList<>();
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(plat)) {
                    for (Path d : ds) if (Files.isDirectory(d)) dirs.add(d);
                }
                dirs.sort((a, b) -> b.getFileName().toString().compareToIgnoreCase(a.getFileName().toString()));
                for (Path d : dirs) cands.add(d.resolve("MpCmdRun.exe"));
            }
        } catch (Exception ignored) {}
        for (Path c : cands) {
            try { if (Files.isRegularFile(c)) return c; } catch (Exception ignored) {}
        }
        return null;
    }

    /** Статус Защитника Windows (кэшируется; refresh=true — перечитать). */
    public static DefenderStatus defenderStatus(boolean refresh) {
        DefenderStatus c = defenderCache;
        if (c != null && !refresh) return c;
        DefenderStatus st;
        Path mp = mpCmdRun();
        String err = null;
        if (mp == null) {
            err = mpCmdRunNote();
            st = new DefenderStatus(false, false, false, "", "", err);
        } else {
            String script = "try { $s = Get-MpComputerStatus -ErrorAction Stop\n"
                    + "Write-Output ('OK`t' + [string]$s.AMServiceEnabled + '`t' + [string]$s.AntivirusEnabled + '`t' + [string]$s.AntivirusSignatureVersion + '`t' + [string]$s.AntivirusSignatureLastUpdated + '`t' + [string]$s.RealTimeProtectionEnabled)\n"
                    + "} catch { Write-Output ('ERR`t' + $_.Exception.Message) }";
            Utils.Proc r = Utils.ps(script, 20);
            String line = "";
            for (String l : Utils.lines(r.out())) { if (l.startsWith("OK\t") || l.startsWith("ERR\t")) { line = l; break; } }
            if (line.startsWith("OK\t")) {
                String[] f = Utils.tabs(line, 7);
                boolean am = "True".equalsIgnoreCase(f[1].trim());
                boolean av = "True".equalsIgnoreCase(f[2].trim());
                boolean rt = "True".equalsIgnoreCase(f[5].trim());
                st = new DefenderStatus(true, av || am, rt, f[3].trim(), f[4].trim(), "");
            } else {
                String note = line.startsWith("ERR\t") ? line.substring(4).trim() : "служба Защитника не отвечает";
                String svc = serviceState();
                st = new DefenderStatus(false, false, false, "", "", (svc.isEmpty() ? "" : "служба WinDefend: " + svc + ". ") + note);
            }
        }
        defenderCache = st;
        return st;
    }

    private static String mpCmdRunNote() {
        String svc = serviceState();
        if (svc.isEmpty()) return "MpCmdRun.exe не найден (Защитник Windows удалён или отключён в системе)";
        return "MpCmdRun.exe не найден, служба WinDefend: " + svc;
    }

    private static String serviceState() {
        try {
            Utils.Proc r = Utils.run(List.of("sc.exe", "query", "WinDefend"), 10);
            String o = r.out();
            if (o.contains("RUNNING")) return "работает";
            if (o.contains("STOPPED")) return "остановлена";
            if (o.contains("1060")) return "не установлена";
        } catch (Exception ignored) {}
        return "";
    }

    public static DefenderStatus cachedStatus() {
        DefenderStatus c = defenderCache;
        return c != null ? c : defenderStatus(false);
    }

    public static String startupLog() { return startupLog; }

    /**
     * Вызывается при запуске программы: в фоне определяет состояние Защитника и, если он включён
     * и подписи старше суток, обновляет их (MpCmdRun.exe -SignatureUpdate). Поток демон, поэтому
     * работа завершается вместе с программой. Ничего в систему, кроме обновления подписей самого
     * Защитника, не записывается.
     */
    public static void startupInit() {
        if (startupStarted) return;
        startupStarted = true;
        Thread t = new Thread(() -> {
            try {
                DefenderStatus st = defenderStatus(true);
                if (!st.available || !st.enabled) {
                    startupLog = st.line() + ". Доступны проверка цифровой подписи и VirusTotal.";
                    return;
                }
                if (needsUpdate(st.signatureUpdated)) {
                    startupLog = "Обновление подписей Защитника Windows…";
                    String res = updateSignatures();
                    st = defenderStatus(true);
                    startupLog = "Подписи обновлены: " + (res.isBlank() ? st.line() : res);
                } else {
                    startupLog = st.line() + " — подписи свежие.";
                }
            } catch (Throwable ex) {
                startupLog = "Защитник Windows: ошибка инициализации — " + ex.getMessage();
            }
        }, "pc-care-antivirus-init");
        t.setDaemon(true);
        t.start();
    }

    private static boolean needsUpdate(String updated) {
        if (updated == null || updated.isBlank()) return true;
        // формат: 26.12.2026 12:34:56 или 12/26/2026 12:34:56 — пытаемся понять дату
        try {
            String s = updated.trim().replace('T', ' ');
            String datePart = s.length() >= 10 ? s.substring(0, 10) : s;
            java.time.LocalDate d;
            if (datePart.contains(".")) {
                String[] p = datePart.split("\\.");
                d = java.time.LocalDate.of(Integer.parseInt(p[2].substring(0, 4)), Integer.parseInt(p[1]), Integer.parseInt(p[0]));
            } else if (datePart.contains("/")) {
                String[] p = datePart.split("/");
                int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
                d = java.time.LocalDate.of(Integer.parseInt(p[2].substring(0, 4)), a, b);
            } else if (datePart.contains("-")) {
                String[] p = datePart.split("-");
                d = java.time.LocalDate.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
            } else return false;
            return d.isBefore(java.time.LocalDate.now().minusDays(1));
        } catch (Exception e) {
            return false;
        }
    }

    /** Обновляет подписи Защитника Windows через MpCmdRun.exe -SignatureUpdate. Возвращает текст результата. */
    public static String updateSignatures() {
        Path mp = mpCmdRun();
        if (mp == null) return "Защитник Windows недоступен: MpCmdRun.exe не найден.";
        Utils.Proc r = Utils.run(List.of(mp.toString(), "-SignatureUpdate"), 300, Utils.OEM);
        String out = r.out().trim();
        if (out.length() > 400) out = out.substring(0, 400) + "…";
        if (r.ok()) return out.isEmpty() ? "подписи обновлены" : out;
        return "обновление не удалось (код " + r.code() + ")" + (out.isEmpty() ? "" : ": " + out);
    }

    /** Проверка цифровой подписи одного файла (Authenticode, без интернета). */
    public static SigInfo signatureCheck(String path) {
        if (path == null || path.isBlank()) return new SigInfo("ERROR", "файл не указан");
        List<SigInfo> res = signatureCheckAll(List.of(path));
        return res.isEmpty() ? new SigInfo("ERROR", "нет ответа") : res.get(0);
    }

    /** Пакетная проверка цифровых подписей файлов (один вызов PowerShell). */
    public static List<SigInfo> signatureCheckAll(List<String> paths) {
        List<SigInfo> out = new ArrayList<>();
        if (paths == null || paths.isEmpty()) return out;
        StringBuilder script = new StringBuilder();
        script.append("$files = @(");
        boolean first = true;
        for (String p : paths) {
            if (p == null || p.isBlank()) continue;
            if (!first) script.append(",");
            first = false;
            script.append(Utils.psq(p));
        }
        script.append(")\n");
        script.append("foreach ($f in $files) {\n");
        script.append("  try {\n");
        script.append("    $s = Get-AuthenticodeSignature -LiteralPath $f -ErrorAction Stop\n");
        script.append("    $st = [string]$s.Status\n");
        script.append("    $signer = ''\n");
        script.append("    if ($s.SignerCertificate -ne $null) {\n");
        script.append("      try { $signer = [string]$s.SignerCertificate.GetNameInfo([System.Security.Cryptography.X509Certificates.X509NameType]::SimpleName, $false) } catch {}\n");
        script.append("      if ([string]::IsNullOrWhiteSpace($signer)) { try { $signer = [string]$s.SignerCertificate.Subject } catch {} }\n");
        script.append("    }\n");
        script.append("    Write-Output ('S' + \"`t\" + $f + \"`t\" + $st + \"`t\" + ($signer -replace \"`t\", ' '))\n");
        script.append("  } catch { Write-Output ('S' + \"`t\" + $f + \"`t\" + 'ERROR' + \"`t\" + (($_.Exception.Message) -replace \"`t\", ' ')) }\n");
        script.append("}\n");
        Map<String, SigInfo> map = new HashMap<>();
        for (int from = 0; from < paths.size(); from += 60) {
            List<String> chunk = paths.subList(from, Math.min(paths.size(), from + 60));
            StringBuilder sc = new StringBuilder();
            sc.append("$files = @(");
            boolean f1 = true;
            for (String p : chunk) {
                if (p == null || p.isBlank()) continue;
                if (!f1) sc.append(",");
                f1 = false;
                sc.append(Utils.psq(p));
            }
            sc.append(")\n");
            sc.append("foreach ($f in $files) {\n");
            sc.append("  try {\n");
            sc.append("    $s = Get-AuthenticodeSignature -LiteralPath $f -ErrorAction Stop\n");
            sc.append("    $st = [string]$s.Status\n");
            sc.append("    $signer = ''\n");
            sc.append("    if ($s.SignerCertificate -ne $null) {\n");
            sc.append("      try { $signer = [string]$s.SignerCertificate.GetNameInfo([System.Security.Cryptography.X509Certificates.X509NameType]::SimpleName, $false) } catch {}\n");
            sc.append("      if ([string]::IsNullOrWhiteSpace($signer)) { try { $signer = [string]$s.SignerCertificate.Subject } catch {} }\n");
            sc.append("    }\n");
            sc.append("    $fn = $f -replace \"`t\", ' '\n");
            sc.append("    Write-Output ('S' + \"`t\" + $fn + \"`t\" + $st + \"`t\" + ($signer -replace \"`t\", ' '))\n");
            sc.append("  } catch { $fn = $f -replace \"`t\", ' '; Write-Output ('S' + \"`t\" + $fn + \"`t\" + 'ERROR' + \"`t\" + (($_.Exception.Message) -replace \"`t\", ' ')) }\n");
            sc.append("}\n");
            Utils.Proc r = Utils.ps(sc.toString(), 120);
            for (String line : Utils.lines(r.out())) {
                if (!line.startsWith("S\t")) continue;
                String[] f = Utils.tabs(line, 4);
                String fp = f[1].trim();
                map.put(normKey(fp), new SigInfo(f[2].trim(), f[3].trim()));
            }
        }
        for (String p : paths) {
            if (p == null || p.isBlank()) continue;
            SigInfo s = map.get(normKey(p));
            out.add(s != null ? s : new SigInfo("ERROR", "нет результата проверки"));
        }
        return out;
    }

    private static String normKey(String p) {
        return p == null ? "" : p.trim().replace('/', '\\').toLowerCase(Locale.ROOT);
    }

    public static final class DefenderScan {
        public final boolean ran, threat, error;
        public final String text;

        public DefenderScan(boolean ran, boolean threat, boolean error, String text) {
            this.ran = ran;
            this.threat = threat;
            this.error = error;
            this.text = text;
        }
    }

    /** Сканирование одного файла Защитником Windows (MpCmdRun -Scan -ScanType 3 -File). */
    public static DefenderScan scanWithDefender(String path) {
        Path mp = mpCmdRun();
        if (mp == null) return new DefenderScan(false, false, false, "Защитник Windows недоступен (MpCmdRun.exe не найден)");
        DefenderStatus st = cachedStatus();
        if (!st.available || !st.enabled) return new DefenderScan(false, false, false, st.line());
        try {
            if (path == null || path.isBlank() || !Files.isRegularFile(Path.of(path.replace("\"", "").trim()))) {
                return new DefenderScan(false, false, true, "файл не найден");
            }
        } catch (Exception e) {
            return new DefenderScan(false, false, true, "неверный путь");
        }
        Utils.Proc r = Utils.run(List.of(mp.toString(), "-Scan", "-ScanType", "3", "-File", path,
                "-DisableRemediation", "-Timeout", "60"), 150, Utils.OEM);
        String out = r.out().trim();
        boolean threat = r.code() == 2;
        boolean error = r.code() != 0 && r.code() != 2;
        String text;
        if (threat) text = "Защитник Windows: ОБНАРУЖЕНА УГРОЗА";
        else if (r.code() == 0) text = "Защитник Windows: угроз не найдено";
        else text = "Защитник Windows: ошибка проверки (код " + r.code() + ")" + (out.isEmpty() ? "" : " — " + firstLine(out));
        return new DefenderScan(true, threat, error, text);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        for (String l : s.replace("\r", "").split("\n")) if (!l.isBlank()) return l.trim();
        return "";
    }

    private static boolean suspiciousPath(String path) {
        String l = path == null ? "" : path.toLowerCase(Locale.ROOT);
        return l.contains("\\temp\\") || l.contains("\\downloads\\") || l.contains("\\appdata\\local\\temp\\");
    }

    /**
     * Локальная проверка файла без интернета: цифровая подпись + Защитник Windows (если доступен)
     * + эвристика подозрительных папок (Temp/Downloads). Результат показывается на вкладке.
     */
    public static ScanResult localScan(String path) {
        if (path == null || path.isBlank()) {
            return new ScanResult(false, false, "нет файла", "Файл не указан (у системного процесса путь недоступен).", "#92A4BF");
        }
        return localScan(path, signatureCheck(path), true);
    }

    /** Пакетная проверка по подписи (без запуска Защитника на каждый файл). */
    public static ScanResult batchScan(String path, SigInfo sig) {
        return localScan(path, sig, false);
    }

    public static ScanResult localScan(String path, SigInfo sig, boolean withDefender) {
        if (path == null || path.isBlank()) {
            return new ScanResult(false, false, "нет файла", "Файл не указан (путь недоступен).", "#92A4BF");
        }
        if (sig == null) sig = signatureCheck(path);
        DefenderScan def = withDefender ? scanWithDefender(path) : null;
        boolean threat = sig.bad() || (def != null && def.threat);
        boolean susp = !sig.valid() && !sig.bad();
        if (suspiciousPath(path)) susp = true;
        StringBuilder full = new StringBuilder();
        full.append("Файл: ").append(path).append("\n");
        full.append("Подпись: ").append(sig.text()).append("\n");
        if (def != null) full.append(def.text).append("\n");
        else full.append("Защитник Windows: пакетная проверка по подписи (Защитник на каждый файл не запускался)\n");
        if (suspiciousPath(path)) full.append("Внимание: файл лежит в папке Temp/Downloads — такие файлы стоит проверять внимательнее.\n");
        String shortText;
        String color;
        if (threat) {
            shortText = (def != null && def.threat) ? "⚠ Защитник: УГРОЗА" : "⚠ подпись недействительна";
            color = "#F87171";
        } else if (susp) {
            shortText = sig.status.equals("NotSigned") ? "подпись отсутствует — проверьте" : "⚠ стоит проверить";
            color = "#F5C04A";
        } else if (sig.valid() && def != null && def.ran && !def.error) {
            shortText = "✓ Защитник: чисто";
            color = "#34D399";
        } else if (sig.valid()) {
            shortText = "✓ подпись действительна";
            color = "#34D399";
        } else {
            shortText = "проверено";
            color = "#92A4BF";
        }
        return new ScanResult(threat, susp, shortText, full.toString(), color);
    }

    /** Короткая строка статуса для панели (Защитник + подсказка про VirusTotal). */
    public static String stripText() {
        DefenderStatus st = cachedStatus();
        String log = startupLog;
        return st.line() + (log.contains("Подписи обновлены") || log.contains("подписи свежие") ? " · " + log : "");
    }
}

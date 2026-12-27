package com.pccare;

import java.awt.Desktop;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Открытый антивирус ClamAV (github.com/Cisco-Talos/clamav, лицензия GPLv2).
 *
 * PC Care поставляется вместе с портативным комплектом ClamAV: бинарники (clamscan.exe, freshclam.exe,
 * DLL), папка certs и антивирусные базы лежат в папке программы: <папка программы>\av\clamav.
 * Ничего устанавливать и скачивать для проверки не нужно — всё работает с флешки/папки на чистом ПК.
 * Для обновления баз используется freshclam (нужен интернет, по умолчанию зеркало clamav-mirror.ru).
 * Пользователь также может указать свой clamscan.exe (data\settings.properties, ключ clamav.clamscan).
 */
public final class ClamAv {
    private ClamAv() {}

    public static final String DOWNLOAD_PAGE = "https://www.clamav.net/downloads";
    public static final String GITHUB_PAGE = "https://github.com/Cisco-Talos/clamav";
    public static final String DATABASE_MIRROR = "https://clamav-mirror.ru";

    public static final class Threat {
        public final String file;
        public final String signature;

        public Threat(String file, String signature) {
            this.file = file == null ? "" : file;
            this.signature = signature == null ? "" : signature;
        }
    }

    public static final class Result {
        public final boolean ok;       // проверка выполнена (не ошибка запуска)
        public final boolean threat;   // найдено совпадение с сигнатурой
        public final String shortText; // короткая метка для строки списка
        public final String text;      // полный текст для вывода
        public final String color;
        public final List<Threat> threats;

        public Result(boolean ok, boolean threat, String shortText, String text, String color) {
            this(ok, threat, shortText, text, color, List.of());
        }

        public Result(boolean ok, boolean threat, String shortText, String text, String color, List<Threat> threats) {
            this.ok = ok;
            this.threat = threat;
            this.shortText = shortText;
            this.text = text;
            this.color = color;
            this.threats = threats == null ? List.of() : List.copyOf(threats);
        }
    }

    private static Path settingsFile() {
        return AppData.dataDir().resolve("settings.properties");
    }

    private static String getSetting(String key) {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return "";
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith(key + "=")) return line.substring(key.length() + 1).trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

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

    /** Встроенный комплект ClamAV в папке программы: <папка программы>\av\clamav (при необходимости распаковывается из av.pak). */
    public static Path bundledDir() {
        AvBundle.ensureExtracted();
        return AppData.home().resolve("av").resolve("clamav");
    }

    /** Папка для внешнего ClamAV, который пользователь может положить в данные: data\av\clamav. */
    public static Path installDir() {
        return AppData.dataDir().resolve("av").resolve("clamav");
    }

    public static Path bundledDatabaseDir() {
        return bundledDir().resolve("database");
    }

    public static boolean isBundled(Path clamscan) {
        if (clamscan == null) return false;
        try {
            return clamscan.toAbsolutePath().normalize().startsWith(bundledDir().toAbsolutePath().normalize());
        } catch (Exception e) {
            return false;
        }
    }

    public static String customPath() { return getSetting("clamav.clamscan"); }

    public static void setCustomPath(String path) {
        setSetting("clamav.clamscan", path == null ? "" : path.trim());
    }

    /** Путь к clamscan.exe: указанный пользователем → встроенный комплект → data\av\clamav → Program Files → PATH. */
    public static Path clamscan() {
        List<Path> cs = new ArrayList<>();
        String custom = customPath();
        if (!custom.isBlank()) {
            try { cs.add(Path.of(custom)); } catch (Exception ignored) {}
            try { cs.add(Path.of(custom, "clamscan.exe")); } catch (Exception ignored) {}
        }
        cs.add(bundledDir().resolve("clamscan.exe"));
        cs.add(bundledDir().resolve("bin").resolve("clamscan.exe"));
        cs.add(installDir().resolve("clamscan.exe"));
        cs.add(installDir().resolve("bin").resolve("clamscan.exe"));
        String pf = Windows.env("ProgramFiles", "");
        if (!pf.isBlank()) cs.add(Path.of(pf, "ClamAV", "clamscan.exe"));
        String pf86 = Windows.env("ProgramFiles(x86)", "");
        if (!pf86.isBlank()) cs.add(Path.of(pf86, "ClamAV", "clamscan.exe"));
        for (Path p : cs) {
            try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) {}
        }
        try {
            Utils.Proc r = Utils.run(List.of("where.exe", "clamscan.exe"), 10);
            for (String l : Utils.lines(r.out())) {
                try { Path p = Path.of(l.trim()); if (Files.isRegularFile(p)) return p; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static boolean available() { return clamscan() != null; }

    private static boolean hasDb(Path dir) {
        if (dir == null) return false;
        try {
            if (!Files.isDirectory(dir)) return false;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.cvd")) {
                return ds.iterator().hasNext();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean hasCld(Path dir) {
        if (dir == null) return false;
        try {
            if (!Files.isDirectory(dir)) return false;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.cld")) {
                return ds.iterator().hasNext();
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Папка с базами: указанная пользователем → рядом с clamscan.exe → data\av\clamav\database → встроенная. */
    public static Path databaseDir(Path clamscan) {
        String custom = getSetting("clamav.database");
        if (!custom.isBlank()) {
            try { Path p = Path.of(custom); if (hasDb(p) || hasCld(p)) return p; } catch (Exception ignored) {}
        }
        List<Path> cs = new ArrayList<>();
        if (clamscan != null && clamscan.getParent() != null) {
            cs.add(clamscan.getParent().resolve("database"));
            cs.add(clamscan.getParent().resolve("db"));
        }
        cs.add(installDir().resolve("database"));
        cs.add(bundledDatabaseDir());
        for (Path p : cs) if (hasDb(p) || hasCld(p)) return p;
        return null;
    }

    private static boolean writableDir(Path dir) {
        try {
            Files.createDirectories(dir);
            Path probe = Files.createTempFile(dir, ".pccare-", ".tmp");
            Files.deleteIfExists(probe);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Выбирает папку баз для обновления: если папка с базами доступна на запись — обновляем на месте
     * (обычно встроенная av\clamav\database). Если папка программы только для чтения — копируем базы
     * в data\av\clamav\database и запоминаем её в настройках.
     */
    private static Path prepareDatabaseForWrite(Path clamscan) {
        Path cur = databaseDir(clamscan);
        if (cur != null && writableDir(cur)) return cur;
        Path target = installDir().resolve("database");
        try {
            Files.createDirectories(target);
            if (!hasDb(target) && !hasCld(target)) {
                List<Path> sources = new ArrayList<>();
                if (cur != null) sources.add(cur);
                sources.add(bundledDatabaseDir());
                for (Path src : sources) {
                    if (src == null || !(hasDb(src) || hasCld(src))) continue;
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(src)) {
                        for (Path f : ds) {
                            if (!Files.isRegularFile(f)) continue;
                            String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                            if (n.endsWith(".cvd") || n.endsWith(".cld") || n.endsWith(".sign") || n.equals("freshclam.dat")) {
                                Files.copy(f, target.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                            }
                        }
                    }
                    break;
                }
            }
            if (writableDir(target)) {
                setSetting("clamav.database", target.toString());
                return target;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static String statusLine() {
        Path c = clamscan();
        if (c == null) {
            return "ClamAV: не найден (ожидается встроенный комплект " + bundledDir().resolve("clamscan.exe") + ")";
        }
        Path db = databaseDir(c);
        return "ClamAV: " + (isBundled(c) ? "встроенный" : "внешний") + " — " + c
                + (db == null ? " (базы не найдены)" : " (базы: " + db + ")");
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        for (String l : s.replace("\r", "").split("\n")) if (!l.isBlank()) return l.trim();
        return "";
    }

    /** Проверка одного файла ClamAV. */
    public static Result scanFile(String file) {
        Path scan = clamscan();
        if (scan == null) {
            return new Result(false, false, "ClamAV не найден",
                    "ClamAV не найден. Встроенный комплект ожидается в " + bundledDir()
                            + "; можно также указать свой clamscan.exe в окне «ClamAV…».", "#F5C04A");
        }
        if (file == null || file.isBlank() || !Files.isRegularFile(Path.of(file.replace("\"", "").trim()))) {
            return new Result(false, false, "ClamAV: файл не найден", "ClamAV: файл не найден — " + file, "#F5C04A");
        }
        Path db = databaseDir(scan);
        if (db == null) {
            return new Result(false, false, "ClamAV: нет баз",
                    "ClamAV найден (" + scan + "), но антивирусные базы не найдены. "
                            + "Ожидается папка database с main.cvd/daily.cvd рядом с clamscan.exe (" + bundledDatabaseDir()
                            + "). Нажмите «Обновить базы ClamAV» (нужен интернет).", "#F5C04A");
        }
        Utils.Proc r = Utils.run(List.of(scan.toString(), "--database=" + db, "--detect-pua=yes", "--stdout", "--no-summary", file), 900, Utils.OEM);
        String out = r.out() == null ? "" : r.out().trim();
        String upper = out.toUpperCase(Locale.ROOT);
        if (r.code() == 1 || (upper.contains("FOUND") && !upper.contains("OK"))) {
            String found = "";
            for (String l : out.split("\\r?\\n")) if (l.toUpperCase(Locale.ROOT).contains("FOUND")) { found = l.trim(); break; }
            String name = "";
            if (!found.isEmpty()) {
                int idx = found.toUpperCase(Locale.ROOT).lastIndexOf(" FOUND");
                if (idx > 0) {
                    String before = found.substring(0, idx).trim();
                    int sp = before.lastIndexOf(' ');
                    name = sp >= 0 ? before.substring(sp + 1).trim() : before;
                }
            }
            String detail = "ClamAV: ОБНАРУЖЕНА УГРОЗА" + (name.isEmpty() ? "" : " — " + name) + "\nФайл: " + file
                    + (found.isEmpty() ? "" : "\n" + found);
            List<Threat> threats = name.isBlank() ? List.of() : List.of(new Threat(file, name));
            return new Result(true, true, "ClamAV: УГРОЗА" + (name.isEmpty() ? "" : " — " + name), detail, "#F87171", threats);
        }
        if (r.code() == 0) {
            return new Result(true, false, "ClamAV: чисто", "ClamAV: угроз не найдено — " + file, "#34D399");
        }
        String msg = firstLine(out);
        return new Result(false, false, "ClamAV: ошибка",
                "ClamAV: ошибка проверки (код " + r.code() + ")" + (msg.isEmpty() ? "" : " — " + msg)
                        + "\nФайл: " + file + ". Возможно, повреждены антивирусные базы (кнопка «Обновить базы ClamAV»).", "#F5C04A");
    }

    /**
     * Проверка файла или папки (рекурсивно) одним запуском clamscan.
     * Возвращает сводку: сколько файлов проверено, список найденных сигнатур.
     */
    public static Result scanPath(String path, boolean recursive) {
        Path scan = clamscan();
        if (scan == null) {
            return new Result(false, false, "ClamAV не найден", "ClamAV не найден. Встроенный комплект ожидается в " + bundledDir() + ".", "#F5C04A");
        }
        Path target;
        try { target = Path.of(path); } catch (Exception e) {
            return new Result(false, false, "ClamAV: путь не найден", "ClamAV: некорректный путь — " + path, "#F5C04A");
        }
        if (!Files.exists(target)) {
            return new Result(false, false, "ClamAV: путь не найден", "ClamAV: путь не найден — " + path, "#F5C04A");
        }
        Path db = databaseDir(scan);
        if (db == null) {
            return new Result(false, false, "ClamAV: нет баз", "ClamAV найден, но антивирусные базы не найдены. Нажмите «Обновить базы ClamAV».", "#F5C04A");
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(scan.toString());
        cmd.add("--database=" + db);
        cmd.add("--detect-pua=yes");
        if (recursive && Files.isDirectory(target)) cmd.add("-r");
        cmd.add("--stdout");
        cmd.add("--no-summary");
        cmd.add(path);
        Utils.Proc r = Utils.run(cmd, 1800, Utils.OEM);
        String out = r.out() == null ? "" : r.out().trim();
        int okCount = 0, foundCount = 0;
        List<String> threats = new ArrayList<>();
        List<Threat> threatList = new ArrayList<>();
        for (String l : out.split("\\r?\\n")) {
            String lt = l.trim();
            if (lt.isEmpty()) continue;
            String up = lt.toUpperCase(Locale.ROOT);
            if (up.endsWith(": OK") || up.endsWith(" OK")) {
                okCount++;
            } else if (up.endsWith(" FOUND")) {
                foundCount++;
                String before = lt.substring(0, lt.length() - 6).trim();
                int colon = before.lastIndexOf(": ");
                String threatFile = colon >= 0 ? before.substring(0, colon).trim() : "";
                String sig = colon >= 0 ? before.substring(colon + 2).trim() : before.trim();
                if (!sig.isBlank()) threats.add(sig);
                if (!sig.isBlank() || !threatFile.isBlank()) threatList.add(new Threat(threatFile, sig));
            }
        }
        if (foundCount > 0 || r.code() == 1) {
            List<String> uniq = new ArrayList<>(new LinkedHashSet<>(threats));
            String names = String.join(", ", uniq);
            if (names.length() > 60) names = names.substring(0, 60) + "…";
            String detail = "ClamAV: ОБНАРУЖЕНЫ УГРОЗЫ — файлов с угрозами: " + foundCount + (names.isEmpty() ? "" : " (" + names + ")")
                    + "\nПроверено файлов: " + (okCount + foundCount) + "\nПуть: " + path
                    + (uniq.isEmpty() ? "" : "\nСигнатуры: " + String.join(", ", uniq));
            return new Result(true, true, "ClamAV: УГРОЗА" + (names.isEmpty() ? "" : " — " + names), detail, "#F87171", threatList);
        }
        if (r.code() == 0) {
            int total = okCount + foundCount;
            return new Result(true, false, "ClamAV: чисто (файлов: " + total + ")",
                    "ClamAV: угроз не найдено. Проверено файлов: " + total + "\nПуть: " + path, "#34D399");
        }
        String msg = firstLine(out);
        if (msg.length() > 200) msg = msg.substring(0, 200) + "…";
        return new Result(false, false, "ClamAV: ошибка",
                "ClamAV: ошибка проверки (код " + r.code() + ")" + (msg.isEmpty() ? "" : " — " + msg) + "\nПуть: " + path, "#F5C04A");
    }

    /**
     * Скачивает один файл базы (main.cvd / daily.cvd / bytecode.cvd) по HTTPS.
     * Возвращает 1 — файл обновлён, 0 — уже актуален, -1 — ошибка.
     */
    private static int fetchDbFile(String name, Path dbDir, boolean mirror, StringBuilder report) {
        String base = mirror ? DATABASE_MIRROR : "https://database.clamav.net";
        HttpURLConnection conn = null;
        Path tmp = null;
        try {
            URL url = new URL(base + "/" + name);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(120000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "PC-Care/1.0 (ClamAV database updater)");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                report.append(name).append(": HTTP ").append(code).append("\n");
                return -1;
            }
            long remoteLen = conn.getContentLengthLong();
            long remoteMod = conn.getLastModified();
            Path local = dbDir.resolve(name);
            if (Files.isRegularFile(local) && remoteLen > 0 && Files.size(local) == remoteLen
                    && (remoteMod <= 0 || Files.getLastModifiedTime(local).toMillis() >= remoteMod)) {
                report.append(name).append(": уже актуален\n");
                return 0;
            }
            tmp = dbDir.resolve(name + ".download");
            long total = 0;
            try (InputStream in = conn.getInputStream(); OutputStream out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); total += n; }
            }
            if (remoteLen > 0 && total != remoteLen) {
                report.append(name).append(": загрузка неполная (").append(total).append(" из ").append(remoteLen).append(")\n");
                Files.deleteIfExists(tmp);
                return -1;
            }
            Files.move(tmp, local, StandardCopyOption.REPLACE_EXISTING);
            if (remoteMod > 0) {
                try { Files.setLastModifiedTime(local, FileTime.fromMillis(remoteMod)); } catch (Exception ignored) {}
            }
            report.append(name).append(": обновлён (").append(String.format(Locale.ROOT, "%.1f", total / 1024.0 / 1024.0)).append(" МБ)\n");
            return 1;
        } catch (Exception e) {
            report.append(name).append(": ошибка — ").append(e.getMessage()).append("\n");
            if (tmp != null) { try { Files.deleteIfExists(tmp); } catch (Exception ignored) {} }
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Обновление антивирусных баз встроенным загрузчиком (freshclam не нужен): скачивает main.cvd, daily.cvd и
     * bytecode.cvd с зеркала clamav-mirror.ru (резерв — официальный сервер database.clamav.net) и заменяет файлы
     * только если они изменились. Нужен интернет; при отсутствии сети базы из комплекта продолжают работать.
     */
    public static String updateDatabase() {
        Path scan = clamscan();
        if (scan == null) {
            return "ClamAV не найден. Встроенный комплект ожидается в " + bundledDir()
                    + "; можно указать путь к clamscan.exe в окне «ClamAV…».";
        }
        Path db = prepareDatabaseForWrite(scan);
        if (db == null) return "Не удалось подготовить папку для баз ClamAV (нет прав на запись ни в " + bundledDatabaseDir()
                + ", ни в " + installDir().resolve("database") + ").";
        String[] names = {"daily.cvd", "main.cvd", "bytecode.cvd"};
        StringBuilder report = new StringBuilder();
        int updated = 0, current = 0, failed = 0;
        for (String name : names) {
            int r = fetchDbFile(name, db, true, report);
            if (r < 0) {
                int r2 = fetchDbFile(name, db, false, report);
                if (r2 >= 0) r = r2;
            }
            if (r > 0) updated++;
            else if (r == 0) current++;
            else failed++;
        }
        String head;
        if (failed == names.length) {
            head = "Не удалось обновить базы ClamAV (нужен интернет; зеркало " + DATABASE_MIRROR
                    + " и официальный сервер недоступны). Базы из комплекта продолжают работать.\n";
        } else if (failed > 0) {
            head = "Базы ClamAV обновлены частично: обновлено " + updated + ", без изменений " + current
                    + ", ошибок " + failed + " (папка: " + db + ").\n";
        } else {
            head = "Базы ClamAV актуальны (папка: " + db + "). Обновлено файлов: " + updated
                    + ", без изменений: " + current + ".\n";
        }
        String body = report.toString();
        if (body.length() > 900) body = body.substring(0, 900) + "…";
        return head + body;
    }

    public static void openDownloadPage() {
        try { Desktop.getDesktop().browse(URI.create(DOWNLOAD_PAGE)); }
        catch (Exception e) {
            try { Desktop.getDesktop().browse(URI.create(GITHUB_PAGE)); } catch (Exception ignored) {}
        }
    }
}

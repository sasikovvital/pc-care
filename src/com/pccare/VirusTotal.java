package com.pccare;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Проверка файлов в VirusTotal (API v3): по SHA-256 без отправки файла, при желании — загрузка файла
 * на анализ. API-ключ хранится только в папке данных программы: data\settings.properties.
 * Сеть используется только по явному действию пользователя (проверка/загрузка).
 */
public final class VirusTotal {
    private VirusTotal() {}

    public static final String KEY_PAGE = "https://www.virustotal.com/gui/my-apikey";
    public static final String FILE_PAGE = "https://www.virustotal.com/gui/file/";

    public static final class VtResult {
        public final boolean ok;       // запрос выполнен
        public final boolean threat;   // есть обнаружения
        public final boolean unknown;  // файл ещё не проверялся в VT
        public final String verdict;   // короткая метка
        public final String detail;    // полный текст
        public final String link;      // ссылка на страницу VirusTotal
        public final String color;

        public VtResult(boolean ok, boolean threat, boolean unknown, String verdict, String detail, String link, String color) {
            this.ok = ok;
            this.threat = threat;
            this.unknown = unknown;
            this.verdict = verdict;
            this.detail = detail;
            this.link = link;
            this.color = color;
        }
    }

    private static Path settingsFile() {
        return AppData.dataDir().resolve("settings.properties");
    }

    public static String apiKey() {
        try {
            Path f = settingsFile();
            if (!Files.isRegularFile(f)) return "";
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith("vt.apiKey=")) return line.substring("vt.apiKey=".length()).trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

    public static void setApiKey(String key) {
        try {
            Path f = settingsFile();
            Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<>();
            boolean found = false;
            if (Files.isRegularFile(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (line.startsWith("vt.apiKey=")) { found = true; lines.add("vt.apiKey=" + (key == null ? "" : key.trim())); }
                    else lines.add(line);
                }
            }
            if (!found) lines.add("vt.apiKey=" + (key == null ? "" : key.trim()));
            Files.writeString(f, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static String sha256(Path file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String pageUrl(Path file) {
        String h = sha256(file);
        return h.isEmpty() ? "" : FILE_PAGE + h;
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** Проверка файла по SHA-256 (файл не отправляется). */
    public static VtResult check(Path file) {
        String key = apiKey();
        if (key.isEmpty()) {
            return new VtResult(false, false, false, "Нет ключа VirusTotal",
                    "Не задан API-ключ VirusTotal.<br>Нажмите «Ключ VirusTotal…» и вставьте бесплатный ключ с сайта VirusTotal (страница «API key»).",
                    "", "#F5C04A");
        }
        if (file == null || !Files.isRegularFile(file)) {
            return new VtResult(false, false, false, "Файл не найден", "Файл не найден: " + file, "", "#F5C04A");
        }
        String hash = sha256(file);
        if (hash.isEmpty()) return new VtResult(false, false, false, "Ошибка чтения", "Не удалось прочитать файл для подсчёта SHA-256.", "", "#F5C04A");
        String link = FILE_PAGE + hash;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.virustotal.com/api/v3/files/" + hash))
                    .timeout(Duration.ofSeconds(20))
                    .header("x-apikey", key)
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> resp = client().send(req, HttpResponse.BodyHandlers.ofString());
            int sc = resp.statusCode();
            String body = resp.body() == null ? "" : resp.body();
            if (sc == 200) {
                int malicious = stat(body, "malicious");
                int suspicious = stat(body, "suspicious");
                int undetected = stat(body, "undetected");
                int harmless = stat(body, "harmless");
                int total = malicious + suspicious + undetected + harmless;
                boolean threat = malicious > 0 || suspicious > 0;
                String verdict = threat ? "Обнаружено: " + (malicious + suspicious) + " из " + total : "Чисто: 0 из " + total;
                String color = threat ? "#F87171" : "#34D399";
                String detail = "VirusTotal: " + verdict + " (вредоносных: " + malicious + ", подозрительных: " + suspicious
                        + ", без обнаружений: " + undetected + ")<br>SHA-256: <span style='font-family:Consolas;font-size:11px'>" + hash + "</span>";
                return new VtResult(true, threat, false, verdict, detail, link, color);
            }
            if (sc == 404) {
                return new VtResult(true, false, true, "Нет в базе VirusTotal",
                        "Файл с таким хешем ещё не проверялся в VirusTotal. Его можно отправить на анализ (кнопка «Загрузить в VirusTotal…») или открыть страницу VirusTotal.",
                        link, "#F5C04A");
            }
            if (sc == 401 || sc == 403) {
                return new VtResult(false, false, false, "Неверный ключ", "VirusTotal отклонил API-ключ (код " + sc + "). Проверьте ключ в разделе «Ключ VirusTotal…».", link, "#F87171");
            }
            if (sc == 429) {
                return new VtResult(false, false, false, "Лимит запросов", "Превышен лимит запросов бесплатного API VirusTotal. Попробуйте позже.", link, "#F5C04A");
            }
            return new VtResult(false, false, false, "Ошибка VirusTotal", "VirusTotal вернул код " + sc + ".", link, "#F5C04A");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            return new VtResult(false, false, false, "VirusTotal недоступен",
                    "VirusTotal недоступен с этого компьютера: " + esc(msg)
                            + "<br>Возможные причины: нет интернета, сервер заблокирован или истекло время ожидания. Локальная проверка (подпись и Защитник Windows) при этом работает.",
                    link, "#F5C04A");
        }
    }

    private static int stat(String body, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*(\\d+)").matcher(body);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Exception ignored) {}
        }
        return 0;
    }

    /** Загружает файл в VirusTotal на анализ (до 32 МБ; для больших файлов API требует отдельный upload URL). */
    public static VtResult upload(Path file) {
        String key = apiKey();
        if (key.isEmpty()) return new VtResult(false, false, false, "Нет ключа VirusTotal", "Не задан API-ключ VirusTotal.", "", "#F5C04A");
        if (file == null || !Files.isRegularFile(file)) return new VtResult(false, false, false, "Файл не найден", "Файл не найден.", "", "#F5C04A");
        try {
            long size = Files.size(file);
            if (size > 32L * 1024 * 1024) {
                return new VtResult(false, false, false, "Файл большой", "Файл больше 32 МБ — такой файл нельзя загрузить обычным запросом VirusTotal. Откройте страницу VirusTotal и загрузите его вручную.", pageUrl(file), "#F5C04A");
            }
            String boundary = "----PCCareBoundary" + System.currentTimeMillis();
            byte[] prefix = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                    + file.getFileName().toString().replace("\"", "_") + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            byte[] data = Files.readAllBytes(file);
            byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] all = new byte[prefix.length + data.length + suffix.length];
            System.arraycopy(prefix, 0, all, 0, prefix.length);
            System.arraycopy(data, 0, all, prefix.length, data.length);
            System.arraycopy(suffix, 0, all, prefix.length + data.length, suffix.length);
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.virustotal.com/api/v3/files"))
                    .timeout(Duration.ofSeconds(90))
                    .header("x-apikey", key)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(all)).build();
            HttpResponse<String> resp = client().send(req, HttpResponse.BodyHandlers.ofString());
            int sc = resp.statusCode();
            String body = resp.body() == null ? "" : resp.body();
            if (sc == 200 || sc == 202) {
                Matcher m = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
                String id = m.find() ? m.group(1) : "";
                String link = pageUrl(file);
                return new VtResult(true, false, false, "Файл отправлен на анализ",
                        "Файл загружен в VirusTotal, анализ запущен" + (id.isEmpty() ? "" : " (id: " + esc(id) + ")") + ".<br>Отчёт появится через несколько минут на странице VirusTotal.",
                        link, "#34D399");
            }
            if (sc == 401 || sc == 403) return new VtResult(false, false, false, "Неверный ключ", "VirusTotal отклонил API-ключ (код " + sc + ").", "", "#F87171");
            if (sc == 429) return new VtResult(false, false, false, "Лимит запросов", "Превышен лимит запросов VirusTotal (квота загрузок). Попробуйте позже.", "", "#F5C04A");
            return new VtResult(false, false, false, "Ошибка загрузки", "VirusTotal вернул код " + sc + " при загрузке файла.", "", "#F5C04A");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            return new VtResult(false, false, false, "VirusTotal недоступен", "Не удалось загрузить файл в VirusTotal: " + esc(msg), "", "#F5C04A");
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

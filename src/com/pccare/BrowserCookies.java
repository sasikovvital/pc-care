package com.pccare;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Куки браузеров: поиск профилей Chrome/Edge/Яндекс/Opera/Brave/Vivaldi/Chromium/Firefox,
 * чтение cookie-баз SQLite (через встроенную winsqlite3.dll), расшифровка Chromium v10/v11
 * (DPAPI + AES-256-GCM), медиа-поиск, проверка ClamAV/эвристиками и удаление с резервной копией.
 */
public final class BrowserCookies {
    private BrowserCookies() {}

    public static final class Cookie {
        public String browser = "";
        public String profile = "";
        public String dbPath = "";
        public String table = "";
        public String kind = "";          // chromium | firefox
        public String host = "";
        public String name = "";
        public String path = "/";
        public String value = "";         // расшифрованное/открытое значение
        public String protection = "";    // открыто, v10, v11, v20, DPAPI, ошибка
        public boolean encrypted;
        public boolean decrypted;
        public boolean secure;
        public boolean httpOnly;
        public boolean browserRunning;
        public String sameSite = "";
        public String createdText = "", lastAccessText = "";
        public long expiresUtc;
        // ключ Chromium для точного удаления
        public boolean hasTopFrame, hasSourceScheme, hasSourcePort, hasCrossSiteAncestor;
        public String topFrameSiteKey = "";
        public int sourceScheme, sourcePort, crossSiteAncestor;
        public long ffId = -1;
        // медиа и проверка (поиск только по локальным cookies и истории, без разбора ссылок)
        public final Set<String> mediaKinds = new LinkedHashSet<>();
        public final List<String> suspicious = new ArrayList<>();
        public String scanText = "";

        byte[] encryptedRaw;
        public String idText() { return browser + "|" + profile + "|" + host + "|" + name + "|" + path; }
        public String displayValue() { return value == null ? "" : value; }
    }

    /** Запись локальной истории браузера, найденная медиа-поиском. */
    public static final class HistoryItem {
        public String browser = "";
        public String profile = "";
        public String host = "";
        public String title = "";
        public String url = "";
        public String fileName = "";
        public String mediaType = "";
        public String lastVisitText = "";
        public boolean direct;
        public boolean fromDownload;
        public boolean fromCache;
        public String localPath = "";
        public long visits;
        public long fileSize;
        public String mimeType = "";
        public final Set<String> mediaKinds = new LinkedHashSet<>();
        public String idText() { return browser + "|" + profile + "|" + host + "|" + title; }
    }

    /** Прогресс длительных операций чтения/сканирования (percent = -1 — неопределённый). */
    public interface Progress {
        void status(String text, int percent);
    }

    private static void report(Progress p, String text, int percent) {
        if (p == null) return;
        try { p.status(text, percent); } catch (Throwable ignored) {}
    }

    private static final class Spec {
        final String name, kind;
        final Path userDataDir;
        final List<String> exeNames;
        Spec(String name, String kind, Path userDataDir, String... exeNames) {
            this.name = name; this.kind = kind; this.userDataDir = userDataDir;
            this.exeNames = Arrays.asList(exeNames);
        }
    }
    private static final class DbRef {
        final String profile; final Path db;
        DbRef(String profile, Path db) { this.profile = profile; this.db = db; }
    }

    private static String env(String name) {
        String v = System.getenv(name);
        if (v != null && !v.isBlank()) return v;
        return System.getProperty("user.home", "");
    }

    private static List<Spec> specs() {
        List<Spec> s = new ArrayList<>();
        String local = env("LOCALAPPDATA"), roaming = env("APPDATA");
        s.add(new Spec("Google Chrome", "chromium", Path.of(local, "Google", "Chrome", "User Data"), "chrome.exe"));
        s.add(new Spec("Microsoft Edge", "chromium", Path.of(local, "Microsoft", "Edge", "User Data"), "msedge.exe"));
        s.add(new Spec("Яндекс Браузер", "chromium", Path.of(local, "Yandex", "YandexBrowser", "User Data"), "browser.exe", "yandexbrowser.exe"));
        s.add(new Spec("Opera", "chromium", Path.of(roaming, "Opera Software", "Opera Stable"), "opera.exe"));
        s.add(new Spec("Opera GX", "chromium", Path.of(roaming, "Opera Software", "Opera GX Stable"), "opera.exe"));
        s.add(new Spec("Brave", "chromium", Path.of(local, "BraveSoftware", "Brave-Browser", "User Data"), "brave.exe"));
        s.add(new Spec("Vivaldi", "chromium", Path.of(local, "Vivaldi", "User Data"), "vivaldi.exe"));
        s.add(new Spec("Chromium", "chromium", Path.of(local, "Chromium", "User Data"), "chrome.exe", "chromium.exe"));
        s.add(new Spec("Firefox", "firefox", Path.of(roaming, "Mozilla", "Firefox", "Profiles"), "firefox.exe"));
        return s;
    }

    private static Set<String> runningProcesses() {
        Set<String> names = new LinkedHashSet<>();
        try {
            ProcessHandle.allProcesses().forEach(ph -> {
                try {
                    ph.info().command().ifPresent(cmd -> {
                        try {
                            Path p = Path.of(cmd);
                            if (p.getFileName() != null) names.add(p.getFileName().toString().toLowerCase(Locale.ROOT));
                        } catch (Exception ignored) {}
                    });
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
        return names;
    }

    private static boolean isRunning(Spec spec, Set<String> procs) {
        for (String e : spec.exeNames) if (procs.contains(e.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static void addIfFile(List<DbRef> out, Path db, String profile) {
        try { if (db != null && Files.isRegularFile(db)) out.add(new DbRef(profile, db)); } catch (Exception ignored) {}
    }

    private static List<DbRef> dbRefs(Spec spec) {
        List<DbRef> out = new ArrayList<>();
        Path root = spec.userDataDir;
        if (root == null || !Files.isDirectory(root)) return out;
        try {
            if ("firefox".equals(spec.kind)) {
                try (var ds = Files.newDirectoryStream(root)) {
                    for (Path p : ds) {
                        if (Files.isDirectory(p)) addIfFile(out, p.resolve("cookies.sqlite"), p.getFileName().toString());
                    }
                }
            } else if (root.getFileName() != null && root.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("opera")) {
                addIfFile(out, root.resolve("Network").resolve("Cookies"), "Default");
                addIfFile(out, root.resolve("Cookies"), "Default");
            } else {
                try (var ds = Files.newDirectoryStream(root)) {
                    for (Path p : ds) {
                        if (!Files.isDirectory(p)) continue;
                        String n = p.getFileName().toString();
                        if (!(n.equalsIgnoreCase("Default") || n.equalsIgnoreCase("Guest Profile")
                                || n.toLowerCase(Locale.ROOT).startsWith("profile "))) continue;
                        addIfFile(out, p.resolve("Network").resolve("Cookies"), n);
                        addIfFile(out, p.resolve("Cookies"), n);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Базы локальной истории браузеров: Chromium History, Firefox places.sqlite. */
    private static List<DbRef> historyRefs(Spec spec) {
        List<DbRef> out = new ArrayList<>();
        Path root = spec.userDataDir;
        if (root == null || !Files.isDirectory(root)) return out;
        try {
            if ("firefox".equals(spec.kind)) {
                try (var ds = Files.newDirectoryStream(root)) {
                    for (Path p : ds) if (Files.isDirectory(p)) addIfFile(out, p.resolve("places.sqlite"), p.getFileName().toString());
                }
            } else if (root.getFileName() != null && root.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("opera")) {
                addIfFile(out, root.resolve("History"), "Default");
                addIfFile(out, root.resolve("Network").resolve("History"), "Default");
            } else {
                try (var ds = Files.newDirectoryStream(root)) {
                    for (Path p : ds) {
                        if (!Files.isDirectory(p)) continue;
                        String n = p.getFileName().toString();
                        if (!(n.equalsIgnoreCase("Default") || n.equalsIgnoreCase("Guest Profile")
                                || n.toLowerCase(Locale.ROOT).startsWith("profile "))) continue;
                        addIfFile(out, p.resolve("History"), n);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Конструкция WHERE для отбора медиа-записей истории (по локальным URL/заголовку записи). */
    private static String mediaWhere(String urlCol, String titleCol) {
        String[] keys = {
                "youtube.", "youtu.be", "googlevideo.", "ytimg.", "rutube.", "vkvideo.", "vk.com/video",
                "twitch.tv", "tiktok.", "netflix.", "kinopoisk.", "ivi.ru", "soundcloud.", "spotify.",
                "music.yandex", "zvuk.", "deezer.", "instagram.", "pinterest.", "unsplash.", "flickr.",
                ".mp4", ".webm", ".mkv", ".mov", ".m3u8", ".avi", ".mp3", ".wav", ".ogg", ".flac",
                ".m4a", ".aac", ".opus", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic", ".svg"
        };
        StringBuilder w = new StringBuilder();
        for (String k : keys) {
            String q = CookieSqlite.lit("%" + k + "%");
            if (w.length() > 0) w.append(" OR ");
            w.append("LOWER(").append(urlCol).append(") LIKE ").append(q);
        }
        String[] words = {"video", "audio", "music", "photo", "image", "movie", "film",
                "видео", "Видео", "аудио", "Аудио", "музык", "Музык", "фото", "Фото", "картинк", "Картинк"};
        for (String k : words) {
            String q = CookieSqlite.lit("%" + k + "%");
            w.append(" OR LOWER(").append(urlCol).append(") LIKE ").append(q);
            w.append(" OR LOWER(").append(titleCol).append(") LIKE ").append(q);
        }
        return "(" + w + ")";
    }

    private static String hostOf(String url) {
        try {
            String h = java.net.URI.create(url).getHost();
            if (h != null && !h.isBlank()) {
                h = h.toLowerCase(Locale.ROOT);
                return h.startsWith("www.") ? h.substring(4) : h;
            }
        } catch (Exception ignored) {}
        try {
            Matcher m = Pattern.compile("(?i)^[a-z]+://([^/:]+)").matcher(url == null ? "" : url);
            if (m.find()) return m.group(1).toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {}
        return "";
    }

    private static final Pattern DIRECT_MEDIA_EXT = Pattern.compile(
            "(?i)\\.(png|apng|jpe?g|jfif|jpe|gif|webp|avif|bmp|svg|svgz|heic|heif|tiff?|ico|cur|jxl|jp2|j2k|jpf|jxr|psd|tga|pcx|dds|exr|hdr|pbm|pgm|ppm|pnm|qoi|xbm|xpm|wbmp|dng|cr2|cr3|nef|arw|orf|rw2|raf|pef|srw"
                    + "|mp4|m4v|webm|mkv|mov|avi|wmv|flv|f4v|3gp|3g2|ogv|mpe?g|mpg|ts|m2ts|mts|vob|asf|rmvb?|m3u8|mpd|mxf|divx|xvid|wtv"
                    + "|mp3|mp2|wav|ogg|oga|flac|m4a|m4b|m4p|aac|opus|wma|aiff?|amr|midi?|mka|ac3|ape|au|caf|dts|tak|tta|wv|ra|spx|mod|xm|s3m|it|gsm)(?:[?#].*)?$");

    private static String webkitTime(long us) {
        if (us <= 0) return "";
        try {
            long sec = us / 1_000_000L - 11644473600L;
            return java.time.Instant.ofEpochSecond(sec).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        } catch (Exception e) { return ""; }
    }

    private static String unixTime(long us) {
        if (us <= 0) return "";
        try {
            long sec = us > 10_000_000_000L ? us / 1_000_000L : us;
            return java.time.Instant.ofEpochSecond(sec).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        } catch (Exception e) { return ""; }
    }

    /** Тип прямого медиа-файла по расширению URL: Фото / Видео / Аудио, либо пустая строка. */
    public static String mediaTypeOf(String url) {
        if (url == null || url.isBlank()) return "";
        String u = url.trim();
        String low = u.toLowerCase(Locale.ROOT);
        if (!(low.startsWith("http://") || low.startsWith("https://") || low.startsWith("file:"))) return "";
        String path = u;
        try {
            String p = java.net.URI.create(u).getPath();
            if (p != null && !p.isBlank()) path = p;
        } catch (Exception ignored) {}
        Matcher m = DIRECT_MEDIA_EXT.matcher(path);
        if (!m.find()) return "";
        return typeFromExt(m.group(1).toLowerCase(Locale.ROOT));
    }

    private static String typeFromExt(String ext) {
        if (java.util.Set.of("mp4","m4v","webm","mkv","mov","avi","wmv","flv","f4v","3gp","3g2","ogv","mpeg","mpg","ts","m2ts","mts","vob","asf","rm","rmvb","m3u8","mpd","mxf","divx","xvid","wtv").contains(ext)) return "Видео";
        if (java.util.Set.of("mp3","mp2","wav","ogg","oga","flac","m4a","m4b","m4p","aac","opus","wma","aif","aiff","amr","mid","midi","mka","ac3","ape","au","caf","dts","tak","tta","wv","ra","spx","mod","xm","s3m","it","gsm").contains(ext)) return "Аудио";
        return "Фото";
    }

    private static String mediaTypeOfFile(String fileName) {
        if (fileName == null) return "";
        Matcher m = DIRECT_MEDIA_EXT.matcher(fileName);
        return m.find() ? typeFromExt(m.group(1).toLowerCase(Locale.ROOT)) : "";
    }

    private static String fileNameFromPath(String path) {
        if (path == null || path.isBlank()) return "media";
        try {
            Path p = Path.of(path);
            if (p.getFileName() != null) return p.getFileName().toString();
        } catch (Exception ignored) {}
        String s = path.replace('\\', '/');
        int i = s.lastIndexOf('/');
        return i >= 0 && i + 1 < s.length() ? s.substring(i + 1) : s;
    }

    private static List<Map<String, CookieSqlite.Cell>> downloadRows(Path db) { return downloadRows(db, false); }

    private static List<Map<String, CookieSqlite.Cell>> downloadRows(Path db, boolean immutable) {
        // downloads_url_chains хранит исходную ссылку скачивания (её можно открыть, если файл уже удалён с диска).
        String main = "SELECT d.target_path AS target_path, d.current_path AS current_path, d.tab_url AS tab_url, "
                + "d.referrer AS referrer, d.start_time AS start_time, "
                + "COALESCE(d.received_bytes,0) AS received_bytes, COALESCE(d.total_bytes,0) AS total_bytes, "
                + "COALESCE(d.mime_type,'') AS mime_type, "
                + "COALESCE((SELECT c.url FROM downloads_url_chains c WHERE c.id = d.id ORDER BY c.chain_index LIMIT 1), '') AS download_url "
                + "FROM downloads d ORDER BY d.start_time DESC LIMIT 1000";
        CookieSqlite.Rows r = immutable ? CookieSqlite.queryImmutable(db, main) : CookieSqlite.query(db, main);
        if (r.ok()) return r.rows;
        String s1 = "SELECT target_path, current_path, tab_url, referrer, start_time FROM downloads ORDER BY start_time DESC LIMIT 1000";
        r = immutable ? CookieSqlite.queryImmutable(db, s1) : CookieSqlite.query(db, s1);
        if (r.ok()) return r.rows;
        String s2 = "SELECT target_path, tab_url, start_time FROM downloads ORDER BY start_time DESC LIMIT 1000";
        r = immutable ? CookieSqlite.queryImmutable(db, s2) : CookieSqlite.query(db, s2);
        return r.ok() ? r.rows : List.of();
    }

    /** Ошибка SQLite, при которой пробуем прямое immutable-чтение (база занята запущенным браузером). */
    private static boolean isBusyDbError(String err) {
        if (err == null) return false;
        String e = err.toLowerCase(Locale.ROOT);
        return e.contains("locked") || e.contains("busy") || e.contains("unable to open") || e.contains("readonly") || e.contains("permission");
    }

    /** Быстрая проверка, доступен ли файл для чтения (Яндекс при работе блокирует Cookies монопольно). */
    private static boolean isReadableFile(Path db) {
        if (db == null || !Files.isRegularFile(db)) return false;
        try (var in = Files.newInputStream(db)) {
            in.read();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Тип медиа для ссылок без расширения по известным CDN/хостам изображений. */
    private static String imageTypeByHost(String url) {
        if (url == null || url.isBlank()) return "";
        String u = url.toLowerCase(Locale.ROOT);
        String host = hostOf(url);
        if (host.contains("avatars.mds.yandex.net") || host.contains("get-images-cbir")
                || host.contains("i.pinimg.com") || host.contains("pinimg.com")
                || host.contains("pbs.twimg.com") || host.contains("images.unsplash.com")
                || host.contains("upload.wikimedia.org") || host.contains("sun9-")
                || host.contains("userapi.com") || host.contains("cdninstagram.com")
                || host.contains("scontent.") || host.contains("cdn.discordapp.com")
                || host.contains("media.tenor.com") || host.contains("i.imgur.com")
                || host.contains("cs") && host.contains("pikabu.ru")) {
            return "Фото";
        }
        if (u.contains("/get-images-cbir/") || u.contains("avatars.mds.yandex.net/get-")) return "Фото";
        return "";
    }

    /** Достаёт вложенные медиа-ссылки из параметров запроса страницы (например, img_url у Яндекса). */
    public static List<String> embeddedMediaUrls(String pageUrl) {
        List<String> res = new ArrayList<>();
        if (pageUrl == null || pageUrl.isBlank()) return res;
        try {
            String q = java.net.URI.create(pageUrl).getRawQuery();
            if (q == null || q.isEmpty()) return res;
            Set<String> keys = Set.of("img_url", "image_url", "image", "img", "url", "src", "media", "poster", "file");
            for (String pair : q.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String k = urlDecodeLoose(pair.substring(0, eq)).toLowerCase(Locale.ROOT);
                if (!keys.contains(k)) continue;
                String v = urlDecodeLoose(pair.substring(eq + 1)).trim();
                if (v.startsWith("//")) v = "https:" + v;
                if (!(v.startsWith("http://") || v.startsWith("https://"))) continue;
                String mt = mediaTypeOf(v);
                if (mt.isEmpty()) mt = imageTypeByHost(v);
                if (!mt.isEmpty() && !res.contains(v)) res.add(v);
                if (res.size() >= 12) break;
            }
        } catch (Exception ignored) {}
        return res;
    }

    public static String fileNameOf(String url) {
        if (url == null || url.isBlank()) return "media";
        try {
            String path = java.net.URI.create(url.trim()).getPath();
            if (path != null && !path.isBlank()) {
                String last = path.substring(path.lastIndexOf('/') + 1);
                if (!last.isBlank()) {
                    try { last = java.net.URLDecoder.decode(last, StandardCharsets.UTF_8); } catch (Exception ignored) {}
                    last = last.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
                    if (!last.isEmpty()) return last;
                }
            }
        } catch (Exception ignored) {}
        return "media";
    }

    /** Прямые медиа-ссылки внутри строки (значения cookie): только http(s) с медиа-расширением. */
    public static List<String> directMediaUrls(String text) {
        List<String> res = new ArrayList<>();
        if (text == null || text.isBlank()) return res;
        try {
            Matcher m = Pattern.compile("(?i)https?://[^\\s\"'<>\\\\]+").matcher(text);
            while (m.find() && res.size() < 8) {
                String u = m.group();
                while (!u.isEmpty() && ".,);]".indexOf(u.charAt(u.length() - 1)) >= 0) u = u.substring(0, u.length() - 1);
                if (!mediaTypeOf(u).isEmpty() && !res.contains(u)) res.add(u);
            }
        } catch (Exception ignored) {}
        return res;
    }

    /**
     * Читает локальные базы истории браузеров и возвращает медиа-записи, все загрузки и фото из кэша.
     * Базы открываются напрямую read-only; никакие ссылки не открываются и не проверяются через интернет.
     */
    public static List<HistoryItem> loadHistory(List<String> notes) { return loadHistory(notes, null); }

    public static List<HistoryItem> loadHistory(List<String> notes, Progress progress) {
        List<HistoryItem> all = new ArrayList<>();
        Set<String> seenMedia = new LinkedHashSet<>();
        Set<String> procs = runningProcesses();
        List<Object[]> tasks = new ArrayList<>();
        for (Spec spec : specs()) {
            if (spec.userDataDir == null || !Files.isDirectory(spec.userDataDir)) continue;
            boolean running = isRunning(spec, procs);
            for (DbRef ref : historyRefs(spec)) tasks.add(new Object[]{spec, ref, running});
        }
        int total = Math.max(1, tasks.size()), idx = 0;
        for (Object[] task : tasks) {
            Spec spec = (Spec) task[0];
            DbRef ref = (DbRef) task[1];
            boolean running = (Boolean) task[2];
            report(progress, "Чтение истории: " + spec.name + " · " + ref.profile + " (" + (idx + 1) + "/" + tasks.size() + ")", idx * 30 / total);
            idx++;
            Path readDb = ref.db;
            boolean immutableRead = false;
            try {
                String sql = "firefox".equals(spec.kind)
                        ? "SELECT url, title, visit_count, last_visit_date FROM moz_places ORDER BY last_visit_date DESC LIMIT 20000"
                        : "SELECT url, title, visit_count, last_visit_time FROM urls ORDER BY last_visit_time DESC LIMIT 20000";
                CookieSqlite.Rows rows;
                if (running) {
                    // При запущенном браузере история обычно читается только через immutable; без ожидания и копий.
                    CookieSqlite.Rows imm = CookieSqlite.queryImmutable(ref.db, sql);
                    if (imm.ok()) {
                        rows = imm; immutableRead = true;
                        notes.add("История " + spec.name + " · " + ref.profile + ": прочитана напрямую (read-only, без копирования)");
                    } else {
                        rows = CookieSqlite.query(readDb, sql);
                    }
                } else {
                    rows = CookieSqlite.query(readDb, sql);
                    if (!rows.ok() && isBusyDbError(rows.error)) {
                        CookieSqlite.Rows imm = CookieSqlite.queryImmutable(ref.db, sql);
                        if (imm.ok()) {
                            rows = imm; immutableRead = true;
                            notes.add("История " + spec.name + " · " + ref.profile + ": прочитана напрямую (read-only, без копирования)");
                        }
                    }
                }
                if (!rows.ok()) {
                    notes.add("История " + spec.name + " · " + ref.profile + ": не удалось прочитать базу напрямую (" + rows.error + ")");
                    continue;
                }
                for (Map<String, CookieSqlite.Cell> row : rows.rows) {
                    String url = text(row, "url");
                    String title = text(row, "title");
                    long visits = num(row, "visit_count");
                    if (url == null || url.isBlank()) continue;
                    String host = hostOf(url);
                    String hay = ((host == null ? "" : host) + " " + (title == null ? "" : title) + " " + url).toLowerCase(Locale.ROOT);
                    long visitTime = num(row, "firefox".equals(spec.kind) ? "last_visit_date" : "last_visit_time");
                    String visitText = "firefox".equals(spec.kind) ? unixTime(visitTime) : webkitTime(visitTime);
                    HistoryItem h = new HistoryItem();
                    h.browser = spec.name; h.profile = ref.profile; h.host = host;
                    h.title = title == null || title.isBlank() ? host : title;
                    h.visits = visits;
                    h.url = url;
                    h.lastVisitText = visitText;
                    h.mediaType = mediaTypeOf(url);
                    if (!h.mediaType.isEmpty()) {
                        h.direct = true;
                        h.fileName = fileNameOf(url);
                    }
                    classifyMedia(h.mediaKinds, hay);
                    if (!h.mediaKinds.isEmpty()) {
                        String k = h.url + "|" + h.mediaType;
                        if (seenMedia.add(k)) all.add(h);
                    }
                    // Вложенные ссылки на медиа в параметрах страницы: img_url, image_url, url, image и т.п.
                    for (String mediaUrl : embeddedMediaUrls(url)) {
                        String mt = mediaTypeOf(mediaUrl);
                        if (mt.isEmpty()) mt = imageTypeByHost(mediaUrl);
                        if (mt.isEmpty()) continue;
                        String k = mediaUrl + "|" + mt;
                        if (!seenMedia.add(k)) continue;
                        HistoryItem m = new HistoryItem();
                        m.browser = spec.name; m.profile = ref.profile; m.host = hostOf(mediaUrl);
                        m.url = mediaUrl; m.direct = true; m.mediaType = mt; m.mediaKinds.add(mt);
                        m.fileName = fileNameOf(mediaUrl);
                        m.title = m.fileName;
                        m.visits = visits; m.lastVisitText = visitText;
                        all.add(m);
                    }
                }
                // Загрузки браузера: собираем все типы файлов (медиа, ZIP, EXE, PDF, документы и т.д.).
                if (!"firefox".equals(spec.kind)) {
                    for (Map<String, CookieSqlite.Cell> row : downloadRows(readDb, immutableRead)) {
                        String target = text(row, "target_path");
                        String current = text(row, "current_path");
                        String path = !target.isBlank() ? target : current;
                        if (path.isBlank()) continue;
                        String fileName = fileNameFromPath(path);
                        String mt = mediaTypeOfFile(fileName);
                        String tabUrl = text(row, "tab_url");
                        String referrer = text(row, "referrer");
                        String downloadUrl = text(row, "download_url");
                        String site = !tabUrl.isBlank() ? tabUrl : (!referrer.isBlank() ? referrer : "file:///" + path.replace('\\', '/'));
                        HistoryItem h = new HistoryItem();
                        h.browser = spec.name; h.profile = ref.profile; h.host = hostOf(site);
                        h.title = fileName; h.fileName = fileName; h.mediaType = mt;
                        h.mediaKinds.add(mt.isEmpty() ? "Файл" : mt);
                        // Если файл ещё на диске — откроем его; если удалён — останется исходная ссылка скачивания.
                        h.url = !downloadUrl.isBlank() ? downloadUrl : site;
                        h.localPath = path; h.fromDownload = true; h.direct = !mt.isEmpty();
                        h.fileSize = Math.max(num(row, "received_bytes"), num(row, "total_bytes"));
                        h.mimeType = text(row, "mime_type");
                        h.lastVisitText = webkitTime(num(row, "start_time"));
                        all.add(h);
                    }
                }
                report(progress, "История " + spec.name + " · " + ref.profile + " — записей: " + all.size(), idx * 30 / total);
            } catch (Throwable t) {
                notes.add("История " + spec.name + " · " + ref.profile + ": ошибка чтения — " + t.getMessage());
            }
        }
        // Фото, извлечённые из кэша и файлов профилей браузеров (по сигнатурам изображений).
        report(progress, "Сканирование кэша и файлов браузеров…", 30);
        Progress sub = progress == null ? null : (text, pct) ->
                report(progress, text, 30 + Math.max(0, Math.min(100, pct)) * 70 / 100);
        try {
            all.addAll(BrowserMediaScanner.scanCacheMedia(notes, sub));
        } catch (Throwable t) {
            notes.add("Сканирование кэша браузеров: ошибка — " + t.getMessage());
        }
        report(progress, "Готово: медиа-записей " + all.size(), 100);
        return all;
    }

    /** Полная история посещений всех браузеров (все URL, не только медиа). */
    public static List<HistoryItem> loadFullHistory(List<String> notes) { return loadFullHistory(notes, null); }

    public static List<HistoryItem> loadFullHistory(List<String> notes, Progress progress) {
        List<HistoryItem> all = new ArrayList<>();
        Set<String> procs = runningProcesses();
        List<Object[]> tasks = new ArrayList<>();
        for (Spec spec : specs()) {
            if (spec.userDataDir == null || !Files.isDirectory(spec.userDataDir)) continue;
            boolean running = isRunning(spec, procs);
            for (DbRef ref : historyRefs(spec)) tasks.add(new Object[]{spec, ref, running});
        }
        int total = Math.max(1, tasks.size()), idx = 0;
        for (Object[] task : tasks) {
            Spec spec = (Spec) task[0];
            DbRef ref = (DbRef) task[1];
            boolean running = (Boolean) task[2];
            report(progress, "Чтение полной истории: " + spec.name + " · " + ref.profile + " (" + (idx + 1) + "/" + tasks.size() + ")", idx * 100 / total);
            idx++;
            try {
                String sql = "firefox".equals(spec.kind)
                        ? "SELECT url, title, visit_count, last_visit_date FROM moz_places ORDER BY last_visit_date DESC LIMIT 20000"
                        : "SELECT url, title, visit_count, last_visit_time FROM urls ORDER BY last_visit_time DESC LIMIT 20000";
                CookieSqlite.Rows rows;
                if (running) {
                    rows = CookieSqlite.queryImmutable(ref.db, sql);
                    if (!rows.ok()) rows = CookieSqlite.query(ref.db, sql);
                } else {
                    rows = CookieSqlite.query(ref.db, sql);
                    if (!rows.ok() && isBusyDbError(rows.error)) rows = CookieSqlite.queryImmutable(ref.db, sql);
                }
                if (!rows.ok()) {
                    notes.add("Полная история " + spec.name + " · " + ref.profile + ": не удалось прочитать (" + rows.error + ")");
                    continue;
                }
                int added = 0;
                for (Map<String, CookieSqlite.Cell> row : rows.rows) {
                    String url = text(row, "url");
                    if (url == null || url.isBlank()) continue;
                    String title = text(row, "title");
                    String host = hostOf(url);
                    long visitTime = num(row, "firefox".equals(spec.kind) ? "last_visit_date" : "last_visit_time");
                    HistoryItem h = new HistoryItem();
                    h.browser = spec.name; h.profile = ref.profile; h.host = host;
                    h.title = title == null || title.isBlank() ? host : title;
                    h.url = url;
                    h.visits = num(row, "visit_count");
                    h.lastVisitText = "firefox".equals(spec.kind) ? unixTime(visitTime) : webkitTime(visitTime);
                    all.add(h);
                    added++;
                }
                report(progress, "Полная история " + spec.name + " · " + ref.profile + " — записей: " + added + ", всего: " + all.size(), idx * 100 / total);
            } catch (Throwable t) {
                notes.add("Полная история " + spec.name + " · " + ref.profile + ": ошибка чтения — " + t.getMessage());
            }
        }
        report(progress, "Полная история прочитана: " + all.size(), 100);
        return all;
    }

    /** Все профили и cookie-базы браузеров, найденные на этом компьютере. */
    public static List<String> foundDatabases() {
        List<String> res = new ArrayList<>();
        for (Spec s : specs()) for (DbRef r : dbRefs(s)) res.add(s.name + " · " + r.profile + " · " + r.db);
        return res;
    }

    private static boolean copyQuiet(Path src, Path dst) {
        try { Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING); return true; } catch (Exception e) { return false; }
    }

    private static void deleteTreeQuiet(Path p) {
        try {
            if (p == null) return;
            if (Files.isDirectory(p)) try (var ds = Files.newDirectoryStream(p)) { for (Path c : ds) deleteTreeQuiet(c); }
            Files.deleteIfExists(p);
        } catch (Exception ignored) {}
    }

    /** Читает все cookies всех браузеров. Базы открываются напрямую read-only, без копирования в temp. */
    public static List<Cookie> loadAll(List<String> notes) { return loadAll(notes, null); }

    public static List<Cookie> loadAll(List<String> notes, Progress progress) {
        List<Cookie> all = new ArrayList<>();
        Set<String> procs = runningProcesses();
        Map<Path, byte[]> keyCache = new LinkedHashMap<>();
        Map<Path, byte[]> appKeyCache = new LinkedHashMap<>();
        Map<Path, Integer> legacyAttempts = new LinkedHashMap<>();
        List<Object[]> tasks = new ArrayList<>();
        for (Spec spec : specs()) {
            if (spec.userDataDir == null || !Files.isDirectory(spec.userDataDir)) continue;
            boolean running = isRunning(spec, procs);
            for (DbRef ref : dbRefs(spec)) tasks.add(new Object[]{spec, ref, running});
        }
        int total = Math.max(1, tasks.size()), idx = 0;
        for (Object[] task : tasks) {
            Spec spec = (Spec) task[0];
            DbRef ref = (DbRef) task[1];
            boolean running = (Boolean) task[2];
            report(progress, "Чтение cookies: " + spec.name + " · " + ref.profile + " (" + (idx + 1) + "/" + tasks.size() + ")", idx * 100 / total);
            idx++;
            Path readDb = ref.db;
            boolean immutableRead = false;
            try {
                String sql = "firefox".equals(spec.kind) ? "SELECT * FROM moz_cookies" : "SELECT * FROM cookies";
                // Если браузер запущен и файл монопольно закрыт ОС, не тратим время на два запуска SQLite.
                if (running && !isReadableFile(ref.db)) {
                    notes.add(spec.name + " · " + ref.profile + ": файл базы Cookies занят запущенным браузером (монопольный доступ) — закройте браузер и нажмите «Обновить»; база читается напрямую, без копирования");
                    report(progress, "Чтение cookies: " + spec.name + " · " + ref.profile + " — файл занят браузером. Найдено cookies: " + all.size(), idx * 100 / total);
                    continue;
                }
                CookieSqlite.Rows rows = CookieSqlite.query(readDb, sql);
                if (!rows.ok() && isBusyDbError(rows.error)) {
                    CookieSqlite.Rows imm = CookieSqlite.queryImmutable(ref.db, sql);
                    if (imm.ok()) {
                        rows = imm; immutableRead = true;
                        notes.add(spec.name + " · " + ref.profile + ": прочитана напрямую (read-only, без копирования)");
                    }
                }
                if (!rows.ok()) {
                    if (running && !immutableRead) {
                        notes.add(spec.name + " · " + ref.profile + ": файл базы Cookies занят запущенным браузером (монопольный доступ) — закройте браузер и нажмите «Обновить»; база читается напрямую, без копирования");
                    } else {
                        notes.add(spec.name + " · " + ref.profile + ": не удалось прочитать базу напрямую (" + rows.error + ")");
                    }
                    continue;
                }
                int loaded = 0;
                Path localState = "chromium".equals(spec.kind) ? findLocalState(ref.db) : null;
                int decHere = 0, protHere = 0;
                for (Map<String, CookieSqlite.Cell> row : rows.rows) {
                    Cookie c = parseRow(spec, ref, row, rows.columns, running);
                    if (c == null) continue;
                    if (c.encrypted && !c.decrypted && "chromium".equals(spec.kind)) {
                        decryptChromium(c, localState, keyCache, legacyAttempts, appKeyCache);
                    }
                    if (c.encrypted && c.decrypted) decHere++;
                    if (c.encrypted && !c.decrypted) protHere++;
                    analyze(c);
                    all.add(c);
                    loaded++;
                }
                if (loaded == 0) notes.add(spec.name + " · " + ref.profile + ": база пуста");
                else if (decHere > 0 || protHere > 0) {
                    notes.add(spec.name + " · " + ref.profile + ": cookies " + loaded + ", расшифровано " + decHere
                            + (protHere > 0 ? ", защищено " + protHere + " (v20 App-Bound — защита браузера, без обхода)" : ""));
                }
                report(progress, "Чтение cookies: " + spec.name + " · " + ref.profile + " — найдено " + loaded + ". Всего: " + all.size(), idx * 100 / total);
            } catch (Throwable t) {
                notes.add(spec.name + " · " + ref.profile + ": ошибка чтения — " + t.getMessage());
            }
        }
        report(progress, "Cookies прочитаны: " + all.size(), 100);
        return all;
    }

    private static String text(Map<String, CookieSqlite.Cell> row, String col) {
        CookieSqlite.Cell c = row.get(col);
        return c == null ? "" : c.asText();
    }

    private static long num(Map<String, CookieSqlite.Cell> row, String col) {
        CookieSqlite.Cell c = row.get(col);
        return c == null ? 0 : c.asLong();
    }

    private static byte[] bytes(Map<String, CookieSqlite.Cell> row, String col) {
        CookieSqlite.Cell c = row.get(col);
        return c == null ? new byte[0] : c.asBytes();
    }

    private static Cookie parseRow(Spec spec, DbRef ref, Map<String, CookieSqlite.Cell> row, List<String> cols, boolean running) {
        Cookie c = new Cookie();
        c.browser = spec.name; c.profile = ref.profile; c.dbPath = ref.db.toString(); c.browserRunning = running; c.kind = spec.kind;
        if ("firefox".equals(spec.kind)) {
            c.table = "moz_cookies";
            c.ffId = num(row, "id");
            c.host = text(row, "host"); c.name = text(row, "name"); c.path = text(row, "path");
            if (c.path.isEmpty()) c.path = "/";
            c.value = text(row, "value");
            c.protection = "открыто (Firefox)"; c.decrypted = true;
            c.secure = num(row, "isSecure") != 0; c.httpOnly = num(row, "isHttpOnly") != 0;
            c.expiresUtc = num(row, "expiry");
            c.createdText = unixTime(num(row, "creationTime"));
            c.lastAccessText = unixTime(num(row, "lastAccessed"));
            c.sameSite = text(row, "sameSite");
            return c.name.isEmpty() ? null : c;
        }
        c.table = "cookies";
        c.host = text(row, "host_key"); c.name = text(row, "name"); c.path = text(row, "path");
        if (c.path.isEmpty()) c.path = "/";
        c.value = text(row, "value");
        c.encryptedRaw = bytes(row, "encrypted_value");
        c.hasTopFrame = cols.contains("top_frame_site_key");
        c.topFrameSiteKey = text(row, "top_frame_site_key");
        c.hasSourceScheme = cols.contains("source_scheme"); c.sourceScheme = (int) num(row, "source_scheme");
        c.hasSourcePort = cols.contains("source_port"); c.sourcePort = (int) num(row, "source_port");
        c.hasCrossSiteAncestor = cols.contains("has_cross_site_ancestor"); c.crossSiteAncestor = (int) num(row, "has_cross_site_ancestor");
        c.secure = num(row, "is_secure") != 0; c.httpOnly = num(row, "is_httponly") != 0;
        c.expiresUtc = num(row, "expires_utc");
        c.createdText = webkitTime(num(row, "creation_utc"));
        c.lastAccessText = webkitTime(num(row, "last_access_utc"));
        c.sameSite = text(row, "samesite");
        c.encrypted = c.encryptedRaw != null && c.encryptedRaw.length > 0;
        if (c.encrypted) {
            String pref = new String(c.encryptedRaw, 0, Math.min(3, c.encryptedRaw.length), StandardCharsets.ISO_8859_1);
            c.protection = pref.equals("v10") || pref.equals("v11") ? pref : pref.equals("v20") ? "v20 (App-Bound)" : "DPAPI/другое";
            if (c.value != null && !c.value.isEmpty()) { c.decrypted = true; c.protection = "открыто"; }
        } else {
            c.protection = "открыто"; c.decrypted = true;
        }
        return c.name.isEmpty() ? null : c;
    }

    // ---------------------------------------------------------------- расшифровка

    private static Path findLocalState(Path db) {
        try {
            Path p = db.toAbsolutePath().getParent();
            for (int i = 0; i < 6 && p != null; i++, p = p.getParent()) {
                Path ls = p.resolve("Local State");
                if (Files.isRegularFile(ls)) return ls;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static byte[] masterKey(Path localState, Map<Path, byte[]> cache) {
        if (localState == null) return null;
        Path key = localState.toAbsolutePath().normalize();
        if (cache.containsKey(key)) return cache.get(key);
        byte[] result = null;
        try {
            String json = Files.readString(localState, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"encrypted_key\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            if (m.find()) {
                byte[] raw = Base64.getDecoder().decode(m.group(1));
                if (raw.length > 5 && raw[0] == 'D' && raw[1] == 'P' && raw[2] == 'A' && raw[3] == 'P' && raw[4] == 'I') {
                    // Пробуем обычный DPAPI CurrentUser, затем LocalMachine (встречается у отдельных сборок Chromium/Opera).
                    for (boolean machine : new boolean[]{false, true}) {
                        byte[] dp = dpapiUnprotect(Arrays.copyOfRange(raw, 5, raw.length), machine);
                        if (dp != null && dp.length >= 16) { result = dp; break; }
                    }
                }
            }
        } catch (Exception ignored) {}
        cache.put(key, result);
        return result;
    }

    private static byte[] dpapiUnprotect(byte[] data) { return dpapiUnprotect(data, false); }

    private static byte[] dpapiUnprotect(byte[] data, boolean machine) {
        if (data == null || data.length == 0) return null;
        try {
            String b64 = Base64.getEncoder().encodeToString(data);
            String scope = machine ? "LocalMachine" : "CurrentUser";
            String script = "try {\n"
                    + "Add-Type -AssemblyName System.Security\n"
                    + "$b=[Convert]::FromBase64String('" + b64 + "')\n"
                    + "$r=[System.Security.Cryptography.ProtectedData]::Unprotect($b,$null,[System.Security.Cryptography.DataProtectionScope]::" + scope + ")\n"
                    + "[Console]::Out.Write([Convert]::ToBase64String($r))\n"
                    + "} catch { exit 1 }\n";
            Utils.Proc pr = Utils.ps(script, 25);
            if (pr.code() != 0) return null;
            for (String l : pr.out().replace("\r", "").split("\n")) {
                String t = l.trim();
                if (!t.isEmpty() && t.matches("[A-Za-z0-9+/=]+")) return Base64.getDecoder().decode(t);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static byte[] aesGcmOpen(byte[] key, byte[] raw) {
        try {
            if (key == null || key.length < 16 || raw == null || raw.length < 3 + 12 + 16) return null;
            int off = 0;
            String pref = new String(raw, 0, 3, StandardCharsets.ISO_8859_1);
            if (pref.equals("v10") || pref.equals("v11") || pref.equals("v20")) off = 3;
            byte[] nonce = Arrays.copyOfRange(raw, off, off + 12);
            byte[] ct = Arrays.copyOfRange(raw, off + 12, raw.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return cipher.doFinal(ct);
        } catch (Exception e) { return null; }
    }

    private static String stripHostHash(byte[] plain, String host) {
        if (plain == null) return "";
        byte[] p = plain;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((host == null ? "" : host).getBytes(StandardCharsets.UTF_8));
            if (p.length >= 32) {
                boolean same = true;
                for (int i = 0; i < 32; i++) if (p[i] != hash[i]) { same = false; break; }
                if (same) p = Arrays.copyOfRange(p, 32, p.length);
            }
        } catch (Exception ignored) {}
        return new String(p, StandardCharsets.UTF_8);
    }

    /** Попытка получить ключ App-Bound (v20) из Local State: снимаем префикс APPB и пробуем DPAPI (1–2 слоя). */
    private static byte[] appBoundKey(Path localState, Map<Path, byte[]> cache) {
        if (localState == null) return null;
        Path key = localState.toAbsolutePath().normalize();
        if (cache.containsKey(key)) return cache.get(key);
        byte[] result = null;
        try {
            String json = Files.readString(localState, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"app_bound_encrypted_key\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            if (m.find()) {
                byte[] raw = Base64.getDecoder().decode(m.group(1));
                boolean hasAppB = raw.length > 4 && raw[0] == 'A' && raw[1] == 'P' && raw[2] == 'P' && raw[3] == 'B';
                int[] offsets = hasAppB ? new int[]{4, 0} : new int[]{0};
                outer:
                for (int off : offsets) {
                    if (raw.length <= off) continue;
                    byte[] blob = Arrays.copyOfRange(raw, off, raw.length);
                    for (boolean machine : new boolean[]{false, true}) {
                        byte[] dp = dpapiUnprotect(blob, machine);
                        if (dp != null && (dp.length == 16 || dp.length == 24 || dp.length == 32)) { result = dp; break outer; }
                        if (dp != null && dp.length > 0) {
                            for (boolean machine2 : new boolean[]{machine, !machine}) {
                                byte[] dp2 = dpapiUnprotect(dp, machine2);
                                if (dp2 != null && (dp2.length == 16 || dp2.length == 24 || dp2.length == 32)) { result = dp2; break outer; }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        cache.put(key, result);
        return result;
    }

    private static void decryptChromium(Cookie c, Path localState, Map<Path, byte[]> keyCache, Map<Path, Integer> legacyAttempts, Map<Path, byte[]> appKeyCache) {
        byte[] raw = c.encryptedRaw;
        if (raw == null || raw.length == 0) return;
        String pref = new String(raw, 0, Math.min(3, raw.length), StandardCharsets.ISO_8859_1);
        if (pref.equals("v20")) {
            // Пробуем ключи: App-Bound (DPAPI CurrentUser/LocalMachine), обычный ключ Local State и прямой DPAPI.
            byte[] abKey = appBoundKey(localState, appKeyCache);
            byte[] stdKey = masterKey(localState, keyCache);
            byte[] plain = null;
            String keyLabel = "";
            if (abKey != null) {
                plain = aesGcmOpen(abKey, raw);
                if (plain != null) keyLabel = "App-Bound AES-GCM";
            }
            if (plain == null && stdKey != null) {
                plain = aesGcmOpen(stdKey, raw);
                if (plain != null) keyLabel = "Local State AES-GCM";
            }
            if (plain != null) {
                c.value = stripHostHash(plain, c.host);
                c.decrypted = true;
                c.protection = "v20 (расшифровано " + keyLabel + ")";
                return;
            }
            // Резервная попытка: некоторые сборки хранят v20 как DPAPI-блок; пробуем один раз на базу.
            Path id = localState == null ? Path.of("no-local-state") : localState;
            int tries = legacyAttempts.getOrDefault(id, 0);
            if (tries < 1) {
                legacyAttempts.put(id, tries + 1);
                byte[] dp = dpapiUnprotect(Arrays.copyOfRange(raw, 3, raw.length), false);
                if (dp == null) dp = dpapiUnprotect(Arrays.copyOfRange(raw, 3, raw.length), true);
                if (dp != null && dp.length > 0) {
                    c.value = stripHostHash(dp, c.host);
                    c.decrypted = true;
                    c.protection = "v20 (расшифровано DPAPI)";
                    return;
                }
            }
            c.decrypted = false;
            // v20 App-Bound: ключ защищён системной службой Edge/Chrome; сторонняя расшифровка требует обхода
            // защиты браузера, поэтому PC Care честно показывает метаданные и не подменяет значение.
            c.protection = "v20 (App-Bound: значение защищено браузером)";
            return;
        }
        if (pref.equals("v10") || pref.equals("v11")) {
            byte[] key = masterKey(localState, keyCache);
            byte[] plain = aesGcmOpen(key, raw);
            if (plain != null) {
                c.value = stripHostHash(plain, c.host);
                c.decrypted = true; c.protection = pref + " (расшифровано AES-GCM)";
                return;
            }
            // старый Chrome до v80: DPAPI-блок после префикса; пробуем ограниченно, чтобы не тормозить
            Path id = localState == null ? Path.of("no-local-state") : localState;
            int tries = legacyAttempts.getOrDefault(id, 0);
            if (tries < 2) {
                legacyAttempts.put(id, tries + 1);
                byte[] dp = dpapiUnprotect(Arrays.copyOfRange(raw, 3, raw.length), false);
                if (dp == null) dp = dpapiUnprotect(Arrays.copyOfRange(raw, 3, raw.length), true);
                if (dp != null) {
                    c.value = stripHostHash(dp, c.host); c.decrypted = true; c.protection = pref + " (старый DPAPI)";
                    return;
                }
            }
            c.decrypted = false; c.protection = pref + " (не удалось расшифровать)";
            return;
        }
        c.decrypted = false;
        c.protection = "зашифровано (неизвестный формат)";
    }

    // ---------------------------------------------------------------- медиа и проверка

    private static boolean hasAny(String s, String... parts) {
        for (String p : parts) if (s.contains(p)) return true;
        return false;
    }

    private static String urlDecodeLoose(String s) {
        try { return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return s; }
    }

    private static void classifyMedia(Set<String> kinds, String hay) {
        boolean video = hasAny(hay, "youtube.", "googlevideo.", "ytimg.", "rutube.", "vkvideo.", "twitch.tv", "tiktok.", "netflix.", "kinopoisk.", "ivi.ru", "video", "видео", ".mp4", ".webm", ".mkv", ".mov", ".m3u8", ".avi");
        boolean audio = hasAny(hay, "soundcloud.", "spotify.", "music.yandex", "zvuk.", "deezer.", "радио", "audio", "music", "аудио", "музык", ".mp3", ".wav", ".ogg", ".flac", ".m4a", ".aac", ".opus");
        boolean photo = hasAny(hay, "instagram.", "pinterest.", "unsplash.", "flickr.", "photo", "image", "фото", "картинк", "изображен", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic", ".svg");
        if (video) kinds.add("Видео");
        if (audio) kinds.add("Аудио");
        if (photo) kinds.add("Фото");
    }

    private static void analyze(Cookie c) {
        String raw = (c.host + " " + c.name + " " + c.path + " " + c.value).toLowerCase(Locale.ROOT);
        String hay = c.value != null && c.value.indexOf('%') >= 0 ? (raw + " " + urlDecodeLoose(c.value).toLowerCase(Locale.ROOT)) : raw;
        classifyMedia(c.mediaKinds, hay);

        String low = (c.value == null ? "" : c.value).toLowerCase(Locale.ROOT);
        if (low.contains("javascript:") || low.contains("<script") || low.contains("eval(") || low.contains("powershell") || low.contains("cmd.exe")) {
            c.suspicious.add("подозрительная строка (скрипт/команда)");
        }
        if ((c.value == null ? 0 : c.value.length()) > 4096) c.suspicious.add("очень длинное значение куки (" + c.value.length() + " симв.)");
        if (c.host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) c.suspicious.add("домен задан IP-адресом");
        if (c.host.startsWith("xn--") || c.host.contains(".xn--")) c.suspicious.add("punycode-домен");
    }

    public static String mediaSummary(Cookie c) {
        if (c.mediaKinds.isEmpty()) return "";
        return String.join(" · ", c.mediaKinds);
    }

    public static String mediaSummary(HistoryItem h) {
        if (h == null || h.mediaKinds.isEmpty()) return "";
        return String.join(" · ", h.mediaKinds);
    }

    public static String suspiciousSummary(Cookie c) {
        return c.suspicious.isEmpty() ? "" : String.join("; ", c.suspicious);
    }

    /** Пишет значения cookies во временный файл и проверяет встроенным ClamAV. Возвращает текст результата. */
    public static String scanClamAv(List<Cookie> list) {
        if (list == null || list.isEmpty()) return "Нет куки для проверки.";
        if (!ClamAv.available()) return "ClamAV не найден или не установлен. Нажмите «Настроить ClamAV…» в окне проверки антивирусом.";
        Path file = null;
        try {
            Path dir = AppData.tempDir().resolve("cookies-scan");
            Files.createDirectories(dir);
            file = dir.resolve("cookies-" + UUID.randomUUID().toString().substring(0, 8) + ".txt");
            StringBuilder sb = new StringBuilder();
            sb.append("# PC Care cookie scan export (temporary)\n");
            for (Cookie c : list) {
                String v = c.value == null ? "" : c.value.replaceAll("[\\r\\n]", " ");
                sb.append(c.host).append('\t').append(c.name).append('\t').append(c.path).append('\t').append(v).append('\n');
            }
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
            ClamAv.Result r = ClamAv.scanFile(file.toString());
            String out = (r.ok ? (r.threat ? "ClamAV: обнаружена угроза. " : "ClamAV: угроз не найдено. ") : "ClamAV: проверка не выполнена. ")
                    + (r.shortText == null ? "" : r.shortText) + "\n" + (r.text == null ? "" : r.text);
            return out.trim();
        } catch (Throwable t) {
            return "ClamAV: ошибка проверки cookie-файла: " + t.getMessage();
        } finally {
            try { if (file != null) Files.deleteIfExists(file); } catch (Exception ignored) {}
        }
    }

    // ---------------------------------------------------------------- удаление

    /** Удаляет выбранные cookies. Возвращает отчёт и пишет в notes ошибки/предупреждения. */
    public static String deleteCookies(List<Cookie> chosen, List<String> notes) {
        if (chosen == null || chosen.isEmpty()) return "Ничего не выбрано.";
        Map<String, List<Cookie>> byDb = new LinkedHashMap<>();
        for (Cookie c : chosen) byDb.computeIfAbsent(c.dbPath, k -> new ArrayList<>()).add(c);
        List<String> running = new ArrayList<>();
        for (List<Cookie> g : byDb.values()) if (!g.isEmpty() && g.get(0).browserRunning) {
            String b = g.get(0).browser;
            if (!running.contains(b)) running.add(b);
        }
        if (!running.isEmpty()) {
            String msg = "Закройте браузер(ы) перед удалением cookies: " + String.join(", ", running)
                    + ". Браузер держит базу открытой и может не дать удалить или вернуть cookies из памяти после перезапуска.";
            notes.add(msg);
            return msg;
        }
        int total = 0, failed = 0;
        StringBuilder log = new StringBuilder();
        Path backupSession = Utils.newBackupSession("Cookies");
        for (Map.Entry<String, List<Cookie>> en : byDb.entrySet()) {
            Path db = Path.of(en.getKey());
            List<Cookie> group = en.getValue();
            try {
                if (!Files.isRegularFile(db)) { log.append("Пропуск: база не найдена ").append(db).append('\n'); failed += group.size(); continue; }
                Path bdir = backupSession.resolve(db.getParent() == null ? "db" : db.getParent().getFileName().toString());
                Files.createDirectories(bdir);
                String base = db.getFileName().toString();
                Files.copy(db, bdir.resolve(base), StandardCopyOption.REPLACE_EXISTING);
                for (String suf : new String[]{"-wal", "-shm"}) {
                    Path extra = Path.of(db + suf);
                    if (Files.isRegularFile(extra)) {
                        try { Files.copy(extra, bdir.resolve(base + suf), StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
                    }
                }
                StringBuilder sql = new StringBuilder();
                sql.append("BEGIN IMMEDIATE;\n");
                for (Cookie c : group) {
                    if ("moz_cookies".equals(c.table)) {
                        if (c.ffId >= 0) sql.append("DELETE FROM moz_cookies WHERE id=").append(c.ffId).append(";\n");
                        else sql.append("DELETE FROM moz_cookies WHERE host=").append(CookieSqlite.lit(c.host)).append(" AND name=").append(CookieSqlite.lit(c.name)).append(" AND path=").append(CookieSqlite.lit(c.path)).append(";\n");
                    } else {
                        sql.append("DELETE FROM cookies WHERE host_key=").append(CookieSqlite.lit(c.host))
                                .append(" AND name=").append(CookieSqlite.lit(c.name))
                                .append(" AND path=").append(CookieSqlite.lit(c.path));
                        if (c.hasTopFrame) sql.append(" AND top_frame_site_key=").append(CookieSqlite.lit(c.topFrameSiteKey));
                        if (c.hasSourceScheme) sql.append(" AND source_scheme=").append(c.sourceScheme);
                        if (c.hasSourcePort) sql.append(" AND source_port=").append(c.sourcePort);
                        if (c.hasCrossSiteAncestor) sql.append(" AND has_cross_site_ancestor=").append(c.crossSiteAncestor);
                        sql.append(";\n");
                    }
                }
                sql.append("COMMIT;\n");
                String res = CookieSqlite.exec(db, sql.toString());
                if (res.startsWith("OK")) {
                    total += group.size();
                    log.append("Удалено из ").append(group.get(0).browser).append(" / ").append(group.get(0).profile).append(": ").append(group.size()).append(" шт.\n");
                } else {
                    failed += group.size();
                    log.append("[ОШИБКА] ").append(group.get(0).browser).append(": ").append(res.replaceFirst("^ERR\\t", "")).append('\n');
                    try { CookieSqlite.exec(db, "ROLLBACK;"); } catch (Exception ignored) {}
                }
            } catch (Throwable t) {
                failed += group.size();
                log.append("[ОШИБКА] ").append(db).append(": ").append(t.getMessage()).append('\n');
            }
        }
        if (total > 0) AppData.history("Удалено cookies: " + total + " (резервная копия: " + backupSession + ")");
        String report = "Удалено cookies: " + total + (failed > 0 ? ", с ошибками: " + failed : "") + "\nРезервная копия баз: " + backupSession + "\n" + log;
        if (failed > 0) notes.add("Не все cookies удалось удалить — подробности в отчёте.");
        return report;
    }
}

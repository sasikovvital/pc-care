package com.pccare;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Сканирует файлы профилей браузеров (кэш, Service Worker, IndexedDB, WebStorage и т.п.)
 * и ищет в них изображения по сигнатурам — аналог HyperRipper из Dragon UnPACKer, но для
 * локального кэша браузеров. Найденные фото извлекаются во временный кэш PC Care
 * (чтобы их можно было показать в галерее) и возвращаются как записи истории.
 */
final class BrowserMediaScanner {
    private BrowserMediaScanner() {}

    private static final long MIN_FILE_BYTES = 512;
    private static final long MAX_FILE_BYTES = 100L * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final int MIN_IMAGE_BYTES = 2048;
    private static final int MIN_SIDE = 64;
    private static final int MAX_MEDIA_ITEMS = 1500;

    private static final class BrowserRoot {
        final String name;
        final Path userData;
        final boolean firefox, opera;
        BrowserRoot(String name, Path userData, boolean firefox, boolean opera) {
            this.name = name; this.userData = userData; this.firefox = firefox; this.opera = opera;
        }
    }

    private static String env(String name) {
        String v = System.getenv(name);
        return v != null && !v.isBlank() ? v : null;
    }

    private static List<BrowserRoot> roots() {
        List<BrowserRoot> res = new ArrayList<>();
        String local = env("LOCALAPPDATA");
        String roaming = env("APPDATA");
        if (local != null) {
            res.add(new BrowserRoot("Google Chrome", Path.of(local, "Google", "Chrome", "User Data"), false, false));
            res.add(new BrowserRoot("Microsoft Edge", Path.of(local, "Microsoft", "Edge", "User Data"), false, false));
            res.add(new BrowserRoot("Яндекс Браузер", Path.of(local, "Yandex", "YandexBrowser", "User Data"), false, false));
            res.add(new BrowserRoot("Brave", Path.of(local, "BraveSoftware", "Brave-Browser", "User Data"), false, false));
            res.add(new BrowserRoot("Vivaldi", Path.of(local, "Vivaldi", "User Data"), false, false));
            res.add(new BrowserRoot("Chromium", Path.of(local, "Chromium", "User Data"), false, false));
        }
        if (roaming != null) {
            res.add(new BrowserRoot("Opera", Path.of(roaming, "Opera Software", "Opera Stable"), false, true));
            res.add(new BrowserRoot("Opera GX", Path.of(roaming, "Opera Software", "Opera GX Stable"), false, true));
            res.add(new BrowserRoot("Firefox", Path.of(roaming, "Mozilla", "Firefox", "Profiles"), true, false));
        }
        return res;
    }

    private static List<Path> profileDirs(BrowserRoot root) {
        List<Path> res = new ArrayList<>();
        if (root.userData == null || !Files.isDirectory(root.userData)) return res;
        if (root.firefox) {
            try (var ds = Files.newDirectoryStream(root.userData)) {
                for (Path p : ds) if (Files.isDirectory(p)) res.add(p);
            } catch (Exception ignored) {}
            return res;
        }
        if (root.opera) {
            res.add(root.userData);
            return res;
        }
        try (var ds = Files.newDirectoryStream(root.userData)) {
            for (Path p : ds) {
                if (!Files.isDirectory(p)) continue;
                String n = p.getFileName().toString();
                if (n.equalsIgnoreCase("Default") || n.equalsIgnoreCase("Guest Profile")
                        || n.toLowerCase(Locale.ROOT).startsWith("profile ")) res.add(p);
            }
        } catch (Exception ignored) {}
        return res;
    }

    private static void addDirFiles(Set<Path> files, Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (var st = Files.walk(dir, 8)) {
            st.filter(Files::isRegularFile).forEach(p -> {
                try {
                    long sz = Files.size(p);
                    if (sz >= MIN_FILE_BYTES && sz <= MAX_FILE_BYTES) files.add(p);
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    private static Set<Path> candidateFiles(Path profile, boolean firefox) {
        Set<Path> files = new LinkedHashSet<>();
        if (firefox) {
            addDirFiles(files, profile.resolve("cache2").resolve("entries"));
            addDirFiles(files, profile.resolve("storage"));
            return files;
        }
        addDirFiles(files, profile.resolve("Cache").resolve("Cache_Data"));
        addDirFiles(files, profile.resolve("Cache"));
        addDirFiles(files, profile.resolve("Service Worker").resolve("CacheStorage"));
        addDirFiles(files, profile.resolve("WebStorage"));
        addDirFiles(files, profile.resolve("IndexedDB"));
        addDirFiles(files, profile.resolve("Local Storage"));
        addDirFiles(files, profile.resolve("File System"));
        addDirFiles(files, profile.resolve("Tablo Cache"));
        Path yaTab = profile.resolve("Ya Tab Content Data");
        try { if (Files.isRegularFile(yaTab) && Files.size(yaTab) >= MIN_FILE_BYTES && Files.size(yaTab) <= MAX_FILE_BYTES) files.add(yaTab); } catch (Exception ignored) {}
        return files;
    }

    private static final class CacheTask {
        final String browser, profile;
        final Path file;
        final long size, mtime;
        CacheTask(String browser, String profile, Path file, long size, long mtime) {
            this.browser = browser; this.profile = profile; this.file = file; this.size = size; this.mtime = mtime;
        }
    }

    private static void prog(BrowserCookies.Progress p, String text, int percent) {
        if (p == null) return;
        try { p.status(text, percent); } catch (Throwable ignored) {}
    }

    private static String fmtDate(long millis) {
        try { return "кэш · " + DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())); }
        catch (Exception e) { return "кэш"; }
    }

    private static BrowserCookies.HistoryItem cacheItem(Path cacheDir, String browser, String profile, String hash, String kind, String dateText) {
        try {
            Path outFile = cacheDir.resolve("cache-" + hash + "." + kind);
            if (!Files.isRegularFile(outFile)) return null;
            BrowserCookies.HistoryItem h = new BrowserCookies.HistoryItem();
            h.browser = browser; h.profile = profile; h.host = "кэш " + browser;
            h.title = "Фото из кэша " + browser;
            h.fileName = outFile.getFileName().toString();
            h.url = outFile.toUri().toString();
            h.localPath = outFile.toString();
            h.fromCache = true; h.direct = true; h.mediaType = "Фото"; h.mediaKinds.add("Фото");
            h.lastVisitText = dateText == null || dateText.isBlank() ? "кэш" : dateText;
            return h;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Сканирует кэш всех найденных браузеров и возвращает найденные фото как записи истории
     * (fromCache=true, localPath — извлечённый файл). Манифест в browser-media-cache ускоряет
     * повторные запуски: неизменённые файлы кэша повторно не читаются.
     */
    static List<BrowserCookies.HistoryItem> scanCacheMedia(List<String> notes) { return scanCacheMedia(notes, null); }

    static List<BrowserCookies.HistoryItem> scanCacheMedia(List<String> notes, BrowserCookies.Progress progress) {
        List<BrowserCookies.HistoryItem> out = new ArrayList<>();
        Path cacheDir = AppData.tempDir().resolve("browser-media-cache");
        Path manifestFile = cacheDir.resolve("manifest.tsv");
        Map<String, List<String[]>> manifest = new LinkedHashMap<>();
        if (Files.isRegularFile(manifestFile)) {
            try {
                for (String line : Files.readAllLines(manifestFile, StandardCharsets.UTF_8)) {
                    String[] a = line.split("\t", -1);
                    if (a.length >= 9 && !a[0].isBlank()) manifest.computeIfAbsent(a[0], k -> new ArrayList<>()).add(a);
                }
            } catch (Exception ignored) {}
        }
        List<CacheTask> tasks = new ArrayList<>();
        for (BrowserRoot root : roots()) {
            if (root.userData == null || !Files.isDirectory(root.userData)) continue;
            for (Path profile : profileDirs(root)) {
                String profileName = profile.getFileName() == null ? "Default" : profile.getFileName().toString();
                for (Path file : candidateFiles(profile, root.firefox)) {
                    try {
                        long sz = Files.size(file);
                        long mt = Files.getLastModifiedTime(file).toMillis();
                        if (sz >= MIN_FILE_BYTES && sz <= MAX_FILE_BYTES) tasks.add(new CacheTask(root.name, profileName, file, sz, mt));
                    } catch (Exception ignored) {}
                }
            }
        }
        Set<String> seenHashes = new HashSet<>();
        Map<String, Integer> perBrowser = new LinkedHashMap<>();
        List<String> newManifest = new ArrayList<>();
        int totalFound = 0, done = 0, reusedFiles = 0;
        for (CacheTask t : tasks) {
            if (totalFound >= MAX_MEDIA_ITEMS) break;
            done++;
            String key = t.file.toString();
            List<String[]> cached = manifest.get(key);
            boolean reuse = cached != null && !cached.isEmpty()
                    && String.valueOf(t.size).equals(cached.get(0)[1]) && String.valueOf(t.mtime).equals(cached.get(0)[2]);
            if (reuse) {
                for (String[] en : cached) {
                    if (totalFound >= MAX_MEDIA_ITEMS) break;
                    if (en.length < 9) continue;
                    String hash = en[5], kind = en[6], date = en[7];
                    if (!seenHashes.add(hash)) continue;
                    BrowserCookies.HistoryItem h = cacheItem(cacheDir, en[3], en[4], hash, kind, date);
                    if (h == null) { reuse = false; break; }
                    out.add(h);
                    newManifest.add(String.join("\t", key, String.valueOf(t.size), String.valueOf(t.mtime), en[3], en[4], hash, kind, date, h.fileName));
                    totalFound++;
                    perBrowser.merge(en[3], 1, Integer::sum);
                }
                if (reuse) {
                    reusedFiles++;
                    if (done % 20 == 0 || done == tasks.size()) prog(progress, "Кэш из индекса: " + done + "/" + tasks.size() + " · фото: " + totalFound, tasks.isEmpty() ? 100 : done * 100 / tasks.size());
                    continue;
                }
            }
            byte[] data;
            try { data = Files.readAllBytes(t.file); } catch (Exception e) { continue; }
            List<byte[]> images = new ArrayList<>();
            extractImages(data, images);
            String date = fmtDate(t.mtime);
            for (byte[] img : images) {
                if (totalFound >= MAX_MEDIA_ITEMS) break;
                String kind = detectKind(img);
                if (kind == null) continue;
                int minBytes = "svg".equals(kind) ? 256 : MIN_IMAGE_BYTES;
                if (img.length < minBytes || img.length > MAX_IMAGE_BYTES) continue;
                int[] dim = dimensions(img, kind);
                if (dim == null || Math.min(dim[0], dim[1]) < MIN_SIDE) continue;
                String hash = sha256(img);
                if (hash.isEmpty() || !seenHashes.add(hash)) continue;
                Path outFile = saveExtracted(cacheDir, hash, kind, img);
                if (outFile == null) continue;
                BrowserCookies.HistoryItem h = cacheItem(cacheDir, t.browser, t.profile, hash, kind, date);
                if (h == null) continue;
                out.add(h);
                newManifest.add(String.join("\t", key, String.valueOf(t.size), String.valueOf(t.mtime), t.browser, t.profile, hash, kind, date, h.fileName));
                totalFound++;
                perBrowser.merge(t.browser, 1, Integer::sum);
            }
            if (done % 5 == 0 || done == tasks.size()) {
                prog(progress, "Сканирование кэша: " + done + "/" + tasks.size() + " · найдено фото: " + totalFound, tasks.isEmpty() ? 100 : done * 100 / tasks.size());
            }
            if (totalFound >= MAX_MEDIA_ITEMS) break;
        }
        try {
            Files.createDirectories(cacheDir);
            Files.write(manifestFile, newManifest, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
        for (Map.Entry<String, Integer> e : perBrowser.entrySet()) {
            notes.add("Кэш " + e.getKey() + ": найдено фото — " + e.getValue() + (reusedFiles > 0 ? " (часть из индекса)" : ""));
        }
        prog(progress, "Сканирование кэша завершено: фото " + totalFound, 100);
        // Дополнительно: текстовые/служебные файлы профиля могут содержать ссылки на фото (например, данные вкладок).
        try {
            List<BrowserCookies.HistoryItem> extra = scanUrlFiles(roots(), notes);
            out.addAll(extra);
        } catch (Throwable ignored) {}
        return out;
    }

    private static String sha256(byte[] b) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(b);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private static Path saveExtracted(Path dir, String hash, String kind, byte[] img) {
        try {
            Files.createDirectories(dir);
            String ext = "jpg".equals(kind) ? "jpg" : kind;
            Path out = dir.resolve("cache-" + hash + "." + ext);
            if (!Files.isRegularFile(out) || Files.size(out) != img.length) Files.write(out, img);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static String detectKind(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "webp";
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "gif";
        if (b.length >= 2 && b[0] == 'B' && b[1] == 'M') return "bmp";
        String head = new String(b, 0, Math.min(b.length, 256), StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        if (head.contains("<svg")) return "svg";
        return null;
    }

    private static int[] svgDimensions(byte[] b) {
        try {
            String s = new String(b, 0, Math.min(b.length, 4096), StandardCharsets.ISO_8859_1);
            Matcher m = Pattern.compile("(?i)\\bwidth\\s*=\\s*[\"']?\\s*([0-9]+)").matcher(s);
            double w = m.find() ? Double.parseDouble(m.group(1)) : -1;
            m = Pattern.compile("(?i)\\bheight\\s*=\\s*[\"']?\\s*([0-9]+)").matcher(s);
            double h = m.find() ? Double.parseDouble(m.group(1)) : -1;
            if (w <= 0 || h <= 0) {
                m = Pattern.compile("(?i)viewBox\\s*=\\s*[\"']\\s*[0-9.]+[\\s,]+[0-9.]+[\\s,]+([0-9.]+)[\\s,]+([0-9.]+)").matcher(s);
                if (m.find()) { w = Double.parseDouble(m.group(1)); h = Double.parseDouble(m.group(2)); }
            }
            if (w > 0 && h > 0) return new int[]{(int) Math.round(w), (int) Math.round(h)};
        } catch (Exception ignored) {}
        return null;
    }

    private static int[] dimensions(byte[] b, String kind) {
        try {
            if ("svg".equals(kind)) return svgDimensions(b);
            if ("webp".equals(kind)) return webpDimensions(b);
            if ("bmp".equals(kind)) {
                if (b.length < 26) return null;
                int w = (b[18] & 0xFF) | ((b[19] & 0xFF) << 8) | ((b[20] & 0xFF) << 16) | ((b[21] & 0xFF) << 24);
                int h = (b[22] & 0xFF) | ((b[23] & 0xFF) << 8) | ((b[24] & 0xFF) << 16) | ((b[25] & 0xFF) << 24);
                return new int[]{Math.abs(w), Math.abs(h)};
            }
            try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
                if (iis == null) return null;
                Iterator<ImageReader> it = ImageIO.getImageReaders(iis);
                if (!it.hasNext()) return null;
                ImageReader r = it.next();
                try {
                    r.setInput(iis);
                    return new int[]{r.getWidth(0), r.getHeight(0)};
                } finally {
                    r.dispose();
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static int[] webpDimensions(byte[] b) {
        if (b.length < 30) return null;
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'X') {
            int w = ((b[24] & 0xFF) | ((b[25] & 0xFF) << 8) | ((b[26] & 0xFF) << 16)) + 1;
            int h = ((b[27] & 0xFF) | ((b[28] & 0xFF) << 8) | ((b[29] & 0xFF) << 16)) + 1;
            return new int[]{w, h};
        }
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == ' ') {
            if (b.length < 30) return null;
            int w = ((b[26] & 0xFF) | ((b[27] & 0xFF) << 8)) & 0x3FFF;
            int h = ((b[28] & 0xFF) | ((b[29] & 0xFF) << 8)) & 0x3FFF;
            return new int[]{w, h};
        }
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'L') {
            if (b.length < 25) return null;
            int bits = (b[21] & 0xFF) | ((b[22] & 0xFF) << 8) | ((b[23] & 0xFF) << 16) | ((b[24] & 0xFF) << 24);
            int w = (bits & 0x3FFF) + 1;
            int h = ((bits >> 14) & 0x3FFF) + 1;
            return new int[]{w, h};
        }
        return null;
    }

    private static void extractImages(byte[] data, List<byte[]> out) {
        if (data == null || data.length < MIN_IMAGE_BYTES) return;
        // JPEG
        int pos = 0;
        while ((pos = indexOf(data, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, pos)) >= 0) {
            int end = jpegEnd(data, pos);
            if (end > pos && end - pos >= MIN_IMAGE_BYTES && end - pos <= MAX_IMAGE_BYTES) {
                try { out.add(java.util.Arrays.copyOfRange(data, pos, end)); } catch (Exception ignored) {}
            }
            pos += 3;
        }
        // PNG
        pos = 0;
        byte[] pngSig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        while ((pos = indexOf(data, pngSig, pos)) >= 0) {
            int iend = indexOf(data, "IEND".getBytes(StandardCharsets.ISO_8859_1), pos + 8);
            if (iend > 0) {
                int end = iend + 8;
                if (end <= data.length && end - pos >= MIN_IMAGE_BYTES && end - pos <= MAX_IMAGE_BYTES) {
                    try { out.add(java.util.Arrays.copyOfRange(data, pos, end)); } catch (Exception ignored) {}
                    pos = end;
                    continue;
                }
            }
            pos += 8;
        }
        // WebP
        pos = 0;
        while ((pos = indexOf(data, "RIFF".getBytes(StandardCharsets.ISO_8859_1), pos)) >= 0) {
            if (pos + 12 <= data.length && data[pos + 8] == 'W' && data[pos + 9] == 'E' && data[pos + 10] == 'B' && data[pos + 11] == 'P') {
                long size = (data[pos + 4] & 0xFFL) | ((data[pos + 5] & 0xFFL) << 8) | ((data[pos + 6] & 0xFFL) << 16) | ((data[pos + 7] & 0xFFL) << 24);
                long total = size + 8;
                if (total >= MIN_IMAGE_BYTES && total <= MAX_IMAGE_BYTES && pos + total <= data.length) {
                    try { out.add(java.util.Arrays.copyOfRange(data, pos, (int) (pos + total))); } catch (Exception ignored) {}
                    pos += (int) total;
                    continue;
                }
            }
            pos += 4;
        }
        // GIF
        pos = 0;
        while ((pos = indexOf(data, "GIF8".getBytes(StandardCharsets.ISO_8859_1), pos)) >= 0) {
            if (pos + 6 <= data.length && (data[pos + 4] == '7' || data[pos + 4] == '9') && data[pos + 5] == 'a') {
                int end = indexOf(data, new byte[]{0x3B}, pos + 13);
                if (end > pos && end - pos <= MAX_IMAGE_BYTES && end - pos >= MIN_IMAGE_BYTES) {
                    try { out.add(java.util.Arrays.copyOfRange(data, pos, end + 1)); } catch (Exception ignored) {}
                }
            }
            pos += 4;
        }
        // BMP
        pos = 0;
        while ((pos = indexOf(data, new byte[]{'B', 'M'}, pos)) >= 0) {
            if (pos + 26 <= data.length) {
                int size = (data[pos + 2] & 0xFF) | ((data[pos + 3] & 0xFF) << 8) | ((data[pos + 4] & 0xFF) << 16) | ((data[pos + 5] & 0xFF) << 24);
                if (size >= MIN_IMAGE_BYTES && size <= MAX_IMAGE_BYTES && pos + size <= data.length) {
                    try { out.add(java.util.Arrays.copyOfRange(data, pos, pos + size)); } catch (Exception ignored) {}
                    pos += size;
                    continue;
                }
            }
            pos += 2;
        }
        // SVG (текстовый формат): ищем <svg ...>...</svg>
        try {
            String txt = new String(data, StandardCharsets.ISO_8859_1);
            String low = txt.toLowerCase(Locale.ROOT);
            int s = 0;
            while ((s = low.indexOf("<svg", s)) >= 0 && out.size() < 4000) {
                int e = low.indexOf("</svg>", s);
                if (e > s) {
                    int end = e + 6;
                    int len = end - s;
                    if (len >= 256 && len <= Math.min(MAX_IMAGE_BYTES, 4_000_000)) {
                        try { out.add(java.util.Arrays.copyOfRange(data, s, end)); } catch (Exception ignored) {}
                        s = end;
                        continue;
                    }
                }
                s += 4;
            }
        } catch (Exception ignored) {}
    }

    private static int jpegEnd(byte[] d, int start) {
        if (start + 4 > d.length || (d[start] & 0xFF) != 0xFF || (d[start + 1] & 0xFF) != 0xD8) return -1;
        int p = start + 2;
        int max = Math.min(d.length, start + MAX_IMAGE_BYTES);
        while (p + 1 < max) {
            if ((d[p] & 0xFF) != 0xFF) { p++; continue; }
            while (p < max && (d[p] & 0xFF) == 0xFF) p++;
            if (p >= max) return -1;
            int marker = d[p] & 0xFF;
            p++;
            if (marker == 0xD9) return p;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) continue;
            if (p + 1 >= max) return -1;
            int len = ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
            if (len < 2 || p + len > max) return -1;
            p += len;
            if (marker == 0xDA) {
                // После SOS идёт энтропийно-кодированный поток до следующего маркера.
                while (p + 1 < max) {
                    if ((d[p] & 0xFF) != 0xFF) { p++; continue; }
                    int n = p + 1;
                    while (n < max && (d[n] & 0xFF) == 0xFF) n++;
                    if (n >= max) return -1;
                    int m = d[n] & 0xFF;
                    if (m == 0x00 || (m >= 0xD0 && m <= 0xD7)) { p = n + 1; continue; }
                    p = n - 1;
                    break;
                }
            }
        }
        return -1;
    }

    private static int indexOf(byte[] data, byte[] pat, int from) {
        if (from < 0) from = 0;
        outer:
        for (int i = from; i <= data.length - pat.length; i++) {
            for (int j = 0; j < pat.length; j++) if (data[i + j] != pat[j]) continue outer;
            return i;
        }
        return -1;
    }

    /** Поиск ссылок на изображения в служебных файлах вкладок/сессий (например, Ya Tab Content Data). */
    private static List<BrowserCookies.HistoryItem> scanUrlFiles(List<BrowserRoot> roots, List<String> notes) {
        List<BrowserCookies.HistoryItem> res = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Pattern urlPat = Pattern.compile("https?://[^\\s\"'<>\\x00-\\x1F]{8,500}");
        Pattern imgLike = Pattern.compile("(?i)(\\.(?:jpe?g|png|gif|webp|avif|bmp|svg)(?:[?#]|$)|img_url=|avatars\\.mds\\.yandex\\.net|i\\.pinimg\\.com|pbs\\.twimg\\.com)");
        for (BrowserRoot root : roots) {
            if (root.userData == null || !Files.isDirectory(root.userData)) continue;
            for (Path profile : profileDirs(root)) {
                List<Path> files = new ArrayList<>();
                for (String name : new String[]{"Ya Tab Content Data", "Top Sites", "Shortcuts", "Sessions"}) {
                    Path f = profile.resolve(name);
                    if (Files.isRegularFile(f)) files.add(f);
                }
                for (Path f : files) {
                    try {
                        long sz = Files.size(f);
                        if (sz < 1024 || sz > 40L * 1024 * 1024) continue;
                        byte[] data = Files.readAllBytes(f);
                        String txt = new String(data, StandardCharsets.ISO_8859_1);
                        Matcher m = urlPat.matcher(txt);
                        int added = 0;
                        while (m.find() && added < 150) {
                            String u = m.group();
                            if (!imgLike.matcher(u).find()) continue;
                            String mt = BrowserCookies.mediaTypeOf(u);
                            if (mt.isEmpty()) {
                                // извлекаем вложенный img_url
                                List<String> emb = BrowserCookies.embeddedMediaUrls(u);
                                if (!emb.isEmpty()) {
                                    u = emb.get(0);
                                    mt = BrowserCookies.mediaTypeOf(u);
                                }
                            }
                            if (mt.isEmpty() || !mt.equals("Фото")) continue;
                            if (!seen.add(u)) continue;
                            BrowserCookies.HistoryItem h = new BrowserCookies.HistoryItem();
                            h.browser = root.name;
                            h.profile = profile.getFileName() == null ? "Default" : profile.getFileName().toString();
                            h.host = hostOf(u);
                            h.url = u; h.direct = true; h.mediaType = "Фото"; h.mediaKinds.add("Фото");
                            h.fileName = BrowserCookies.fileNameOf(u);
                            h.title = h.fileName;
                            h.lastVisitText = "данные вкладок/сессий";
                            res.add(h);
                            added++;
                            if (res.size() >= 300) return res;
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        if (!res.isEmpty()) notes.add("Ссылки на фото в данных вкладок/сессий: " + res.size());
        return res;
    }

    private static String hostOf(String url) {
        try {
            String h = java.net.URI.create(url).getHost();
            if (h != null && !h.isBlank()) {
                h = h.toLowerCase(Locale.ROOT);
                return h.startsWith("www.") ? h.substring(4) : h;
            }
        } catch (Exception ignored) {}
        return "";
    }
}

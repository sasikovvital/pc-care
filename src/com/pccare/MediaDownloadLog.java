package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Журнал скачиваний и сохранений медиа (дата, файл, формат, размер, ошибки). */
public final class MediaDownloadLog {
    private MediaDownloadLog() {}

    public static final class Entry {
        public String time = "", status = "", fileName = "", format = "", size = "";
        public String browser = "", profile = "", domain = "", source = "", message = "";
    }

    private static Path file() {
        return AppData.dataDir().resolve("media-downloads.tsv");
    }

    private static String clean(String s) {
        return (s == null ? "" : s).replace("\t", " ").replace("\r", " ").replace("\n", " ").trim();
    }

    public static synchronized void add(String status, String fileName, long sizeBytes, String browser,
                                        String profile, String domain, boolean fromCookie, String message) {
        try {
            Files.createDirectories(AppData.dataDir());
            String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));
            String fmt = "";
            if (fileName != null) {
                int dot = fileName.lastIndexOf('.');
                if (dot >= 0 && dot + 1 < fileName.length()) fmt = fileName.substring(dot + 1).toUpperCase(Locale.ROOT);
            }
            String line = String.join("\t",
                    clean(time), clean(status), clean(fileName), clean(fmt), Long.toString(Math.max(0, sizeBytes)),
                    clean(browser), clean(profile), clean(domain), fromCookie ? "cookie" : "история", clean(message));
            Files.writeString(file(), line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {}
    }

    /** Записи журнала, новые сверху. */
    public static synchronized List<Entry> readAll() {
        List<Entry> out = new ArrayList<>();
        try {
            Path f = file();
            if (!Files.isRegularFile(f)) return out;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 10) continue;
                Entry e = new Entry();
                e.time = p[0]; e.status = p[1]; e.fileName = p[2]; e.format = p[3]; e.size = p[4];
                e.browser = p[5]; e.profile = p[6]; e.domain = p[7]; e.source = p[8]; e.message = p[9];
                out.add(e);
            }
        } catch (Exception ignored) {}
        Collections.reverse(out);
        return out;
    }
}

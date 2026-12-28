package com.pccare;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * PUA-проверка: поиск нежелательных легальных программ (рекламные пакеты, тулбары,
 * навязанные браузеры) среди установленных программ и автозагрузки, и их удаление.
 * Также используется фоновым монитором при проверке имён, команд и путей.
 */
public final class PuaScanner {
    private PuaScanner() {}

    /** Найденный нежелательный элемент: программа, запись автозагрузки или и то и другое. */
    public static final class Finding {
        public final String name, publisher, version, location, reason, severity, key;
        public final WinSoftware.Program program;
        public final java.util.List<WinAuto.Entry> entries;

        public Finding(String name, String publisher, String version, String location,
                       String reason, String severity, String key,
                       WinSoftware.Program program, java.util.List<WinAuto.Entry> entries) {
            this.name = name == null ? "" : name;
            this.publisher = publisher == null ? "" : publisher;
            this.version = version == null ? "" : version;
            this.location = location == null ? "" : location;
            this.reason = reason == null ? "" : reason;
            this.severity = severity == null ? "LOW" : severity;
            this.key = key == null ? "" : key;
            this.program = program;
            this.entries = entries == null ? java.util.List.of() : java.util.List.copyOf(entries);
        }
    }

    private static final class Hit {
        final String severity;
        final String reason;

        Hit(String severity, String reason) {
            this.severity = severity;
            this.reason = reason;
        }
    }

    private static final class Builder {
        final String key;
        String name = "";
        String publisher = "";
        String version = "";
        String location = "";
        WinSoftware.Program program;
        final List<WinAuto.Entry> entries = new ArrayList<>();
        final LinkedHashSet<String> entryKeys = new LinkedHashSet<>();
        final LinkedHashSet<String> reasons = new LinkedHashSet<>();
        int sev = 0; // 1 — LOW, 2 — MEDIUM, 3 — HIGH

        Builder(String key) {
            this.key = key;
        }
    }

    // ---------------------------------------------------------------- правила

    private static int sevRank(String severity) {
        if ("HIGH".equals(severity)) return 3;
        if ("MEDIUM".equals(severity)) return 2;
        return 1;
    }

    private static String rankSev(int rank) {
        if (rank >= 3) return "HIGH";
        if (rank == 2) return "MEDIUM";
        return "LOW";
    }

    private static void add(List<Hit> hits, String severity, String reason) {
        hits.add(new Hit(severity, reason));
    }

    private static String low(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) if (!blank(v)) return v.trim();
        return "";
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        if (parts != null) {
            for (String p : parts) {
                if (p == null || p.isBlank()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(p);
            }
        }
        return sb.toString();
    }

    /** Совпадение целого слова (без учёта регистра не требуется — строки уже в нижнем регистре). */
    private static boolean w(String hay, String word) {
        if (hay == null || word == null || word.isEmpty()) return false;
        int from = 0;
        int len = word.length();
        while (from <= hay.length() - len) {
            int i = hay.indexOf(word, from);
            if (i < 0) return false;
            int end = i + len;
            boolean left = i == 0 || !Character.isLetterOrDigit(hay.charAt(i - 1));
            boolean right = end >= hay.length() || !Character.isLetterOrDigit(hay.charAt(end));
            if (left && right) return true;
            from = i + 1;
        }
        return false;
    }

    /** Нормализация имени: только строчные буквы и цифры (для сопоставления имён и путей). */
    private static String norm(String s) {
        if (s == null) return "";
        String l = s.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(l.length());
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    /** Исключения: эти программы и компоненты никогда не помечаются как PUA. */
    private static boolean isExcluded(String n, String p, String x, String all) {
        // Яндекс Браузер
        if (all.contains("yandex browser") || all.contains("yandexbrowser")
                || all.contains("яндекс браузер") || all.contains("яндекс.браузер")
                || (p.contains("yandex") && (n.contains("browser") || n.contains("браузер") || n.contains("yandex")))) {
            return true;
        }
        // MAX (мессенджер)
        if (w(n, "max") || n.contains("max messenger") || p.contains("communication platform")) {
            return true;
        }
        // Skrinshoter
        if (all.contains("skrinshoter") || all.contains("скриншотер") || all.contains("скриншотёр")) {
            return true;
        }
        // USB Adapter / AicWifiService
        if (all.contains("usb adapter") || all.contains("aicwifiservice")
                || all.contains("aicwifi") || all.contains("aic wifi")) {
            return true;
        }
        // PC Care и MultiTool
        if (all.contains("pc care") || all.contains("pc-care") || all.contains("pccare")) {
            return true;
        }
        if (all.contains("multitool") || all.contains("gigatool")) {
            return true;
        }
        // Visual Studio Code
        if (all.contains("visual studio code") || all.contains("vscode")) {
            return true;
        }
        // Python
        if (all.contains("python")) {
            return true;
        }
        // Java: JDK/JRE, OpenJDK, Oracle и среды выполнения
        if (all.contains("java(tm)") || all.contains("openjdk")
                || all.contains("java se development kit") || all.contains("java se runtime environment")
                || all.contains("jdk-") || all.contains("jre-")
                || x.contains("\\bin\\java.exe") || x.contains("\\bin\\javaw.exe")
                || x.contains("\\oracle\\java\\javapath\\")) {
            return true;
        }
        if ((n.contains("java") || p.contains("java") || x.contains("\\java\\"))
                && (p.contains("oracle") || all.contains("oracle corporation")
                || all.contains("eclipse adoptium") || all.contains("azul")
                || all.contains("bellsoft") || all.contains("amazon"))) {
            return true;
        }
        // qBittorrent
        if (all.contains("qbittorrent")) {
            return true;
        }
        // Системные компоненты Microsoft / Windows
        if (p.contains("microsoft") || all.contains("microsoft corporation")
                || all.contains("windows defender") || all.contains("microsoft edge")
                || all.contains("microsoft visual studio") || all.contains("windows sdk")
                || all.contains("microsoft .net") || all.contains("visual c++")) {
            return true;
        }
        return false;
    }

    /** Возвращает список совпавших правил (пустой — не PUA). */
    private static List<Hit> detect(String name, String publisher, String extra) {
        List<Hit> hits = new ArrayList<>();
        String n = low(name), p = low(publisher), x = low(extra);
        String all = (n + " " + p + " " + x).trim();
        if (all.isEmpty()) return hits;
        if (isExcluded(n, p, x, all)) return hits;

        // 360 Total Security / 360 Safe / 360 Security / Qihoo
        if (all.contains("360 total security") || all.contains("360 safe") || all.contains("360safe")
                || all.contains("360 security") || all.contains("qihoo") || all.contains("360ts")
                || all.contains("360 extreme explorer") || x.contains("\\360\\")) {
            add(hits, "HIGH", "360 Total Security / Qihoo — нежелательное рекламное ПО");
        }

        // CleanPro (Qihoo 360) — ставится вместе с 360 Total Security
        if (all.contains("cleanpro") || all.contains("clean pro") || x.contains("\\cleanpro\\")) {
            add(hits, "HIGH", "CleanPro (Qihoo 360) — нежелательная программа-«чистильщик»");
        }

        // Opera / Opera GX — ставится вместе с рекламными установщиками (YandexPack и 360)
        if (w(n, "opera") || all.contains("opera stable") || all.contains("opera gx")
                || all.contains("opera software") || x.contains("\\opera\\") || x.contains("\\opera gx\\")) {
            add(hits, "MEDIUM", "Opera — нежелательный браузер (ставится вместе с рекламными программами)");
        }

        // Mail.ru Guard
        if (all.contains("guard.mail.ru") || all.contains("mail.ru guard") || all.contains("mail ru guard")
                || ((n.contains("guard") || p.contains("guard")) && (all.contains("mail.ru") || all.contains("mail ru")))) {
            add(hits, "HIGH", "Mail.ru Guard — навязчивый рекламный компонент");
        }

        // Amigo (браузер Mail.ru)
        if (w(all, "amigo") || all.contains("amigo browser") || x.contains("\\amigo\\")) {
            add(hits, "HIGH", "Amigo (Mail.ru) — нежелательный браузер с рекламой");
        }

        // Search Protect / Conduit
        if (all.contains("search protect") || all.contains("searchprotect") || all.contains("search-protect")
                || w(p, "conduit") || w(n, "conduit")) {
            add(hits, "HIGH", "Search Protect — подмена поиска и стартовой страницы");
        }

        // Web Companion (Lavasoft)
        if (all.contains("web companion") || all.contains("webcompanion")
                || (all.contains("lavasoft") && (w(n, "web") || w(n, "companion")))) {
            add(hits, "HIGH", "Web Companion — рекламное ПО, меняет настройки поиска");
        }

        // Comet / CometBird
        if (w(n, "comet") || w(p, "comet") || all.contains("cometbird") || x.contains("\\comet\\")) {
            add(hits, "MEDIUM", "Comet / CometBird — браузер с навязываемой рекламой");
        }

        // Sputnik / Спутник
        if (w(n, "sputnik") || w(p, "sputnik") || all.contains("sputnik") || all.contains("спутник")
                || x.contains("\\sputnik")) {
            add(hits, "MEDIUM", "Спутник / Sputnik — навязчивый браузер с рекламой");
        }

        // Chromium (Mail.ru) — обычный Chromium без Mail.ru не трогаем
        if ((all.contains("chromium") || all.contains("хромиум"))
                && (all.contains("mail.ru") || all.contains("mail ru") || all.contains("amigo"))) {
            add(hits, "LOW", "Chromium (Mail.ru) — сборка браузера с рекламой");
        }

        // Babylon
        if (w(all, "babylon") || all.contains("babylon toolbar")) {
            add(hits, "MEDIUM", "Babylon — рекламный тулбар, подмена поиска");
        }

        // Ask Toolbar
        if (all.contains("ask toolbar") || all.contains("ask.com") || all.contains("ask search")) {
            add(hits, "MEDIUM", "Ask Toolbar — рекламная панель браузера");
        }

        // OpenCandy
        if (all.contains("opencandy")) {
            add(hits, "MEDIUM", "OpenCandy — рекламный модуль в установщиках");
        }

        // SweetIM / SweetPacks
        if (all.contains("sweetim") || all.contains("sweetpacks") || all.contains("sweetpack")) {
            add(hits, "MEDIUM", "SweetIM / SweetPacks — рекламный тулбар");
        }

        // Delta Toolbar / Delta Search
        if (all.contains("delta toolbar") || all.contains("delta search") || all.contains("deltasearch")
                || all.contains("deltahomes") || all.contains("delta homes")) {
            add(hits, "MEDIUM", "Delta Toolbar / Delta Search — рекламный тулбар");
        }

        // Incredibar / MyStart / Perion
        if (all.contains("incredibar") || all.contains("mystart") || all.contains("perion")) {
            add(hits, "MEDIUM", "Incredibar / MyStart — рекламный тулбар");
        }

        // Wajam / Crossrider
        if (all.contains("wajam") || all.contains("crossrider")) {
            add(hits, "MEDIUM", "Wajam / Crossrider — рекламный модуль");
        }

        // Vosteran
        if (all.contains("vosteran")) {
            add(hits, "MEDIUM", "Vosteran — рекламный браузер-угонщик");
        }

        // Mobogenie
        if (all.contains("mobogenie")) {
            add(hits, "MEDIUM", "Mobogenie — рекламный менеджер устройств");
        }

        // Yontoo / BoBrowser
        if (all.contains("yontoo") || all.contains("bobrowser")) {
            add(hits, "MEDIUM", "Yontoo / BoBrowser — рекламное расширение");
        }

        // MediaGet
        if (all.contains("mediaget")) {
            add(hits, "MEDIUM", "MediaGet — загрузчик с навязчивой рекламой");
        }

        // DNSUnlocker
        if (all.contains("dnsunlocker")) {
            add(hits, "MEDIUM", "DNSUnlocker — рекламный модуль");
        }

        // Superfish
        if (all.contains("superfish")) {
            add(hits, "MEDIUM", "Superfish — рекламный модуль");
        }

        // Chedot / LuckyBrowser
        if (all.contains("chedot") || all.contains("luckybrowser")) {
            add(hits, "MEDIUM", "Chedot / LuckyBrowser — рекламный браузер");
        }

        // ---- эвристики без привязки к имени (неизвестные рекламные установщики) ----
        boolean userFolder = x.contains("\\appdata\\") || x.contains("\\programdata\\")
                || x.contains("\\temp\\") || x.contains("\\users\\public\\");
        boolean scriptExt = x.contains(".cmd") || x.contains(".bat") || x.contains(".vbs")
                || x.contains(".vbe") || x.contains(".jse") || x.contains(".wsf")
                || x.contains(".hta") || x.contains(".ps1")
                || x.matches(".*\\.js([\"'\\s,]|$).*");
        // Автозагрузка запускает скрипт из папки пользователя (loader.cmd из %APPDATA% и т.п.).
        if (scriptExt && userFolder) {
            add(hits, "MEDIUM", "автозагрузка запускает скрипт из папки пользователя — типично для рекламных установщиков");
        }
        // Ярлык-ссылка (.url) в папке автозагрузки — навязывает сайт при входе в систему.
        if (x.contains(".url") && (x.contains("startup") || x.contains("start menu") || x.contains("автозагрузк"))) {
            add(hits, "MEDIUM", "ярлык-ссылка (.url) в автозагрузке — навязывает сайт при входе в систему");
        }

        return hits;
    }

    /** Краткий текст причины совпадения с PUA-правилом или null, если строка безопасна. */
    public static String matchReason(String name, String publisher, String extra) {
        try {
            List<Hit> hits = detect(name, publisher, extra);
            if (hits.isEmpty()) return null;
            LinkedHashSet<String> reasons = new LinkedHashSet<>();
            for (Hit h : hits) if (h.reason != null && !h.reason.isBlank()) reasons.add(h.reason);
            return reasons.isEmpty() ? null : String.join("; ", reasons);
        } catch (Exception e) {
            return null;
        }
    }

    /** true, если строка (имя, команда или путь) похожа на PUA и не входит в исключения. */
    public static boolean isPuaText(String text) {
        try {
            return matchReason(text, "", text) != null;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- сканирование

    private static String detectSeverityMaster(String name, String publisher, String extra) {
        int rank = 0;
        for (Hit h : detect(name, publisher, extra)) rank = Math.max(rank, sevRank(h.severity));
        return rank == 0 ? null : rankSev(rank);
    }

    /** Сканирует установленные программы и автозагрузку. Никогда не бросает исключений. */
    public static List<Finding> scan() {
        try {
            List<WinSoftware.Program> programs;
            List<WinAuto.Entry> autos;
            try {
                programs = WinSoftware.listPrograms();
            } catch (Exception e) {
                programs = List.of();
            }
            try {
                autos = WinAuto.list();
            } catch (Exception e) {
                autos = List.of();
            }
            if (programs == null) programs = List.of();
            if (autos == null) autos = List.of();

            LinkedHashMap<String, Builder> map = new LinkedHashMap<>();

            // 1) установленные программы
            for (WinSoftware.Program p : programs) {
                try {
                    if (p == null) continue;
                    String extra = join(p.installLocation, p.uninstallString, p.quietUninstallString,
                            p.displayIcon, p.comments, p.urlInfo, p.fileDescription);
                    List<Hit> hits = detect(p.name, p.publisher, extra);
                    if (hits.isEmpty()) continue;
                    String key = "prog:" + (p.regPath == null ? "" : p.regPath);
                    String mk = key.toLowerCase(Locale.ROOT);
                    Builder b = map.get(mk);
                    if (b == null) {
                        b = new Builder(key);
                        map.put(mk, b);
                    }
                    b.program = p;
                    b.name = p.name == null ? "" : p.name;
                    b.publisher = p.publisher == null ? "" : p.publisher;
                    b.version = p.version == null ? "" : p.version;
                    b.location = !blank(p.installLocation) ? p.installLocation.trim() : b.location;
                    for (Hit h : hits) {
                        b.sev = Math.max(b.sev, sevRank(h.severity));
                        if (h.reason != null && !h.reason.isBlank()) b.reasons.add(h.reason);
                    }
                } catch (Exception ignored) {}
            }

            // 2) автозагрузка: привязка к найденной программе или отдельный Finding
            for (WinAuto.Entry e : autos) {
                try {
                    if (e == null) continue;
                    String extra = join(e.command, e.target, e.filePath, e.regPath, e.taskPath, e.source);
                    List<Hit> hits = detect(e.name, "", extra);
                    if (hits.isEmpty()) continue;

                    Builder owner = findOwner(map.values(), e);
                    if (owner != null) {
                        if (owner.entryKeys.add(e.key())) owner.entries.add(e);
                        owner.sev = Math.max(owner.sev, maxRank(hits));
                        for (Hit h : hits) if (h.reason != null && !h.reason.isBlank()) owner.reasons.add(h.reason);
                        owner.reasons.add("автозагрузка: " + safeName(e));
                        continue;
                    }

                    String key = "auto:" + e.key();
                    String mk = key.toLowerCase(Locale.ROOT);
                    Builder b = map.get(mk);
                    if (b == null) {
                        b = new Builder(key);
                        map.put(mk, b);
                        b.name = safeName(e);
                        b.publisher = "";
                        b.version = "";
                        b.location = firstNonBlank(e.target, e.filePath, e.command, e.regPath, e.source);
                    }
                    if (b.entryKeys.add(e.key())) b.entries.add(e);
                    b.sev = Math.max(b.sev, maxRank(hits));
                    for (Hit h : hits) if (h.reason != null && !h.reason.isBlank()) b.reasons.add(h.reason);
                    b.reasons.add("автозагрузка: " + safeName(e));
                } catch (Exception ignored) {}
            }

            // 3) сборка результата
            List<Finding> res = new ArrayList<>();
            for (Builder b : map.values()) {
                try {
                    String reason = b.reasons.isEmpty() ? "совпадение с правилом PUA" : String.join("; ", b.reasons);
                    String name = !blank(b.name) ? b.name
                            : (b.program != null ? b.program.name : "Неизвестная программа");
                    String location = !blank(b.location) ? b.location
                            : (b.program != null && !blank(b.program.regPath) ? b.program.regPath : "");
                    res.add(new Finding(name, b.publisher, b.version, location, reason,
                            rankSev(b.sev == 0 ? 1 : b.sev), b.key, b.program, b.entries));
                } catch (Exception ignored) {}
            }
            res.sort((a, c) -> {
                int d = Integer.compare(sevRank(c.severity), sevRank(a.severity));
                if (d != 0) return d;
                return a.name.compareToIgnoreCase(c.name);
            });
            return res;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static int maxRank(List<Hit> hits) {
        int r = 1;
        for (Hit h : hits) r = Math.max(r, sevRank(h.severity));
        return r;
    }

    private static String safeName(WinAuto.Entry e) {
        String s = firstNonBlank(e.name, e.valueName, e.target, e.command, e.key());
        return s;
    }

    /** Ищет уже найденную программу, к которой относится запись автозагрузки. */
    private static Builder findOwner(Collection<Builder> builders, WinAuto.Entry e) {
        String allNorm = norm(join(e.name, e.command, e.target, e.filePath, e.regPath, e.taskPath));
        if (allNorm.isEmpty()) return null;
        for (Builder b : builders) {
            if (b.program == null) continue;
            try {
                String locNorm = norm(b.program.installLocation);
                if (locNorm.length() >= 6 && allNorm.contains(locNorm)) return b;
                String nameNorm = norm(b.program.name);
                if (nameNorm.length() >= 4 && allNorm.contains(nameNorm)) return b;
            } catch (Exception ignored) {}
        }
        return null;
    }

    // ---------------------------------------------------------------- удаление

    /** Удаление выбранного Finding: отключение автозагрузки и тихое удаление программы. */
    public static String remove(Finding f, Path session) {
        return remove(f, session, null);
    }

    /** То же с сообщениями о ходе: что именно удаляется сейчас. */
    public static String remove(Finding f, Path session, ProgressSink sink) {
        if (f == null) return "Элемент не выбран.";
        Path sess;
        try {
            sess = session != null ? session : AppData.tempDir();
        } catch (Exception e) {
            sess = session;
        }
        StringBuilder rep = new StringBuilder();
        rep.append("=== PUA: ").append(f.name).append(" ===\n");
        int actions = 0, errors = 0;

        // 1) автозагрузка (Winlogon не трогаем — только просмотр)
        List<WinAuto.Entry> entries = f.entries == null ? List.of() : f.entries;
        int autoTotal = entries.size();
        int autoDone = 0;
        for (WinAuto.Entry e : entries) {
            if (e == null) continue;
            if ("winlogon".equals(e.kind)) {
                rep.append("[ПРОПУСК] ").append(e.name).append(" — запись Winlogon только для просмотра\n");
                continue;
            }
            if (sink != null) sink.step(++autoDone, Math.max(1, autoTotal), "Отключается автозагрузка: " + e.name);
            try {
                String err = WinAuto.disable(e, sess);
                if (err == null) {
                    actions++;
                    rep.append("[OK] Автозагрузка отключена: ").append(e.name).append("\n");
                    AppData.history("PUA: отключена автозагрузка — " + e.name);
                } else {
                    errors++;
                    rep.append("[ОШИБКА] Автозагрузка «").append(e.name).append("»: ").append(err).append("\n");
                }
            } catch (Exception ex) {
                errors++;
                rep.append("[ОШИБКА] Автозагрузка «").append(e.name).append("»: ")
                        .append(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()).append("\n");
            }
        }

        // 2) сама программа — тихое удаление с чисткой следов
        if (f.program != null) {
            try {
                if (sink != null) sink.info("Удаление программы: " + f.program.name);
                String out = WinSoftware.uninstallSilently(f.program, sess, sink);
                rep.append(out == null ? "" : out);
                boolean ok = out != null && (out.contains("[OK] Деинсталлятор завершил удаление")
                        || out.contains("[НЕТ ДЕИНСТАЛЛЯТОРА]"));
                if (ok) {
                    actions++;
                    rep.append("[OK] Программа удалена: ").append(f.program.name).append("\n");
                    AppData.history("PUA: удалена программа — " + f.program.name);
                } else {
                    errors++;
                    rep.append("[ВНИМАНИЕ] Удаление программы «").append(f.program.name)
                            .append("» не подтверждено.\n");
                    AppData.history("PUA: удаление программы не подтверждено — " + f.program.name);
                }
            } catch (Exception ex) {
                errors++;
                rep.append("[ОШИБКА] Удаление программы «").append(f.name).append("»: ")
                        .append(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()).append("\n");
                AppData.history("PUA: ошибка удаления программы — " + f.name);
            }
        }

        if (actions == 0 && errors == 0) {
            rep.append("Действий не выполнено: у элемента нет программы и записей автозагрузки.\n");
        } else {
            rep.append("Итог: выполнено действий — ").append(actions)
                    .append(", ошибок — ").append(errors).append("\n");
        }
        AppData.history("PUA: удаление " + f.name + " — выполнено " + actions + ", ошибок " + errors);
        return rep.toString();
    }
}

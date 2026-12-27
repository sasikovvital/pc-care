package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Следы из песочницы: сохраняем файлы/сигнатуры, найденные ClamAV в песочнице,
 * ищем совпадения по SHA-256, именам и сигнатурам среди установленных программ и в типовых папках,
 * затем удаляем найденное (штатный деинсталлятор + зачистка следов).
 */
public final class SandboxTraces {
    private SandboxTraces() {}

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final int MAX_FILES = 120000;

    public static final class TraceFile {
        public final String name;
        public final long size;
        public final String sha256;

        public TraceFile(String name, long size, String sha256) {
            this.name = name == null ? "" : name;
            this.size = size;
            this.sha256 = sha256 == null ? "" : sha256;
        }
    }

    public static final class TraceSet {
        public String created = "";
        public String source = "";
        public final Set<String> signatures = new LinkedHashSet<>();
        public final List<TraceFile> files = new ArrayList<>();

        public int count() { return signatures.size() + files.size(); }
    }

    public static final class Found {
        public final WinSoftware.Program program; // null — файл вне зарегистрированной программы
        public final Path file;
        public final String reason;
        public final boolean exactHash;

        public Found(WinSoftware.Program program, Path file, String reason, boolean exactHash) {
            this.program = program;
            this.file = file;
            this.reason = reason;
            this.exactHash = exactHash;
        }
    }

    public static final class SearchResult {
        public final List<Found> found = new ArrayList<>();
        public int programsScanned;
        public int filesScanned;
        public boolean limitReached;
    }

    public static Path traceFile() {
        return AppData.dataDir().resolve("sandbox-traces.txt");
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\t", " ").replace("\r", " ").replace("\n", " ").trim();
    }

    public static TraceSet load() {
        TraceSet set = new TraceSet();
        Path f = traceFile();
        if (!Files.isRegularFile(f)) return set;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.startsWith("created=")) set.created = line.substring(8).trim();
                else if (line.startsWith("source=")) set.source = line.substring(7).trim();
                else if (line.startsWith("S\t")) {
                    String s = line.substring(2).trim();
                    if (!s.isBlank()) set.signatures.add(s);
                } else if (line.startsWith("F\t")) {
                    String[] a = line.split("\t", -1);
                    if (a.length >= 4) {
                        long sz = 0;
                        try { sz = Long.parseLong(a[2]); } catch (Exception ignored) {}
                        String name = a[1];
                        String hash = a[3];
                        if (!name.isBlank() || !hash.isBlank()) set.files.add(new TraceFile(name, sz, hash));
                    }
                }
            }
        } catch (Exception ignored) {}
        return set;
    }

    private static void save(TraceSet set) throws IOException {
        Path f = traceFile();
        Files.createDirectories(f.getParent());
        if (set.created == null || set.created.isBlank()) set.created = LocalDateTime.now().format(TIME_FMT);
        StringBuilder sb = new StringBuilder();
        sb.append("created=").append(clean(set.created)).append('\n');
        sb.append("source=").append(clean(set.source)).append('\n');
        for (String s : set.signatures) sb.append("S\t").append(clean(s)).append('\n');
        for (TraceFile tf : set.files) sb.append("F\t").append(clean(tf.name)).append('\t')
                .append(tf.size).append('\t').append(clean(tf.sha256)).append('\n');
        Path tmp = f.resolveSibling("sandbox-traces.tmp");
        Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static boolean hasTraces() {
        return load().count() > 0;
    }

    public static int traceCount() {
        return load().count();
    }

    public static String summary() {
        TraceSet s = load();
        if (s.count() == 0) return "следов нет";
        String when = s.created == null || s.created.isBlank() ? "—" : s.created;
        return "сигнатур: " + s.signatures.size() + ", файлов: " + s.files.size() + " · снимок " + when
                + (s.source.isBlank() ? "" : " · источник: " + s.source);
    }

    private static String sha256(Path file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean hasSignature(TraceSet set, String sig) {
        if (sig == null || sig.isBlank()) return false;
        String s = sig.trim();
        for (String x : set.signatures) if (x.equalsIgnoreCase(s)) return true;
        return false;
    }

    private static void extractSignatures(TraceSet set, String text) {
        if (text == null || text.isBlank()) return;
        Matcher m = Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+){1,}").matcher(text);
        while (m.find()) {
            String s = m.group();
            String up = s.toUpperCase(Locale.ROOT);
            if (s.length() >= 10 && (up.contains("PUA") || up.contains("TROJAN") || up.contains("VIRUS")
                    || up.contains("ADWARE") || up.contains("HEUR") || up.contains("WINLOCK"))) {
                set.signatures.add(s);
            }
        }
    }

    /**
     * Запоминает следы из результатов проверки песочницы: сигнатуры и SHA-256/имена найденных файлов.
     * Возвращает количество сохранённых следов.
     */
    public static int recordFromSandbox(ClamAv.Result fileScan, ClamAv.Result boxScan, String source) {
        TraceSet set = load();
        set.created = LocalDateTime.now().format(TIME_FMT);
        if (source != null && !source.isBlank()) set.source = clean(source);
        List<ClamAv.Result> results = new ArrayList<>();
        if (fileScan != null) results.add(fileScan);
        if (boxScan != null) results.add(boxScan);
        for (ClamAv.Result res : results) {
            if (!res.threat) continue;
            boolean anyThreat = false;
            for (ClamAv.Threat t : res.threats) {
                anyThreat = true;
                if (t.signature != null && !t.signature.isBlank()) set.signatures.add(t.signature.trim());
                addTraceFile(set, t.file);
            }
            if (!anyThreat) {
                extractSignatures(set, res.shortText);
                extractSignatures(set, res.text);
            }
        }
        try { save(set); } catch (Exception ignored) {}
        return set.count();
    }

    private static void addTraceFile(TraceSet set, String filePath) {
        if (filePath == null || filePath.isBlank()) return;
        try {
            Path f = Path.of(filePath.trim());
            if (!Files.isRegularFile(f)) return;
            long size = Files.size(f);
            String hash = sha256(f);
            String name = f.getFileName() == null ? "" : f.getFileName().toString();
            for (TraceFile tf : set.files) {
                if (!hash.isEmpty() && hash.equalsIgnoreCase(tf.sha256)) return;
                if (name.equalsIgnoreCase(tf.name) && size == tf.size && hash.equalsIgnoreCase(tf.sha256)) return;
            }
            set.files.add(new TraceFile(name, size, hash));
        } catch (Exception ignored) {}
    }

    /** Ищет следы среди установленных программ и в типовых папках установки. */
    public static SearchResult search(List<WinSoftware.Program> programs, Consumer<String> log) {
        TraceSet set = load();
        SearchResult result = new SearchResult();
        if (set.count() == 0) return result;

        Map<String, List<TraceFile>> byName = new HashMap<>();
        Map<String, List<TraceFile>> byHash = new HashMap<>();
        Set<Long> sizes = new HashSet<>();
        for (TraceFile tf : set.files) {
            if (!tf.name.isBlank()) {
                byName.computeIfAbsent(tf.name.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(tf);
            }
            if (!tf.sha256.isBlank()) {
                byHash.computeIfAbsent(tf.sha256.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(tf);
            }
            if (tf.size > 0) sizes.add(tf.size);
        }
        boolean canScan = !byName.isEmpty() || !byHash.isEmpty();
        if (!canScan) {
            if (log != null) log.accept("В следах песочницы нет имён/хэшей файлов — искать нечего.");
            return result;
        }

        Set<String> seenFiles = new HashSet<>();
        List<WinSoftware.Program> list = programs == null ? new ArrayList<>() : programs;
        Set<String> seenRoots = new HashSet<>();
        for (WinSoftware.Program p : list) {
            if (result.limitReached) break;
            result.programsScanned++;
            for (Path root : programRoots(p)) {
                String rk = root.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
                if (!seenRoots.add(rk)) continue;
                scanRoot(root, p, set, byName, byHash, sizes, seenFiles, result, log);
                if (result.limitReached) break;
            }
        }

        // Дополнительно — типовые папки установки: так находятся остатки, даже если запись программы удалена.
        for (Path root : commonRoots()) {
            if (result.limitReached) break;
            String rk = root.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
            if (!seenRoots.add(rk)) continue;
            scanRoot(root, null, set, byName, byHash, sizes, seenFiles, result, log);
        }
        if (log != null) {
            log.accept("Проверено программ: " + result.programsScanned + ", файлов: " + result.filesScanned
                    + ", найдено совпадений: " + result.found.size() + (result.limitReached ? " (достигнут лимит " + MAX_FILES + " файлов)" : ""));
        }
        return result;
    }

    private static List<Path> programRoots(WinSoftware.Program p) {
        List<Path> roots = new ArrayList<>();
        if (p == null) return roots;
        addRoot(roots, p.installLocation);
        String icon = null;
        try { icon = WinSoftware.iconSource(p); } catch (Exception ignored) {}
        if (icon != null && !icon.isBlank()) {
            addRoot(roots, icon);
            try {
                Path ip = Path.of(icon.trim());
                if (Files.isRegularFile(ip) && ip.getParent() != null) addRoot(roots, ip.getParent().toString());
            } catch (Exception ignored) {}
        }
        return roots;
    }

    private static List<Path> commonRoots() {
        List<Path> roots = new ArrayList<>();
        addRoot(roots, System.getenv("ProgramFiles"));
        addRoot(roots, System.getenv("ProgramFiles(x86)"));
        addRoot(roots, System.getenv("ProgramW6432"));
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.isBlank()) addRoot(roots, Path.of(local, "Programs").toString());
        addRoot(roots, System.getenv("ProgramData"));
        return roots;
    }

    private static void addRoot(List<Path> roots, String path) {
        if (path == null || path.isBlank()) return;
        try {
            Path p = Path.of(path.trim().replace("\"", ""));
            if (Files.isDirectory(p)) {
                String s = p.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
                for (Path x : roots) {
                    if (x.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT).equals(s)) return;
                }
                roots.add(p);
            }
        } catch (Exception ignored) {}
    }

    private static void scanRoot(Path root, WinSoftware.Program program, TraceSet set,
                                 Map<String, List<TraceFile>> byName, Map<String, List<TraceFile>> byHash,
                                 Set<Long> sizes, Set<String> seenFiles, SearchResult result, Consumer<String> log) {
        if (root == null || !Files.isDirectory(root)) return;
        try (Stream<Path> stream = Files.walk(root, 9)) {
            List<Path> files;
            try {
                files = stream.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList();
            } catch (Exception e) {
                return;
            }
            for (Path file : files) {
                if (result.limitReached) return;
                result.filesScanned++;
                if (result.filesScanned > MAX_FILES) { result.limitReached = true; return; }
                String key;
                try { key = file.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
                catch (Exception e) { continue; }
                if (seenFiles.contains(key)) continue;
                String name = file.getFileName() == null ? "" : file.getFileName().toString().toLowerCase(Locale.ROOT);
                List<TraceFile> nameMatches = byName.get(name);
                long size;
                try { size = Files.size(file); } catch (Exception e) { continue; }
                boolean maybeSize = sizes.contains(size);
                if (nameMatches == null && !maybeSize) continue;
                String hash = sha256(file);
                boolean exact = false, matched = false;
                String reason = "";
                List<TraceFile> hashMatches = hash.isEmpty() ? null : byHash.get(hash.toLowerCase(Locale.ROOT));
                if (hashMatches != null && !hashMatches.isEmpty()) {
                    exact = true;
                    matched = true;
                    reason = "совпадает SHA-256 (" + (nameMatches != null ? "имя и содержимое" : "файл с тем же содержимым") + ")";
                }
                if (!matched && nameMatches != null && nameMatches.size() > 0) {
                    boolean emptyHash = false;
                    for (TraceFile tf : nameMatches) if (tf.sha256 == null || tf.sha256.isBlank()) emptyHash = true;
                    if (emptyHash) {
                        matched = true;
                        reason = "совпадает имя файла (хэш в следе не сохранён)";
                    } else {
                        try {
                            ClamAv.Result scan = ClamAv.scanFile(file.toString());
                            if (scan.threat) {
                                for (ClamAv.Threat t : scan.threats) {
                                    if (hasSignature(set, t.signature)) {
                                        matched = true;
                                        reason = "совпадает сигнатура ClamAV: " + t.signature;
                                        break;
                                    }
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                }
                if (matched) {
                    seenFiles.add(key);
                    result.found.add(new Found(program, file, reason, exact));
                    if (log != null) {
                        log.accept("Найдено: " + file + (program == null ? " (вне зарегистрированной программы)" : " — " + program.name)
                                + " · " + reason);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    /** Удаляет найденные программы/файлы: штатные деинсталляторы + удаление оставшихся точных совпадений. */
    public static String removeFound(List<Found> found, Path session, Consumer<String> log) {
        return removeFound(found, session, log, null);
    }

    /** То же с сообщениями о ходе: что именно удаляется сейчас. */
    public static String removeFound(List<Found> found, Path session, Consumer<String> log, ProgressSink sink) {
        StringBuilder report = new StringBuilder();
        if (found == null || found.isEmpty()) {
            report.append("Совпадений для удаления нет.\n");
            return report.toString();
        }
        Map<String, WinSoftware.Program> programs = new java.util.LinkedHashMap<>();
        for (Found f : found) {
            if (f.program != null) {
                String key = (f.program.regPath == null ? "" : f.program.regPath) + "|" + f.program.name;
                programs.putIfAbsent(key, f.program);
            }
        }
        int totalSteps = programs.size();
        for (Found f : found) {
            if (f.file != null && Files.exists(f.file)) totalSteps++;
        }
        int doneSteps = 0;
        for (WinSoftware.Program p : programs.values()) {
            if (log != null) log.accept("Удаление программы: " + p.name + "…");
            if (sink != null) sink.step(++doneSteps, Math.max(1, totalSteps), "Удаляется программа: " + p.name + " (деинсталлятор и чистка следов)");
            report.append("=== Удаление программы: ").append(p.name).append(" ===\n");
            try {
                report.append(WinSoftware.uninstallSilently(p, session)).append('\n');
            } catch (Throwable e) {
                report.append("[ОШИБКА] ").append(p.name).append(": ").append(e.getMessage()).append('\n');
            }
        }
        int removedFiles = 0, leftFiles = 0;
        for (Found f : found) {
            if (f.file == null || !Files.exists(f.file)) continue;
            if (!f.exactHash) {
                leftFiles++;
                report.append("[ОСТАВЛЕН] Файл не удалён автоматически (совпадение не по хэшу): ").append(f.file).append('\n');
                continue;
            }
            if (sink != null) sink.step(++doneSteps, Math.max(1, totalSteps), "Удаляется файл-след: " + f.file);
            try {
                UnlockDelete.Result dr = UnlockDelete.deleteFile(f.file, sink, report);
                if (dr.deleted > 0) {
                    removedFiles++;
                    report.append("[OK] Удалён файл-след: ").append(f.file).append('\n');
                    AppData.history("Удалён след из песочницы: " + f.file);
                } else if (dr.hasDeferred()) {
                    report.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] Файл-след ").append(f.file)
                            .append(" — будет удалён после перезагрузки\n");
                } else if (dr.failed > 0) {
                    leftFiles++;
                    report.append("[ОШИБКА] Файл: ").append(f.file).append(" — не удалось удалить\n");
                } else {
                    report.append("[НЕТ] Файл уже отсутствует: ").append(f.file).append('\n');
                }
            } catch (Exception e) {
                leftFiles++;
                report.append("[ОШИБКА] Файл: ").append(f.file).append(" — ").append(e.getMessage()).append('\n');
            }
        }
        if (sink != null) sink.step(Math.max(1, totalSteps), Math.max(1, totalSteps), "Удаление найденных следов завершено");
        report.append("Удалено файлов-следов: ").append(removedFiles).append(", осталось: ").append(leftFiles).append('\n');
        if (log != null) log.accept("Удаление следов завершено: файлов удалено " + removedFiles + ", осталось " + leftFiles);
        return report.toString();
    }

    /** Окно поиска и удаления следов, сохранённых из песочницы. */
    public static void showDialog(Component owner) {
        showDialog(owner, null);
    }

    public static void showDialog(Component owner, Runnable onChanged) {
        TraceSet traces = load();
        if (traces.count() == 0) {
            Theme.info(owner, "Следы из песочницы",
                    "Следов из песочницы пока нет.<br><br>Сначала проверьте установщик в песочнице: если ClamAV найдёт угрозу, её файлы и сигнатуры сохранятся автоматически.");
            return;
        }
        Window ow = owner instanceof Window w ? w : (owner == null ? null : SwingUtilities.getWindowAncestor(owner));
        Frame frame = ow instanceof Frame f ? f : null;
        final JDialog dlg = frame != null ? new JDialog(frame, "Следы из песочницы — поиск в системе", true)
                : new JDialog((Frame) null, "Следы из песочницы — поиск в системе", true);
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        StringBuilder headText = new StringBuilder("<b>Следы из песочницы</b><br>")
                .append(esc(summary())).append("<br><br>")
                .append("Сигнатуры: ").append(traces.signatures.isEmpty() ? "—" : esc(String.join(", ", traces.signatures))).append("<br>")
                .append("Файлы: ");
        if (traces.files.isEmpty()) headText.append("—");
        else {
            List<String> names = new ArrayList<>();
            for (TraceFile tf : traces.files) names.add(tf.name + (tf.sha256.isBlank() ? "" : " [" + tf.sha256.substring(0, Math.min(12, tf.sha256.length())) + "…]"));
            headText.append(esc(String.join(", ", names)));
        }
        headText.append("<br><br>Поиск проверит установленные программы и типовые папки установки по имени, SHA-256 и сигнатуре ClamAV.");
        root.add(Theme.htmlLabel(headText.toString(), 760, 12.5f, Theme.TEXT), BorderLayout.NORTH);

        JTextArea out = Theme.outputArea(14);
        out.setText("Нажмите «Искать в системе».\n");
        root.add(Theme.outputCard(out, 300), BorderLayout.CENTER);

        JLabel status = Theme.plain("Готово к поиску", 12.5f, Theme.MUTED);
        final AtomicReference<List<Found>> foundRef = new AtomicReference<>(new ArrayList<>());
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton find = new Theme.PillButton("Искать в системе", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton del = new Theme.PillButton("Удалить найденные следы", Theme.DANGER_DARK, Color.WHITE);
        del.setEnabled(false);
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        btns.add(find);
        btns.add(del);
        btns.add(close);

        Consumer<String> logTo = msg -> SwingUtilities.invokeLater(() -> {
            out.append(msg + "\n");
            out.setCaretPosition(out.getDocument().getLength());
        });

        find.addActionListener(e -> {
            find.setEnabled(false);
            del.setEnabled(false);
            status.setText("Поиск следов в системе…");
            out.setText("Ищу следы: " + summary() + "\n");
            Theme.async(() -> {
                SearchResult res = null;
                String err = null;
                try {
                    List<WinSoftware.Program> programs = WinSoftware.listPrograms();
                    res = search(programs, logTo);
                } catch (Throwable t) {
                    err = String.valueOf(t.getMessage());
                }
                final SearchResult fr = res;
                final String fe = err;
                SwingUtilities.invokeLater(() -> {
                    find.setEnabled(true);
                    if (fe != null) {
                        out.append("Ошибка поиска: " + fe + "\n");
                        status.setText("Ошибка поиска");
                        del.setEnabled(false);
                        return;
                    }
                    List<Found> list = fr == null ? new ArrayList<>() : fr.found;
                    foundRef.set(list);
                    out.append("Найдено совпадений: " + list.size() + "\n");
                    if (list.isEmpty()) {
                        out.append("Следов в системе не найдено.\n");
                        status.setText("Следов в системе не найдено");
                        del.setEnabled(false);
                    } else {
                        for (Found f : list) {
                            out.append("• " + (f.program == null ? "[вне программ]" : f.program.name)
                                    + " — " + f.file + " (" + f.reason + ")\n");
                        }
                        out.setCaretPosition(out.getDocument().getLength());
                        status.setText("Найдено: " + list.size() + " — можно удалить");
                        del.setEnabled(true);
                    }
                });
            }, null);
        });

        del.addActionListener(e -> {
            List<Found> list = foundRef.get();
            if (list == null || list.isEmpty()) return;
            String msg = "Удалить найденные следы из системы?<br><br>Найдено объектов: <b>" + list.size() + "</b>.<br>"
                    + "Будут запущены штатные деинсталляторы найденных программ и удалены файлы с точным совпадением SHA-256. Действие необратимо.";
            if (!Theme.confirm(owner, "Удалить следы из песочницы", msg, "Удалить найденные", true)) return;
            del.setEnabled(false);
            find.setEnabled(false);
            status.setText("Удаление найденных следов…");
            out.append("\nУдаление найденного…\n");
            final ProgressDialog pd = ProgressDialog.open(dlg, "Удаление следов из песочницы", "Удаление найденных следов: " + list.size() + " объектов");
            Theme.async(() -> {
                Path session = Utils.newBackupSession("следы из песочницы");
                String report;
                try {
                    pd.stage("Удаление программ и файлов-следов…");
                    pd.info("Начинаю удаление найденных следов: " + list.size() + " объектов.");
                    report = removeFound(list, session, logTo, pd);
                    AppData.history("Удалены следы из песочницы: " + list.size() + " объектов");
                } catch (Throwable t) {
                    report = "Ошибка удаления: " + t.getMessage() + "\n";
                } finally {
                    pd.finish();
                }
                final String rep = report;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append(rep);
                    out.append("Резервная копия: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Удаление следов завершено");
                    find.setEnabled(true);
                    if (onChanged != null) {
                        try { onChanged.run(); } catch (Exception ignored) {}
                    }
                });
            }, null);
        });

        close.addActionListener(e -> dlg.dispose());

        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.setOpaque(false);
        south.add(status, BorderLayout.NORTH);
        south.add(btns, BorderLayout.SOUTH);
        root.add(south, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(900, Math.max(dlg.getHeight(), 560));
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

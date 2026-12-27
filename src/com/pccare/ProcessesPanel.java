package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Экран процессов: классификация, путь к файлу, память, завершение, открыть папку программы. */
@SuppressWarnings("serial")
public final class ProcessesPanel extends Page implements Screen {
    private static final Map<String, Color> LEVEL_COLORS = new HashMap<>();
    static {
        LEVEL_COLORS.put("critical", Theme.WARN);
        LEVEL_COLORS.put("system", Theme.WARN);
        LEVEL_COLORS.put("app", Theme.ACCENT);
        LEVEL_COLORS.put("unknown", Theme.MUTED);
        LEVEL_COLORS.put("suspicious", Theme.DANGER);
    }

    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField filterField = new JTextField();
    private final Map<Integer, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<Integer> selected = new LinkedHashSet<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton killBtn = new Theme.PillButton("Завершить процесс", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton folderBtn = new Theme.PillButton("Открыть папку программы", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton avBtn = new Theme.PillButton("Проверить подпись", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton vtBtn = new Theme.PillButton("Проверить VirusTotal", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton vtKeyBtn = new Theme.PillButton("Ключ VirusTotal…", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton clamBtn = new Theme.PillButton("ClamAV…", new Color(0x2A3A57), Theme.TEXT);
    private final JLabel avStatus = Theme.plain("", 12f, Theme.MUTED);
    private final Map<String, Antivirus.ScanResult> avByPath = new HashMap<>();
    private final Map<String, VirusTotal.VtResult> vtByPath = new HashMap<>();
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JPanel avRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    private final JTextArea out = Theme.outputArea(6);
    private final List<WinProcs.Proc> all = new ArrayList<>();
    private final Map<Integer, WinProcs.Proc> byPid = new HashMap<>();
    private boolean busy = false, loaded = false;
    private long lastLoad = 0;

    public ProcessesPanel() {
        addL(Theme.screenHeader("📊", "Процессы",
                "Что сейчас запущено в Windows: программы, службы и фоновые процессы. Можно завершить ненужный процесс и открыть папку с его файлом."));
        gap(16);
        addL(Theme.tip("Замок — процесс системный и защищён, завершить его нельзя. Жёлтая пометка «системный процесс» — нужен Windows, закрывайте только зависший. Зелёная «программа» — обычное приложение: можно закрыть, если не используете. Красная «подозрительный» — проверьте путь к файлу. У неизвестных процессов смотрите путь и папку, прежде чем что-то завершать. Встроенная проверка: Защитник Windows (пока программа запущена) и проверка цифровой подписи файла; VirusTotal — по API-ключу."));
        gap(12);

        avRow.setOpaque(false);
        avStatus.setText(avStatusText());
        avRow.add(avStatus);
        addL(avRow);
        gap(4);
        addL(Theme.groupTitle("Проверка процессов"));
        gap(4);
        avBtn.setToolTipText("Проверить цифровую подпись выбранных процессов и Защитником Windows");
        vtBtn.setToolTipText("Проверить выбранные процессы в VirusTotal (нужен API-ключ)");
        clamBtn.setToolTipText("Открыть ClamAV: настройка, обновление баз и проверка выбранных процессов");
        addL(Theme.buttonGrid(4, avBtn, vtBtn, clamBtn, vtKeyBtn));
        gap(8);

        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по названию процесса или пути к файлу");
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { renderList(); }
            @Override public void removeUpdate(DocumentEvent e) { renderList(); }
            @Override public void changedUpdate(DocumentEvent e) { renderList(); }
        });

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterRow.setOpaque(false);
        filterRow.add(Theme.plain("Поиск:", 13f, Theme.MUTED));
        filterRow.add(filterField);
        filterRow.add(status);
        addL(filterRow);
        gap(8);

        refreshBtn.addActionListener(e -> reload());
        killBtn.addActionListener(e -> killSelected());
        folderBtn.addActionListener(e -> openFolder());
        avBtn.addActionListener(e -> scanSelectedProcesses());
        vtBtn.addActionListener(e -> vtCheckSelected());
        vtKeyBtn.addActionListener(e -> changeVtKey());
        clamBtn.addActionListener(e -> ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam));
        killBtn.setEnabled(false);
        folderBtn.setEnabled(false);
        addL(Theme.buttonGrid(3, refreshBtn, killBtn, folderBtn));
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 110));
        out.setText("Здесь появится результат завершения процессов и антивирусных проверок.");

        javax.swing.Timer avTimer = new javax.swing.Timer(2500, e -> {
            avStatus.setText(avStatusText());
            clamBtn.setText(ClamAv.available() ? "Проверить ClamAV" : "ClamAV…");
        });
        avTimer.start();
    }

    @Override
    public void onShown() {
        if (!busy && (!loaded || System.currentTimeMillis() - lastLoad > 15000)) reload();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String hex(Color c) {
        return String.format("#%06X", c.getRGB() & 0xFFFFFF);
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        if (b) {
            killBtn.setEnabled(false);
            folderBtn.setEnabled(false);
            avBtn.setEnabled(false);
            vtBtn.setEnabled(false);
            clamBtn.setEnabled(false);
        } else {
            avBtn.setEnabled(true);
            vtBtn.setEnabled(true);
            clamBtn.setEnabled(true);
            updateButtons();
        }
    }

    private void reload() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение списка процессов…");
        Theme.async(() -> {
            List<WinProcs.Proc> list = WinProcs.list();
            preloadIcons(list);
            SwingUtilities.invokeLater(() -> {
                apply(list);
                setBusy(false);
                loaded = true;
                lastLoad = System.currentTimeMillis();
            });
        }, () -> setBusy(false));
    }

    private static void preloadIcons(List<WinProcs.Proc> list) {
        List<String> sources = new ArrayList<>();
        for (WinProcs.Proc p : list) if (!p.path.isEmpty()) sources.add(p.path);
        AppIcons.preloadExe(sources);
    }

    private void apply(List<WinProcs.Proc> list) {
        all.clear();
        all.addAll(list);
        byPid.clear();
        Set<Integer> alive = new LinkedHashSet<>();
        for (WinProcs.Proc p : all) {
            byPid.put(p.pid, p);
            if (!"critical".equals(p.level)) alive.add(p.pid);
        }
        selected.retainAll(alive);
        renderList();
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (WinProcs.Proc p : all) {
            if (!q.isEmpty() && !p.name.toLowerCase(Locale.ROOT).contains(q) && !p.path.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            JCheckBox rowCb = null;
            if ("critical".equals(p.level)) {
                JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 13));
                lock.setForeground(Theme.MUTED);
                left.add(lock);
            } else {
                JCheckBox cb = Theme.check("", selected.contains(p.pid));
                checks.put(p.pid, cb);
                rowCb = cb;
                cb.addItemListener(e -> {
                    if (cb.isSelected()) selected.add(p.pid);
                    else selected.remove(p.pid);
                    updateButtons();
                });
                left.add(cb);
            }
            JLabel appIcon = new JLabel(AppIcons.get(p.path, 26, p.name));
            appIcon.setToolTipText(p.path.isEmpty() ? p.name : p.path);
            left.add(appIcon);
            row.add(left, BorderLayout.WEST);
            Color lc = LEVEL_COLORS.getOrDefault(p.level, Theme.MUTED);
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>").append(esc(p.name)).append("</b>")
                    .append("<span style='color:#8FA3C0'>  PID ").append(p.pid).append("</span><br>");
            sub.append("<span style='color:").append(hex(lc)).append("'>").append(esc(p.verdict)).append("</span>");
            sub.append("<span style='color:#92A4BF'> — ").append(esc(p.about)).append("</span>");
            sub.append("<br><span style='color:#9FB3CE'>Запустил: ").append(esc(p.whoLaunched())).append("</span>");
            if (!p.company.isEmpty() || !p.description.isEmpty()) {
                sub.append("<br><span style='color:#7F94B2'>Издатель: ").append(esc(p.company.isEmpty() ? "не указан" : p.company));
                if (!p.description.isEmpty()) sub.append(" · ").append(esc(p.description));
                sub.append("</span>");
            }
            if (!p.cmdline.isEmpty()) {
                String cl = p.cmdline.length() > 150 ? p.cmdline.substring(0, 149) + "…" : p.cmdline;
                sub.append("<br><span style='font-family:Consolas;font-size:11px;color:#6F83A0'>Запуск: ").append(esc(cl)).append("</span>");
            }
            String pkey = p.path == null ? "" : p.path.toLowerCase(Locale.ROOT);
            if (!pkey.isEmpty()) {
                Antivirus.ScanResult avr = avByPath.get(pkey);
                if (avr != null) {
                    sub.append("<br><span style='color:").append(avr.color).append("'>🛡 ").append(esc(avr.shortText)).append("</span>");
                }
                VirusTotal.VtResult vtr = vtByPath.get(pkey);
                if (vtr != null) {
                    sub.append("  <span style='color:").append(vtr.color).append("'>VT: ").append(esc(vtr.verdict)).append("</span>");
                }
            }
            String pathText = p.path.isEmpty() ? "путь к файлу недоступен (системный процесс)" : p.path;
            sub.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>").append(esc(pathText)).append("</span>");
            row.add(Theme.htmlLabel(sub.toString(), 600, 12.5f, Theme.MUTED), BorderLayout.CENTER);

            JLabel mem = Theme.plain(Utils.bytes(p.memBytes), 12.5f, Theme.TEXT);
            mem.setFont(Theme.font(Font.BOLD, 12.5f));
            mem.setHorizontalAlignment(SwingConstants.RIGHT);
            row.add(mem, BorderLayout.EAST);
            if (rowCb != null) Theme.bindRow(row, rowCb);
            Theme.onRightClick(row, e -> showMenu(p, e));
            Theme.addRow(listCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(all.isEmpty() ? "Список процессов пуст (не удалось получить данные)." : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        updateButtons();
    }

    private void updateButtons() {
        if (busy) return;
        int sel = 0;
        for (int pid : selected) if (byPid.containsKey(pid)) sel++;
        killBtn.setEnabled(sel > 0);
        killBtn.setText(sel > 0 ? "Завершить выбранные (" + sel + ")" : "Завершить процесс");
        boolean hasPath = false;
        for (int pid : selected) {
            WinProcs.Proc p = byPid.get(pid);
            if (p != null && !p.path.isEmpty()) { hasPath = true; break; }
        }
        folderBtn.setEnabled(hasPath && sel > 0);
        long totalMem = 0;
        for (WinProcs.Proc p : all) totalMem += p.memBytes;
        int susp = 0;
        for (WinProcs.Proc p : all) if ("suspicious".equals(p.level)) susp++;
        status.setText("Процессов: " + all.size() + " · памяти занято: " + Utils.bytes(totalMem)
                + (susp > 0 ? " · подозрительных: " + susp : ""));
    }

    private void killSelected() {
        if (busy) return;
        List<WinProcs.Proc> list = new ArrayList<>();
        for (int pid : new ArrayList<>(selected)) {
            WinProcs.Proc p = byPid.get(pid);
            if (p != null && !"critical".equals(p.level)) list.add(p);
        }
        killProcs(list);
    }

    private void killProcs(List<WinProcs.Proc> list0) {
        if (busy) return;
        final List<WinProcs.Proc> chosen = new ArrayList<>(list0);
        StringBuilder list = new StringBuilder();
        boolean hasSystem = false;
        for (WinProcs.Proc p : chosen) {
            if ("system".equals(p.level)) hasSystem = true;
            if (list.length() < 1200) list.append("• ").append(esc(p.name)).append(" <span style='color:#8FA3C0'>(PID ").append(p.pid).append(")</span><br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будут завершены процессы: <b>" + chosen.size() + "</b><br><br>" + list
                + (hasSystem ? "<br><b style='color:#F5C04A'>Внимание: среди выбранных есть системные процессы.</b> Их завершение может нарушить работу Windows (например, пропасть рабочий стол или звук).<br>" : "")
                + "<br>Несохранённые данные в этих программах могут быть потеряны.";
        if (!Theme.confirm(this, "Завершение процессов", msg, "Завершить", true)) return;

        setBusy(true);
        status.setText("Завершение процессов…");
        out.setText("Завершение выбранных процессов…\n");
        Theme.async(() -> {
            List<Integer> pids = new ArrayList<>();
            for (WinProcs.Proc p : chosen) pids.add(p.pid);
            String log = WinProcs.kill(pids);
            for (WinProcs.Proc p : chosen) {
                if (log.contains("[OK] PID " + p.pid)) AppData.history("Завершён процесс " + p.name + " (PID " + p.pid + ")");
            }
            List<WinProcs.Proc> fresh = WinProcs.list();
            preloadIcons(fresh);
            SwingUtilities.invokeLater(() -> {
                apply(fresh);
                out.setText(log);
                status.setText("Готово · процессов сейчас: " + all.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void openFolder() {
        WinProcs.Proc target = null;
        for (int pid : selected) {
            WinProcs.Proc p = byPid.get(pid);
            if (p != null && !p.path.isEmpty()) { target = p; break; }
        }
        if (target == null) {
            Theme.info(this, "Папка программы", "Отметьте флажком процесс, у которого известен путь к файлу, или нажмите по строке правой кнопкой мыши.");
            return;
        }
        openFolderFor(target);
    }

    private void openFolderFor(WinProcs.Proc target) {
        try {
            Path f = Path.of(target.path);
            if (Files.exists(f)) {
                new ProcessBuilder("explorer.exe", "/select," + f).start();
            } else {
                Path dir = f.getParent();
                if (dir != null && Files.isDirectory(dir)) Desktop.getDesktop().open(dir.toFile());
                else Theme.info(this, "Папка программы", "Файл не найден: " + target.path);
            }
        } catch (Exception e) {
            Theme.info(this, "Папка программы", "Не удалось открыть папку: " + e.getMessage());
        }
    }

    private void togglePid(int pid) {
        JCheckBox cb = checks.get(pid);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Полное описание процесса (что это, кто запустил, откуда). */
    private void showDetails(WinProcs.Proc p) {
        String msg = "<b style='font-size:14px'>" + esc(p.name) + "</b> <span style='color:#92A4BF'>(PID " + p.pid + ")</span><br><br>"
                + "<b>Что это:</b> " + esc(p.about) + "<br>"
                + "<b>Оценка:</b> " + esc(p.verdict) + "<br>"
                + "<b>Кто запустил:</b> " + esc(p.whoLaunched()) + "<br>"
                + "<b>Издатель:</b> " + esc(p.company.isEmpty() ? "не указан" : p.company) + "<br>"
                + "<b>Описание файла:</b> " + esc(p.description.isEmpty() ? "отсутствует" : p.description) + "<br>"
                + "<b>Память:</b> " + Utils.bytes(p.memBytes) + "<br>"
                + "<b>Путь к файлу:</b><br><span style='font-family:Consolas;font-size:11.5px'>"
                + esc(p.path.isEmpty() ? "недоступен (системный процесс)" : p.path) + "</span>"
                + (p.cmdline.isEmpty() ? "" : "<br><br><b>Командная строка:</b><br><span style='font-family:Consolas;font-size:11.5px'>" + esc(p.cmdline) + "</span>");
        Theme.info(this, "О процессе", msg);
    }

    /** Контекстное меню строки процесса (правая кнопка мыши). */
    private void showMenu(WinProcs.Proc p, java.awt.event.MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        if ("critical".equals(p.level)) {
            pm.add(Theme.item("Критический процесс — завершать нельзя", null, false));
        } else {
            boolean marked = selected.contains(p.pid);
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> togglePid(p.pid)));
            pm.add(Theme.item("Завершить процесс", () -> killProcs(java.util.List.of(p)), !busy));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Подробнее о процессе", () -> showDetails(p)));
        boolean hasPath = !p.path.isEmpty();
        boolean fileOk = isFile(p.path);
        pm.add(Theme.item("Открыть папку программы", () -> openFolderFor(p), hasPath));
        pm.add(Theme.item("Копировать путь к файлу", () -> Theme.copyText(p.path), hasPath));
        pm.add(Theme.item("Копировать имя процесса", () -> Theme.copyText(p.name)));
        pm.add(Theme.item("Копировать PID", () -> Theme.copyText(String.valueOf(p.pid))));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Проверить подпись и Защитником Windows", () -> scanOne(p), fileOk && !busy));
        pm.add(Theme.item("Проверить в VirusTotal", () -> vtOne(p), fileOk && !busy));
        pm.add(Theme.item("Проверить ClamAV", () -> clamOne(p), fileOk && !busy));
        pm.add(Theme.item("Открыть страницу VirusTotal", () -> openVtPage(p), fileOk));
        pm.add(Theme.item("Загрузить файл в VirusTotal…", () -> vtUpload(p), fileOk && !busy));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    // ------------------------------------------------------------ встроенная антивирусная проверка

    private static boolean isFile(String path) {
        try { return path != null && !path.isBlank() && Files.isRegularFile(Path.of(path)); }
        catch (Exception e) { return false; }
    }

    private String avStatusText() {
        return "🛡 " + Antivirus.stripText() + "  ·  VirusTotal: " + (VirusTotal.apiKey().isEmpty() ? "ключ не задан" : "ключ задан");
    }

    private void changeVtKey() {
        String cur = VirusTotal.apiKey();
        String msg = "Введите API-ключ VirusTotal. Бесплатный ключ выдаётся на странице <a href='" + VirusTotal.KEY_PAGE + "'>" + VirusTotal.KEY_PAGE + "</a> — войдите в аккаунт и скопируйте ключ из раздела API key.<br><br>"
                + "Ключ хранится только в папке данных программы: data\\settings.properties. Оставьте поле пустым, чтобы удалить ключ.";
        String key = Theme.prompt(this, "Ключ VirusTotal", msg, cur);
        if (key == null) return;
        VirusTotal.setApiKey(key.trim());
        avStatus.setText(avStatusText());
        out.append(key.trim().isEmpty() ? "Ключ VirusTotal удалён.\n" : "Ключ VirusTotal сохранён (data\\settings.properties).\n");
    }

    private List<WinProcs.Proc> selectedProcs() {
        List<WinProcs.Proc> res = new ArrayList<>();
        for (int pid : selected) {
            WinProcs.Proc p = byPid.get(pid);
            if (p != null) res.add(p);
        }
        return res;
    }

    private List<String> uniquePaths(List<WinProcs.Proc> list) {
        Set<String> set = new LinkedHashSet<>();
        for (WinProcs.Proc p : list) if (isFile(p.path)) set.add(p.path);
        return new ArrayList<>(set);
    }

    private void scanOne(WinProcs.Proc p) {
        if (busy) return;
        if (!isFile(p.path)) { Theme.info(this, "Проверка файла", "У процесса «" + p.name + "» путь к файлу недоступен."); return; }
        setBusy(true);
        status.setText("Проверка файла «" + p.name + "»…");
        out.append("Проверка: " + p.name + " — " + p.path + "\n");
        Theme.async(() -> {
            Antivirus.ScanResult res = Antivirus.localScan(p.path);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(p.path.toLowerCase(Locale.ROOT), res);
                out.append(res.fullText + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("Проверено: " + p.name + " — " + res.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void scanSelectedProcesses() {
        if (busy) return;
        List<WinProcs.Proc> list = selectedProcs();
        List<String> paths = uniquePaths(list);
        if (paths.isEmpty()) { Theme.info(this, "Проверка процессов", "Отметьте флажками процессы с известным путём к файлу и повторите."); return; }
        setBusy(true);
        status.setText("Проверка подписей: " + paths.size() + " файл(ов)…");
        out.append("\nПроверка цифровой подписи файлов (и подозрительных папок): " + paths.size() + "\n");
        Theme.async(() -> {
            List<Antivirus.SigInfo> sigs = Antivirus.signatureCheckAll(paths);
            StringBuilder log = new StringBuilder();
            for (int i = 0; i < paths.size(); i++) {
                String path = paths.get(i);
                Antivirus.ScanResult res = Antivirus.batchScan(path, i < sigs.size() ? sigs.get(i) : null);
                final Antivirus.ScanResult fr = res;
                SwingUtilities.invokeLater(() -> avByPath.put(path.toLowerCase(Locale.ROOT), fr));
                log.append(res.shortText).append(" — ").append(path).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void vtCheckSelected() {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        List<String> paths = uniquePaths(selectedProcs());
        if (paths.isEmpty()) { Theme.info(this, "Проверка в VirusTotal", "Отметьте флажками процессы с известным путём к файлу."); return; }
        vtCheckList(paths);
    }

    private void vtCheckList(List<String> paths) {
        setBusy(true);
        status.setText("Проверка в VirusTotal: " + paths.size() + "…");
        out.append("\nПроверка в VirusTotal (по SHA-256, файл не отправляется): " + paths.size() + "\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            for (String path : paths) {
                VirusTotal.VtResult r = VirusTotal.check(Path.of(path));
                SwingUtilities.invokeLater(() -> vtByPath.put(path.toLowerCase(Locale.ROOT), r));
                String plain = r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                log.append(path).append("\n  → ").append(r.verdict).append(": ").append(plain).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка VirusTotal завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void vtOne(WinProcs.Proc p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        if (!isFile(p.path)) { Theme.info(this, "Проверка в VirusTotal", "Путь к файлу недоступен."); return; }
        setBusy(true);
        status.setText("Проверка в VirusTotal: " + p.name + "…");
        out.append("\nПроверка в VirusTotal: " + p.path + "\n");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.check(Path.of(p.path));
            SwingUtilities.invokeLater(() -> {
                vtByPath.put(p.path.toLowerCase(Locale.ROOT), r);
                out.append(r.verdict + ": " + (r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ")) + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("VirusTotal: " + p.name + " — " + r.verdict);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void openVtPage(WinProcs.Proc p) {
        try {
            if (!isFile(p.path)) { Theme.info(this, "VirusTotal", "Путь к файлу недоступен."); return; }
            String url = VirusTotal.pageUrl(Path.of(p.path));
            if (url.isEmpty()) { Theme.info(this, "VirusTotal", "Не удалось прочитать файл."); return; }
            Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (Exception e) {
            Theme.info(this, "VirusTotal", "Не удалось открыть браузер: " + e.getMessage());
        }
    }

    private void vtUpload(WinProcs.Proc p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) { changeVtKey(); if (VirusTotal.apiKey().isEmpty()) return; }
        if (!isFile(p.path)) { Theme.info(this, "VirusTotal", "Путь к файлу недоступен."); return; }
        String msg = "Загрузить файл <b>" + esc(p.name) + "</b> в VirusTotal для анализа?<br><br>"
                + "Файл будет отправлен на серверы VirusTotal (третья сторона). Не отправляйте личные документы. Ограничение — 32 МБ. Продолжить?";
        if (!Theme.confirm(this, "Загрузка в VirusTotal", msg, "Загрузить", false)) return;
        setBusy(true);
        status.setText("Загрузка в VirusTotal: " + p.name + "…");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.upload(Path.of(p.path));
            SwingUtilities.invokeLater(() -> {
                out.append("\nЗагрузка в VirusTotal: " + r.verdict + "\n" + (r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ")) + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                if (r.link != null && !r.link.isEmpty()) {
                    out.append("Страница: " + r.link + "\n");
                    try { Desktop.getDesktop().browse(java.net.URI.create(r.link)); } catch (Exception ignored) {}
                }
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    // ------------------------------------------------------------ ClamAV (открытый антивирус, подключаемый компонент)

    private static Antivirus.ScanResult clamAsScan(ClamAv.Result r) {
        return new Antivirus.ScanResult(r.threat, !r.ok, r.shortText, r.text, r.color);
    }

    private void scanSelectedClam() {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        List<String> paths = uniquePaths(selectedProcs());
        if (paths.isEmpty()) { Theme.info(this, "Проверка ClamAV", "Отметьте флажками процессы с известным путём к файлу и повторите."); return; }
        setBusy(true);
        status.setText("Проверка ClamAV: " + paths.size() + " файл(ов)…");
        out.append("\nПроверка ClamAV: " + paths.size() + " файл(ов)\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            for (String path : paths) {
                final String fp = path;
                SwingUtilities.invokeLater(() -> status.setText("ClamAV: проверяем " + fp));
                ClamAv.Result r = ClamAv.scanFile(path);
                SwingUtilities.invokeLater(() -> avByPath.put(fp.toLowerCase(Locale.ROOT), clamAsScan(r)));
                log.append(r.shortText).append(" — ").append(path).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка ClamAV завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void clamOne(WinProcs.Proc p) {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        if (!isFile(p.path)) { Theme.info(this, "ClamAV", "Путь к файлу недоступен."); return; }
        setBusy(true);
        status.setText("ClamAV: " + p.name + "…");
        Theme.async(() -> {
            ClamAv.Result r = ClamAv.scanFile(p.path);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(p.path.toLowerCase(Locale.ROOT), clamAsScan(r));
                out.append("\n" + r.text + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("ClamAV: " + p.name + " — " + r.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }
}

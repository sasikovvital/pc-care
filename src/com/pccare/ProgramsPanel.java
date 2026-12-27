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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Экран «Программы»: установленные программы, удаление с поиском и очисткой следов. */
@SuppressWarnings("serial")
public final class ProgramsPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField filterField = new JTextField();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить список", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить программу…", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton batchBtn = new Theme.PillButton("Пакетное удаление…", new Color(0x7A2E2E), Color.WHITE);
    private final Theme.PillButton trackBtn = new Theme.PillButton("Установка с отслеживанием…", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton trackedBtn = new Theme.PillButton("Записи установок", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton snapshotBtn = new Theme.PillButton("Запомнить снимок ПК", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton compareSnapshotBtn = new Theme.PillButton("Сравнить со снимком", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton tracesBtn = new Theme.PillButton("Следы песочницы", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton sandboxBtn = new Theme.PillButton("Песочница с откатом…", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton autoWatchBtn = new Theme.PillButton("Автоперехват: вкл", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton isoBtn = new Theme.PillButton("Изолированная установка…", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton clamBtn = new Theme.PillButton("ClamAV…", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton avBtn = new Theme.PillButton("Проверить подпись", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton vtBtn = new Theme.PillButton("Проверить VirusTotal", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton vtKeyBtn = new Theme.PillButton("Ключ VirusTotal…", new Color(0x2A3A57), Theme.TEXT);
    private final JPanel avRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    private final JLabel avStatus = Theme.plain("", 12f, Theme.MUTED);
    private final Map<String, Antivirus.ScanResult> avByPath = new HashMap<>();
    private final Map<String, VirusTotal.VtResult> vtByPath = new HashMap<>();
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(10);
    private final List<WinSoftware.Program> all = new ArrayList<>();
    private final Map<String, String> iconSources = new HashMap<>();
    private boolean busy = false, loaded = false;

    public ProgramsPanel() {
        addL(Theme.screenHeader("🧰", "Программы",
                "Установленные программы Windows. Удаление — штатным деинсталлятором, затем поиск и очистка оставшихся следов: папок, ярлыков и ключей реестра."));
        gap(16);
        addL(Theme.tip("Отметьте одну программу и нажмите «Удалить программу…». Сначала запустится её штатный деинсталлятор (может открыться отдельное окно). После удаления программа найдёт остатки — папки в AppData, ярлыки в меню «Пуск» и на рабочем столе, ключи реестра — и покажет списком: вы сами решите, что чистить. Явные следы отмечены заранее, совпадения по названию — нет. Ключи реестра перед удалением экспортируются в data\\backups. Удаление программы необратимо."));
        gap(12);

        avRow.setOpaque(false);
        avStatus.setText(avStatusText());
        avRow.add(avStatus);
        addL(avRow);
        gap(4);
        addL(Theme.groupTitle("Проверка программ"));
        gap(4);
        addL(Theme.buttonGrid(4, avBtn, vtBtn, clamBtn, vtKeyBtn));
        gap(12);

        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по названию или издателю");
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
        removeBtn.addActionListener(e -> removeSelected());
        removeBtn.setEnabled(false);
        batchBtn.addActionListener(e -> showBatchDialog());
        trackBtn.addActionListener(e -> trackInstall());
        trackedBtn.addActionListener(e -> showTrackedDialog());
        snapshotBtn.addActionListener(e -> rememberPcSnapshot());
        compareSnapshotBtn.addActionListener(e -> comparePcSnapshot());
        tracesBtn.addActionListener(e -> SandboxTraces.showDialog(this, this::reload));
        sandboxBtn.addActionListener(e -> sandboxInstall());
        autoWatchBtn.addActionListener(e -> toggleAutoWatch());
        isoBtn.addActionListener(e -> showIsoSandboxDialog());
        clamBtn.addActionListener(e -> ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam));
        avBtn.addActionListener(e -> scanSelectedPrograms());
        vtBtn.addActionListener(e -> vtCheckSelectedPrograms());
        vtKeyBtn.addActionListener(e -> changeVtKey());
        InstallWatcher.setListener(this::onAutoTracked);
        avBtn.setToolTipText("Проверить цифровую подпись выбранных программ и Защитником Windows");
        vtBtn.setToolTipText("Проверить выбранные программы в VirusTotal (нужен API-ключ)");
        clamBtn.setToolTipText("Открыть ClamAV: настройка, обновление баз и проверка выбранных программ");
        trackBtn.setToolTipText("Установить программу в систему с записью изменений и отчётом");
        sandboxBtn.setToolTipText("Песочница PC Care: установка с записью изменений и откатом");
        isoBtn.setToolTipText("Windows Sandbox, портативный Sandboxie Plus или песочница PC Care");
        snapshotBtn.setToolTipText("Сохранить исходное состояние ПК в data\\snapshots\\pc-snapshot.txt");
        compareSnapshotBtn.setToolTipText("Сравнить текущее состояние ПК с сохранённым снимком");

        addL(Theme.groupTitle("Список и удаление"));
        gap(4);
        addL(Theme.buttonGrid(3, refreshBtn, removeBtn, batchBtn));
        gap(12);
        addL(Theme.groupTitle("Установка программ"));
        gap(4);
        addL(Theme.buttonGrid(3, trackBtn, sandboxBtn, isoBtn));
        gap(12);
        addL(Theme.groupTitle("Снимок ПК, автоперехват и следы"));
        gap(4);
        addL(Theme.buttonGrid(3, snapshotBtn, compareSnapshotBtn, autoWatchBtn, trackedBtn, tracesBtn));
        gap(10);
        JLabel watchNote = Theme.htmlLabel("В комплекте PC Care уже есть портативный Sandboxie Plus (запускается автоматически при необходимости; если PC Care от администратора — без UAC, иначе один запрос UAC) и открытый антивирус ClamAV с базами; Windows Sandbox включается в Windows Pro/Enterprise. Песочница PC Care (снимок и откат) доступна всегда.", 760, 12f, Theme.MUTED);
        watchNote.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(watchNote);
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 190));
        out.setText("Здесь появится ход удаления, очистки следов и антивирусных проверок.");

        javax.swing.Timer avTimer = new javax.swing.Timer(2500, e -> avStatus.setText(avStatusText()));
        avTimer.start();
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) reload();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Вложенный прогресс одной программы внутри общего числа программ. */
    private static ProgressSink subSink(ProgressDialog pd, int outerDone, int outerTotal, String prefix) {
        return new ProgressSink() {
            @Override public void step(int done, int total, String detail) {
                String txt = prefix + (detail == null ? "" : detail);
                if (done >= 0 && total > 0) pd.subStep(outerDone, outerTotal, done, total, txt);
                else pd.detail(txt);
            }
            @Override public void info(String detail) {
                pd.info(prefix + (detail == null ? "" : detail));
            }
            @Override public void detail(String detail) {
                pd.detail(prefix + (detail == null ? "" : detail));
            }
        };
    }

    private void setBusy(boolean b) {
        if (b && !busy) TraySupport.beginBusy("операция в разделе «Программы»");
        else if (!b && busy) TraySupport.endBusy();
        busy = b;
        refreshBtn.setEnabled(!b);
        refreshBtn.setText(b ? "Подождите…" : "Обновить список");
        batchBtn.setEnabled(!b);
        trackBtn.setEnabled(!b);
        sandboxBtn.setEnabled(!b);
        trackedBtn.setEnabled(!b);
        snapshotBtn.setEnabled(!b);
        compareSnapshotBtn.setEnabled(!b);
        tracesBtn.setEnabled(!b);
        autoWatchBtn.setEnabled(!b);
        isoBtn.setEnabled(!b);
        clamBtn.setEnabled(!b);
        avBtn.setEnabled(!b);
        vtBtn.setEnabled(!b);
        if (b) removeBtn.setEnabled(false);
        else updateButtons();
    }

    private void reload() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение списка установленных программ…");
        Theme.async(() -> {
            List<WinSoftware.Program> list = WinSoftware.listPrograms();
            preloadIcons(list);
            SwingUtilities.invokeLater(() -> {
                applyPrograms(list);
                setBusy(false);
                loaded = true;
            });
        }, () -> setBusy(false));
    }

    private void preloadIcons(List<WinSoftware.Program> list) {
        Map<String, String> src = new HashMap<>();
        List<String> paths = new ArrayList<>();
        for (WinSoftware.Program p : list) {
            String s = WinSoftware.iconSource(p);
            if (s != null) {
                src.put(p.regPath, s);
                paths.add(s);
            }
        }
        AppIcons.preloadExe(paths);
        synchronized (iconSources) {
            iconSources.clear();
            iconSources.putAll(src);
        }
    }

    private void applyPrograms(List<WinSoftware.Program> list) {
        all.clear();
        all.addAll(list);
        Set<String> keys = new HashSet<>();
        for (WinSoftware.Program p : all) keys.add(p.regPath);
        selected.retainAll(keys);
        renderList();
    }

    private WinSoftware.Program findSelected() {
        for (WinSoftware.Program p : all) if (selected.contains(p.regPath)) return p;
        return null;
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (WinSoftware.Program p : all) {
            if (!q.isEmpty() && !p.name.toLowerCase(Locale.ROOT).contains(q) && !p.publisher.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            String key = p.regPath;
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JCheckBox cb = Theme.check("", selected.contains(key));
            checks.put(key, cb);
            cb.addItemListener(e -> {
                if (cb.isSelected()) {
                    for (Map.Entry<String, JCheckBox> en : checks.entrySet()) {
                        if (!en.getKey().equals(key) && en.getValue().isSelected()) en.getValue().setSelected(false);
                    }
                    selected.clear();
                    selected.add(key);
                } else {
                    selected.remove(key);
                }
                updateButtons();
            });
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            left.add(cb);
            String iconSrc;
            synchronized (iconSources) { iconSrc = iconSources.get(key); }
            left.add(new JLabel(AppIcons.get(iconSrc == null ? "" : iconSrc, 26, p.name)));
            row.add(left, BorderLayout.WEST);

            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>").append(esc(p.name)).append("</b><br>");
            List<String> meta = new ArrayList<>();
            if (!p.publisher.isEmpty()) meta.add(esc(p.publisher));
            if (!p.version.isEmpty()) meta.add("v" + esc(p.version));
            if (p.sizeKb > 0) meta.add(Utils.bytes(p.sizeKb * 1024));
            if (!meta.isEmpty()) sub.append("<span style='color:#92A4BF'>").append(String.join(" · ", meta)).append("</span>");
            String purpose = WinSoftware.purposeOf(p);
            if (purpose.length() > 170) purpose = purpose.substring(0, 169) + "…";
            sub.append("<br><span style='color:#9FB3CE'>Для чего: ").append(esc(purpose)).append("</span>");
            String exeKey = iconSrc == null ? "" : iconSrc.toLowerCase(Locale.ROOT);
            if (!exeKey.isEmpty()) {
                Antivirus.ScanResult avr = avByPath.get(exeKey);
                if (avr != null) sub.append("<br><span style='color:").append(avr.color).append("'>🛡 ").append(esc(avr.shortText)).append("</span>");
                VirusTotal.VtResult vtr = vtByPath.get(exeKey);
                if (vtr != null) sub.append("  <span style='color:").append(vtr.color).append("'>VT: ").append(esc(vtr.verdict)).append("</span>");
            }
            if (!p.installLocation.isEmpty()) {
                sub.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>").append(esc(p.installLocation)).append("</span>");
            }
            row.add(Theme.htmlLabel(sub.toString(), 620, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showMenu(p, me));
            Theme.addRow(listCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(all.isEmpty() ? "Установленные программы не найдены." : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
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
        WinSoftware.Program sel = findSelected();
        removeBtn.setEnabled(sel != null);
        removeBtn.setText(sel != null ? "Удалить программу…" : "Удалить программу…");
        status.setText("Установлено программ: " + all.size() + (sel != null ? " · выбрано: «" + (sel.name.length() > 34 ? sel.name.substring(0, 33) + "…" : sel.name) + "»" : " · выбрано: 0"));
        int tracked = InstallTracker.list().size();
        trackedBtn.setText(tracked > 0 ? "Записи установок (" + tracked + ")" : "Записи установок");
        boolean hasSnap = InstallTracker.hasSnapshot();
        snapshotBtn.setText(hasSnap ? "Обновить снимок ПК" : "Запомнить снимок ПК");
        snapshotBtn.setToolTipText("Сохранить исходное состояние ПК в data\\snapshots\\pc-snapshot.txt");
        compareSnapshotBtn.setText("Сравнить со снимком");
        compareSnapshotBtn.setToolTipText(hasSnap ? InstallTracker.snapshotInfo() : "Сначала нажмите «Запомнить снимок ПК»");
        int traceCount = SandboxTraces.traceCount();
        tracesBtn.setText(traceCount > 0 ? "Следы песочницы (" + traceCount + ")" : "Следы песочницы");
        tracesBtn.setToolTipText(traceCount > 0 ? SandboxTraces.summary() : "Следов из песочницы пока нет");
        autoWatchBtn.setText("Автоперехват: " + (InstallWatcher.autoEnabled() ? "вкл" : "выкл"));
        clamBtn.setText(ClamAv.available() ? "Проверить ClamAV" : "ClamAV…");
    }

    private void selectProgram(WinSoftware.Program p) {
        JCheckBox cb = checks.get(p.regPath);
        if (cb != null) cb.setSelected(true);
        else {
            selected.clear();
            selected.add(p.regPath);
            updateButtons();
        }
    }

    private void openProgramFolder(WinSoftware.Program p) {
        if (p.installLocation == null || p.installLocation.isBlank()) {
            Theme.info(this, "Папка программы", "Папка установки для этой программы не указана.");
            return;
        }
        try {
            Path dir = Path.of(p.installLocation.trim());
            if (Files.isDirectory(dir)) Desktop.getDesktop().open(dir.toFile());
            else Theme.info(this, "Папка программы", "Папка не найдена: " + p.installLocation);
        } catch (Exception e) {
            Theme.info(this, "Папка программы", "Не удалось открыть папку: " + e.getMessage());
        }
    }

    /** Подробное описание программы: что это, для чего, откуда и как удалить. */
    private void showDetails(WinSoftware.Program p) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(p.name)).append("</b><br><br>");
        b.append("<b>Для чего:</b> ").append(esc(WinSoftware.purposeOf(p))).append("<br>");
        b.append("<b>Издатель:</b> ").append(esc(p.publisher.isEmpty() ? "не указан" : p.publisher)).append("<br>");
        b.append("<b>Версия:</b> ").append(esc(p.version.isEmpty() ? "не указана" : p.version)).append("<br>");
        if (p.sizeKb > 0) b.append("<b>Размер:</b> ").append(Utils.bytes(p.sizeKb * 1024)).append("<br>");
        if (!p.installDate.isEmpty()) b.append("<b>Дата установки:</b> ").append(esc(p.installDate)).append("<br>");
        b.append("<b>Папка установки:</b><br><span style='font-family:Consolas;font-size:11.5px'>")
                .append(esc(p.installLocation.isEmpty() ? "не указана" : p.installLocation)).append("</span><br>");
        if (!p.fileDescription.isEmpty()) b.append("<b>Описание файла:</b> ").append(esc(p.fileDescription)).append("<br>");
        if (!p.comments.isEmpty()) b.append("<b>Комментарий разработчика:</b> ").append(esc(p.comments)).append("<br>");
        if (!p.urlInfo.isEmpty()) b.append("<b>Сайт:</b> ").append(esc(p.urlInfo)).append("<br>");
        b.append("<b>Запись в реестре:</b><br><span style='font-family:Consolas;font-size:11px'>").append(esc(p.regPath)).append("</span><br>");
        if (p.uninstallString != null && !p.uninstallString.isBlank()) {
            b.append("<b>Команда удаления:</b><br><span style='font-family:Consolas;font-size:11px'>").append(esc(p.uninstallString)).append("</span>");
        }
        Theme.info(this, "О программе", b.toString());
    }

    /** Контекстное меню строки программы (правая кнопка мыши). */
    private void showMenu(WinSoftware.Program p, java.awt.event.MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Удалить программу…", () -> { selectProgram(p); removeSelected(); }, !busy));
        boolean hasLoc = p.installLocation != null && !p.installLocation.isBlank();
        pm.add(Theme.item("Открыть папку установки", () -> openProgramFolder(p), hasLoc));
        pm.add(Theme.item("Подробнее о программе", () -> showDetails(p)));
        boolean fileOk = programExe(p) != null;
        pm.add(Theme.item("Проверить подпись и Защитником Windows", () -> scanProgramOne(p), fileOk && !busy));
        pm.add(Theme.item("Проверить в VirusTotal", () -> vtOneProgram(p), fileOk && !busy));
        pm.add(Theme.item("Проверить ClamAV", () -> clamOneProgram(p), fileOk && !busy));
        pm.add(Theme.item("Открыть страницу VirusTotal", () -> openVtPage(p), fileOk));
        pm.add(Theme.item("Загрузить файл в VirusTotal…", () -> vtUpload(p), fileOk && !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(p.name)));
        pm.add(Theme.item("Копировать папку установки", () -> Theme.copyText(p.installLocation), hasLoc));
        pm.add(Theme.item("Копировать издателя", () -> Theme.copyText(p.publisher), !p.publisher.isEmpty()));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    // ------------------------------------------------------------ встроенная антивирусная проверка

    private static boolean fileExists(String path) {
        try { return path != null && !path.isBlank() && Files.isRegularFile(Path.of(path)); }
        catch (Exception e) { return false; }
    }

    /** Исполняемый файл программы для антивирусной проверки (из кэша иконок). */
    private String programExe(WinSoftware.Program p) {
        String src;
        synchronized (iconSources) { src = iconSources.get(p.regPath); }
        if (src != null && src.toLowerCase(Locale.ROOT).endsWith(".exe") && fileExists(src)) return src;
        String byIcon = WinSoftware.iconSource(p);
        if (byIcon != null && byIcon.toLowerCase(Locale.ROOT).endsWith(".exe") && fileExists(byIcon)) return byIcon;
        return null;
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

    private List<WinSoftware.Program> chosenPrograms() {
        List<WinSoftware.Program> res = new ArrayList<>();
        for (WinSoftware.Program p : all) if (selected.contains(p.regPath)) res.add(p);
        return res;
    }

    private void scanProgramOne(WinSoftware.Program p) {
        if (busy) return;
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "Проверка программы", "Не удалось определить файл программы для проверки (нет доступного .exe)."); return; }
        setBusy(true);
        status.setText("Проверка «" + p.name + "»…");
        out.append("Проверка: " + p.name + " — " + exe + "\n");
        Theme.async(() -> {
            Antivirus.ScanResult res = Antivirus.localScan(exe);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(exe.toLowerCase(Locale.ROOT), res);
                out.append(res.fullText + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("Проверено: " + p.name + " — " + res.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void scanSelectedPrograms() {
        if (busy) return;
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка программ", "Отметьте флажками программы (можно несколько) и повторите."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка программ", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
        setBusy(true);
        status.setText("Проверка подписей: " + paths.size() + " файл(ов)…");
        out.append("\nПроверка цифровой подписи файлов программ: " + paths.size() + "\n");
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

    private void vtCheckSelectedPrograms() {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка в VirusTotal", "Отметьте флажками программы (можно несколько)."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка в VirusTotal", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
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

    private void vtOneProgram(WinSoftware.Program p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "Проверка в VirusTotal", "Не удалось определить файл программы."); return; }
        setBusy(true);
        status.setText("Проверка в VirusTotal: " + p.name + "…");
        out.append("\nПроверка в VirusTotal: " + exe + "\n");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.check(Path.of(exe));
            SwingUtilities.invokeLater(() -> {
                vtByPath.put(exe.toLowerCase(Locale.ROOT), r);
                out.append(r.verdict + ": " + (r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ")) + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("VirusTotal: " + p.name + " — " + r.verdict);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void openVtPage(WinSoftware.Program p) {
        try {
            String exe = programExe(p);
            if (exe == null) { Theme.info(this, "VirusTotal", "Не удалось определить файл программы."); return; }
            String url = VirusTotal.pageUrl(Path.of(exe));
            if (url.isEmpty()) { Theme.info(this, "VirusTotal", "Не удалось прочитать файл."); return; }
            Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (Exception e) {
            Theme.info(this, "VirusTotal", "Не удалось открыть браузер: " + e.getMessage());
        }
    }

    private void vtUpload(WinSoftware.Program p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) { changeVtKey(); if (VirusTotal.apiKey().isEmpty()) return; }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "VirusTotal", "Не удалось определить файл программы."); return; }
        String msg = "Загрузить файл <b>" + esc(p.name) + "</b> в VirusTotal для анализа?<br><br>"
                + "Файл будет отправлен на серверы VirusTotal (третья сторона). Не отправляйте личные документы. Ограничение — 32 МБ. Продолжить?";
        if (!Theme.confirm(this, "Загрузка в VirusTotal", msg, "Загрузить", false)) return;
        setBusy(true);
        status.setText("Загрузка в VirusTotal: " + p.name + "…");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.upload(Path.of(exe));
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

    private void removeSelected() {
        if (busy) return;
        final WinSoftware.Program prog = findSelected();
        if (prog == null) return;
        final List<String> cmd = WinSoftware.uninstallCommand(prog);
        String extra = cmd == null
                ? "<br><br>У программы не найден деинсталлятор — можно только найти и удалить её папки, ярлыки и ключи реестра."
                : "<br><br>Будет запущен штатный деинсталлятор программы (может открыться его окно). После удаления программа поищет остатки — папки, ярлыки, ключи реестра — и покажет их списком; вы решите, что чистить.";
        String msg = "Удалить программу <b>«" + esc(prog.name) + "»</b>?" + extra
                + "<br><br>Сохраните данные программы, если они вам нужны: удаление необратимо.";
        if (!Theme.confirm(this, "Удаление программы", msg, cmd == null ? "Искать следы" : "Удалить", true)) return;

        final ProgressDialog pd = ProgressDialog.open(this, "Удаление программы", "Удаление программы «" + prog.name + "»");
        setBusy(true);
        status.setText(cmd == null ? "Поиск следов программы…" : "Удаление программы «" + prog.name + "»…");
        out.setText(cmd == null ? "Деинсталлятор не найден — ищем следы программы «" + prog.name + "»…\n"
                : "Запущен деинсталлятор программы «" + prog.name + "».\nЕсли откроется окно деинсталлятора — завершите удаление в нём.\nОжидание завершения…\n");
        final String progName = prog.name;
        Theme.async(() -> {
            try {
                StringBuilder log = new StringBuilder();
                boolean removed = true;
                if (cmd != null) {
                    String cmdLine = String.join(" ", cmd);
                    pd.indeterminate("Запуск деинсталлятора…", "Если откроется окно деинсталлятора — завершите удаление в нём.");
                    pd.info("Запуск деинсталлятора: " + cmdLine);
                    Utils.run(cmd, 1800, Utils.OEM);
                    pd.indeterminate("Ожидание завершения удаления…", "Деинсталлятор отработал — проверяю запись программы в реестре…");
                    boolean gone = false;
                    long deadline = System.currentTimeMillis() + 240_000L;
                    long started = System.currentTimeMillis();
                    int lastSec = -1;
                    while (System.currentTimeMillis() < deadline) {
                        if (!WinSoftware.regKeyExists(prog.regPath)) { gone = true; break; }
                        int sec = (int) ((System.currentTimeMillis() - started) / 1000);
                        if (sec != lastSec) { lastSec = sec; pd.detail("Ожидание завершения удаления… " + sec + " с"); }
                        try { Thread.sleep(2500); } catch (InterruptedException e) { break; }
                    }
                    removed = gone;
                    log.append(gone ? "Деинсталлятор завершил удаление.\n"
                            : "Удаление не подтверждено: запись о программе осталась в реестре (деинсталлятор мог быть отменён или ещё работает).\n");
                    if (gone) {
                        AppData.history("Удалена программа: " + progName);
                        pd.info("[OK] Деинсталлятор завершил удаление.");
                        try {
                            Path s = Utils.newBackupSession("программа " + progName);
                            java.nio.file.Files.writeString(s.resolve("removed-program.txt"), progName + "\n" + prog.regPath + "\n", java.nio.charset.StandardCharsets.UTF_8);
                        } catch (Exception ignored) {}
                    } else {
                        pd.info("Удаление не подтверждено: запись программы ещё в реестре.");
                    }
                } else {
                    pd.indeterminate("Поиск следов программы…", "Деинсталлятор не найден — ищу папки, ярлыки и ключи реестра.");
                    pd.info("Деинсталлятор не найден — ищу следы программы.");
                }
                if (!removed) {
                    final String lg = log.toString();
                    List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                    preloadIcons(fresh);
                    SwingUtilities.invokeLater(() -> {
                        pd.finish();
                        out.setText(lg + "Очистка следов не выполнялась.");
                        status.setText("Программа не удалена (или удаление не завершено)");
                        applyPrograms(fresh);
                        setBusy(false);
                    });
                    return;
                }
                pd.indeterminate("Поиск следов программы…", "Поиск оставшихся папок, ярлыков и ключей реестра…");
                pd.info("Поиск оставшихся папок, ярлыков и ключей реестра…");
                final List<WinSoftware.Trace> traces = WinSoftware.findTraces(prog);
                final String lg = log.toString();
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    setBusy(false);
                    out.setText(lg + (traces.isEmpty() ? "Следов программы не найдено — чисто."
                            : "Найдено возможных следов: " + traces.size() + ". Отметьте нужное в открывшемся окне."));
                    status.setText("Удаление завершено · найдено следов: " + traces.size());
                    showTracesDialog(prog, traces);
                    reload();
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    private void showTracesDialog(WinSoftware.Program prog, List<WinSoftware.Trace> traces) {
        if (traces.isEmpty()) {
            Theme.info(this, "Следы программы", "Следов программы «" + esc(prog.name) + "» не найдено — чисто.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Следы программы «" + prog.name + "»", true)
                : new JDialog((Frame) null, "Следы программы «" + prog.name + "»", true);
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        JLabel head = Theme.htmlLabel("<b>Программа удалена.</b> Ниже — что от неё осталось. Отметьте то, что нужно удалить. "
                + "Папки и файлы удаляются безвозвратно; ключи реестра перед удалением экспортируются в data\\backups.", 700, 13f, Theme.TEXT);
        root.add(head, BorderLayout.NORTH);

        Theme.RoundedPanel card = Theme.listCard();
        Map<WinSoftware.Trace, JCheckBox> cbs = new LinkedHashMap<>();
        final Theme.PillButton go = new Theme.PillButton("Удалить отмеченное", Theme.DANGER_DARK, Color.WHITE);
        final Theme.PillButton cancel = new Theme.PillButton("Не чистить", new Color(0x2A3A57), Theme.TEXT);
        for (WinSoftware.Trace t : traces) {
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JCheckBox cb = Theme.check("", t.strong);
            cbs.put(t, cb);
            cb.addItemListener(e -> {
                int n = 0;
                for (JCheckBox c : cbs.values()) if (c.isSelected()) n++;
                go.setEnabled(n > 0);
                go.setText(n > 0 ? "Удалить отмеченное (" + n + ")" : "Удалить отмеченное");
            });
            row.add(cb, BorderLayout.WEST);
            String kind = t.kind.equals("folder") ? "Папка" : t.kind.equals("file") ? "Файл" : "Реестр";
            String sub = "<b style='color:#E8EEF8'>" + kind + "</b> <span style='color:" + (t.strong ? "#34D399" : "#F5C04A") + "'>"
                    + (t.strong ? "· явный след" : "· проверьте") + "</span><br>"
                    + "<span style='font-family:Consolas;font-size:11.5px;color:#CBD5E1'>" + esc(t.path) + "</span><br>"
                    + "<span style='color:#92A4BF'>" + esc(t.note) + "</span>";
            row.add(Theme.htmlLabel(sub, 640, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.addRow(card, row);
        }
        int init = 0;
        for (WinSoftware.Trace t : traces) if (t.strong) init++;
        go.setEnabled(init > 0);
        go.setText(init > 0 ? "Удалить отмеченное (" + init + ")" : "Удалить отмеченное");

        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(760, Math.min(440, Math.max(170, traces.size() * 74 + 24))));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        cancel.addActionListener(e -> dlg.dispose());
        go.addActionListener(e -> {
            List<WinSoftware.Trace> chosen = new ArrayList<>();
            for (Map.Entry<WinSoftware.Trace, JCheckBox> en : cbs.entrySet()) {
                if (en.getValue().isSelected()) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            dlg.dispose();
            cleanTraces(prog, chosen);
        });
        btns.add(cancel);
        btns.add(go);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private void cleanTraces(WinSoftware.Program prog, List<WinSoftware.Trace> chosen) {
        if (busy) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Очистка следов", "Удаление следов программы «" + prog.name + "»");
        setBusy(true);
        status.setText("Очистка следов…");
        out.append("\nОчистка следов программы «" + prog.name + "»…\n");
        Theme.async(() -> {
            try {
                pd.stage("Удаление выбранных следов: " + chosen.size() + "…");
                pd.info("Начинаю удаление следов: " + chosen.size() + " объектов.");
                Path session = Utils.newBackupSession("следы " + prog.name);
                String log = WinSoftware.cleanTraces(chosen, session, pd);
                List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                preloadIcons(fresh);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append(log);
                    out.append("\nКлючи реестра сохранены в: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    applyPrograms(fresh);
                    status.setText("Очистка следов завершена · установлено программ: " + all.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Очистка следов: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка очистки следов: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    /** Диалог пакетного удаления: отметить программы и удалить все без участия. */
    private void showBatchDialog() {
        if (busy) return;
        if (all.isEmpty()) {
            Theme.info(this, "Пакетное удаление", "Список программ ещё не загружен.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Пакетное удаление программ", true)
                : new JDialog((Frame) null, "Пакетное удаление программ", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        JLabel head = Theme.htmlLabel("<b>Пакетное удаление без вашего участия.</b> Отметьте программы — PC Care запустит их штатные деинсталляторы в тихом режиме, дождётся завершения и сама удалит явные следы: папки установки и данных, ярлыки, ключи реестра (ключи перед удалением экспортируются в data\\backups). Если программа не поддерживает тихое удаление, может открыться её окно. Совпадения по названию не трогаются.", 720, 13f, Theme.TEXT);
        root.add(head, BorderLayout.NORTH);

        Theme.RoundedPanel card = Theme.listCard();
        Map<WinSoftware.Program, JCheckBox> cbs = new LinkedHashMap<>();
        for (WinSoftware.Program p : all) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(6, 0, 6, 0));
            String label = p.name + (p.publisher.isEmpty() ? "" : "  —  " + (p.publisher.length() > 40 ? p.publisher.substring(0, 39) + "…" : p.publisher));
            JCheckBox cb = Theme.check(label, selected.contains(p.regPath));
            cbs.put(p, cb);
            row.add(cb, BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.addRow(card, row);
        }
        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(760, 420));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton cancel = new Theme.PillButton("Отмена", new Color(0x2A3A57), Theme.TEXT);
        Theme.PillButton go = new Theme.PillButton("Удалить выбранные без участия", Theme.DANGER_DARK, Color.WHITE);
        Runnable upd = () -> {
            int n = 0;
            for (JCheckBox c : cbs.values()) if (c.isSelected()) n++;
            go.setEnabled(n > 0);
            go.setText(n > 0 ? "Удалить выбранные без участия (" + n + ")" : "Удалить выбранные без участия");
        };
        for (JCheckBox c : cbs.values()) c.addItemListener(e -> upd.run());
        upd.run();
        cancel.addActionListener(e -> dlg.dispose());
        go.addActionListener(e -> {
            List<WinSoftware.Program> chosen = new ArrayList<>();
            for (Map.Entry<WinSoftware.Program, JCheckBox> en : cbs.entrySet()) {
                if (en.getValue().isSelected()) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            dlg.dispose();
            runBatch(chosen);
        });
        btns.add(cancel);
        btns.add(go);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    /** Пакетное удаление выбранных программ без участия пользователя. */
    private void runBatch(List<WinSoftware.Program> list0) {
        if (busy || list0.isEmpty()) return;
        final List<WinSoftware.Program> chosen = new ArrayList<>(list0);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < chosen.size() && i < 30; i++) {
            list.append("• ").append(esc(chosen.get(i).name)).append("<br>");
        }
        if (chosen.size() > 30) list.append("… и ещё ").append(chosen.size() - 30).append("<br>");
        String msg = "Будут удалены без вашего участия программы: <b>" + chosen.size() + "</b><br><br>" + list
                + "<br>Запустятся штатные деинсталляторы в тихом режиме; затем PC Care автоматически удалит явные следы — папки, ярлыки и ключи реестра (ключи сохраняются в data\\backups). "
                + "Если деинсталлятор не поддерживает тихий режим, может открыться его окно — завершите удаление в нём. Действие необратимо.";
        if (!Theme.confirm(this, "Пакетное удаление", msg, "Удалить все", true)) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Пакетное удаление", "Пакетное удаление: " + chosen.size() + " программ");
        setBusy(true);
        status.setText("Пакетное удаление: 0 из " + chosen.size() + "…");
        out.setText("Пакетное удаление без участия: " + chosen.size() + " программ\n\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("пакетное удаление");
                int done = 0, failed = 0;
                final int n = chosen.size();
                for (int i = 0; i < n; i++) {
                    WinSoftware.Program p = chosen.get(i);
                    final int idx = i;
                    SwingUtilities.invokeLater(() -> {
                        pd.stage("Удаление " + (idx + 1) + " из " + n + ": " + p.name);
                        status.setText("Пакетное удаление: " + (idx + 1) + " из " + n + " — " + p.name + "…");
                    });
                    pd.subStep(i, n, 0, 1, "Подготовка: " + p.name);
                    ProgressSink inner = subSink(pd, i, n, p.name + ": ");
                    String rep = WinSoftware.uninstallSilently(p, session, inner);
                    boolean ok = rep.contains("[OK] Деинсталлятор завершил удаление") || rep.contains("[НЕТ ДЕИНСТАЛЛЯТОРА]");
                    if (ok) done++; else failed++;
                    final String report = rep;
                    SwingUtilities.invokeLater(() -> {
                        out.append(report);
                        out.setCaretPosition(out.getDocument().getLength());
                    });
                    pd.subStep(i + 1, n, 0, 1, "Готово: " + p.name + (ok ? " — удалена" : " — не подтверждена"));
                    AppData.history("Пакетное удаление: " + p.name + (ok ? " — удалена" : " — не подтверждена"));
                }
                List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                preloadIcons(fresh);
                final int fDone = done, fFailed = failed;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    applyPrograms(fresh);
                    out.append("\nГотово: удалено " + fDone + " из " + chosen.size()
                            + (fFailed > 0 ? ", не подтверждено: " + fFailed : "")
                            + "\nРезервная копия ключей: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Пакетное удаление завершено · осталось программ: " + all.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Пакетное удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка пакетного удаления: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    // ------------------------------------------------------------ установка с отслеживанием

    private static void section(StringBuilder b, String title, List<String> items) {
        if (items.isEmpty()) return;
        b.append("\n").append(title).append(" (").append(items.size()).append("):\n");
        for (int i = 0; i < items.size() && i < 12; i++) b.append("  • ").append(items.get(i)).append("\n");
        if (items.size() > 12) b.append("  … и ещё ").append(items.size() - 12).append("\n");
    }

    private static String recordText(InstallTracker.Record r) {
        StringBuilder b = new StringBuilder();
        section(b, "Папки", r.dirs);
        section(b, "Файлы", r.files);
        section(b, "Ярлыки", r.shortcuts);
        section(b, "Ключи реестра", r.regKeys);
        section(b, "Записи «Программы и компоненты»", r.uninstallKeys);
        section(b, "Автозагрузка", r.runValues);
        section(b, "Службы", r.services);
        section(b, "Задачи планировщика", r.tasks);
        return b.toString();
    }

    // ------------------------------------------------------------ снимок ПК «было → стало»

    /** Запомнить текущее состояние ПК как исходный снимок для сравнения. */
    private void rememberPcSnapshot() {
        if (busy) return;
        if (InstallTracker.hasSnapshot()) {
            String msg = "Снимок ПК уже сохранён (" + esc(InstallTracker.snapshotInfo()) + ").<br><br>"
                    + "Заменить его текущим состоянием? Всё, что уже установлено сейчас, станет частью нового снимка и при следующем сравнении изменением считаться не будет.";
            if (!Theme.confirm(this, "Запомнить ПК (снимок)", msg, "Заменить снимок", false)) return;
        }
        setBusy(true);
        status.setText("Снимок ПК: запоминаю состояние системы…");
        out.setText("Снимок ПК: сохраняю папки, файлы, ярлыки, программы, ключи реестра, автозагрузку, службы и задачи…\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            String err = null, info = "";
            try {
                InstallTracker.Snapshot s = InstallTracker.capture();
                InstallTracker.saveSnapshot(s);
                info = InstallTracker.snapshotInfo();
                AppData.history("Сделан снимок ПК: " + info);
            } catch (Throwable ex) {
                err = String.valueOf(ex.getMessage());
            }
            final String fe = err, fi = info;
            SwingUtilities.invokeLater(() -> {
                if (fe != null) {
                    out.append("Не удалось сохранить снимок ПК: " + fe + "\n");
                    setBusy(false);
                    status.setText("Снимок ПК не сохранён");
                    Theme.info(this, "Снимок ПК", "Не удалось сохранить снимок: " + esc(fe));
                } else {
                    out.append("Снимок ПК сохранён в data\\snapshots\\pc-snapshot.txt.\n" + fi + "\n"
                            + "Теперь установите программу, затем нажмите «Сравнить со снимком ПК».\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText("Снимок ПК сохранён · " + fi);
                    Theme.info(this, "Снимок ПК", "<b>Снимок ПК сохранён.</b><br><br>" + esc(fi)
                            + "<br><br>Файл: <span style='font-family:Consolas'>data\\snapshots\\pc-snapshot.txt</span>"
                            + "<br>Теперь установите программу и нажмите «Сравнить со снимком ПК».");
                }
            });
        }, null);
    }

    /** Сравнить текущее состояние ПК с запомненным снимком и предложить удалить появившееся. */
    private void comparePcSnapshot() {
        if (busy) return;
        if (!InstallTracker.hasSnapshot()) {
            boolean create = Theme.confirm(this, "Снимок ПК",
                    "Снимок ПК ещё не сделан.<br><br>Запомнить текущее состояние ПК сейчас? После этого установите программу и нажмите «Сравнить со снимком ПК» — PC Care покажет, что появилось, и поможет всё удалить.",
                    "Запомнить ПК", false);
            if (create) rememberPcSnapshot();
            return;
        }
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Сравнение с запомненным снимком ПК…");
        out.setText("Сравнение снимка ПК: читаю сохранённый снимок и текущее состояние системы…\n");
        Theme.async(() -> {
            String err = null, info = "";
            InstallTracker.Record rec = null;
            try {
                InstallTracker.Snapshot before = InstallTracker.loadSnapshot();
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, "", "Изменения после снимка ПК");
                info = "снимок от " + (before.created == null || before.created.isBlank() ? "—" : before.created);
            } catch (Throwable ex) {
                err = String.valueOf(ex.getMessage());
            }
            final InstallTracker.Record fr = rec;
            final String fe = err, fi = info;
            SwingUtilities.invokeLater(() -> {
                if (fe != null) {
                    InstallWatcher.setManualTracking(false);
                    out.append("Не удалось сравнить со снимком: " + fe + "\n");
                    setBusy(false);
                    status.setText("Сравнение со снимком не выполнено");
                    Theme.info(this, "Сравнение со снимком ПК", "Не удалось сравнить: " + esc(fe));
                    return;
                }
                if (fr == null || InstallTracker.isEmpty(fr)) {
                    InstallWatcher.setManualTracking(false);
                    out.append("После снимка ПК изменений не найдено.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText("Сравнение со снимком ПК: изменений нет");
                    Theme.info(this, "Сравнение со снимком ПК", "<b>Изменений после снимка ПК не найдено.</b><br><br>" + esc(fi));
                    return;
                }
                out.append("После снимка ПК появилось: " + fr.summary() + "\n");
                out.append(recordText(fr));
                out.setCaretPosition(out.getDocument().getLength());
                boolean remove = askSnapshotDiff(fr, fi);
                if (!remove) {
                    InstallWatcher.setManualTracking(false);
                    setBusy(false);
                    status.setText("Сравнение со снимком ПК: изменения не удалялись");
                    return;
                }
                removeAfterSnapshot(fr);
            });
        }, null);
    }

    /** Окно сравнения: показывает всё, что появилось после снимка, и спрашивает, удалять ли это. */
    private boolean askSnapshotDiff(InstallTracker.Record r, String snapshotLabel) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Сравнение со снимком ПК", true)
                : new JDialog((Frame) null, "Сравнение со снимком ПК", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        String header = "<b>Сравнение с запомненным снимком ПК</b><br>"
                + esc(snapshotLabel) + "<br>"
                + "После снимка появилось: " + esc(r.summary()) + "<br>"
                + "Кнопка «Удалить всё, что появилось» запустит штатные деинсталляторы новых программ и удалит записанные папки, файлы, ярлыки, ключи реестра, автозагрузку, службы и задачи (ключи реестра сохраняются в data\\backups). Действие необратимо: удаляется всё, что появилось после снимка.";
        root.add(Theme.htmlLabel(header, 760, 13f, Theme.TEXT), BorderLayout.NORTH);

        JTextArea ta = Theme.outputArea(18);
        ta.setText("Снимок: " + snapshotLabel + "\n"
                + "Новых папок: " + r.dirs.size() + " · файлов: " + r.files.size() + " · ярлыков: " + r.shortcuts.size()
                + " · записей «Программы и компоненты»: " + r.uninstallKeys.size() + " · ключей реестра: " + r.regKeys.size()
                + " · автозагрузки: " + r.runValues.size() + " · служб: " + r.services.size() + " · задач: " + r.tasks.size() + "\n\n"
                + recordText(r));
        ta.setCaretPosition(0);
        root.add(Theme.outputCard(ta, 360), BorderLayout.CENTER);

        final boolean[] remove = {false};
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton cancel = new Theme.PillButton("Закрыть", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton del = new Theme.PillButton("Удалить всё, что появилось", Theme.DANGER_DARK, Color.WHITE);
        cancel.addActionListener(e -> dlg.dispose());
        del.addActionListener(e -> { remove[0] = true; dlg.dispose(); });
        btns.add(cancel);
        btns.add(del);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        return remove[0];
    }

    /** Удалить всё, что появилось после запомненного снимка ПК. */
    private void removeAfterSnapshot(InstallTracker.Record rec) {
        if (rec == null) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Удаление после снимка ПК", "Удаление изменений после снимка ПК");
        status.setText("Удаление изменений после снимка ПК…");
        out.append("\nУдаление всего, что появилось после снимка ПК…\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("удаление после снимка");
                StringBuilder log = new StringBuilder();
                List<WinSoftware.Program> matched = new ArrayList<>();
                String fatal = null;
                pd.stage("Поиск новых программ по снимку ПК…");
                pd.info("Поиск новых программ в записях снимка…");
                try {
                    // Ключи Uninstall из снимка читаем напрямую через reg.exe, без PowerShell.
                    matched.addAll(WinSoftware.programsByUninstallKeys(rec.uninstallKeys));
                    if (matched.isEmpty()) {
                        log.append("Новых программ в списке «Программы и компоненты» не найдено — удаляются только записанные изменения.\n");
                        pd.info("Новых программ не найдено — удаляются только записанные изменения.");
                    } else {
                        for (int i = 0; i < matched.size(); i++) {
                            WinSoftware.Program p = matched.get(i);
                            pd.stage("Штатное удаление программы " + (i + 1) + " из " + matched.size() + ": " + p.name);
                            log.append("=== Штатное удаление: ").append(p.name).append(" ===\n");
                            List<String> cmd = WinSoftware.silentUninstallCommand(p);
                            if (cmd == null || cmd.isEmpty()) {
                                log.append("Деинсталлятор не найден — удаляются записанные следы.\n");
                                pd.info("Деинсталлятор не найден: " + p.name);
                                continue;
                            }
                            String cmdLine = String.join(" ", cmd);
                            log.append("Запуск деинсталлятора: ").append(cmdLine).append("\n");
                            pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + p.name + "\nКоманда: " + cmdLine);
                            Utils.Proc r = Utils.run(cmd, 1200, Utils.OEM);
                            log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                            pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                            pd.subStep(i + 1, matched.size(), 0, 1, "Обработано: " + p.name);
                        }
                    }
                } catch (Throwable e) {
                    log.append("Ошибка при запуске деинсталляторов: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка при запуске деинсталляторов: " + e.getMessage());
                }
                pd.stage("Удаление записанных изменений…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    fatal = String.valueOf(e.getMessage());
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text) || text.contains("Ошибка удаления:") || text.contains("Ошибка при запуске деинсталляторов:") || fatal != null;
                final List<WinSoftware.Program> removed = new ArrayList<>(matched);
                final String ferr = fatal;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    if (ferr != null) out.append("Ошибка удаления: " + ferr + "\n");
                    out.append("\nРезервная копия ключей реестра: " + session + "\n");
                    out.append(incomplete
                            ? "Удалено не всё. Запустите PC Care от администратора и повторите: нажмите «Сравнить со снимком ПК» ещё раз.\n"
                            : "Если после удаления что-то осталось, нажмите «Сравнить со снимком ПК» ещё раз — остатки будут видны. Чтобы принять текущее состояние за новый снимок, нажмите «Запомнить ПК заново».\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Удаление после снимка завершено частично — нужны права администратора" : "Удаление после снимка завершено");
                    AppData.history((incomplete ? "Частично удалены" : "Удалены") + " изменения после снимка ПК: " + rec.summary());
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Удаление после снимка: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления после снимка: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, null);
    }

    private static String normReg(String s) {
        return s == null ? "" : s.trim().replace('/', '\\').toLowerCase(Locale.ROOT);
    }

    /** Локально убирает из показанного списка программы, удалённые откатом (без PowerShell). */
    private List<WinSoftware.Program> withoutPrograms(List<WinSoftware.Program> removed) {
        if (removed == null || removed.isEmpty()) return new ArrayList<>(all);
        Set<String> regs = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (WinSoftware.Program p : removed) {
            if (p.regPath != null && !p.regPath.isBlank()) regs.add(normReg(p.regPath));
            if (p.name != null && !p.name.isBlank()) names.add(p.name.toLowerCase(Locale.ROOT));
        }
        List<WinSoftware.Program> res = new ArrayList<>();
        for (WinSoftware.Program p : all) {
            if (regs.contains(normReg(p.regPath)) || names.contains(p.name.toLowerCase(Locale.ROOT))) continue;
            res.add(p);
        }
        return res;
    }

    /** Сопоставляет запись с уже загруженным списком программ (без запуска PowerShell). */
    private List<WinSoftware.Program> programsForRecordLocal(InstallTracker.Record rec) {
        List<WinSoftware.Program> res = new ArrayList<>();
        if (rec == null) return res;
        Set<String> keys = new HashSet<>();
        for (String u : rec.uninstallKeys) keys.add(normReg(u));
        for (WinSoftware.Program p : all) {
            if (keys.contains(normReg(p.regPath))) res.add(p);
        }
        if (res.isEmpty() && rec.programName != null && !rec.programName.isBlank()
                && !rec.programName.equalsIgnoreCase("Установка")
                && !rec.programName.startsWith("Изменения после снимка")) {
            for (WinSoftware.Program p : all) {
                if (p.name.equalsIgnoreCase(rec.programName)) { res.add(p); break; }
            }
        }
        return res;
    }

    /** Установка программы с отслеживанием изменений в системе. */
    private void trackInstall() {
        if (busy) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Выберите установщик программы (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        final java.io.File f = fc.getSelectedFile();
        if (f == null || !f.isFile()) return;
        final String installer = f.getAbsolutePath();
        String msg = "Установить программу с отслеживанием изменений?<br><br>"
                + "Установщик: <b>" + esc(f.getName()) + "</b><br><br>"
                + "PC Care сделает снимок системы, запустит установщик и после завершения установки запишет все изменения: "
                + "новые папки и файлы, ярлыки, ключи реестра, автозагрузку, службы и задачи планировщика. Запись сохранится в data\\installs — потом такую программу можно будет полностью удалить по этой записи.";
        if (!Theme.confirm(this, "Установка с отслеживанием", msg, "Запустить установщик", false)) return;
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Снимок системы до установки…");
        out.setText("Установка с отслеживанием: " + f.getName() + "\nСнимок системы до установки…\n");
        Theme.async(() -> {
            InstallTracker.Snapshot before = InstallTracker.capture();
            SwingUtilities.invokeLater(() -> {
                status.setText("Запущен установщик — завершите установку в его окне…");
                out.append("Установщик запущен. Завершите установку в его окне (может появиться запрос прав администратора).\nОжидание завершения…\n");
            });
            String runMsg = InstallTracker.runInstaller(installer);
            InstallTracker.Record rec = null;
            for (int attempt = 0; attempt < 4; attempt++) {
                try { Thread.sleep(attempt == 0 ? 2500 : 3000); } catch (InterruptedException ignored) {}
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, installer, f.getName());
                if (!InstallTracker.isEmpty(rec)) break;
            }
            final boolean empty = rec == null || InstallTracker.isEmpty(rec);
            InstallTracker.Record r = rec;
            StringBuilder details = new StringBuilder();
            String saveErr = null;
            if (!empty) {
                details.append("Что изменилось в системе после установки:\n");
                details.append("  Новых папок: ").append(r.dirs.size()).append("\n");
                details.append("  Новых файлов: ").append(r.files.size()).append("\n");
                details.append("  Новых ярлыков: ").append(r.shortcuts.size()).append("\n");
                details.append("  Новых ключей реестра: ").append(r.regKeys.size() + r.uninstallKeys.size()).append("\n");
                details.append("  Автозагрузки: ").append(r.runValues.size()).append("\n");
                details.append("  Служб: ").append(r.services.size()).append("\n");
                details.append("  Задач планировщика: ").append(r.tasks.size()).append("\n");
                details.append("  Название программы: ").append(r.programName).append("\n");
                try { InstallTracker.save(r); } catch (Exception e) { saveErr = e.getMessage(); }
                details.append(recordText(r));
            }
            final String finalDetails = details.toString();
            final String err = saveErr;
            List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
            preloadIcons(fresh);
            SwingUtilities.invokeLater(() -> {
                applyPrograms(fresh);
                out.append(runMsg + "\n");
                if (empty) {
                    out.append("Изменений в системе не обнаружено: установщик, возможно, был отменён или ничего не установил.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Установка с отслеживанием: изменений не обнаружено");
                    setBusy(false);
                    Theme.info(this, "Установка с отслеживанием", "Изменений в системе не обнаружено.");
                } else {
                    out.append(finalDetails);
                    out.append(err == null ? "Запись сохранена: " + InstallTracker.exportDir() + "\\" + (r.id == null ? "" : r.id) + ".txt\n"
                            : "Не удалось сохранить запись: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Установка отслежена: " + r.programName + " · " + r.summary());
                    setBusy(false);
                    String info = "<b>" + esc(r.programName) + "</b><br><br>" + esc(finalDetails).replace("\n", "<br>")
                            + (err == null
                            ? "<br><br>Запись сохранена в data\\installs. Полностью удалить программу можно кнопкой «Записи установок»."
                            : "<br><br>Запись не сохранена: " + esc(err));
                    Theme.info(this, "Установка отслежена", info);
                }
            });
        }, () -> { InstallWatcher.setManualTracking(false); setBusy(false); });
    }

    /** Список записей об установке с полным удалением по записи. */
    private void showTrackedDialog() {
        if (busy) return;
        final List<InstallTracker.Record> recs = InstallTracker.list();
        if (recs.isEmpty()) {
            Theme.info(this, "Записи установок", "Записей об установке пока нет.<br><br>Нажмите «Установить с отслеживанием…», выберите установщик — PC Care запомнит все изменения, которые он сделает в системе, и потом сможет удалить программу целиком.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Записи установок", true)
                : new JDialog((Frame) null, "Записи установок", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        root.add(Theme.htmlLabel("<b>Отслеженные установки.</b> Для каждой записи можно полностью удалить программу: PC Care запустит её штатный деинсталлятор (если программа ещё установлена), затем удалит все записанные изменения — папки, файлы, ярлыки, ключи реестра (с экспортом в .reg), автозагрузку, службы и задачи.", 720, 13f, Theme.TEXT), BorderLayout.NORTH);

        Theme.RoundedPanel card = Theme.listCard();
        for (InstallTracker.Record rec : recs) {
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel t = new JLabel(rec.title());
            t.setFont(Theme.font(Font.BOLD, 13.5f));
            t.setForeground(Theme.TEXT);
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel s = Theme.plain(rec.summary(), 12f, Theme.MUTED);
            s.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel i = Theme.plain("Установщик: " + (rec.installer.length() > 90 ? rec.installer.substring(0, 89) + "…" : rec.installer), 11.5f, Theme.MUTED);
            i.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(t);
            texts.add(s);
            texts.add(i);
            row.add(texts, BorderLayout.CENTER);

            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            btns.setOpaque(false);
            Theme.PillButton det = new Theme.PillButton("Подробно", new Color(0x2A3A57), Theme.TEXT);
            det.setBorder(new EmptyBorder(7, 11, 7, 11));
            det.setFont(Theme.font(Font.BOLD, 12.5f));
            det.addActionListener(e -> Theme.info(this, "Запись об установке",
                    "<b>" + esc(rec.programName) + "</b> · " + esc(rec.created) + "<br><br>" + esc(recordText(rec)).replace("\n", "<br>")));
            Theme.PillButton del = new Theme.PillButton("Удалить полностью", Theme.DANGER_DARK, Color.WHITE);
            del.setBorder(new EmptyBorder(7, 11, 7, 11));
            del.setFont(Theme.font(Font.BOLD, 12.5f));
            del.addActionListener(e -> {
                dlg.dispose();
                removeByRecord(rec);
            });
            btns.add(det);
            btns.add(del);
            row.add(btns, BorderLayout.EAST);
            Theme.addRow(card, row);
        }
        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(780, Math.min(420, Math.max(160, recs.size() * 96 + 24))));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton open = new Theme.PillButton("Открыть папку записей", new Color(0x2A3A57), Theme.TEXT);
        open.addActionListener(e -> {
            try { Files.createDirectories(InstallTracker.exportDir()); Desktop.getDesktop().open(InstallTracker.exportDir().toFile()); }
            catch (Exception ex) { Theme.info(this, "Папка записей", InstallTracker.exportDir().toString()); }
        });
        Theme.PillButton close = new Theme.PillButton("Закрыть", Theme.ACCENT_DARK, Color.WHITE);
        close.addActionListener(e -> dlg.dispose());
        btns.add(open);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    /** Полное удаление программы по записи об установке. */
    private void removeByRecord(InstallTracker.Record rec) {
        if (busy) return;
        String msg = "Полностью удалить <b>«" + esc(rec.programName) + "»</b> по записи об установке?<br><br>"
                + "Запись содержит: " + esc(rec.summary()) + "<br><br>"
                + "Сначала по возможности запустится штатный деинсталлятор (в тихом режиме), затем будут удалены все записанные папки, файлы, ярлыки, ключи реестра (с экспортом в data\\backups), элементы автозагрузки, службы и задачи. Действие необратимо.";
        if (!Theme.confirm(this, "Полное удаление по записи", msg, "Удалить полностью", true)) return;
        final List<WinSoftware.Program> progs = programsForRecordLocal(rec);
        final ProgressDialog pd = ProgressDialog.open(this, "Полное удаление программы", "Полное удаление: «" + rec.programName + "»");
        setBusy(true);
        status.setText("Полное удаление по записи: " + rec.programName + "…");
        out.setText("Полное удаление по записи об установке: " + rec.programName + "\n\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("удаление по записи");
                StringBuilder log = new StringBuilder();
                try {
                    for (int i = 0; i < progs.size(); i++) {
                        WinSoftware.Program program = progs.get(i);
                        pd.stage("Штатный деинсталлятор " + (i + 1) + " из " + progs.size() + ": " + program.name);
                        List<String> cmd = WinSoftware.silentUninstallCommand(program);
                        if (cmd != null && !cmd.isEmpty()) {
                            String cmdLine = String.join(" ", cmd);
                            log.append("Запуск штатного деинсталлятора: ").append(cmdLine).append("\n");
                            pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + program.name + "\nКоманда: " + cmdLine);
                            Utils.Proc r = Utils.run(cmd, 900, Utils.OEM);
                            log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                            if (r.out().startsWith("Не удалось запустить команду")) log.append("[ОШИБКА] ").append(r.out().trim()).append("\n");
                            pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                        } else {
                            log.append("Тихая команда деинсталляции не найдена — удаляются записанные объекты.\n");
                            pd.info("Тихая команда деинсталляции не найдена — удаляются записанные объекты.");
                        }
                    }
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Деинсталлятор: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка деинсталлятора: " + e.getMessage());
                }
                pd.stage("Удаление записанных объектов…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Удаление: ").append(e.getMessage()).append("\n");
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text);
                final List<WinSoftware.Program> removed = new ArrayList<>(progs);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    out.append(incomplete
                            ? "\nУдалено не всё. Запустите PC Care от администратора и повторите удаление — запись сохранена.\n"
                            : "\nРезервная копия: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Удаление по записи выполнено частично — запись сохранена" : "Полное удаление по записи завершено: " + rec.programName);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Полное удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка полного удаления: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, null);
    }

    // ------------------------------------------------------------ перехват установки и «песочница»

    private void toggleAutoWatch() {
        boolean on = !InstallWatcher.autoEnabled();
        InstallWatcher.setAutoEnabled(on);
        autoWatchBtn.setText("Автоперехват: " + (on ? "вкл" : "выкл"));
        out.append(on ? "Автоперехват установки включён: пока PC Care открыта, запуск новых установщиков отслеживается, изменения анализируются и запись сохраняется в data\\installs.\n"
                : "Автоперехват установки выключен.\n");
        out.setCaretPosition(out.getDocument().getLength());
        AppData.history(on ? "Автоперехват установки включён" : "Автоперехват установки выключен");
    }

    /** Диалог анализа изменений установки: возвращает true, если пользователь выбрал «Откатить все изменения». */
    private boolean askRollback(InstallTracker.Record r, String title, String header) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, title, true)
                : new JDialog((Frame) null, title, true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        root.add(Theme.htmlLabel(header, 740, 13f, Theme.TEXT), BorderLayout.NORTH);

        JTextArea ta = Theme.outputArea(16);
        ta.setText("Программа: " + r.programName + "\n"
                + "Папок: " + r.dirs.size() + " · файлов: " + r.files.size() + " · ярлыков: " + r.shortcuts.size()
                + " · ключей реестра: " + (r.regKeys.size() + r.uninstallKeys.size()) + " · автозагрузки: " + r.runValues.size()
                + " · служб: " + r.services.size() + " · задач: " + r.tasks.size() + "\n"
                + recordText(r));
        ta.setCaretPosition(0);
        root.add(Theme.outputCard(ta, 330), BorderLayout.CENTER);

        final boolean[] rollback = {false};
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton keep = new Theme.PillButton("Оставить установленным", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton roll = new Theme.PillButton("Откатить все изменения", Theme.DANGER_DARK, Color.WHITE);
        keep.addActionListener(e -> { rollback[0] = false; dlg.dispose(); });
        roll.addActionListener(e -> { rollback[0] = true; dlg.dispose(); });
        btns.add(keep);
        btns.add(roll);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        return rollback[0];
    }

    /** «Песочница»: установить программу под наблюдением, показать анализ и предложить оставить или откатить. */
    private void sandboxInstall() {
        if (busy) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Песочница: выберите установщик программы (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        final java.io.File f = fc.getSelectedFile();
        if (f == null || !f.isFile()) return;
        final String installer = f.getAbsolutePath();
        String msg = "Песочница PC Care: установить программу под наблюдением?<br><br>"
                + "Установщик: <b>" + esc(f.getName()) + "</b><br><br>"
                + "PC Care сделает снимок системы, запустит установщик, после завершения покажет все изменения (папки, файлы, ярлыки, ключи реестра, автозагрузка, службы, задачи) и даст выбор: "
                + "<b>оставить программу установленной</b> (запись сохранится для полного удаления) или <b>откатить все изменения</b> — как в песочнице.<br><br>"
                + "Это не изолированная виртуальная машина: установщик работает в реальной системе, а изменения откатываются по снимку. Если установщику нужны права администратора, появится запрос UAC.";
        if (!Theme.confirm(this, "Песочница: установка с откатом", msg, "Запустить в песочнице", false)) return;
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Песочница: снимок системы до установки…");
        out.setText("Песочница: установка " + f.getName() + "\nСнимок системы до установки…\n");
        Theme.async(() -> {
            InstallTracker.Snapshot before = InstallTracker.capture();
            SwingUtilities.invokeLater(() -> {
                status.setText("Песочница: запущен установщик — завершите установку в его окне…");
                out.append("Установщик запущен. Завершите установку в его окне (может появиться запрос прав администратора).\nОжидание завершения…\n");
            });
            String runMsg = InstallTracker.runInstaller(installer);
            InstallTracker.Record rec = null;
            for (int attempt = 0; attempt < 4; attempt++) {
                try { Thread.sleep(attempt == 0 ? 2500 : 3000); } catch (InterruptedException ignored) {}
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, installer, f.getName());
                if (!InstallTracker.isEmpty(rec)) break;
            }
            final InstallTracker.Record r = rec;
            final boolean empty = r == null || InstallTracker.isEmpty(r);
            List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
            preloadIcons(fresh);
            SwingUtilities.invokeLater(() -> {
                InstallWatcher.setManualTracking(false);
                applyPrograms(fresh);
                out.append(runMsg + "\n");
                if (empty) {
                    out.append("Песочница: изменений в системе не обнаружено (установщик отменён или ничего не установил).\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Песочница: изменений не обнаружено");
                    setBusy(false);
                    Theme.info(this, "Песочница", "Изменений в системе не обнаружено.");
                    return;
                }
                boolean rollback = askRollback(r, "Песочница: анализ установки",
                        "<b>Установка завершена: " + esc(r.programName) + "</b><br>"
                                + "Выберите: «Оставить установленным» — запись сохранится в data\\installs для полного удаления; «Откатить все изменения» — PC Care запустит штатный деинсталлятор (если программа появилась в списке) и удалит всё, что создал установщик.");
                if (rollback) {
                    rollbackRecord(r);
                } else {
                    String saveErr = null;
                    try { InstallTracker.save(r); } catch (Exception e) { saveErr = e.getMessage(); }
                    out.append(recordText(r));
                    out.append(saveErr == null ? "Программа оставлена установленной. Запись сохранена: " + InstallTracker.exportDir() + "\\" + (r.id == null ? "" : r.id) + ".txt\n"
                            : "Не удалось сохранить запись: " + saveErr + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Песочница: оставлено установленным · " + r.programName);
                    setBusy(false);
                }
            });
        }, () -> { InstallWatcher.setManualTracking(false); setBusy(false); });
    }

    /** Автоматически отслеженная установка (фоновый наблюдатель). */
    private void onAutoTracked(InstallTracker.Record rec) {
        if (rec == null) return;
        if (out.getText().trim().isEmpty() || out.getText().startsWith("Здесь появится")) out.setText("");
        out.append("\nАвтоперехват установки: " + rec.programName + " — " + rec.summary() + "\n");
        out.setCaretPosition(out.getDocument().getLength());
        updateButtons();
        boolean rollback = askRollback(rec, "Автоперехват: установка отслежена",
                "<b>PC Care автоматически отследила установку: " + esc(rec.programName) + "</b><br>"
                        + "Снимок «до» сделан в момент обнаружения установщика, поэтому самые первые изменения могли не попасть в отчёт. "
                        + "Запись уже сохранена в data\\installs. «Оставить установленным» — ничего не менять; «Откатить все изменения» — удалить всё записанное.");
        if (rollback) {
            if (busy) {
                Theme.info(this, "Автоперехват установки", "Сейчас выполняется другая операция. Дождитесь её завершения и удалите установку через «Записи установок» → «Удалить полностью».");
                return;
            }
            rollbackRecord(rec);
        } else {
            out.append("Запись сохранена; программу можно полностью удалить через «Записи установок».\n");
            out.setCaretPosition(out.getDocument().getLength());
            status.setText("Автоперехват: установка отслежена — " + rec.programName);
        }
    }

    /** Откат изменений установки по записи («песочница»): деинсталлятор + удаление всего записанного. */
    private void rollbackRecord(InstallTracker.Record rec) {
        if (busy) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Откат изменений установки", "Откат изменений: «" + rec.programName + "»");
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Откат изменений установки: " + rec.programName + "…");
        out.append("\nОткат изменений (песочница): " + rec.programName + "\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("откат установки");
                StringBuilder log = new StringBuilder();
                List<WinSoftware.Program> matched = new ArrayList<>();
                pd.stage("Поиск установленной программы…");
                pd.info("Поиск программы по записанным ключам установки…");
                try {
                    // Прямо читаем ключи Uninstall через reg.exe — без вызова PowerShell.
                    matched.addAll(WinSoftware.programsByUninstallKeys(rec.uninstallKeys));
                    for (int i = 0; i < matched.size(); i++) {
                        WinSoftware.Program prog = matched.get(i);
                        pd.stage("Штатный деинсталлятор " + (i + 1) + " из " + matched.size() + ": " + prog.name);
                        List<String> cmd = WinSoftware.silentUninstallCommand(prog);
                        if (cmd == null || cmd.isEmpty()) {
                            pd.info("Деинсталлятор не найден: " + prog.name);
                            continue;
                        }
                        String cmdLine = String.join(" ", cmd);
                        log.append("Запуск штатного деинсталлятора: ").append(cmdLine).append("\n");
                        pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + prog.name + "\nКоманда: " + cmdLine);
                        Utils.Proc r = Utils.run(cmd, 900, Utils.OEM);
                        log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                        if (r.out().startsWith("Не удалось запустить команду")) log.append("[ОШИБКА] ").append(r.out().trim()).append("\n");
                        pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                        try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
                    }
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Деинсталлятор: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка деинсталлятора: " + e.getMessage());
                }
                pd.stage("Удаление записанных объектов…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Удаление: ").append(e.getMessage()).append("\n");
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text);
                final List<WinSoftware.Program> removed = new ArrayList<>(matched);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    out.append("Резервная копия ключей реестра: " + session + "\n");
                    out.append(incomplete
                            ? "Откат выполнен частично: запустите PC Care от администратора и повторите откат; запись сохранена.\n"
                            : "Откат завершён.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Откат изменений выполнен частично — нужны права администратора" : "Откат изменений завершён: " + rec.programName);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    out.append("\n[ОШИБКА] Откат изменений: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка отката изменений: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, null);
    }

    // ------------------------------------------------------------ изолированные песочницы и ClamAV

    private java.io.File pickInstaller(String title) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(title);
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        java.io.File f = fc.getSelectedFile();
        return f != null && f.isFile() ? f : null;
    }

    /** Диалог выбора изолированной песочницы: Windows Sandbox, Sandboxie Plus или песочница PC Care. */
    private void showIsoSandboxDialog() {
        if (busy) return;
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Изолированная песочница", true)
                : new JDialog((Frame) null, "Изолированная песочница", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        String winDesc;
        if (SandboxBridge.windowsSandboxAvailable()) {
            winDesc = "доступна: откроется изолированная копия Windows, установка начнётся автоматически, изменения исчезнут при закрытии окна.";
        } else if (SandboxBridge.windowsSandboxEditionSupported()) {
            winDesc = "компонент не включён — PC Care может включить его (потребуются права администратора и перезагрузка компьютера).";
        } else {
            winDesc = "не поддерживается в вашей редакции Windows (нужна Pro/Enterprise/Education); используйте портативный Sandboxie Plus из комплекта.";
        }
        boolean sbAvail = SandboxBridge.sandboxieAvailable();
        boolean sbBundled = sbAvail && SandboxBridge.isBundledSandboxie(SandboxBridge.sandboxieStart());
        String sbDesc;
        if (!sbAvail) {
            sbDesc = "не найдена.";
        } else if (sbBundled) {
            sbDesc = "портативная версия уже в комплекте PC Care: PC Care сама запустит её при необходимости (права администратора — автоматически: при запуске через «PC Care (от администратора).exe» без UAC, иначе один обычный запрос UAC). Установщик запустится в песочнице PCCareSandbox, ClamAV проверит файл и появившиеся в песочнице файлы, PC Care покажет их список — вы решите: установить в систему или удалить из песочницы.";
        } else {
            sbDesc = "найдена: установщик запустится в ящике PCCareSandbox; изменения останутся в песочнице Sandboxie.";
        }
        String head = "<b>Изолированный запуск установщика.</b> Установщик запускается в отдельной песочнице, чтобы не трогать систему.<br><br>"
                + "• <b>Windows Sandbox</b> — " + esc(winDesc)
                + "<br>• <b>Sandboxie Plus</b> — " + esc(sbDesc)
                + "<br>• <b>Песочница PC Care (снимок и откат)</b> — всегда доступна: установка идёт в реальной системе, PC Care записывает изменения и умеет их откатить (не виртуальная машина).";
        root.add(Theme.htmlLabel(head, 740, 13f, Theme.TEXT), BorderLayout.CENTER);

        JPanel btns = new JPanel(new GridLayout(0, 1, 0, 8));
        btns.setOpaque(false);
        final boolean winAvail = SandboxBridge.windowsSandboxAvailable();
        final boolean winCanEnable = !winAvail && SandboxBridge.windowsSandboxEditionSupported();
        Theme.PillButton win = new Theme.PillButton(winAvail
                ? "Windows Sandbox (изолированная ВМ)"
                : winCanEnable ? "Включить Windows Sandbox (нужна перезагрузка)" : "Windows Sandbox — недоступна", Theme.ACCENT_DARK, Color.WHITE);
        win.setEnabled(winAvail || winCanEnable);
        win.addActionListener(e -> {
            dlg.dispose();
            if (winAvail) {
                runIso(1);
            } else {
                status.setText("Включение Windows Sandbox…");
                Theme.async(() -> {
                    String res = SandboxBridge.enableWindowsSandbox();
                    SwingUtilities.invokeLater(() -> {
                        out.append("\nWindows Sandbox: " + res + "\n");
                        out.setCaretPosition(out.getDocument().getLength());
                        status.setText("Готово");
                        Theme.info(this, "Windows Sandbox", esc(res).replace("\n", "<br>"));
                    });
                }, null);
            }
        });
        Theme.PillButton sb = new Theme.PillButton(sbAvail
                ? (sbBundled ? "Sandboxie Plus — портативный из комплекта PC Care" : "Sandboxie Plus (открытая песочница)")
                : "Sandboxie Plus — не найдена", Theme.ACCENT_DARK, Color.WHITE);
        sb.setEnabled(sbAvail);
        sb.addActionListener(e -> { dlg.dispose(); runIso(2); });
        Theme.PillButton own = new Theme.PillButton("Песочница PC Care: снимок и откат (всегда доступна)", new Color(0x2A3A57), Theme.TEXT);
        own.addActionListener(e -> { dlg.dispose(); sandboxInstall(); });
        Theme.PillButton clear = new Theme.PillButton("Очистить ящик Sandboxie (PCCareSandbox)", new Color(0x2A3A57), Theme.TEXT);
        clear.setEnabled(SandboxBridge.sandboxieAvailable());
        clear.addActionListener(e -> { dlg.dispose(); isoClearSandboxie(); });
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> dlg.dispose());
        btns.add(win);
        btns.add(sb);
        btns.add(own);
        btns.add(clear);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(820, Math.max(dlg.getHeight(), 400));
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private void runIso(int mode) {
        java.io.File f = pickInstaller(mode == 1 ? "Windows Sandbox: выберите установщик" : "Sandboxie Plus: выберите установщик");
        if (f == null) return;
        final String installer = f.getAbsolutePath();
        if (mode == 2) {
            SandboxGuide.start(this, installer, s -> SwingUtilities.invokeLater(() -> {
                out.append(s + "\n");
                out.setCaretPosition(out.getDocument().getLength());
            }));
            return;
        }
        String msg = "Запустить <b>" + esc(f.getName()) + "</b> в Windows Sandbox?<br><br>Откроется отдельная изолированная копия Windows, установка начнётся автоматически. Все изменения внутри песочницы исчезнут при её закрытии.";
        if (!Theme.confirm(this, "Windows Sandbox", msg, "Запустить", false)) return;
        status.setText("Запуск Windows Sandbox…");
        out.append("\nWindows Sandbox: " + installer + "\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            String res = SandboxBridge.runInWindowsSandbox(installer);
            SwingUtilities.invokeLater(() -> {
                out.append(res + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("Windows Sandbox запущена");
                Theme.info(this, "Windows Sandbox", esc(res).replace("\n", "<br>"));
            });
        }, null);
    }

    private void isoClearSandboxie() {
        Theme.async(() -> {
            String res = SandboxBridge.clearSandboxieBox();
            SwingUtilities.invokeLater(() -> {
                out.append(res + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                Theme.info(this, "Ящик Sandboxie", esc(res));
            });
        }, null);
    }

    private static Antivirus.ScanResult clamAsScan(ClamAv.Result r) {
        return new Antivirus.ScanResult(r.threat, !r.ok, r.shortText, r.text, r.color);
    }

    /** Проверка выбранных программ открытым антивирусом ClamAV. */
    private void scanSelectedClam() {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка ClamAV", "Отметьте флажками программы (можно несколько) и повторите."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка ClamAV", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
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

    private void clamOneProgram(WinSoftware.Program p) {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "ClamAV", "Не удалось определить файл программы."); return; }
        setBusy(true);
        status.setText("ClamAV: " + p.name + "…");
        Theme.async(() -> {
            ClamAv.Result r = ClamAv.scanFile(exe);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(exe.toLowerCase(Locale.ROOT), clamAsScan(r));
                out.append("\n" + r.text + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("ClamAV: " + p.name + " — " + r.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }
}

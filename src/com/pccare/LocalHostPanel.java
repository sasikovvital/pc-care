package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.File;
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

/** Раздел «Локальный хост»: пользователи, слушатели и соединения localhost, история, карантин, запрет входа. */
@SuppressWarnings("serial")
public final class LocalHostPanel extends Page implements Screen {
    private final JTextField filterField = new JTextField();
    private final Theme.RoundedPanel connCard = Theme.listCard();
    private final Theme.RoundedPanel histCard = Theme.listCard();
    private final Theme.RoundedPanel quarCard = Theme.listCard();
    private final JLabel usersLabel = Theme.htmlLabel("", 760, 12.5f, Theme.MUTED);
    private final JLabel blockedLabel = Theme.htmlLabel("", 760, 12.5f, Theme.MUTED);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final List<LocalHost.Conn> conns = new ArrayList<>();
    private final Map<String, LocalHost.Conn> byKey = new HashMap<>();
    private final List<LocalHost.HistItem> hist = new ArrayList<>();
    private final List<LocalHost.QuarantineItem> quar = new ArrayList<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton killBtn = new Theme.PillButton("Остановить выбранные", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton blockSelBtn = new Theme.PillButton("Запретить вход выбранным", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton blockAllBtn = new Theme.PillButton("Запретить вход в localhost (все порты)", new Color(0x7A2E2E), Color.WHITE);
    private final Theme.PillButton unblockBtn = new Theme.PillButton("Снять все запреты PC Care", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton quarBtn = new Theme.PillButton("В карантин выбранные", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton delFileBtn = new Theme.PillButton("Удалить файл выбранного", new Color(0x7A2E2E), Color.WHITE);
    private final Theme.PillButton clearHistBtn = new Theme.PillButton("Очистить историю localhost", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton clearJournalBtn = new Theme.PillButton("Очистить журнал действий", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.RoundedPanel resultCard = Theme.listCard();
    private final JLabel resultSummary = Theme.htmlLabel("", 760, 12.5f, Theme.MUTED);
    private JScrollPane resultScroll;
    private final JTextArea journalArea = Theme.outputArea(8);
    private boolean busy = false, loaded = false;

    public LocalHostPanel() {
        addL(Theme.screenHeader("🖥", "Локальный хост",
                "Ваш компьютер как локальный хост (localhost): кто в системе, какие программы слушают порты и держат соединения на localhost, история localhost, карантин файлов и запрет входа."));
        gap(16);
        addL(Theme.tip("«Локальный хост» — это ваш компьютер: программы (серверы разработки, мессенджеры, игры) могут открывать порты и принимать подключения. Отметьте флажком лишнего слушателя и остановите его, отправьте его файл в карантин или запретите вход. Жёсткие правила: брандмауэр Windows не фильтрует петлевые соединения 127.0.0.1, поэтому правила закрывают порт для сети, а для полного запрета localhost программу нужно остановить (кнопка «Остановить выбранные»). Карантин и журналы хранятся только в data. Запреты брандмауэра и удаление системных папок требуют прав администратора."));
        gap(16);

        addL(Theme.h2("Кто на локальном хосте"));
        gap(8);
        usersLabel.setText(Theme.html("Чтение сведений о пользователях…", 760));
        addL(usersLabel);
        gap(12);

        addL(Theme.h2("Слушатели и соединения localhost"));
        gap(8);
        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по программе, порту или адресу");
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { renderConns(); }
            @Override public void removeUpdate(DocumentEvent e) { renderConns(); }
            @Override public void changedUpdate(DocumentEvent e) { renderConns(); }
        });
        JPanel frow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        frow.setOpaque(false);
        frow.add(Theme.plain("Поиск:", 13f, Theme.MUTED));
        frow.add(filterField);
        frow.add(status);
        addL(frow);
        gap(8);

        refreshBtn.addActionListener(e -> reload());
        killBtn.addActionListener(e -> killSelected());
        blockSelBtn.addActionListener(e -> blockSelected());
        blockAllBtn.addActionListener(e -> blockAll());
        unblockBtn.addActionListener(e -> unblockAll());
        quarBtn.addActionListener(e -> quarantineSelected());
        delFileBtn.addActionListener(e -> deleteFileSelected());
        clearHistBtn.addActionListener(e -> clearHistory());
        clearJournalBtn.addActionListener(e -> clearJournal());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(killBtn);
        actions.add(quarBtn);
        actions.add(delFileBtn);
        addL(actions);
        JPanel actions2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions2.setOpaque(false);
        actions2.add(blockSelBtn);
        actions2.add(blockAllBtn);
        actions2.add(unblockBtn);
        addL(actions2);
        gap(8);
        blockedLabel.setText(Theme.html("", 760));
        addL(blockedLabel);
        gap(10);

        addL(connCard);
        gap(14);

        JPanel histHead = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        histHead.setOpaque(false);
        histHead.add(Theme.h2("История локального хоста"));
        histHead.add(clearHistBtn);
        addL(histHead);
        gap(8);
        addL(histCard);
        gap(14);

        addL(Theme.h2("Карантин файлов"));
        gap(8);
        addL(quarCard);
        gap(14);

        JPanel jHead = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        jHead.setOpaque(false);
        jHead.add(Theme.h2("История действий PC Care"));
        jHead.add(clearJournalBtn);
        addL(jHead);
        gap(8);
        addL(Theme.outputCard(journalArea, 130));
        journalArea.setText("Журнал пуст.");
        gap(12);
        addL(Theme.h2("Результат операции"));
        gap(6);
        resultSummary.setText(Theme.html("Здесь появится ход операции и список того, что удалено или изменено.", 760));
        resultSummary.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(resultSummary);
        gap(4);
        resultScroll = new JScrollPane(resultCard);
        resultScroll.setBorder(null);
        resultScroll.getViewport().setBackground(Theme.BG);
        resultScroll.getVerticalScrollBar().setUnitIncrement(16);
        resultScroll.setPreferredSize(new Dimension(900, 230));
        resultScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 230));
        resultScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(resultScroll);
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) reload();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        if (!b) updateButtons();
        else { killBtn.setEnabled(false); blockSelBtn.setEnabled(false); blockAllBtn.setEnabled(false); quarBtn.setEnabled(false); delFileBtn.setEnabled(false); }
    }

    private void updateButtons() {
        if (busy) return;
        int n = 0;
        for (LocalHost.Conn c : conns) if (selected.contains(c.key()) && !LocalHost.protectedConn(c)) n++;
        killBtn.setEnabled(n > 0);
        blockSelBtn.setEnabled(n > 0);
        blockAllBtn.setEnabled(!conns.isEmpty());
        quarBtn.setEnabled(n > 0);
        delFileBtn.setEnabled(n > 0);
        int nonSystem = 0;
        for (LocalHost.Conn c : conns) if (c.listening() && !LocalHost.protectedConn(c)) nonSystem++;
        blockAllBtn.setText(nonSystem > 0 ? "Запретить вход в localhost (портов: " + nonSystem + ")" : "Запретить вход в localhost");
        killBtn.setText(n > 0 ? "Остановить выбранные (" + n + ")" : "Остановить выбранные");
    }

    private void reload() {
        if (busy) return;
        setBusy(true);
        status.setText("Опрос локального хоста…");
        Theme.async(() -> {
            LocalHost.Info info = LocalHost.scan();
            try { LocalHost.recordHistory(info.connections); } catch (Throwable ignored) {}
            List<LocalHost.HistItem> h = LocalHost.history();
            List<LocalHost.QuarantineItem> q = LocalHost.quarantineList();
            List<String> journal = AppData.readHistory(150);
            SwingUtilities.invokeLater(() -> {
                conns.clear();
                conns.addAll(info.connections);
                byKey.clear();
                for (LocalHost.Conn c : conns) byKey.put(c.key(), c);
                Set<String> alive = new LinkedHashSet<>();
                for (LocalHost.Conn c : conns) if (!LocalHost.protectedConn(c)) alive.add(c.key());
                selected.retainAll(alive);
                hist.clear();
                hist.addAll(h);
                quar.clear();
                quar.addAll(q);
                usersLabel.setText(Theme.html(usersHtml(info), 760));
                StringBuilder jb = new StringBuilder();
                for (String l : journal) jb.append(l).append("\n");
                journalArea.setText(jb.length() == 0 ? "Журнал пуст — здесь появятся действия PC Care." : jb.toString());
                journalArea.setCaretPosition(0);
                renderConns();
                renderHistory();
                renderQuarantine();
                renderBlocked();
                loaded = true;
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private String usersHtml(LocalHost.Info info) {
        StringBuilder b = new StringBuilder();
        b.append("<b>Текущий пользователь:</b> ").append(esc(info.currentUser.isEmpty() ? System.getProperty("user.name", "неизвестно") : info.currentUser));
        if (!info.sessions.isEmpty()) {
            b.append("<br><b>Активные сеансы (кто сейчас в системе):</b> ");
            int i = 0;
            for (String s : info.sessions) {
                if (i++ > 0) b.append(" · ");
                b.append(esc(s.replaceAll("\\s+", " ").trim()));
                if (i >= 3) break;
            }
        }
        if (!info.accounts.isEmpty()) {
            b.append("<br><b>Учётные записи на этом компьютере:</b> ");
            int i = 0;
            for (LocalHost.UserRow u : info.accounts) {
                if (i++ > 0) b.append(" · ");
                b.append(esc(u.name)).append(u.enabled ? " (включена" : " (отключена").append(u.lastLogon.isEmpty() ? ")" : ", вход: " + esc(u.lastLogon) + ")");
                if (i >= 8) { b.append(" …"); break; }
            }
        }
        b.append("<br><b>Слушающих программ:</b> ").append(countListening()).append(" · <b>соединений:</b> ").append(countEstablished());
        return b.toString();
    }

    private int countListening() {
        int n = 0;
        for (LocalHost.Conn c : conns) if (c.listening()) n++;
        return n;
    }

    private int countEstablished() {
        int n = 0;
        for (LocalHost.Conn c : conns) if (!c.listening()) n++;
        return n;
    }

    private void renderConns() {
        connCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (LocalHost.Conn c : conns) {
            String hay = (c.procName + " " + c.path + " " + c.localAddr + ":" + c.localPort + " " + c.localText() + " " + c.cmdline).toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            String key = c.key();
            boolean prot = LocalHost.protectedConn(c);
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            JCheckBox rowCb = null;
            if (prot) {
                JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 13));
                lock.setForeground(Theme.MUTED);
                left.add(lock);
            } else {
                JCheckBox cb = Theme.check("", selected.contains(key));
                checks.put(key, cb);
                rowCb = cb;
                cb.addItemListener(e -> {
                    if (cb.isSelected()) selected.add(key); else selected.remove(key);
                    updateButtons();
                });
                left.add(cb);
            }
            left.add(new JLabel(AppIcons.get(c.path, 24, c.procName.isEmpty() ? "?" : c.procName)));
            row.add(left, BorderLayout.WEST);

            String nm = c.procName.isEmpty() ? "неизвестный процесс" : c.procName;
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>").append(esc(nm)).append("</b>")
                    .append("<span style='color:#8FA3C0'>  PID ").append(c.pid).append("</span>")
                    .append("  <span style='color:").append(c.listening() ? "#34D399" : "#60A5FA").append("'>")
                    .append(esc(c.stateText())).append("</span>");
            sub.append("<br><span style='font-family:Consolas;font-size:12px;color:#CBD5E1'>")
                    .append(esc(c.proto)).append(" ").append(esc(c.localText()));
            if (!c.listening()) sub.append(" → ").append(esc(c.remoteAddr)).append(":").append(c.remotePort);
            sub.append("</span>");
            if (!c.company.isEmpty()) sub.append(" <span style='color:#8FA3C0'>· ").append(esc(c.company)).append("</span>");
            if (!c.path.isEmpty()) sub.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>").append(esc(c.path)).append("</span>");
            if (!c.cmdline.isEmpty()) {
                String cl = c.cmdline.length() > 140 ? c.cmdline.substring(0, 139) + "…" : c.cmdline;
                sub.append("<br><span style='font-family:Consolas;font-size:11px;color:#6F83A0'>Запуск: ").append(esc(cl)).append("</span>");
            }
            if (prot) sub.append("<br><span style='color:#F5C04A'>Системный процесс — остановить и удалить из этого раздела нельзя</span>");
            row.add(Theme.htmlLabel(sub.toString(), 640, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            if (rowCb != null) Theme.bindRow(row, rowCb);
            Theme.onRightClick(row, me -> showMenu(c, me));
            Theme.addRow(connCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(conns.isEmpty() ? "Слушателей и соединений localhost не найдено." : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            connCard.add(l);
        }
        connCard.revalidate();
        connCard.repaint();
        revalidate();
        repaint();
        status.setText("Слушателей: " + countListening() + " · соединений: " + countEstablished() + " · выбрано: " + selected.size());
        updateButtons();
    }

    private void renderHistory() {
        histCard.removeAll();
        if (hist.isEmpty()) {
            JLabel l = Theme.plain("История localhost пока пуста — она заполняется автоматически при каждом обновлении списка слушателей.", 13.5f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(12, 0, 12, 0));
            histCard.add(l);
        }
        for (LocalHost.HistItem h : hist) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(8, 0, 8, 0));
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13px'>").append(esc(h.process)).append("</b>")
                    .append("<span style='color:#34D399'>  слушал порт ").append(h.port).append(" (").append(esc(h.proto)).append(")</span>");
            sub.append("<br><span style='color:#92A4BF'>Впервые замечен: ").append(esc(h.first)).append(" · последний раз: ").append(esc(h.last))
                    .append(" · замечено раз: ").append(h.count).append("</span>");
            if (!h.path.isEmpty()) sub.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>").append(esc(h.path)).append("</span>");
            row.add(Theme.htmlLabel(sub.toString(), 700, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.addRow(histCard, row);
        }
        histCard.revalidate();
        histCard.repaint();
    }

    private void renderQuarantine() {
        quarCard.removeAll();
        if (quar.isEmpty()) {
            JLabel l = Theme.plain("Карантин пуст. Файлы, отправленные сюда, можно вернуть на место или удалить навсегда.", 13.5f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(12, 0, 12, 0));
            quarCard.add(l);
        }
        for (LocalHost.QuarantineItem q : quar) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(8, 0, 8, 0));
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13px'>").append(esc(q.file.getFileName().toString())).append("</b>")
                    .append("<span style='color:#92A4BF'>  · ").append(Utils.bytes(q.size)).append(" · ").append(esc(q.when)).append("</span>");
            sub.append("<br><span style='color:#9FB3CE'>Исходный путь: </span><span style='font-family:Consolas;font-size:11.5px;color:#CBD5E1'>").append(esc(q.original)).append("</span>");
            row.add(Theme.htmlLabel(sub.toString(), 620, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            btns.setOpaque(false);
            Theme.PillButton back = small("Вернуть", Theme.ACCENT_DARK, Color.WHITE);
            back.addActionListener(e -> restoreQuarantine(q));
            Theme.PillButton del = small("Удалить навсегда", Theme.DANGER_DARK, Color.WHITE);
            del.addActionListener(e -> deleteQuarantine(q));
            btns.add(back);
            btns.add(del);
            row.add(btns, BorderLayout.EAST);
            Theme.addRow(quarCard, row);
        }
        quarCard.revalidate();
        quarCard.repaint();
    }

    private void renderBlocked() {
        List<LocalHost.BlockRule> rules = LocalHost.blockedRules();
        StringBuilder b = new StringBuilder();
        if (rules.isEmpty()) {
            b.append("<b>Запреты PC Care:</b> нет.");
        } else {
            b.append("<b>Запреты PC Care (брандмауэр Windows):</b> ").append(rules.size()).append(" — ");
            int i = 0;
            for (LocalHost.BlockRule r : rules) {
                if (i++ > 0) b.append("; ");
                b.append(esc(r.desc.isEmpty() ? r.name : r.desc));
                if (i >= 8) { b.append(" …"); break; }
            }
        }
        blockedLabel.setText(Theme.html(b.toString(), 760));
    }

    private static Theme.PillButton small(String text, Color bg, Color fg) {
        Theme.PillButton b = new Theme.PillButton(text, bg, fg);
        b.setBorder(new EmptyBorder(7, 11, 7, 11));
        b.setFont(Theme.font(Font.BOLD, 12.5f));
        return b;
    }

    private List<LocalHost.Conn> selectedConns() {
        List<LocalHost.Conn> res = new ArrayList<>();
        for (LocalHost.Conn c : conns) if (selected.contains(c.key()) && !LocalHost.protectedConn(c)) res.add(c);
        return res;
    }

    private List<String> selectedPaths() {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (LocalHost.Conn c : selectedConns()) {
            if (!c.path.isBlank()) {
                try { if (Files.isRegularFile(Path.of(c.path))) set.add(c.path); } catch (Exception ignored) {}
            }
        }
        return new ArrayList<>(set);
    }

    private void showMenu(LocalHost.Conn c, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        boolean prot = LocalHost.protectedConn(c);
        if (prot) {
            pm.add(Theme.item("Системный процесс — действия недоступны", null, false));
        } else {
            boolean marked = selected.contains(c.key());
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleConn(c.key())));
            pm.add(Theme.item("Остановить процесс", () -> killConns(List.of(c)), !busy));
            pm.add(Theme.item("В карантин (файл программы)", () -> quarantineConns(List.of(c)), !busy && !c.path.isBlank()));
            pm.add(Theme.item("Удалить файл (остановить процесс)", () -> deleteFilesOf(List.of(c)), !busy && !c.path.isBlank()));
            pm.add(Theme.menuSeparator());
            pm.add(Theme.item("Запретить вход (брандмауэр)", () -> blockConns(List.of(c)), !busy && c.listening()));
            pm.add(Theme.item("Запретить вход всем слушателям", () -> blockAll(), !busy));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Открыть папку с файлом", () -> openFolder(c), !c.path.isBlank()));
        pm.add(Theme.item("Копировать имя процесса", () -> Theme.copyText(c.procName)));
        pm.add(Theme.item("Копировать порт", () -> Theme.copyText(String.valueOf(c.localPort))));
        pm.add(Theme.item("Копировать путь к файлу", () -> Theme.copyText(c.path), !c.path.isBlank()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }

    private void toggleConn(String key) {
        JCheckBox cb = checks.get(key);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    private void openFolder(LocalHost.Conn c) {
        try {
            if (c.path.isBlank()) { Theme.info(this, "Папка", "Путь к файлу программы недоступен."); return; }
            Path f = Path.of(c.path);
            if (Files.exists(f)) new ProcessBuilder("explorer.exe", "/select," + f).start();
            else { Path d = f.getParent(); if (d != null && Files.isDirectory(d)) Desktop.getDesktop().open(d.toFile()); else Theme.info(this, "Папка", "Файл не найден: " + c.path); }
        } catch (Exception e) {
            Theme.info(this, "Папка", "Не удалось открыть: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ действия

    // ------------------------------------------------------------ визуальный результат операции

    private static String hex(Color c) {
        return String.format("#%06X", c.getRGB() & 0xFFFFFF);
    }

    /** Начать новую операцию: очистить список результата и показать строку «выполняется». */
    private void resultBegin(String title) {
        resultCard.removeAll();
        resultSummary.setText(Theme.html("<span style='color:#F5C04A'>⏳ " + esc(title) + "…</span>", 760));
        addResultRow("▶", "Операция: " + esc(title), Theme.TEXT);
        scrollResult();
    }

    private void resultProgress(String text) {
        resultSummary.setText(Theme.html("<span style='color:#F5C04A'>⏳ " + esc(text) + "…</span>", 760));
    }

    private void resultRow(boolean ok, String text) {
        addResultRow(ok ? "✔" : "✖", esc(text), ok ? new Color(0x34D399) : Theme.DANGER);
        scrollResult();
    }

    private void addResultRow(String icon, String htmlText, Color color) {
        JPanel row = Theme.rowPanel();
        row.setBorder(new EmptyBorder(5, 0, 5, 0));
        String html = "<span style='color:" + hex(color) + ";font-size:13px'><b>" + icon + "</b>  " + htmlText + "</span>";
        row.add(Theme.htmlLabel(html, 820, 12.5f, Theme.MUTED), BorderLayout.CENTER);
        Theme.addRow(resultCard, row);
        resultCard.revalidate();
        resultCard.repaint();
    }

    private void resultDone(String summary, boolean allOk) {
        resultSummary.setText(Theme.html("<span style='color:" + (allOk ? "#34D399" : "#F5C04A") + "'><b>"
                + (allOk ? "✔ Готово: " : "⚠ Завершено: ") + esc(summary) + "</b></span>", 760));
        scrollResult();
    }

    private void scrollResult() {
        SwingUtilities.invokeLater(() -> {
            try { resultScroll.getVerticalScrollBar().setValue(resultScroll.getVerticalScrollBar().getMaximum()); } catch (Exception ignored) {}
        });
    }

    /** Разбирает текстовый отчёт в строки результата ([OK] → ✔, ошибки → ✖/⚠). Возвращает {ok, err}. */
    private int[] applyLog(String log) {
        int ok = 0, err = 0;
        for (String line : Utils.lines(log)) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            if (l.startsWith("[OK]")) {
                ok++;
                resultRow(true, l.substring(4).trim());
            } else if (l.startsWith("[НЕТ]")) {
                ok++;
                resultRow(true, l.substring(5).trim() + " (уже отсутствует)");
            } else if (l.startsWith("[НУЖНЫ") || l.startsWith("[ВНИМАНИЕ]") || l.startsWith("[ПРОПУСК]") || l.startsWith("[ПРОПУЩЕНО]")) {
                err++;
                addResultRow("⚠", esc(l), Theme.WARN);
                scrollResult();
            } else {
                err++;
                String t = l.startsWith("[") && l.contains("]") ? l.substring(l.indexOf(']') + 1).trim() : l;
                resultRow(false, t);
            }
        }
        return new int[]{ok, err};
    }

    private void killSelected() {
        List<LocalHost.Conn> list = selectedConns();
        if (list.isEmpty()) { Theme.info(this, "Остановка процессов", "Отметьте флажками лишние слушатели (не системные) и повторите."); return; }
        killConns(list);
    }

    private void killConns(List<LocalHost.Conn> list) {
        if (busy) return;
        LinkedHashMap<Integer, String> procs = new LinkedHashMap<>();
        StringBuilder names = new StringBuilder();
        for (LocalHost.Conn c : list) {
            if (protectedConnLocked(c)) continue;
            procs.putIfAbsent(c.pid, c.procName.isEmpty() ? "PID " + c.pid : c.procName);
            if (names.length() < 600) names.append("• ").append(esc(c.procName)).append(" (PID ").append(c.pid).append(", порт ").append(c.localPort).append(")<br>");
        }
        if (procs.isEmpty()) return;
        String msg = "Будут остановлены процессы-слушатели локального хоста:<br><br>" + names
                + "<br>Это закроет их порты и подключения. Несохранённые данные этих программ могут быть потеряны.";
        if (!Theme.confirm(this, "Остановка процессов localhost", msg, "Остановить", true)) return;
        setBusy(true);
        status.setText("Остановка процессов…");
        resultBegin("Остановка процессов-слушателей: " + procs.size());
        Theme.async(() -> {
            int ok = 0, err = 0;
            for (Map.Entry<Integer, String> en : procs.entrySet()) {
                final String nm = en.getValue();
                final int pid = en.getKey();
                SwingUtilities.invokeLater(() -> resultProgress("Останавливаем: " + nm + " (PID " + pid + ")"));
                String log = WinProcs.kill(List.of(pid));
                boolean good = log.contains("[OK] PID " + pid);
                if (good) ok++; else err++;
                final boolean fg = good;
                final String line = good ? "Остановлен: " + nm + " (PID " + pid + ")"
                        : "Не удалось остановить: " + nm + " (PID " + pid + ") — " + log.replace("\n", " ").trim();
                SwingUtilities.invokeLater(() -> resultRow(fg, line));
            }
            final int fok = ok, ferr = err;
            AppData.history("Локальный хост: остановка процессов " + procs.keySet());
            SwingUtilities.invokeLater(() -> {
                resultDone("остановлено " + fok + " из " + procs.size() + (ferr > 0 ? ", ошибок: " + ferr : ""), ferr == 0);
                status.setText("Остановка завершена · " + fok + " из " + procs.size());
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private static boolean protectedConnLocked(LocalHost.Conn c) {
        return LocalHost.protectedConn(c);
    }

    private void quarantineSelected() {
        List<LocalHost.Conn> list = selectedConns();
        if (list.isEmpty()) { Theme.info(this, "Карантин", "Отметьте флажками слушателей, чьи файлы нужно отправить в карантин."); return; }
        quarantineConns(list);
    }

    private void quarantineConns(List<LocalHost.Conn> list) {
        if (busy) return;
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        StringBuilder names = new StringBuilder();
        for (LocalHost.Conn c : list) {
            if (c.path.isBlank()) continue;
            try {
                if (!Files.isRegularFile(Path.of(c.path))) continue;
                if (paths.add(c.path) && names.length() < 800) names.append("• ").append(esc(c.procName)).append("<br><span style='font-family:Consolas;font-size:11px;color:#8FA3C0'>").append(esc(c.path)).append("</span><br>");
            } catch (Exception ignored) {}
        }
        if (paths.isEmpty()) { Theme.info(this, "Карантин", "У выбранных программ нет доступных файлов на диске."); return; }
        String msg = "Переместить файлы в карантин (data\\quarantine)?<br><br>" + names
                + "<br>Файлы будут убраны из своих папок — программы по этим путям перестанут запускаться. Если программа сейчас работает, Windows может не дать переместить файл — сначала остановите её. Из карантина файл можно вернуть.";
        if (!Theme.confirm(this, "Карантин файлов", msg, "В карантин", false)) return;
        setBusy(true);
        status.setText("Перемещение в карантин…");
        resultBegin("Перемещение в карантин: " + paths.size());
        Theme.async(() -> {
            int ok = 0, err = 0;
            for (String p : paths) {
                final String fp = p;
                SwingUtilities.invokeLater(() -> resultProgress("В карантин: " + fp));
                String log = LocalHost.quarantineFiles(List.of(p), "локальный хост");
                boolean good = log.contains("[OK]");
                if (good) ok++; else err++;
                final boolean fg = good;
                final String line = good ? "В карантин: " + p : "Не удалось: " + log.trim().replace("\n", " ");
                SwingUtilities.invokeLater(() -> resultRow(fg, line));
            }
            final int fok = ok, ferr = err;
            SwingUtilities.invokeLater(() -> {
                resultDone("в карантин " + fok + " из " + paths.size() + (ferr > 0 ? ", ошибок: " + ferr : ""), ferr == 0);
                status.setText("Карантин: " + fok + " из " + paths.size());
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private void deleteFileSelected() {
        List<LocalHost.Conn> list = selectedConns();
        if (list.isEmpty()) { Theme.info(this, "Удаление файла", "Отметьте флажками слушателей, чьи файлы нужно удалить."); return; }
        deleteFilesOf(list);
    }

    private void deleteFilesOf(List<LocalHost.Conn> list) {
        if (busy) return;
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        LinkedHashMap<Integer, String> pids = new LinkedHashMap<>();
        StringBuilder names = new StringBuilder();
        for (LocalHost.Conn c : list) {
            if (c.path.isBlank()) continue;
            try {
                if (!Files.isRegularFile(Path.of(c.path))) continue;
                paths.add(c.path);
                pids.putIfAbsent(c.pid, c.procName.isEmpty() ? "PID " + c.pid : c.procName);
                if (names.length() < 800) names.append("• ").append(esc(c.procName)).append(" (PID ").append(c.pid).append(")<br><span style='font-family:Consolas;font-size:11px;color:#8FA3C0'>").append(esc(c.path)).append("</span><br>");
            } catch (Exception ignored) {}
        }
        if (paths.isEmpty()) { Theme.info(this, "Удаление файла", "У выбранных программ нет доступных файлов на диске."); return; }
        String msg = "Будут остановлены процессы и безвозвратно удалены их исполняемые файлы:<br><br>" + names
                + "<br><b>Восстановить эти файлы будет нельзя.</b> Если не уверены, используйте «В карантин» — оттуда файл можно вернуть.";
        if (!Theme.confirm(this, "Удаление файлов программ", msg, "Остановить и удалить", true)) return;
        setBusy(true);
        status.setText("Остановка и удаление файлов…");
        resultBegin("Остановка процессов и удаление файлов: " + paths.size());
        Theme.async(() -> {
            int ok = 0, err = 0;
            for (Map.Entry<Integer, String> en : pids.entrySet()) {
                final int pid = en.getKey();
                final String nm = en.getValue();
                SwingUtilities.invokeLater(() -> resultProgress("Останавливаем: " + nm + " (PID " + pid + ")"));
                String log = WinProcs.kill(List.of(pid));
                boolean good = log.contains("[OK] PID " + pid);
                if (!good) err++;
                final boolean fg = good;
                SwingUtilities.invokeLater(() -> resultRow(fg, (fg ? "Остановлен: " : "Не удалось остановить: ") + nm + " (PID " + pid + ")"));
            }
            try { Thread.sleep(800); } catch (InterruptedException ignored) {}
            for (String p : paths) {
                final String fp = p;
                SwingUtilities.invokeLater(() -> resultProgress("Удаляем файл: " + fp));
                try {
                    boolean deleted = Files.deleteIfExists(Path.of(p));
                    if (deleted) { ok++; AppData.history("Удалён файл слушателя localhost: " + p); }
                    else err++;
                    final boolean fd = deleted;
                    SwingUtilities.invokeLater(() -> resultRow(fd, fd ? "Файл удалён: " + fp : "Файл уже отсутствует: " + fp));
                } catch (Exception e) {
                    err++;
                    final String em = e.getMessage();
                    SwingUtilities.invokeLater(() -> resultRow(false, "Не удалось удалить: " + fp + " — " + em + " (возможно, файл используется)"));
                }
            }
            final int fok = ok, ferr = err;
            SwingUtilities.invokeLater(() -> {
                resultDone("удалено файлов " + fok + " из " + paths.size() + (ferr > 0 ? ", ошибок: " + ferr : ""), ferr == 0);
                status.setText("Удаление файлов завершено · удалено " + fok + " из " + paths.size());
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private void blockSelected() {
        List<LocalHost.Conn> list = selectedConns();
        if (list.isEmpty()) { Theme.info(this, "Запрет входа", "Отметьте флажками лишние слушатели, которым нужно запретить вход."); return; }
        blockConns(list);
    }

    private void blockConns(List<LocalHost.Conn> list) {
        if (busy) return;
        if (!Utils.isAdmin()) {
            Theme.info(this, "Нужны права администратора", "Создание правил брандмауэра требует прав администратора.<br>Закройте PC Care и запустите её через «PC Care (от администратора).exe» или «Запуск от имени администратора».");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (LocalHost.Conn c : list) {
            if (!c.listening()) continue;
            if (names.length() < 700) names.append("• ").append(esc(c.procName)).append(" — ").append(c.proto).append(" ").append(esc(c.localText())).append("<br>");
        }
        String msg = "Запретить входящие подключения к слушателям localhost (брандмауэр Windows)?<br><br>" + names
                + "<br>Будут созданы правила брандмауэра для портов и программ. <b>Важно:</b> брандмауэр Windows не фильтрует петлевые соединения 127.0.0.1 — правила закрывают порт для сети; чтобы закрыть и localhost, остановите программу кнопкой «Остановить выбранные».";
        if (!Theme.confirm(this, "Запрет входа", msg, "Запретить вход", false)) return;
        setBusy(true);
        status.setText("Создание правил брандмауэра…");
        resultBegin("Запрет входа (брандмауэр): " + list.size());
        Theme.async(() -> {
            String log = LocalHost.blockConnections(list);
            SwingUtilities.invokeLater(() -> {
                int[] c = applyLog(log);
                resultDone("создано правил: " + c[0] + (c[1] > 0 ? ", замечаний: " + c[1] : ""), c[1] == 0);
                status.setText("Запрет входа: правил " + c[0]);
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private void blockAll() {
        if (busy) return;
        List<LocalHost.Conn> listeners = new ArrayList<>();
        for (LocalHost.Conn c : conns) if (c.listening() && !LocalHost.protectedConn(c)) listeners.add(c);
        if (listeners.isEmpty()) { Theme.info(this, "Запрет входа", "Несистемных слушателей localhost сейчас нет."); return; }
        if (!Utils.isAdmin()) {
            Theme.info(this, "Нужны права администратора", "Создание правил брандмауэра требует прав администратора.<br>Запустите «PC Care (от администратора).exe».");
            return;
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (LocalHost.Conn c : listeners) names.add(c.procName + " (" + c.proto + " " + c.localPort + ")");
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (String n : names) { if (i++ > 0) sb.append(", "); sb.append(esc(n)); if (i >= 12) { sb.append(" …"); break; } }
        String msg = "Запретить вход в локальный хост: будут созданы правила брандмауэра для всех несистемных слушателей (" + listeners.size() + "):<br><br>"
                + sb + "<br><br><b>Важно:</b> правила брандмауэра закрывают порты для сети, но не фильтруют петлевые соединения 127.0.0.1. "
                + "Чтобы закрыть и localhost, отметьте лишние программы в списке и нажмите «Остановить выбранные» (или отключите их автозапуск в «Автозагрузке»). "
                + "Снять все запреты PC Care можно кнопкой «Снять все запреты PC Care».";
        if (!Theme.confirm(this, "Запрет входа в локальный хост", msg, "Запретить вход всем", true)) return;
        setBusy(true);
        status.setText("Запрет входа для всех слушателей…");
        resultBegin("Запрет входа в localhost: слушателей " + listeners.size());
        Theme.async(() -> {
            String log = LocalHost.blockConnections(listeners);
            SwingUtilities.invokeLater(() -> {
                int[] c = applyLog(log);
                resultDone("создано правил: " + c[0] + (c[1] > 0 ? ", замечаний: " + c[1] : ""), c[1] == 0);
                status.setText("Запрет входа: правил " + c[0]);
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private void unblockAll() {
        if (busy) return;
        if (LocalHost.blockedRules().isEmpty()) { Theme.info(this, "Запреты PC Care", "Запретов PC Care нет."); return; }
        if (!Theme.confirm(this, "Снятие запретов", "Снять все запреты входа, созданные PC Care (правила брандмауэра Windows)?", "Снять запреты", false)) return;
        setBusy(true);
        status.setText("Снятие запретов…");
        resultBegin("Снятие запретов PC Care");
        Theme.async(() -> {
            String log = LocalHost.unblockAll();
            SwingUtilities.invokeLater(() -> {
                int[] c = applyLog(log);
                resultDone("снято запретов: " + c[0] + (c[1] > 0 ? ", ошибок: " + c[1] : ""), c[1] == 0);
                status.setText("Снятие запретов: " + c[0]);
                setBusy(false);
                reload();
            });
        }, () -> setBusy(false));
    }

    private void clearHistory() {
        if (busy) return;
        String msg = "Очистить историю локального хоста (data\\localhost-history.log)?<br><br>Записи о том, какие программы слушали порты, будут удалены безвозвратно.";
        if (!Theme.confirm(this, "Очистка истории localhost", msg, "Очистить", true)) return;
        boolean ok = LocalHost.clearHistory();
        resultBegin("Очистка истории локального хоста");
        resultRow(ok, ok ? "История локального хоста очищена" : "Не удалось очистить историю локального хоста");
        resultDone(ok ? "история localhost очищена" : "ошибка очистки", ok);
        if (ok) AppData.history("Очищена история локального хоста");
        reload();
    }

    private void clearJournal() {
        if (busy) return;
        String msg = "Очистить журнал действий PC Care (data\\history.log)?<br><br>История действий программы будет удалена.";
        if (!Theme.confirm(this, "Очистка журнала действий", msg, "Очистить журнал", true)) return;
        boolean ok = LocalHost.clearJournal();
        journalArea.setText(ok ? "Журнал действий очищен." : "Не удалось очистить журнал.");
        resultBegin("Очистка журнала действий PC Care");
        resultRow(ok, ok ? "Журнал действий PC Care очищен" : "Не удалось очистить журнал действий");
        resultDone(ok ? "журнал действий очищен" : "ошибка очистки", ok);
        reload();
    }

    private void restoreQuarantine(LocalHost.QuarantineItem q) {
        if (!Theme.confirm(this, "Вернуть из карантина", "Вернуть файл на исходное место?<br><br><span style='font-family:Consolas;font-size:11.5px'>" + esc(q.original) + "</span>", "Вернуть", false)) return;
        String r = LocalHost.restoreQuarantine(q);
        boolean ok = r.startsWith("Файл возвращён");
        resultBegin("Возврат из карантина");
        resultRow(ok, r);
        resultDone(ok ? "файл возвращён на исходное место" : r, ok);
        reload();
    }

    private void deleteQuarantine(LocalHost.QuarantineItem q) {
        if (!Theme.confirm(this, "Удалить из карантина", "Удалить файл из карантина навсегда?<br><br><span style='font-family:Consolas;font-size:11.5px'>" + esc(q.original) + "</span><br><br>Восстановить его будет нельзя.", "Удалить навсегда", true)) return;
        String r = LocalHost.deleteQuarantine(q);
        boolean ok = r.startsWith("Файл удалён");
        resultBegin("Удаление из карантина");
        resultRow(ok, r);
        resultDone(ok ? "файл удалён из карантина" : r, ok);
        reload();
    }
}

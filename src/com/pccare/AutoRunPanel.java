package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Полная автозагрузка: реестр, Winlogon, папки, задачи планировщика, службы. */
@SuppressWarnings("serial")
public final class AutoRunPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField filterField = new JTextField();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton disableBtn = new Theme.PillButton("Отключить выбранное", Theme.DANGER_DARK, Color.WHITE);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(7);
    private final List<WinAuto.Entry> entries = new ArrayList<>();
    private boolean loaded = false, busy = false;

    public AutoRunPanel() {
        addL(Theme.screenHeader("🚀", "Автозагрузка",
                "Все места, откуда программы запускаются вместе с Windows: реестр Run/RunOnce, Winlogon, папки автозагрузки, задачи планировщика и автоматические службы."));
        gap(16);
        addL(Theme.tip("Жёлтая пометка «Внимание» — системный компонент, отключайте его, только если уверены. Красная «Файл не найден» — мёртвый элемент, его можно смело убирать. Замок — запись Winlogon, она только для просмотра. Перед отключением создаётся резервная копия в data\\backups рядом с программой; вернуть отключённое можно на вкладке «Резервные копии»."));
        gap(16);

        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по названию, команде или источнику");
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

        refreshBtn.addActionListener(e -> refresh());
        disableBtn.addActionListener(e -> disableSelected());
        disableBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(disableBtn);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 140));
        out.setText("Здесь появится результат отключения.");
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) refresh();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        if (b) disableBtn.setEnabled(false);
        else updateDisableButton();
    }

    private void refresh() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение всех источников автозагрузки…");
        Theme.async(() -> {
            List<WinAuto.Entry> list = WinAuto.list();
            preloadIcons(list);
            SwingUtilities.invokeLater(() -> {
                entries.clear();
                entries.addAll(list);
                Set<String> alive = new LinkedHashSet<>();
                for (WinAuto.Entry e : entries) if (!"winlogon".equals(e.kind)) alive.add(e.key());
                selected.retainAll(alive);
                renderList();
                loaded = true;
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shortKind(String kind) {
        switch (kind) {
            case "run": return "реестр";
            case "file": return "папка";
            case "task": return "задача";
            case "service": return "служба";
            case "winlogon": return "Winlogon";
            default: return kind;
        }
    }

    private static String iconSource(WinAuto.Entry e) {
        try {
            if (e.filePath != null && !e.filePath.isEmpty()) return e.filePath;
            if (e.target != null && e.target.contains("\\") && e.target.toLowerCase(Locale.ROOT).endsWith(".exe")) return e.target;
        } catch (Exception ignored) {}
        return null;
    }

    private static void preloadIcons(List<WinAuto.Entry> list) {
        List<String> s = new ArrayList<>();
        for (WinAuto.Entry e : list) {
            String p = iconSource(e);
            if (p != null) s.add(p);
        }
        AppIcons.preloadExe(s);
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (WinAuto.Entry e : entries) {
            String hay = ((e.name == null ? "" : e.name) + " " + (e.command == null ? "" : e.command) + " " + (e.source == null ? "" : e.source)).toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            String key = e.key();
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            JCheckBox rowCb = null;
            if ("winlogon".equals(e.kind)) {
                JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 13));
                lock.setForeground(Theme.MUTED);
                left.add(lock);
            } else {
                JCheckBox cb = Theme.check("", selected.contains(key));
                checks.put(key, cb);
                rowCb = cb;
                cb.addItemListener(ev -> {
                    if (cb.isSelected()) selected.add(key);
                    else selected.remove(key);
                    updateDisableButton();
                });
                left.add(cb);
            }
            String isrc = iconSource(e);
            JLabel appIcon = new JLabel(AppIcons.get(isrc == null ? "" : isrc, 26, e.name));
            appIcon.setToolTipText(isrc == null ? e.name : isrc);
            left.add(appIcon);
            row.add(left, BorderLayout.WEST);
            String cmd = e.command == null ? "" : e.command;
            if (cmd.length() > 130) cmd = cmd.substring(0, 129) + "…";
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>").append(esc(e.name)).append("</b><br>");
            sub.append("<span style='color:#8FA3C0'>").append(esc(e.source)).append("</span><br>");
            sub.append("<span style='font-family:Consolas;font-size:12px;color:#CBD5E1'>").append(esc(cmd.isEmpty() ? "(команда не указана)" : cmd)).append("</span>");
            if (e.targetMissing) {
                sub.append("<br><b style='color:#F87171'>").append("winlogon".equals(e.kind)
                        ? "Внимание: значение указывает на несуществующий файл — возможно повреждение или вредоносное изменение."
                        : "Файл не найден — элемент ссылается на отсутствующий файл, его можно безопасно отключить").append("</b>");
            } else if (e.systemHint) {
                String hint;
                switch (e.kind) {
                    case "winlogon": hint = "Системная запись входа в Windows — только для просмотра, не отключается"; break;
                    case "task": hint = "Системная задача Windows — отключайте, только если уверены"; break;
                    case "service": hint = "Служба запускается автоматически вместе с Windows — отключайте, только если уверены, что она не нужна"; break;
                    default: hint = "Внимание: похоже на системный компонент — отключайте, только если уверены";
                }
                sub.append("<br><span style='color:#F5C04A'>").append(hint).append("</span>");
            }
            row.add(Theme.htmlLabel(sub.toString(), 660, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            if (rowCb != null) Theme.bindRow(row, rowCb);
            Theme.onRightClick(row, me -> showMenu(e, me));
            Theme.addRow(listCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(entries.isEmpty() ? "Элементы автозагрузки не найдены." : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        int system = 0;
        for (WinAuto.Entry e : entries) if (e.systemHint) system++;
        status.setText("Всего: " + entries.size() + " · системных: " + system + " · выбрано: " + selected.size());
        updateDisableButton();
    }

    private void updateDisableButton() {
        if (busy) { disableBtn.setEnabled(false); return; }
        int n = 0;
        for (WinAuto.Entry e : entries) if (!"winlogon".equals(e.kind) && selected.contains(e.key())) n++;
        disableBtn.setEnabled(n > 0);
        disableBtn.setText(n > 0 ? "Отключить выбранное (" + n + ")" : "Отключить выбранное");
    }

    private void disableSelected() {
        if (busy) return;
        List<WinAuto.Entry> listToDisable = new ArrayList<>();
        for (WinAuto.Entry e : entries) {
            if (selected.contains(e.key()) && !"winlogon".equals(e.kind)) listToDisable.add(e);
        }
        disableEntries(listToDisable);
    }

    private void disableEntries(List<WinAuto.Entry> listToDisable) {
        if (busy) return;
        final List<WinAuto.Entry> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        boolean hasSystem = false;
        for (WinAuto.Entry e : listToDisable) {
            if ("winlogon".equals(e.kind)) continue;
            chosen.add(e);
            if (e.systemHint) hasSystem = true;
            if (list.length() < 1500) {
                list.append("• ").append(esc(e.name)).append(" <span style='color:#8FA3C0'>(").append(shortKind(e.kind)).append(")</span>")
                        .append(e.targetMissing ? " — <span style='color:#F87171'>файл не найден</span>" : "").append("<br>");
            }
        }
        if (chosen.isEmpty()) return;
        String msg = "Будет отключено элементов автозагрузки: <b>" + chosen.size() + "</b><br><br>" + list
                + (hasSystem ? "<br><b style='color:#F5C04A'>Внимание: среди выбранных есть системные компоненты.</b> Отключайте их, только если уверены, что они не нужны.<br>" : "")
                + "<br>Перед отключением создаётся резервная копия в data\\backups рядом с программой (записи реестра — в .reg, задачи — в XML, службы — с прежним типом запуска). Вернуть отключённое можно на вкладке «Резервные копии».";
        if (!Theme.confirm(this, "Отключение автозагрузки", msg, "Отключить", true)) return;

        setBusy(true);
        status.setText("Отключение…");
        out.setText("Отключение элементов автозагрузки…\n");
        Theme.async(() -> {
            Path session = Utils.newBackupSession("автозагрузка");
            StringBuilder log = new StringBuilder();
            int ok = 0;
            for (WinAuto.Entry e : chosen) {
                String err = WinAuto.disable(e, session);
                if (err == null) { ok++; log.append("[OK] ").append(e.name).append(" — отключено\n"); }
                else log.append("[ОШИБКА] ").append(e.name).append(" — ").append(err).append("\n");
            }
            List<WinAuto.Entry> fresh = WinAuto.list();
            preloadIcons(fresh);
            final String logText = log.toString();
            final int okCount = ok;
            SwingUtilities.invokeLater(() -> {
                entries.clear();
                entries.addAll(fresh);
                selected.clear();
                renderList();
                out.setText("Отключено: " + okCount + " из " + chosen.size() + "\nРезервная копия: " + session + "\n\n" + logText);
                status.setText("Готово: отключено " + okCount + " из " + chosen.size() + " · всего: " + entries.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void toggleKey(String key) {
        JCheckBox cb = checks.get(key);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Путь к файлу, который можно показать в проводнике (файл автозагрузки или программа). */
    private static Path locationOf(WinAuto.Entry e) {
        try {
            if (e.filePath != null && !e.filePath.isEmpty()) return Path.of(e.filePath);
            if (e.target != null && e.target.contains("\\")) return Path.of(e.target);
        } catch (Exception ignored) {}
        return null;
    }

    private void openLocation(WinAuto.Entry e) {
        Path f = locationOf(e);
        if (f == null) { Theme.info(this, "Расположение", "Для этого элемента не указан путь к файлу."); return; }
        try {
            if (java.nio.file.Files.exists(f)) {
                new ProcessBuilder("explorer.exe", "/select," + f).start();
            } else {
                Path dir = f.getParent();
                if (dir != null && java.nio.file.Files.isDirectory(dir)) Desktop.getDesktop().open(dir.toFile());
                else Theme.info(this, "Расположение", "Файл не найден: " + f);
            }
        } catch (Exception ex) {
            Theme.info(this, "Расположение", "Не удалось открыть папку: " + ex.getMessage());
        }
    }

    /** Контекстное меню строки автозагрузки (правая кнопка мыши). */
    private void showMenu(WinAuto.Entry e, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        String key = e.key();
        boolean winlogon = "winlogon".equals(e.kind);
        if (winlogon) {
            pm.add(Theme.item("Запись Winlogon — только для просмотра", null, false));
        } else {
            boolean marked = selected.contains(key);
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleKey(key)));
            pm.add(Theme.item("Отключить элемент", () -> disableEntries(List.of(e)), !busy));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Открыть папку с файлом", () -> openLocation(e), !winlogon && locationOf(e) != null));
        pm.add(Theme.item("Копировать команду", () -> Theme.copyText(e.command), e.command != null && !e.command.isEmpty()));
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(e.name)));
        pm.add(Theme.item("Копировать источник", () -> Theme.copyText(e.source), e.source != null && !e.source.isEmpty()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

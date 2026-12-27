package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Экран очистки мусора: скан категорий, предпросмотр, очистка с подтверждением. */
@SuppressWarnings("serial")
public final class JunkPanel extends Page implements Screen {
    private final List<Windows.JunkCategory> cats = Windows.junkCategories();
    private final Map<String, Windows.JunkCategory> byId = new LinkedHashMap<>();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Map<String, JLabel> sizes = new LinkedHashMap<>();
    private final Theme.PillButton scanBtn = new Theme.PillButton("Сканировать", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton cleanBtn = new Theme.PillButton("Очистить выбранное", Theme.ACCENT_DARK, Color.WHITE);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(7);
    private boolean scanned = false, busy = false;

    public JunkPanel() {
        addL(Theme.screenHeader("🧹", "Очистка мусора",
                "Отметьте категории и нажмите «Сканировать» — программа посчитает размер каждой. Удаление начнётся только после подтверждения."));
        gap(16);
        addL(Theme.tip("Программа удаляет файлы только из перечисленных ниже папок — личные документы, фотографии и рабочий стол не затрагиваются. Файлы, которые сейчас используются программами, будут пропущены — это нормально."));
        gap(16);

        Theme.RoundedPanel card = Theme.listCard();
        for (Windows.JunkCategory c : cats) {
            byId.put(c.id, c);
            JCheckBox cb = Theme.check(c.title, c.defaultChecked);
            checks.put(c.id, cb);
            JLabel size = new JLabel("—");
            size.setFont(Theme.font(Font.BOLD, 13.5f));
            size.setForeground(Theme.TEXT);
            size.setHorizontalAlignment(SwingConstants.RIGHT);
            sizes.put(c.id, size);

            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            row.add(cb, BorderLayout.WEST);
            String note = c.note + (c.needsAdmin ? " <b style='color:#F5C04A'>Нужны права администратора.</b>" : "");
            row.add(Theme.htmlLabel(note, 430, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            row.add(size, BorderLayout.EAST);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showMenu(c, me));
            Theme.addRow(card, row);

            cb.addItemListener(e -> updateCleanButton());
        }
        addL(card);
        gap(14);

        scanBtn.addActionListener(e -> scan());
        cleanBtn.addActionListener(e -> cleanSelected());
        cleanBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(scanBtn);
        actions.add(cleanBtn);
        actions.add(status);
        addL(actions);
        gap(10);

        addL(Theme.outputCard(out, 150));
        out.setText("Здесь появится результат очистки.");
    }

    @Override
    public void onShown() {
        if (!scanned && !busy) scan();
    }

    private void setBusy(boolean b) {
        busy = b;
        scanBtn.setEnabled(!b);
        if (b) cleanBtn.setEnabled(false);
        else updateCleanButton();
    }

    private void scan() {
        if (busy) return;
        setBusy(true);
        status.setText("Сканирование…");
        for (JLabel l : sizes.values()) l.setText("…");
        Theme.async(() -> {
            for (Windows.JunkCategory c : cats) Windows.measure(c);
        }, () -> {
            for (Windows.JunkCategory c : cats) {
                JLabel l = sizes.get(c.id);
                if (l == null) continue;
                if (c.size > 0) l.setText(Utils.bytes(c.size) + (c.files > 0 ? " · " + c.files + " ф." : ""));
                else l.setText("пусто");
            }
            long total = 0;
            int nonEmpty = 0;
            for (Windows.JunkCategory c : cats) {
                if (c.size > 0) { total += c.size; nonEmpty++; }
            }
            status.setText("Найдено мусора: " + Utils.bytes(total) + " в " + nonEmpty + " категориях");
            scanned = true;
            setBusy(false);
        });
    }

    private void updateCleanButton() {
        if (busy) { cleanBtn.setEnabled(false); return; }
        int n = 0;
        long sum = 0;
        for (Windows.JunkCategory c : cats) {
            JCheckBox cb = checks.get(c.id);
            if (cb != null && cb.isSelected()) { n++; sum += c.size; }
        }
        cleanBtn.setEnabled(n > 0);
        cleanBtn.setText(n > 0 ? "Очистить выбранное · " + Utils.bytes(sum) : "Очистить выбранное");
    }

    private void cleanSelected() {
        if (busy) return;
        List<Windows.JunkCategory> listToClean = new ArrayList<>();
        for (Windows.JunkCategory c : cats) {
            JCheckBox cb = checks.get(c.id);
            if (cb != null && cb.isSelected()) listToClean.add(c);
        }
        cleanCategories(listToClean);
    }

    private void cleanCategories(List<Windows.JunkCategory> listToClean) {
        if (busy) return;
        final List<Windows.JunkCategory> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        long sum = 0;
        for (Windows.JunkCategory c : listToClean) {
            if (c == null) continue;
            chosen.add(c);
            list.append("• ").append(c.title).append(" — ").append(Utils.bytes(c.size)).append("<br>");
            sum += c.size;
        }
        if (chosen.isEmpty()) return;
        String msg = "Будет удалён мусор в выбранных категориях:<br><br>" + list
                + "<br><b>Всего: " + Utils.bytes(sum) + ".</b><br><br>"
                + "Файлы, которые используются программами, будут пропущены. Личные документы и рабочий стол не затрагиваются.";
        if (!Theme.confirm(this, "Очистка мусора", msg, "Очистить", false)) return;

        setBusy(true);
        status.setText("Очистка…");
        out.setText("Очистка выбранных категорий…\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder("Очистка выбранных категорий\n\n");
            long freed = 0;
            int deleted = 0, skipped = 0;
            for (Windows.JunkCategory c : chosen) {
                Windows.CleanResult r = Windows.clean(c);
                freed += r.freed();
                deleted += r.deleted();
                skipped += r.skipped();
                log.append("• ").append(c.title).append(": освобождено ").append(Utils.bytes(r.freed()));
                if (r.deleted() > 0) log.append(", удалено файлов ").append(r.deleted());
                if (r.skipped() > 0) log.append(", пропущено (заняты) ").append(r.skipped());
                if (r.message() != null && !r.message().isBlank()) log.append(" — ").append(r.message());
                log.append("\n");
            }
            for (Windows.JunkCategory c : cats) Windows.measure(c);
            final String logText = log.toString();
            final long fFreed = freed;
            final int fDel = deleted, fSkip = skipped;
            SwingUtilities.invokeLater(() -> {
                out.setText("Освобождено: " + Utils.bytes(fFreed) + "\nУдалено файлов: " + fDel
                        + "\nПропущено (используются): " + fSkip + "\n\n" + logText);
                status.setText("Готово: освобождено " + Utils.bytes(fFreed));
                AppData.history("Очистка мусора: освобождено " + Utils.bytes(fFreed) + ", удалено файлов " + fDel + ", пропущено " + fSkip);
                scanned = true;
                setBusy(false);
            });
        }, () -> {});
    }

    private void toggleCategory(String id) {
        JCheckBox cb = checks.get(id);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Контекстное меню категории мусора (правая кнопка мыши). */
    private void showMenu(Windows.JunkCategory c, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        JCheckBox cb = checks.get(c.id);
        boolean marked = cb != null && cb.isSelected();
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleCategory(c.id)));
        pm.add(Theme.item("Очистить категорию…", () -> {
            if (!marked && cb != null) cb.setSelected(true);
            cleanCategories(List.of(c));
        }, !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Сканировать все категории", () -> scan(), !busy));
        pm.add(Theme.item("Копировать название категории", () -> Theme.copyText(c.title)));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

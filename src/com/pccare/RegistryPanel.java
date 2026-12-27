package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Экран реестра: поиск и удаление только явно «мёртвых» записей, с экспортом в .reg. */
@SuppressWarnings("serial")
public final class RegistryPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final Map<Windows.OrphanEntry, JCheckBox> checks = new LinkedHashMap<>();
    private final Theme.PillButton scanBtn = new Theme.PillButton("Сканировать реестр", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить выбранные", Theme.DANGER_DARK, Color.WHITE);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(7);
    private boolean busy = false, scanned = false;
    private List<Windows.OrphanEntry> orphans = new ArrayList<>();

    public RegistryPanel() {
        addL(Theme.screenHeader("🔧", "Реестр",
                "Осторожная проверка реестра: ищем только явно «мёртвые» записи, которые ни на что не указывают."));
        gap(16);
        addL(Theme.tip("«Чистка реестра» здесь устроена безопасно: проверяются только два вида записей — элементы автозагрузки, которые ссылаются на несуществующие файлы, и записи об удалённых программах, у которых не осталось ни папки установки, ни деинсталлятора. Живые записи и системный реестр не затрагиваются. Перед удалением каждая запись экспортируется в .reg-файл, так что её можно вернуть."));
        gap(16);

        scanBtn.addActionListener(e -> scan());
        removeBtn.addActionListener(e -> removeSelected());
        removeBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(scanBtn);
        actions.add(removeBtn);
        actions.add(status);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 140));
        out.setText("Здесь появится результат удаления записей.");
    }

    @Override
    public void onShown() {
        if (!scanned && !busy) scan();
    }

    private void setBusy(boolean b) {
        busy = b;
        scanBtn.setEnabled(!b);
        if (b) removeBtn.setEnabled(false);
        else updateRemoveButton();
    }

    private void scan() {
        if (busy) return;
        setBusy(true);
        status.setText("Сканирование реестра… это может занять до минуты");
        Theme.async(() -> {
            Windows.ScanResult res = Windows.scanRegistryOrphans();
            preloadIcons(res.orphans);
            SwingUtilities.invokeLater(() -> {
                render(res);
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void render(Windows.ScanResult res) {
        orphans = res.orphans;
        listCard.removeAll();
        checks.clear();
        if (orphans.isEmpty()) {
            JLabel l = Theme.plain("Проблемных записей не найдено — реестр в порядке.", 14f, Theme.ACCENT);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        }
        for (Windows.OrphanEntry o : orphans) {
            JCheckBox cb = Theme.check("", false);
            checks.put(o, cb);
            cb.addItemListener(ev -> updateRemoveButton());

            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            left.add(cb);
            String isrc = iconSource(o);
            left.add(new JLabel(AppIcons.get(isrc == null ? "" : isrc, 24, o.name)));
            row.add(left, BorderLayout.WEST);

            String name = o.name.length() > 52 ? o.name.substring(0, 51) + "…" : o.name;
            String sub = "<b style='color:#E8EEF8'>" + esc(name) + "</b><br>"
                    + "<span style='color:#92A4BF'>" + esc(o.detail) + "</span><br>"
                    + "<span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>" + esc(o.location) + "</span>";
            row.add(Theme.htmlLabel(sub, 520, 12.5f, Theme.MUTED), BorderLayout.CENTER);

            JLabel badge = Theme.plain("run".equals(o.kind) ? "Автозагрузка" : "Программа", 12f, Theme.MUTED);
            badge.setHorizontalAlignment(SwingConstants.RIGHT);
            row.add(badge, BorderLayout.EAST);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showMenu(o, me));
            Theme.addRow(listCard, row);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        status.setText("Проверено записей: " + res.checkedCount + " · найдено проблемных: " + orphans.size());
        updateRemoveButton();
    }

    private static String iconSource(Windows.OrphanEntry o) {
        try {
            String exe = WinAuto.parseExePath(o.command);
            if (exe != null && exe.contains("\\") && Files.exists(Path.of(exe))) return exe;
        } catch (Exception ignored) {}
        return null;
    }

    private static void preloadIcons(List<Windows.OrphanEntry> list) {
        List<String> s = new ArrayList<>();
        for (Windows.OrphanEntry o : list) {
            String p = iconSource(o);
            if (p != null) s.add(p);
        }
        AppIcons.preloadExe(s);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void updateRemoveButton() {
        if (busy) { removeBtn.setEnabled(false); return; }
        int n = 0;
        for (JCheckBox cb : checks.values()) if (cb.isSelected()) n++;
        removeBtn.setEnabled(n > 0);
        removeBtn.setText(n > 0 ? "Удалить выбранные (" + n + ")" : "Удалить выбранные");
    }

    private void removeSelected() {
        if (busy) return;
        List<Windows.OrphanEntry> listToRemove = new ArrayList<>();
        for (Map.Entry<Windows.OrphanEntry, JCheckBox> en : checks.entrySet()) {
            if (en.getValue().isSelected()) listToRemove.add(en.getKey());
        }
        removeEntries(listToRemove);
    }

    private void removeEntries(List<Windows.OrphanEntry> listToRemove) {
        if (busy) return;
        final List<Windows.OrphanEntry> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        for (Windows.OrphanEntry o : listToRemove) {
            if (o == null) continue;
            chosen.add(o);
            String nm = o.name.length() > 60 ? o.name.substring(0, 59) + "…" : o.name;
            list.append("• ").append(esc(nm)).append("<br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будут удалены отмеченные «мёртвые» записи реестра: <b>" + chosen.size() + "</b><br><br>" + list
                + "<br>Перед удалением каждая запись экспортируется в .reg-файл в папку data\\backups рядом с программой. "
                + "Если резервная копия не создастся, запись останется без изменений. Продолжить?";
        if (!Theme.confirm(this, "Удаление записей реестра", msg, "Удалить", true)) return;

        setBusy(true);
        status.setText("Удаление записей…");
        out.setText("Удаление отмеченных записей реестра…\n");
        Theme.async(() -> {
            Path session = Utils.newBackupSession("реестр");
            StringBuilder log = new StringBuilder();
            int ok = 0;
            for (Windows.OrphanEntry o : chosen) {
                String err = Windows.removeOrphan(o, session);
                String nm = o.name.length() > 50 ? o.name.substring(0, 49) + "…" : o.name;
                if (err == null) { ok++; log.append("[OK] ").append(nm).append(" — удалено\n"); }
                else log.append("[ОШИБКА] ").append(nm).append(" — ").append(err).append("\n");
            }
            Windows.ScanResult fresh = Windows.scanRegistryOrphans();
            preloadIcons(fresh.orphans);
            final String logText = log.toString();
            final int okCount = ok;
            SwingUtilities.invokeLater(() -> {
                render(fresh);
                out.setText("Удалено записей: " + okCount + " из " + chosen.size()
                        + "\nРезервная копия: " + session + "\n\n" + logText);
                AppData.history("Удалено мёртвых записей реестра: " + okCount + " из " + chosen.size());
                status.setText("Готово: удалено " + okCount + " из " + chosen.size()
                        + " · проверено записей: " + fresh.checkedCount);
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void toggleEntry(Windows.OrphanEntry o) {
        JCheckBox cb = checks.get(o);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Контекстное меню строки реестра (правая кнопка мыши). */
    private void showMenu(Windows.OrphanEntry o, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        boolean marked = checks.containsKey(o) && checks.get(o).isSelected();
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleEntry(o)));
        pm.add(Theme.item("Удалить запись…", () -> removeEntries(List.of(o)), !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать расположение", () -> Theme.copyText(o.location), o.location != null && !o.location.isEmpty()));
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(o.name)));
        pm.add(Theme.item("Копировать команду", () -> Theme.copyText(o.command), o.command != null && !o.command.isEmpty()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

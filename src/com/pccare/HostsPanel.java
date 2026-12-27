package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Экран файла hosts: просмотр, удаление отдельных строк, сброс к стандартному. */
@SuppressWarnings("serial")
public final class HostsPanel extends Page implements Screen {
    private final JTextArea preview = Theme.outputArea(11);
    private final Theme.RoundedPanel entriesCard = Theme.listCard();
    private final Map<Integer, JCheckBox> checks = new LinkedHashMap<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить отмеченные строки", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton resetBtn = new Theme.PillButton("Сбросить к стандартному", new Color(0x2A3A57), Theme.TEXT);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(6);
    private Windows.HostsFile current;
    private boolean busy = false;

    public HostsPanel() {
        addL(Theme.screenHeader("🌐", "Файл hosts",
                "Файл hosts сопоставляет доменные имена IP-адресам. Некоторые программы (и вирусы) прописывают туда лишние строки, чтобы перенаправлять сайты."));
        gap(16);
        addL(Theme.tip("Стандартные записи localhost защищены от удаления. Перед любым изменением файл hosts целиком сохраняется в резервную копию, поэтому всё можно вернуть. Для записи файла нужны права администратора."));
        gap(16);

        refreshBtn.addActionListener(e -> load());
        removeBtn.addActionListener(e -> removeSelected());
        resetBtn.addActionListener(e -> resetToDefault());
        removeBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(removeBtn);
        actions.add(resetBtn);
        actions.add(status);
        addL(actions);
        gap(14);

        addL(Theme.h2("Содержимое файла hosts"));
        gap(8);
        addL(Theme.outputCard(preview, 190));
        gap(16);

        addL(Theme.h2("Записи файла"));
        gap(8);
        addL(entriesCard);
        gap(14);

        addL(Theme.h2("Результат"));
        gap(8);
        addL(Theme.outputCard(out, 90));
        out.setText("Здесь появится результат изменения файла hosts.");
    }

    @Override
    public void onShown() {
        if (!busy) load();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        resetBtn.setEnabled(!b);
        if (b) removeBtn.setEnabled(false);
        else updateRemoveButton();
    }

    private void load() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение файла hosts…");
        Theme.async(() -> {
            Windows.HostsFile hf = Windows.readHosts();
            SwingUtilities.invokeLater(() -> {
                current = hf;
                render();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void render() {
        entriesCard.removeAll();
        checks.clear();
        if (current == null) return;
        if (current.error != null) {
            preview.setText(current.error);
            JLabel l = Theme.plain(current.error, 14f, Theme.DANGER);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            entriesCard.add(l);
            status.setText("Файл не прочитан");
        } else {
            preview.setText(current.rawText.isEmpty() ? "(файл пуст)" : current.rawText);
            preview.setCaretPosition(0);
            int extra = 0;
            for (Windows.HostEntry e : current.entries) {
                JPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(9, 0, 9, 0));
                if (e.standard()) {
                    JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 13));
                    lock.setForeground(Theme.MUTED);
                    row.add(lock, BorderLayout.WEST);
                    row.add(Theme.htmlLabel("<span style='font-family:Consolas;color:#92A4BF'>" + esc(e.content())
                            + "</span> <span style='color:#6F83A0'>— стандартная запись, защищена</span>", 560, 13f, Theme.MUTED), BorderLayout.CENTER);
                } else {
                    extra++;
                    JCheckBox cb = Theme.check("Строка " + (e.lineIndex() + 1), false);
                    checks.put(e.lineIndex(), cb);
                    cb.addItemListener(ev -> updateRemoveButton());
                    row.add(cb, BorderLayout.WEST);
                    row.add(Theme.htmlLabel("<span style='font-family:Consolas;color:#E8EEF8'>" + esc(e.content()) + "</span>", 560, 13f, Theme.TEXT), BorderLayout.CENTER);
                    final Windows.HostEntry he = e;
                    Theme.bindRow(row, cb);
                    Theme.onRightClick(row, me -> showMenu(he, me));
                }
                Theme.addRow(entriesCard, row);
            }
            if (current.entries.isEmpty()) {
                JLabel l = Theme.plain("В файле hosts нет активных записей — только комментарии или пустые строки.", 14f, Theme.MUTED);
                l.setAlignmentX(Component.LEFT_ALIGNMENT);
                l.setBorder(new EmptyBorder(14, 0, 14, 0));
                entriesCard.add(l);
            }
            status.setText("Записей: " + current.entries.size() + " · лишних: " + extra);
        }
        entriesCard.revalidate();
        entriesCard.repaint();
        revalidate();
        repaint();
        updateRemoveButton();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void updateRemoveButton() {
        if (busy) { removeBtn.setEnabled(false); return; }
        int n = 0;
        for (JCheckBox cb : checks.values()) if (cb.isSelected()) n++;
        removeBtn.setEnabled(n > 0);
        removeBtn.setText(n > 0 ? "Удалить отмеченные строки (" + n + ")" : "Удалить отмеченные строки");
    }

    private void removeSelected() {
        if (busy || current == null || current.error != null) return;
        Set<Integer> idx = new LinkedHashSet<>();
        for (Map.Entry<Integer, JCheckBox> en : checks.entrySet()) {
            if (en.getValue().isSelected()) idx.add(en.getKey());
        }
        if (idx.isEmpty()) return;
        String msg = "Будет удалено строк из файла hosts: <b>" + idx.size() + "</b>.<br><br>"
                + "Сначала файл hosts целиком сохраняется в резервную копию (data\\backups рядом с программой). "
                + "Затем удаляются только отмеченные строки — комментарии и остальные записи остаются как были.";
        if (!Theme.confirm(this, "Очистка файла hosts", msg, "Удалить строки", true)) return;
        apply(idx, false);
    }

    private void resetToDefault() {
        if (busy || current == null || current.error != null) return;
        String msg = "Файл hosts будет заменён стандартным:<br><br>"
                + "<span style='font-family:Consolas;color:#92A4BF'>127.0.0.1 localhost<br>::1 localhost</span><br><br>"
                + "Все добавленные строки и комментарии будут удалены. Сначала файл сохраняется в резервную копию, так что всё можно вернуть.";
        if (!Theme.confirm(this, "Сброс файла hosts", msg, "Сбросить к стандартному", true)) return;
        apply(Set.of(), true);
    }

    private void apply(Set<Integer> removeIdx, boolean reset) {
        final Windows.HostsFile hf = current;
        setBusy(true);
        status.setText("Запись файла hosts…");
        Theme.async(() -> {
            Path session = Utils.newBackupSession("hosts");
            String bakErr = null;
            try {
                Windows.backupHosts(session);
            } catch (Exception e) {
                bakErr = e.getMessage();
            }
            final String err;
            if (bakErr != null) {
                err = "Не удалось создать резервную копию: " + bakErr + ". Файл hosts не изменён.";
            } else {
                String content = Windows.buildHostsContent(hf.rawLines, removeIdx, reset);
                err = Windows.writeHosts(content);
                if (err == null) {
                    Utils.appendLog(session, reset ? "Файл hosts сброшен к стандартному (копия: hosts-backup.txt)"
                            : "Удалено строк из hosts: " + removeIdx.size() + " (копия: hosts-backup.txt)");
                }
            }
            Windows.HostsFile fresh = Windows.readHosts();
            SwingUtilities.invokeLater(() -> {
                current = fresh;
                render();
                if (err == null) {
                    out.setText((reset ? "Файл hosts сброшен к стандартному." : "Удалено строк: " + removeIdx.size() + ".")
                            + "\nРезервная копия: " + session);
                    status.setText("Готово · резервная копия сохранена");
                    AppData.history(reset ? "Файл hosts сброшен к стандартному" : "Из файла hosts удалено строк: " + removeIdx.size());
                } else {
                    out.setText("Ошибка: " + err);
                    status.setText("Файл hosts не изменён");
                    Theme.info(this, "Файл hosts не изменён", err);
                }
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void toggleHostLine(int lineIndex) {
        JCheckBox cb = checks.get(lineIndex);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Контекстное меню строки файла hosts (правая кнопка мыши). */
    private void showMenu(Windows.HostEntry he, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        int line = he.lineIndex();
        boolean marked = checks.containsKey(line) && checks.get(line).isSelected();
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить строку", () -> toggleHostLine(line)));
        pm.add(Theme.item("Удалить строку…", () -> {
            JCheckBox cb = checks.get(line);
            if (cb != null && !cb.isSelected()) cb.setSelected(true);
            removeSelected();
        }, !busy && current != null && current.error == null));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать строку", () -> Theme.copyText(he.content())));
        pm.add(Theme.item("Копировать номер строки", () -> Theme.copyText(String.valueOf(line + 1))));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Резервные копии, журнал действий и портативные данные программы. */
@SuppressWarnings("serial")
public final class BackupsPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JLabel dataLabel = Theme.htmlLabel("", 760, 12.5f, Theme.MUTED);
    private final JTextArea historyArea = Theme.outputArea(8);
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить список", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton openRootBtn = new Theme.PillButton("Открыть папку данных", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton wipeBtn = new Theme.PillButton("Стереть временные файлы", new Color(0x2A3A57), Theme.TEXT);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(6);
    private boolean busy = false;

    public BackupsPanel() {
        addL(Theme.screenHeader("💾", "Резервные копии и журнал",
                "Программа портативная: все резервные копии, журнал действий и временные файлы хранятся только в её папке data. Вне своей папки программа следов не оставляет."));
        gap(16);
        addL(Theme.tip("Перед изменением hosts, автозагрузки, реестра, PATH, приложений и следов программ создаётся копия в data\\backups. Временные файлы программы автоматически удаляются при выходе, а журнал действий остаётся только здесь. Отсюда же можно всё восстановить."));
        gap(12);
        addL(dataLabel);
        gap(10);

        refreshBtn.addActionListener(e -> refresh());
        openRootBtn.addActionListener(e -> openFolder(AppData.dataDir()));
        wipeBtn.addActionListener(e -> wipeTemp());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(openRootBtn);
        actions.add(wipeBtn);
        actions.add(status);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(16);
        addL(Theme.h2("Журнал действий"));
        gap(8);
        addL(Theme.outputCard(historyArea, 150));
        gap(14);
        addL(Theme.h2("Результат восстановления"));
        gap(8);
        addL(Theme.outputCard(out, 90));
        out.setText("Здесь появится результат восстановления.");
    }

    @Override
    public void onShown() {
        refresh();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void refresh() {
        dataLabel.setText(Theme.html("Папка программы: <b>" + esc(AppData.home().toString()) + "</b><br>"
                + "Данные (копии, журнал, временные файлы): <b>" + esc(AppData.dataDir().toString()) + "</b>", 760));
        List<String> hist = AppData.readHistory(200);
        if (hist.isEmpty()) {
            historyArea.setText("Журнал пуст — здесь появятся действия программы (очистка, отключение автозагрузки, удаление программ и т. д.).");
        } else {
            StringBuilder sb = new StringBuilder();
            for (String l : hist) sb.append(l).append("\n");
            historyArea.setText(sb.toString());
            historyArea.setCaretPosition(historyArea.getDocument().getLength());
        }
        renderList();
    }

    private void wipeTemp() {
        int n = AppData.cleanupTemp();
        out.setText("Временные файлы программы удалены: " + n + " объектов.\nПапка: " + AppData.tempDir());
    }

    private static Theme.PillButton small(String text, Color bg, Color fg) {
        Theme.PillButton b = new Theme.PillButton(text, bg, fg);
        b.setBorder(new EmptyBorder(7, 11, 7, 11));
        b.setFont(Theme.font(Font.BOLD, 12.5f));
        return b;
    }

    private void renderList() {
        listCard.removeAll();
        List<Path> sessions = Windows.backupSessions();
        if (sessions.isEmpty()) {
            JLabel l = Theme.htmlLabel("Резервных копий пока нет — они появятся после первой операции, которая меняет систему (hosts, автозагрузка, реестр, PATH, приложения, следы программ).",
                    760, 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
            status.setText("Копий нет · данных: " + AppData.dataDir());
        } else {
            status.setText("Резервных копий: " + sessions.size());
            for (Path session : sessions) {
                JPanel row = new JPanel(new BorderLayout(12, 0));
                row.setOpaque(false);
                row.setBorder(new EmptyBorder(10, 0, 10, 0));

                JPanel texts = new JPanel();
                texts.setOpaque(false);
                texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
                JLabel name = new JLabel(session.getFileName().toString());
                name.setFont(Theme.font(Font.BOLD, 13.5f));
                name.setForeground(Theme.TEXT);
                name.setAlignmentX(Component.LEFT_ALIGNMENT);
                JLabel desc = Theme.plain("Содержимое: " + WinAuto.describeBackup(session), 12f, Theme.MUTED);
                desc.setAlignmentX(Component.LEFT_ALIGNMENT);
                texts.add(name);
                texts.add(desc);
                row.add(texts, BorderLayout.CENTER);

                JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
                btns.setOpaque(false);
                Theme.PillButton openB = small("Открыть", new Color(0x2A3A57), Theme.TEXT);
                openB.addActionListener(e -> openFolder(session));
                btns.add(openB);

                if (Files.exists(session.resolve("hosts-backup.txt"))) {
                    Theme.PillButton rb = small("Восстановить hosts", Theme.ACCENT_DARK, Color.WHITE);
                    rb.addActionListener(e -> restoreHosts(session));
                    btns.add(rb);
                }
                int regs = Windows.regFiles(session).size();
                if (regs > 0) {
                    Theme.PillButton rb = small("Применить .reg (" + regs + ")", Theme.ACCENT_DARK, Color.WHITE);
                    rb.addActionListener(e -> importReg(session, regs));
                    btns.add(rb);
                }
                if (WinAuto.hasAutostartBackup(session)) {
                    Theme.PillButton rb = small("Вернуть автозагрузку", Theme.ACCENT_DARK, Color.WHITE);
                    rb.addActionListener(e -> restoreStartup(session));
                    btns.add(rb);
                }
                if (Files.exists(session.resolve("user-path-backup.txt"))) {
                    Theme.PillButton rb = small("Старый PATH", new Color(0x2A3A57), Theme.TEXT);
                    rb.addActionListener(e -> showOldPath(session));
                    btns.add(rb);
                }
                row.add(btns, BorderLayout.EAST);
                Theme.onRightClick(row, me -> showMenu(session, me));
                Theme.addRow(listCard, row);
            }
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
    }

    /** Контекстное меню строки резервной копии (правая кнопка мыши). */
    private void showMenu(Path session, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Открыть папку копии", () -> openFolder(session)));
        pm.add(Theme.menuSeparator());
        if (Files.exists(session.resolve("hosts-backup.txt"))) {
            pm.add(Theme.item("Восстановить hosts", () -> restoreHosts(session), !busy));
        }
        int regs = Windows.regFiles(session).size();
        if (regs > 0) {
            pm.add(Theme.item("Применить .reg (" + regs + ")", () -> importReg(session, regs), !busy));
        }
        if (WinAuto.hasAutostartBackup(session)) {
            pm.add(Theme.item("Вернуть автозагрузку", () -> restoreStartup(session), !busy));
        }
        if (Files.exists(session.resolve("user-path-backup.txt"))) {
            pm.add(Theme.item("Старый PATH", () -> showOldPath(session)));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать название копии", () -> Theme.copyText(session.getFileName().toString())));
        pm.add(Theme.item("Копировать путь к копии", () -> Theme.copyText(session.toString())));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }

    private void showOldPath(Path session) {
        try {
            String old = Files.readString(session.resolve("user-path-backup.txt"), StandardCharsets.UTF_8).trim();
            if (old.isEmpty()) old = "(PATH был пуст)";
            String msg = "PATH пользователя до изменения:<br><br><span style='font-family:Consolas;font-size:12px'>" + esc(old) + "</span>"
                    + "<br><br>Чтобы вернуть его, измените PATH на вкладке «Python и PATH» или скопируйте значение вручную.";
            Theme.info(this, "Старый PATH", msg);
        } catch (Exception e) {
            Theme.info(this, "Старый PATH", "Не удалось прочитать резервную копию PATH: " + e.getMessage());
        }
    }

    private void openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
            } else {
                Theme.info(this, "Папка данных", dir.toString());
            }
        } catch (Exception e) {
            Theme.info(this, "Папка данных", dir.toString());
        }
    }

    private void restoreHosts(Path session) {
        if (busy) return;
        String msg = "Файл hosts будет заменён копией из резервной копии:<br><b>" + session.getFileName() + "</b><br><br>"
                + "Текущий файл hosts при этом не сохраняется отдельно. Если нужно, откройте папку копий и сохраните текущий hosts вручную. Продолжить?";
        if (!Theme.confirm(this, "Восстановление hosts", msg, "Восстановить", false)) return;
        busy = true;
        Theme.async(() -> {
            String err = Windows.restoreHosts(session);
            SwingUtilities.invokeLater(() -> {
                busy = false;
                if (err == null) {
                    out.setText("Файл hosts восстановлен из резервной копии:\n" + session);
                    AppData.history("Восстановлен hosts из копии: " + session.getFileName());
                } else {
                    out.setText("Не удалось восстановить hosts: " + err);
                    Theme.info(this, "Файл hosts не восстановлен", err);
                }
            });
        }, () -> busy = false);
    }

    private void importReg(Path session, int count) {
        if (busy) return;
        String msg = "Будут применены .reg-файлы из резервной копии:<br><b>" + session.getFileName() + "</b> (" + count + " шт.)<br><br>"
                + "Записи реестра и элементы автозагрузки вернутся на место. Повторное применение безопасно. Продолжить?";
        if (!Theme.confirm(this, "Применение .reg-файлов", msg, "Применить", false)) return;
        busy = true;
        Theme.async(() -> {
            int ok = Windows.importRegFiles(session);
            SwingUtilities.invokeLater(() -> {
                busy = false;
                out.setText("Применено .reg-файлов: " + ok + " из " + count + ".\nПапка: " + session);
                AppData.history("Применено .reg-файлов из копии: " + ok + " (" + session.getFileName() + ")");
            });
        }, () -> busy = false);
    }

    private void restoreStartup(Path session) {
        if (busy) return;
        String msg = "Будут возвращены элементы автозагрузки из резервной копии:<br><b>" + session.getFileName() + "</b><br><br>"
                + "Файлы из папок автозагрузки вернутся на место, отключённые задачи планировщика и службы будут включены обратно. Продолжить?";
        if (!Theme.confirm(this, "Возврат автозагрузки", msg, "Вернуть", false)) return;
        busy = true;
        Theme.async(() -> {
            String report = WinAuto.restoreAutostart(session);
            SwingUtilities.invokeLater(() -> {
                busy = false;
                out.setText("Возврат автозагрузки из копии:\n" + report + "\nПапка: " + session);
                AppData.history("Возврат автозагрузки из копии: " + session.getFileName());
            });
        }, () -> busy = false);
    }
}

package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Резервные копии, журнал действий и портативные данные программы. */
@SuppressWarnings("serial")
public final class BackupsPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final Theme.RoundedPanel storagesCard = Theme.listCard();
    private final JLabel dataLabel = Theme.htmlLabel("", 760, 12.5f, Theme.MUTED);
    private final JTextArea historyArea = Theme.outputArea(8);
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить список", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton openRootBtn = new Theme.PillButton("Открыть папку данных", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton wipeBtn = new Theme.PillButton("Стереть временные файлы", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton wipeAllBtn = new Theme.PillButton("Удалить все копии", Theme.DANGER_DARK, Color.WHITE);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(6);
    private boolean busy = false;

    /** Другие хранилища данных PC Care: папка, название, описание. */
    private static final String[][] STORAGES = {
            {"installs", "Записи отслеживания установок", "снимки системы до и после установки программ"},
            {"snapshots", "Снимки системы", "сохранённые снимки для сравнения изменений ПК"},
            {"quarantine", "Карантин", "файлы, перемещённые в карантин"},
            {"exports", "Экспорт", "выгруженные списки и отчёты"},
            {"icons", "Кэш значков", "значки программ для списка «Программы»"},
            {"temp", "Временные файлы", "рабочие файлы программы (удаляются при выходе)"}
    };

    /** Файлы журналов и списков в data: файл, название, признак "clear" (можно очистить). */
    private static final String[][] LOG_FILES = {
            {"history.log", "Журнал действий PC Care", "clear"},
            {"localhost-history.log", "Журнал «Локальный хост»", "clear"},
            {"allowed-programs.txt", "Белый список программ (авто-песочница)", ""},
            {"media-downloads.tsv", "Список загрузок медиа", ""},
            {"sandbox-traces.txt", "Подписи следов из песочницы", ""}
    };

    public BackupsPanel() {
        addL(Theme.screenHeader("💾", "Резервные копии и журнал",
                "Программа портативная: все резервные копии, журнал действий, снимки и временные файлы хранятся только в её папке data. Вне своей папки программа следов не оставляет.",
                "Перед изменением hosts, автозагрузки, реестра, PATH, приложений и следов программ создаётся копия в data\\backups. Здесь можно посмотреть состав любой копии, удалить отдельную копию или все сразу, а также посмотреть и очистить другие хранилища (записи установок, снимки, карантин, экспорт, кэш значков) и журналы."));
        gap(12);
        addL(dataLabel);
        gap(10);

        refreshBtn.addActionListener(e -> refresh());
        openRootBtn.addActionListener(e -> openFolder(AppData.dataDir()));
        wipeBtn.addActionListener(e -> wipeTemp());
        wipeAllBtn.addActionListener(e -> wipeAllBackups());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(openRootBtn);
        actions.add(wipeBtn);
        actions.add(wipeAllBtn);
        actions.add(status);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(16);
        addL(Theme.h2("Хранилища данных и журналы"));
        gap(8);
        addL(storagesCard);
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
        renderStorages();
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
        long total = 0;
        for (Path s : sessions) total += sizeOf(s);
        wipeAllBtn.setEnabled(!sessions.isEmpty());
        if (sessions.isEmpty()) {
            JLabel l = Theme.htmlLabel("Резервных копий пока нет — они появятся после первой операции, которая меняет систему (hosts, автозагрузка, реестр, PATH, приложения, следы программ).",
                    760, 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
            status.setText("Копий нет · данных: " + AppData.dataDir());
        } else {
            status.setText("Резервных копий: " + sessions.size() + " · занято " + humanSize(total));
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
                JLabel desc = Theme.plain("Содержимое: " + WinAuto.describeBackup(session)
                        + " · файлов: " + countFiles(session) + " · " + humanSize(sizeOf(session)), 12f, Theme.MUTED);
                desc.setAlignmentX(Component.LEFT_ALIGNMENT);
                texts.add(name);
                texts.add(desc);
                row.add(texts, BorderLayout.CENTER);

                JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
                btns.setOpaque(false);
                Theme.PillButton infoB = small("Состав", new Color(0x2A3A57), Theme.TEXT);
                infoB.addActionListener(e -> showContents(session));
                btns.add(infoB);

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
                Theme.PillButton delB = small("Удалить", Theme.DANGER_DARK, Color.WHITE);
                delB.addActionListener(e -> deleteBackup(session));
                btns.add(delB);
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
        pm.add(Theme.item("Состав копии", () -> showContents(session)));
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
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Удалить копию", () -> deleteBackup(session), !busy));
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

    // ---------------------------------------------------------------- просмотр и чистка копий

    private static long sizeOf(Path root) {
        long s = 0;
        if (root == null) return 0;
        try (var st = Files.walk(root)) {
            for (Path p : st.toList()) {
                try { if (Files.isRegularFile(p)) s += Files.size(p); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return s;
    }

    private static int countFiles(Path root) {
        int n = 0;
        if (root == null) return 0;
        try (var st = Files.walk(root)) {
            for (Path p : st.toList()) {
                try { if (Files.isRegularFile(p)) n++; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return n;
    }

    private static String humanSize(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f МБ", b / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%.2f ГБ", b / (1024.0 * 1024.0 * 1024.0));
    }

    /** Диалог с текстом: состав копии или содержимое журнала. */
    private void showTextDialog(String title, String subtitle, String text) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, title, true)
                : new JDialog((Frame) null, title, true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(16, 18, 14, 18));
        root.add(Theme.htmlLabel("<b>" + esc(title) + "</b><br><span style='font-family:Consolas;font-size:11.5px;color:#B8C0D6'>"
                + esc(subtitle) + "</span>", 720, 12.5f, Theme.TEXT), BorderLayout.NORTH);
        JTextArea area = Theme.outputArea(16);
        area.setText(text);
        area.setCaretPosition(0);
        root.add(Theme.outputCard(area, 360), BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton closeB = new Theme.PillButton("Закрыть", Theme.ACCENT_DARK, Color.WHITE);
        closeB.addActionListener(e -> dlg.dispose());
        btns.add(closeB);
        root.add(btns, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    /** Просмотр состава резервной копии: список файлов и размеров. */
    private void showContents(Path session) {
        StringBuilder sb = new StringBuilder();
        int files = 0;
        try (var s = Files.walk(session)) {
            List<Path> list = s.filter(Files::isRegularFile).sorted().toList();
            files = list.size();
            for (Path f : list) {
                String rel = session.relativize(f).toString();
                long sz = 0;
                try { sz = Files.size(f); } catch (Exception ignored) {}
                sb.append(String.format("%-64s %10s%n",
                        rel.length() > 64 ? rel.substring(0, 61) + "..." : rel, humanSize(sz)));
            }
        } catch (Exception ex) {
            sb.append("Не удалось прочитать состав: ").append(ex.getMessage());
        }
        if (files == 0) sb.append("Папка копии пуста (файлов нет).");
        showTextDialog("Состав копии", session.getFileName() + " · файлов: " + files + " · " + humanSize(sizeOf(session)), sb.toString());
    }

    private void deleteBackup(Path session) {
        if (busy) return;
        String name = session.getFileName().toString();
        int files = countFiles(session);
        long size = sizeOf(session);
        String msg = "Удалить резервную копию <b>«" + esc(name) + "»</b>?<br><br>Файлов: " + files
                + ", размер: " + humanSize(size) + ".<br>Восстановить данные из этой копии будет нельзя.";
        if (!Theme.confirm(this, "Удаление резервной копии", msg, "Удалить копию", false)) return;
        WinSoftware.deleteTree(session);
        if (Files.exists(session)) {
            try { UnlockDelete.deleteTree(session, null, null); } catch (Exception ignored) {}
        }
        boolean gone = !Files.exists(session);
        AppData.history(gone ? "Удалена резервная копия: " + name : "Не удалось удалить резервную копию: " + name);
        out.setText(gone ? "Резервная копия удалена: " + name + "\nФайлов: " + files + ", освобождено: " + humanSize(size)
                : "Не удалось удалить копию: " + name);
        refresh();
    }

    private void wipeAllBackups() {
        if (busy) return;
        final List<Path> sessions = Windows.backupSessions();
        if (sessions.isEmpty()) {
            Theme.info(this, "Резервные копии", "Резервных копий нет — чистить нечего.");
            return;
        }
        long total = 0;
        int files = 0;
        for (Path s : sessions) { total += sizeOf(s); files += countFiles(s); }
        String msg = "Удалить <b>все резервные копии</b>?<br><br>Копий: " + sessions.size() + ", файлов: " + files
                + ", размер: " + humanSize(total) + ".<br>Восстановить данные из удалённых копий будет нельзя. Журнал действий не удаляется.";
        if (!Theme.confirm(this, "Удалить все резервные копии", msg, "Удалить все", false)) return;
        busy = true;
        status.setText("Удаление резервных копий…");
        final long totalBytes = total;
        Theme.async(() -> {
            int removed = 0, left = 0;
            for (Path s : sessions) {
                WinSoftware.deleteTree(s);
                if (Files.exists(s)) {
                    try { UnlockDelete.deleteTree(s, null, null); } catch (Exception ignored) {}
                }
                if (Files.exists(s)) left++; else removed++;
            }
            final int r = removed, l = left;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                AppData.history("Удалены все резервные копии: " + r + " (освобождено " + humanSize(totalBytes) + ")"
                        + (l > 0 ? ", не удалось: " + l : ""));
                out.setText("Удалено резервных копий: " + r + " из " + sessions.size() + ". Освобождено: " + humanSize(totalBytes)
                        + (l > 0 ? "\nНе удалось удалить копий: " + l : ""));
                refresh();
            });
        }, () -> busy = false);
    }

    // ---------------------------------------------------------------- другие хранилища и журналы

    private void renderStorages() {
        storagesCard.removeAll();
        Path data = AppData.dataDir();
        for (String[] st : STORAGES) {
            Path dir = data.resolve(st[0]);
            if (!Files.isDirectory(dir)) continue;
            int files = countFiles(dir);
            long size = sizeOf(dir);
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(9, 0, 9, 0));

            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel title = new JLabel(st[1]);
            title.setFont(Theme.font(Font.BOLD, 13f));
            title.setForeground(Theme.TEXT);
            title.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel desc = Theme.plain(st[2] + " · файлов: " + files + " · " + humanSize(size), 12f, Theme.MUTED);
            desc.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(title);
            texts.add(desc);
            row.add(texts, BorderLayout.CENTER);

            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            btns.setOpaque(false);
            Theme.PillButton openB = small("Открыть", new Color(0x2A3A57), Theme.TEXT);
            openB.addActionListener(e -> openFolder(dir));
            btns.add(openB);
            Theme.PillButton clr = small("Очистить", Theme.DANGER_DARK, Color.WHITE);
            clr.setEnabled(files > 0);
            clr.addActionListener(e -> clearStorage(dir, title.getText()));
            btns.add(clr);
            row.add(btns, BorderLayout.EAST);
            Theme.addRow(storagesCard, row);
        }
        for (String[] lf : LOG_FILES) {
            Path f = data.resolve(lf[0]);
            if (!Files.isRegularFile(f)) continue;
            long size = 0;
            try { size = Files.size(f); } catch (Exception ignored) {}
            int lines = 0;
            try { lines = Files.readAllLines(f, StandardCharsets.UTF_8).size(); } catch (Exception ignored) {}
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(9, 0, 9, 0));

            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel title = new JLabel(lf[1] + " (" + lf[0] + ")");
            title.setFont(Theme.font(Font.BOLD, 13f));
            title.setForeground(Theme.TEXT);
            title.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel desc = Theme.plain("строк: " + lines + " · " + humanSize(size), 12f, Theme.MUTED);
            desc.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(title);
            texts.add(desc);
            row.add(texts, BorderLayout.CENTER);

            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            btns.setOpaque(false);
            Theme.PillButton viewB = small("Показать", new Color(0x2A3A57), Theme.TEXT);
            viewB.addActionListener(e -> showTextFile(f, lf[1]));
            btns.add(viewB);
            if ("clear".equals(lf[2])) {
                Theme.PillButton clr = small("Очистить", Theme.DANGER_DARK, Color.WHITE);
                clr.setEnabled(lines > 0);
                clr.addActionListener(e -> clearLogFile(f, lf[1]));
                btns.add(clr);
            }
            row.add(btns, BorderLayout.EAST);
            Theme.addRow(storagesCard, row);
        }
        storagesCard.revalidate();
        storagesCard.repaint();
    }

    private void clearStorage(Path dir, String title) {
        if (busy) return;
        int files = countFiles(dir);
        long size = sizeOf(dir);
        if (files == 0) {
            Theme.info(this, title, "В хранилище «" + esc(title) + "» уже пусто.");
            return;
        }
        String msg = "Очистить <b>«" + esc(title) + "»</b>?<br><br>Файлов: " + files + ", размер: " + humanSize(size)
                + ".<br>Содержимое папки <span style='font-family:Consolas;font-size:11.5px'>" + esc(dir.toString())
                + "</span> будет удалено безвозвратно.";
        if (!Theme.confirm(this, "Очистка хранилища", msg, "Очистить", false)) return;
        WinSoftware.deleteTree(dir);
        try { Files.createDirectories(dir); } catch (Exception ignored) {}
        boolean empty = countFiles(dir) == 0;
        AppData.history("Очищено хранилище «" + title + "»: удалено файлов " + files + (empty ? "" : " (часть файлов осталась)"));
        out.setText("«" + title + "»: удалено файлов " + files + ", освобождено " + humanSize(size)
                + (empty ? "." : " (часть файлов удалить не удалось)."));
        refresh();
    }

    private void showTextFile(Path file, String title) {
        String text;
        try {
            byte[] b = Files.readAllBytes(file);
            text = new String(b, StandardCharsets.UTF_8);
            if (text.length() > 60000) text = text.substring(0, 60000) + "\n… (показаны первые 60 000 символов)";
        } catch (Exception ex) {
            text = "Не удалось прочитать файл: " + ex.getMessage();
        }
        if (text.isBlank()) text = "(файл пуст)";
        showTextDialog(title, file.toString(), text);
    }

    private void clearLogFile(Path file, String title) {
        if (busy) return;
        long size = 0;
        try { size = Files.size(file); } catch (Exception ignored) {}
        String msg = "Очистить файл <b>«" + esc(title) + "»</b>?<br><br>Будет удалён текст журнала (" + humanSize(size)
                + "). Записи о прежних действиях после этого не восстановить.";
        if (!Theme.confirm(this, "Очистка журнала", msg, "Очистить", false)) return;
        try {
            Files.writeString(file, "", StandardCharsets.UTF_8);
            AppData.history("Очищен журнал: " + file.getFileName());
            out.setText("Журнал очищен: " + file.getFileName() + " (освобождено " + humanSize(size) + ")");
        } catch (Exception ex) {
            out.setText("Не удалось очистить журнал: " + ex.getMessage());
        }
        refresh();
    }
}

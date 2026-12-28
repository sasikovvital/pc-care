package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Уведомление об установщике с переходом в окно решения: что это за процесс, откуда запущен,
 * что может делать, и выбор «В доверенные» / «Заблокировать». После решения уведомления
 * по этому файлу больше не показываются (белый/чёрный список в data).
 */
public final class InstallerAlert {
    private InstallerAlert() {}

    /** Один путь — одно уведомление за запуск программы. */
    private static final Set<String> ANNOUNCED = ConcurrentHashMap.newKeySet();

    public static final class Info {
        public final long pid;
        public final String name, path, cmdline, parent;
        public final long size;
        public final String modified;

        Info(long pid, String name, String path, String cmdline, String parent, long size, String modified) {
            this.pid = pid;
            this.name = name == null ? "" : name;
            this.path = path == null ? "" : path;
            this.cmdline = cmdline == null ? "" : cmdline;
            this.parent = parent == null ? "" : parent;
            this.size = size;
            this.modified = modified == null ? "" : modified;
        }
    }

    private static String baseName(String path) {
        if (path == null) return "";
        try {
            Path p = Path.of(path);
            if (p.getFileName() != null) return p.getFileName().toString();
        } catch (Exception ignored) {}
        int i = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
        return i >= 0 && i + 1 < path.length() ? path.substring(i + 1) : path;
    }

    private static String normKey(String path) {
        if (path == null || path.isBlank()) return "";
        try { return Path.of(path).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT); }
        catch (Exception e) { return path.trim().toLowerCase(Locale.ROOT); }
    }

    /** Снимок сведений о процессе в момент обнаружения (пока имя/путь ещё доступны). */
    public static Info capture(long pid, String path, String name, String cmdline) {
        String p = path == null ? "" : path.trim();
        String n = (name == null || name.isBlank()) ? baseName(p) : name.trim();
        long size = -1;
        String modified = "";
        try {
            if (!p.isEmpty()) {
                Path f = Path.of(p);
                if (Files.isRegularFile(f)) {
                    size = Files.size(f);
                    modified = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                            .format(Instant.ofEpochMilli(Files.getLastModifiedTime(f).toMillis()).atZone(ZoneId.systemDefault()));
                }
            }
        } catch (Exception ignored) {}
        String parent = "неизвестно";
        try {
            ProcessHandle ph = ProcessHandle.of(pid).orElse(null);
            if (ph != null) {
                ProcessHandle par = ph.parent().orElse(null);
                if (par != null) {
                    String pcmd = par.info().command().orElse("");
                    String pname = pcmd.isBlank() ? ("PID " + par.pid()) : baseName(pcmd);
                    parent = pname + " (PID " + par.pid() + ")";
                }
            }
        } catch (Exception ignored) {}
        return new Info(pid, n, p, cmdline, parent, size, modified);
    }

    /** Показать кликабельное уведомление (не чаще одного раза на один и тот же файл). */
    public static void toast(Info info) {
        if (info == null) return;
        String key = normKey(info.path);
        if (key.isEmpty()) return; // без пути непонятно, что запоминать — не спамим
        if (AllowedPrograms.isAllowed(info.path) || BlockedPrograms.isBlocked(info.path)) return;
        if (!ANNOUNCED.add(key)) return;
        String text = info.name + " — нажмите, чтобы посмотреть процесс и выбрать: в доверенные или заблокировать.";
        Toasts.warn("Обнаружен установщик", text, () -> open(info));
    }

    /** Окно с описанием процесса и выбором дальнейшего решения. */
    public static void open(Info info) {
        if (info == null) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> open(info));
            return;
        }
        final JDialog dlg = new JDialog((Frame) null, "Обнаружен установщик — " + esc(info.name), true);
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 14, 22));

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        String msg = "<b style='font-size:15px'>" + esc(info.name) + "</b> <span style='color:#7C86A2'>(PID " + info.pid + ")</span><br><br>"
                + "<b>Что это:</b> исполняемый файл, похожий на установщик.<br>"
                + "<b>Кто запустил:</b> " + esc(info.parent) + "<br>"
                + "<b>Путь к файлу:</b><br><span style='font-family:Consolas;font-size:11.5px'>"
                + esc(info.path.isEmpty() ? "недоступен" : info.path) + "</span><br>"
                + (info.cmdline.isEmpty() ? "" : "<b>Командная строка:</b><br><span style='font-family:Consolas;font-size:11.5px'>" + esc(info.cmdline) + "</span><br>")
                + (info.size >= 0 ? "<b>Размер файла:</b> " + Utils.bytes(info.size) + (info.modified.isEmpty() ? "" : " · изменён " + esc(info.modified)) : "");
        JLabel infoLbl = Theme.htmlLabel(msg, 660, 13f, Theme.TEXT);
        infoLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(infoLbl);
        center.add(Box.createVerticalStrut(10));

        JLabel sigLbl = Theme.plain("Подпись файла: проверяется…", 12.5f, Theme.MUTED);
        JPanel sigRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        sigRow.setOpaque(false);
        sigRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        sigRow.add(sigLbl);
        sigRow.add(Theme.helpButton("Обнаружен установщик",
                "Что может делать: распаковывать и записывать файлы программы, создавать ярлыки, ключи реестра, службы и элементы автозагрузки. PC Care уже следит за запуском и после завершения покажет изменения в разделе «Программы»."
                        + "<br><br><b>В доверенные</b> — файл попадёт в белый список, и PC Care больше не будет показывать уведомления и перехватывать этот установщик."
                        + "<br><b>Заблокировать</b> — процесс будет остановлен, файл попадёт в чёрный список, и уведомления по нему больше не появятся."));
        center.add(sigRow);
        center.add(Box.createVerticalStrut(10));
        root.add(center, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton trust = new Theme.PillButton("В доверенные", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton block = new Theme.PillButton("Заблокировать", Theme.DANGER_DARK, Color.WHITE);
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> dlg.dispose());
        boolean canDecide = !info.path.isBlank();
        trust.setEnabled(canDecide);
        block.setEnabled(canDecide);
        trust.addActionListener(e -> {
            dlg.dispose();
            InstallWatcher.setApprovedInstaller(info.path);
            Theme.async(() -> {
                BlockedPrograms.unblock(info.path);
                AllowedPrograms.allow(info.path);
                AppData.history("Пользователь добавил установщик в доверенные: " + info.name + " — " + info.path);
                SwingUtilities.invokeLater(() -> Toasts.info("В доверенные",
                        info.name + " — уведомления по этой программе отключены."));
            }, () -> {});
        });
        block.addActionListener(e -> {
            dlg.dispose();
            BlockedPrograms.block(info.path, info.name);
            AppData.history("Пользователь заблокировал установщик: " + info.name + " — " + info.path);
            Theme.async(() -> {
                boolean killed = killTree(info.pid);
                AppData.history("Блокировка установщика " + info.name + ": "
                        + (killed ? "процесс остановлен" : "процесс уже завершён или не удалось остановить (нужны права администратора)"));
                SwingUtilities.invokeLater(() -> Toasts.info("Заблокировано",
                        info.name + (killed ? " — процесс остановлен." : " — процесс уже завершён.")
                                + " Уведомления по этой программе отключены."));
            }, () -> {});
        });
        btns.add(trust);
        btns.add(block);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(Math.max(740, dlg.getWidth()), dlg.getHeight());
        dlg.setLocationRelativeTo(null);
        dlg.setAlwaysOnTop(true);

        if (!info.path.isBlank() && Files.isRegularFile(Path.of(info.path))) {
            final String path = info.path;
            Theme.async(() -> {
                String sig;
                try {
                    Antivirus.SigInfo si = Antivirus.signatureCheck(path);
                    sig = si == null ? "не удалось проверить" : si.text();
                } catch (Throwable t) {
                    sig = "не удалось проверить: " + t.getMessage();
                }
                final String text = sig;
                SwingUtilities.invokeLater(() -> {
                    if (sigLbl.isDisplayable()) sigLbl.setText("Подпись файла: " + text);
                });
            }, () -> {});
        } else {
            sigLbl.setText("Подпись файла: файл уже удалён с диска");
        }
        dlg.setVisible(true);
    }

    private static boolean killTree(long pid) {
        try {
            ProcessHandle ph = ProcessHandle.of(pid).orElse(null);
            if (ph == null || !ph.isAlive()) return false;
            try { ph.descendants().forEach(d -> { try { d.destroyForcibly(); } catch (Throwable ignored) {} }); } catch (Throwable ignored) {}
            try { ph.destroyForcibly(); } catch (Throwable ignored) {}
            long deadline = System.currentTimeMillis() + 1500L;
            while (System.currentTimeMillis() < deadline && ph.isAlive()) {
                try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            return !ph.isAlive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

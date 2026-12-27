package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;

/** Диалог настройки и управления открытым антивирусом ClamAV (входит в комплект PC Care). */
public final class ClamAvUi {
    private ClamAvUi() {}

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * Окно ClamAV: статус встроенного комплекта, кнопки «Проверить выбранные» (вызывает onScanSelected),
     * «Обновить базы», «Указать свой clamscan.exe…», страница загрузки.
     */
    public static void showDialog(Window owner, Runnable onScanSelected) {
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "ClamAV — открытый антивирус", true)
                : new JDialog((Frame) null, "ClamAV — открытый антивирус", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        final JLabel head = Theme.htmlLabel("", 700, 13f, Theme.TEXT);
        final Runnable refresh = () -> {
            java.nio.file.Path c = ClamAv.clamscan();
            java.nio.file.Path db = c == null ? null : ClamAv.databaseDir(c);
            String status;
            if (c == null) {
                status = "<span style='color:#F5C04A'><b>ClamAV не найден.</b></span> Ожидался встроенный комплект в <span style='font-family:Consolas;font-size:11.5px'>"
                        + esc(ClamAv.bundledDir().toString()) + "</span>.";
            } else {
                status = "<span style='color:#34D399'><b>ClamAV " + (ClamAv.isBundled(c) ? "встроенный" : "внешний")
                        + ":</b></span> <span style='font-family:Consolas;font-size:11.5px'>" + esc(c.toString()) + "</span><br>"
                        + "<span style='color:#92A4BF'>Базы:</span> "
                        + (db == null ? "<span style='color:#F5C04A'>не найдены</span>"
                        : "<span style='color:#34D399'>" + esc(db.toString()) + "</span>")
                        + "<br><span style='color:#92A4BF'>Обновление баз:</span> <span style='color:#34D399'>встроенный загрузчик (clamav-mirror.ru, нужен интернет; резерв — database.clamav.net)</span>";
            }
            head.setText(Theme.html("<b>ClamAV — открытый антивирусный движок</b> (github.com/Cisco-Talos/clamav, лицензия GPLv2) "
                    + "уже входит в комплект PC Care: <b>бинарники и антивирусные базы лежат в папке программы</b> "
                    + "(<span style='font-family:Consolas;font-size:11.5px'>av\\clamav</span>). Ничего устанавливать и скачивать для проверки не нужно — "
                    + "работает на чистом компьютере и без интернета.<br><br>"
                    + "• <b>Проверка</b> — кнопка «Проверить выбранные» ниже или пункт «Проверить ClamAV» в меню по правому клику.<br>"
                    + "• <b>Обновление баз</b> — встроенный загрузчик скачивает main.cvd/daily.cvd/bytecode.cvd с зеркала clamav-mirror.ru "
                    + "(резерв — официальный сервер), freshclam не нужен.<br>"
                    + "• При желании можно указать свой <b>clamscan.exe</b> (например, из установленного ClamAV).<br><br>"
                    + status, 700));
        };
        refresh.run();
        root.add(head, BorderLayout.CENTER);

        JPanel btns = new JPanel(new GridLayout(0, 1, 0, 8));
        btns.setOpaque(false);
        Theme.PillButton scan = new Theme.PillButton("Проверить выбранные", Theme.ACCENT_DARK, Color.WHITE);
        scan.setEnabled(ClamAv.available());
        scan.addActionListener(e -> {
            if (!ClamAv.available()) return;
            dlg.dispose();
            if (onScanSelected != null) onScanSelected.run();
        });
        Theme.PillButton upd = new Theme.PillButton("Обновить базы ClamAV (нужен интернет)", new Color(0x2A3A57), Theme.TEXT);
        upd.setEnabled(ClamAv.available());
        upd.addActionListener(e -> {
            upd.setEnabled(false);
            upd.setText("Обновление баз ClamAV…");
            Theme.async(() -> {
                String res = ClamAv.updateDatabase();
                SwingUtilities.invokeLater(() -> {
                    upd.setEnabled(true);
                    upd.setText("Обновить базы ClamAV (нужен интернет)");
                    refresh.run();
                    Theme.info(dlg, "ClamAV", esc(res).replace("\n", "<br>"));
                });
            }, null);
        });
        Theme.PillButton pick = new Theme.PillButton("Указать свой clamscan.exe…", new Color(0x2A3A57), Theme.TEXT);
        pick.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Выберите clamscan.exe (свой или из комплекта ClamAV)");
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("clamscan.exe", "exe"));
            if (fc.showOpenDialog(dlg) == JFileChooser.APPROVE_OPTION) {
                File f = fc.getSelectedFile();
                if (f != null) {
                    ClamAv.setCustomPath(f.getAbsolutePath());
                    refresh.run();
                    dlg.pack();
                }
            }
        });
        Theme.PillButton page = new Theme.PillButton("Страница загрузки ClamAV (резервно)", new Color(0x2A3A57), Theme.TEXT);
        page.addActionListener(e -> ClamAv.openDownloadPage());
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> dlg.dispose());
        btns.add(scan);
        btns.add(upd);
        btns.add(pick);
        btns.add(page);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(new Dimension(820, dlg.getHeight()));
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
    }
}

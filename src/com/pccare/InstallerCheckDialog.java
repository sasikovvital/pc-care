package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Мастер «Проверить установщик»: до запуска показывает, что это за файл, проверяет цифровую подпись,
 * Защитник Windows, ClamAV и VirusTotal, оценивает эвристики и выдаёт понятный вердикт.
 * Действия: запустить в изолированной песочнице Sandboxie, установить с отслеживанием и откатом, или закрыть.
 */
public final class InstallerCheckDialog {
    private InstallerCheckDialog() {}

    private static final int WIN_W = 680;

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JLabel checkRow(String html) {
        JLabel l = new JLabel(Theme.html(html, WIN_W));
        l.setFont(Theme.font(Font.PLAIN, 12.5f));
        l.setForeground(Theme.TEXT_2);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static void update(JLabel lbl, String html) {
        if (lbl == null) return;
        SwingUtilities.invokeLater(() -> {
            lbl.setText(Theme.html(html, WIN_W));
            repack(lbl);
        });
    }

    /** Пересчёт размера открытого диалога после обновления текста (иначе кнопки уходят за край окна). */
    private static void repack(JLabel lbl) {
        Window w = SwingUtilities.getWindowAncestor(lbl);
        if (w instanceof JDialog d && d.isShowing()) d.pack();
    }

    /** Убирает дублирующийся префикс из готового текста проверки. */
    private static String stripLead(String s, String... prefixes) {
        if (s == null) return "";
        for (String p : prefixes) {
            if (p != null && s.regionMatches(true, 0, p, 0, p.length())) return s.substring(p.length()).trim();
        }
        return s;
    }

    /**
     * Определяет по манифесту установщика, запросит ли он права администратора (UAC):
     * "admin" (requireAdministrator), "highest" (highestAvailable), "invoker" (asInvoker),
     * "msi" (MSI-пакет) или "unknown".
     */
    public static String detectElevation(String path, String name) {
        if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".msi")) return "msi";
        String prev = "";
        boolean highest = false, invoker = false;
        try (java.io.InputStream in = Files.newInputStream(Path.of(path))) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                String chunk = new String(buf, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1);
                String s = prev + chunk;
                if (s.contains("requireAdministrator")) return "admin";
                if (s.contains("highestAvailable")) highest = true;
                if (s.contains("asInvoker")) invoker = true;
                prev = s.substring(Math.max(0, s.length() - 64));
            }
        } catch (Exception ignored) {}
        if (highest) return "highest";
        if (invoker) return "invoker";
        return "unknown";
    }

    /** Подсказка из имени файла: слова, намекающие на тихую установку без окон. */
    public static String silentWord(String name) {
        if (name == null) return null;
        String low = name.toLowerCase(Locale.ROOT);
        for (String w : new String[]{"silent", "quiet", "unattended", "тих"}) {
            if (low.contains(w)) return w;
        }
        return null;
    }

    public static void open(Component owner, File file, ProgramsPanel programs) {
        open(owner, file == null ? null : file.getAbsolutePath(), programs);
    }

    public static void open(Component owner, String installerPath, ProgramsPanel programs) {
        if (installerPath == null || installerPath.isBlank()) return;
        final File file = new File(installerPath);
        if (!file.isFile()) {
            Theme.info(owner, "Проверить установщик",
                    "Файл не найден:<br><span style='font-family:Consolas;font-size:11.5px'>" + esc(installerPath) + "</span>");
            return;
        }
        Window ownerWin = owner instanceof Window w ? w : (owner == null ? null : SwingUtilities.getWindowAncestor(owner));
        final JDialog dlg = ownerWin instanceof Frame f ? new JDialog(f, "Проверить установщик — " + file.getName(), true)
                : new JDialog((Frame) null, "Проверить установщик — " + file.getName(), true);

        JPanel root = new JPanel();
        root.setBackground(Theme.BG);
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        JLabel head = Theme.htmlLabel("<b>Проверка установщика перед запуском</b><br>"
                + "<span style='color:#B8C0D6'>" + esc(file.getName()) + "</span>"
                + "<br><span style='font-family:Consolas;font-size:11px;color:#7C86A2'>" + esc(file.getAbsolutePath()) + "</span>",
                WIN_W, 13f, Theme.TEXT);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(head);
        root.add(Box.createVerticalStrut(10));

        String modified = "";
        try {
            modified = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                    .format(Instant.ofEpochMilli(Files.getLastModifiedTime(file.toPath()).toMillis()).atZone(ZoneId.systemDefault()));
        } catch (Exception ignored) {}
        JLabel metaLbl = checkRow("<b>Размер:</b> " + Utils.bytes(file.length())
                + (modified.isEmpty() ? "" : " · <b>изменён:</b> " + esc(modified)));
        JLabel shaLbl = checkRow("<b>SHA-256:</b> вычисляю…");
        JLabel sigLbl = checkRow("<b>Цифровая подпись:</b> ожидание…");
        JLabel defLbl = checkRow("<b>Защитник Windows:</b> ожидание…");
        JLabel clamLbl = checkRow("<b>ClamAV:</b> ожидание…");
        JLabel vtLbl = checkRow("<b>VirusTotal:</b> ожидание…");
        JLabel heurLbl = checkRow("<b>Эвристика:</b> ожидание…");
        JLabel runLbl = checkRow("<b>Запуск:</b> ожидание…");
        root.add(metaLbl);
        root.add(shaLbl);
        root.add(sigLbl);
        root.add(defLbl);
        root.add(clamLbl);
        root.add(vtLbl);
        root.add(heurLbl);
        root.add(runLbl);
        root.add(Box.createVerticalStrut(10));

        Theme.RoundedPanel verdictBox = new Theme.RoundedPanel(12, Theme.INPUT, Theme.BORDER_SOFT);
        verdictBox.setLayout(new BorderLayout());
        verdictBox.setBorder(new EmptyBorder(12, 14, 12, 14));
        verdictBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        verdictBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 220));
        JLabel verdict = new JLabel(Theme.html(
                "<b>Идёт проверка…</b><br>Проверяю подпись, Защитник Windows, ClamAV, VirusTotal и эвристики. Это может занять некоторое время.", WIN_W));
        verdict.setFont(Theme.font(Font.PLAIN, 13f));
        verdict.setForeground(Theme.TEXT);
        verdictBox.add(verdict, BorderLayout.CENTER);
        root.add(verdictBox);
        root.add(Box.createVerticalStrut(12));

        Theme.PillButton sandboxBtn = new Theme.PillButton("В песочнице Sandboxie", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton trackBtn = new Theme.PillButton("Установить с откатом", new Color(0x166F5A), Color.WHITE);
        Theme.PillButton closeBtn = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        sandboxBtn.setEnabled(false);
        trackBtn.setEnabled(false);
        sandboxBtn.setToolTipText("Запустить установщик в изолированной песочнице Sandboxie (система не меняется)");
        trackBtn.setToolTipText("Установить в систему, запомнить все изменения и предложить откат");
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        btns.setAlignmentX(Component.LEFT_ALIGNMENT);
        btns.add(sandboxBtn);
        btns.add(trackBtn);
        btns.add(closeBtn);
        root.add(btns);

        closeBtn.addActionListener(e -> dlg.dispose());
        sandboxBtn.addActionListener(e -> {
            dlg.dispose();
            SandboxGuide.startAuto(owner, installerPath, null);
        });
        trackBtn.addActionListener(e -> {
            dlg.dispose();
            if (programs != null) programs.sandboxInstallPath(installerPath, true);
            else Theme.info(owner, "Установка с откатом", "Раздел «Программы» сейчас недоступен.");
        });

        final String path = file.getAbsolutePath();
        final String name = file.getName();
        Theme.async(() -> {
            String hash = "";
            try { hash = VirusTotal.sha256(file.toPath()); } catch (Throwable ignored) {}
            final String fHash = hash;
            update(shaLbl, "<b>SHA-256:</b> <span style='font-family:Consolas;font-size:11px'>"
                    + (fHash.isEmpty() ? "не удалось вычислить" : esc(fHash)) + "</span>");

            final String elev = detectElevation(path, name);
            String elevText;
            switch (elev) {
                case "admin" -> elevText = "запросит права администратора (UAC)";
                case "highest" -> elevText = "может запросить права администратора (UAC)";
                case "invoker" -> elevText = "не требует прав администратора";
                case "msi" -> elevText = "MSI-пакет: Windows может запросить права администратора (UAC)";
                default -> elevText = "уровень прав не указан в манифесте (Windows обычно запросит права при установке)";
            }
            final String sw = silentWord(name);
            String runHtml = "<b>Запуск:</b> <span style='color:#B8C0D6'>" + esc(elevText) + "</span>";
            if (sw != null) runHtml += " · <span style='color:#F5C04A'>в имени файла есть «" + esc(sw)
                    + "» — возможна тихая установка без окон</span>";
            update(runLbl, runHtml);

            update(sigLbl, "<b>Цифровая подпись:</b> проверяю…");
            Antivirus.SigInfo si;
            try { si = Antivirus.signatureCheck(path); }
            catch (Throwable t) { si = new Antivirus.SigInfo("ERROR", String.valueOf(t.getMessage())); }
            final boolean sValid = si.valid(), sBad = si.bad();
            final String sigText = si.text();
            update(sigLbl, "<b>Цифровая подпись:</b> <span style='color:"
                    + (sBad ? "#F87171" : sValid ? "#34D399" : "#F5C04A") + "'>" + esc(sigText) + "</span>");

            update(defLbl, "<b>Защитник Windows:</b> проверяю…");
            Antivirus.DefenderScan ds;
            try { ds = Antivirus.scanWithDefender(path); }
            catch (Throwable t) { ds = new Antivirus.DefenderScan(false, false, true, "Защитник Windows: ошибка — " + t.getMessage()); }
            final boolean defThreat = ds.threat;
            final boolean defOk = ds.ran && !ds.error;
            update(defLbl, "<b>Защитник Windows:</b> <span style='color:"
                    + (defThreat ? "#F87171" : defOk ? "#34D399" : "#F5C04A") + "'>"
                    + esc(stripLead(ds.text, "Защитник Windows:", "Защитник Windows ")) + "</span>");

            update(clamLbl, "<b>ClamAV:</b> проверяю файл (может занять несколько минут)…");
            ClamAv.Result cr;
            try { cr = ClamAv.scanFile(path); }
            catch (Throwable t) { cr = new ClamAv.Result(false, false, "ClamAV: ошибка", "ClamAV: ошибка проверки — " + t.getMessage(), "#F5C04A"); }
            final ClamAv.Result fcr = cr;
            final boolean clamThreat = cr.threat;
            update(clamLbl, "<b>ClamAV:</b> <span style='color:" + cr.color + "'>"
                    + esc(stripLead(cr.text, "ClamAV:")) + "</span>");

            update(vtLbl, "<b>VirusTotal:</b> проверяю…");
            VirusTotal.VtResult vr = null;
            String vtKey = "";
            try { vtKey = VirusTotal.apiKey(); } catch (Throwable ignored) {}
            if (vtKey == null || vtKey.isBlank()) {
                update(vtLbl, "<b>VirusTotal:</b> <span style='color:#7C86A2'>ключ не задан — проверка пропущена "
                        + "(ключ можно указать в разделе «Программы» → «Ключ VirusTotal…»)</span>");
            } else {
                try { vr = VirusTotal.check(Path.of(path)); } catch (Throwable ignored) {}
                if (vr != null) {
                    update(vtLbl, "<b>VirusTotal:</b> <span style='color:" + vr.color + "'>"
                            + (vr.verdict == null ? "" : esc(vr.verdict)) + "</span>"
                            + (vr.unknown ? " — файл ещё не проверялся в VirusTotal" : ""));
                } else {
                    update(vtLbl, "<b>VirusTotal:</b> <span style='color:#F5C04A'>проверка не выполнена</span>");
                }
            }
            final VirusTotal.VtResult fvr = vr;

            final String low = path.toLowerCase(Locale.ROOT);
            final boolean susPath = low.contains("\\temp\\") || low.contains("\\downloads\\") || low.contains("\\appdata\\local\\temp\\");
            String pua = null;
            try { pua = PuaScanner.matchReason(name, si.signer == null ? "" : si.signer, name); } catch (Throwable ignored) {}
            final String fpua = pua;
            StringBuilder hb = new StringBuilder();
            if (susPath) hb.append("файл лежит в папке Temp или «Загрузки»; ");
            if (fpua != null && !fpua.isBlank()) hb.append("похож на нежелательную программу (").append(fpua).append("); ");
            if (sBad) hb.append("подпись не совпадает — файл изменён; ");
            if (!sValid && !sBad) hb.append("нет доверенной цифровой подписи; ");
            final boolean hWarn = hb.length() > 0;
            final String hText = hWarn ? hb.toString().trim() : "подозрительных признаков не найдено";
            update(heurLbl, "<b>Эвристика:</b> <span style='color:" + (hWarn ? "#F5C04A" : "#34D399") + "'>"
                    + esc(hText) + "</span>");

            final boolean danger = sBad || defThreat || clamThreat || (fvr != null && fvr.threat);
            final boolean warn = !danger && (!sValid || !fcr.ok || susPath || (fpua != null && !fpua.isBlank()));
            SwingUtilities.invokeLater(() -> {
                if (danger) {
                    verdictBox.setFill(new Color(0x2B161B));
                    verdictBox.setBorderColor(new Color(0x7F2A34));
                    verdict.setText(Theme.html("<b style='color:#F87171'>⚠ ОПАСНО — запускать не рекомендуется.</b><br>"
                            + "Обнаружены признаки угрозы или повреждённая подпись. Файл лучше удалить или проверить на VirusTotal. "
                            + "PC Care снижает риск, но не даёт 100% гарантии: решение за вами.", WIN_W));
                    sandboxBtn.setEnabled(false);
                    trackBtn.setEnabled(false);
                } else if (warn) {
                    verdictBox.setFill(Theme.TIP_BG);
                    verdictBox.setBorderColor(Theme.TIP_BORDER);
                    verdict.setText(Theme.html("<b style='color:#FBBF24'>⚠ Есть замечания — будьте осторожны.</b><br>"
                            + "Подпись не подтверждена, проверка выполнена не полностью или файл лежит в ненадёжной папке. "
                            + "Лучше запустить в песочнице Sandboxie или установить с откатом — PC Care покажет все изменения и позволит их откатить. "
                            + "100% гарантии нет: решение за вами.", WIN_W));
                    sandboxBtn.setEnabled(true);
                    trackBtn.setEnabled(true);
                } else {
                    verdictBox.setFill(Theme.SAFE_BG);
                    verdictBox.setBorderColor(Theme.SAFE_BORDER);
                    verdict.setText(Theme.html("<b style='color:#34D399'>✓ Явных признаков угрозы не найдено.</b><br>"
                            + "Цифровая подпись действительна, антивирусные проверки не нашли угроз. "
                            + "PC Care снижает риск, но не даёт 100% гарантии: устанавливайте с отслеживанием, чтобы потом можно было всё откатить.", WIN_W));
                    sandboxBtn.setEnabled(true);
                    trackBtn.setEnabled(true);
                }
                verdictBox.revalidate();
                verdictBox.repaint();
                repack(verdict);
            });
        }, null);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setResizable(false);
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
    }
}

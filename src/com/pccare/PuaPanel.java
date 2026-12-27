package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * PUA-проверка: ищет легальные, но нежелательные/навязчивые программы
 * (360 Total Security, Mail.ru Guard, Amigo, Search Protect и т. п.)
 * и связанные с ними записи автозагрузки, позволяет удалить выбранное
 * и управлять фоновым монитором и автозагрузкой PC Care.
 */
@SuppressWarnings("serial")
public final class PuaPanel extends Page implements Screen {
    private static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String RUN_VALUE = "PCCareBackground";

    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField filterField = new JTextField();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.PillButton scanBtn = new Theme.PillButton("Проверить сейчас", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить выбранное", Theme.DANGER_DARK, Color.WHITE);
    private final JCheckBox monitorChk = Theme.check("Фоновый монитор PUA", GuardMonitor.enabled());
    private final JCheckBox autoChk = Theme.check("Запускать PC Care при входе в Windows (в трее)", autostartEnabled());
    private final JCheckBox sandboxChk = Theme.check("Установщики сначала в песочницу (ClamAV → отчёт)", InstallWatcher.autoSandboxEnabled());
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JLabel monitorStatus = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(7);
    private final List<PuaScanner.Finding> findings = new ArrayList<>();
    private boolean loaded = false, busy = false, adjustingAuto = false;

    public PuaPanel() {
        addL(Theme.screenHeader("🛡", "Нежелательные программы (PUA)",
                "Проверка на легальные, но навязчивые и рекламные программы: 360 Total Security, Mail.ru Guard, Amigo, Search Protect и другие. "
                        + "PC Care не трогает ваши Яндекс Браузер, MAX, Skrinshoter и драйвер USB Adapter."));
        gap(16);
        addL(Theme.tip("Это не вирусы, а нежелательные программы (PUA/PUP): антивирусные базы ClamAV их обычно не помечают. "
                + "PC Care сверяет установленные программы и автозагрузку с собственными правилами. "
                + "Установленные программы удаляются их штатным деинсталлятором (может открыться его окно), связанные записи автозагрузки отключаются с резервной копией. "
                + "Удаление необратимо — сохраните нужные данные."));
        gap(14);

        Theme.RoundedPanel settingsCard = new Theme.RoundedPanel(14, Theme.CARD);
        settingsCard.setLayout(new BoxLayout(settingsCard, BoxLayout.Y_AXIS));
        settingsCard.setBorder(new EmptyBorder(14, 16, 14, 16));
        settingsCard.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        row1.setOpaque(false);
        row1.setAlignmentX(Component.LEFT_ALIGNMENT);
        monitorChk.setToolTipText("Фоновый поток проверяет новые PUA-программы, автозагрузку и запуск установщиков, пока PC Care открыта или свёрнута в трей");
        monitorChk.addActionListener(e -> toggleMonitor());
        row1.add(monitorChk);
        row1.add(monitorStatus);
        settingsCard.add(row1);

        JPanel rowSandbox = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        rowSandbox.setOpaque(false);
        rowSandbox.setAlignmentX(Component.LEFT_ALIGNMENT);
        sandboxChk.setToolTipText("При запуске setup/install PC Care остановит установщик и запустит его копию в PCCareSandbox: монитор и ClamAV работают внутри песочницы, на компьютер ничего не ставится до вашего выбора в отчёте.");
        sandboxChk.addActionListener(e -> toggleAutoSandbox());
        rowSandbox.add(sandboxChk);
        rowSandbox.add(Theme.plain("setup/install → PCCareSandbox → монитор и ClamAV внутри → отчёт: установить в систему или удалить", 12f, Theme.MUTED));
        settingsCard.add(rowSandbox);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        row2.setOpaque(false);
        row2.setAlignmentX(Component.LEFT_ALIGNMENT);
        String exe = pcCareExe();
        autoChk.setEnabled(exe != null);
        if (exe == null) autoChk.setToolTipText("Доступно в собранной версии PC Care.exe");
        autoChk.addActionListener(e -> toggleAutostart());
        row2.add(autoChk);
        row2.add(Theme.plain(exe == null ? "Автозагрузка доступна в PC Care.exe" : "При входе в Windows PC Care запустится скрыто в трее и включит фоновый монитор", 12f, Theme.MUTED));
        settingsCard.add(row2);
        addL(settingsCard);
        updateMonitorStatus();
        gap(14);

        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по названию, издателю, причине или расположению");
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

        scanBtn.addActionListener(e -> refresh());
        removeBtn.addActionListener(e -> removeSelected());
        removeBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(scanBtn);
        actions.add(removeBtn);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 140));
        out.setText("Здесь появится результат проверки и удаления PUA-программ.");
    }

    @Override
    public void onShown() {
        if (GuardMonitor.enabled() && !GuardMonitor.isRunning()) {
            try { GuardMonitor.start(); } catch (Throwable ignored) {}
            updateMonitorStatus();
        }
        if (!loaded && !busy) refresh();
    }

    private void setBusy(boolean b) {
        busy = b;
        scanBtn.setEnabled(!b);
        if (b) removeBtn.setEnabled(false);
        else updateRemoveButton();
    }

    private void refresh() {
        if (busy) return;
        setBusy(true);
        status.setText("Проверка установленных программ и автозагрузки…");
        Theme.async(() -> {
            List<PuaScanner.Finding> list = PuaScanner.scan();
            SwingUtilities.invokeLater(() -> {
                findings.clear();
                findings.addAll(list);
                Set<String> alive = new LinkedHashSet<>();
                for (PuaScanner.Finding f : findings) alive.add(f.key);
                selected.retainAll(alive);
                renderList();
                loaded = true;
                setBusy(false);
                if (findings.isEmpty()) {
                    out.setText("Проверка завершена: нежелательные программы (PUA) не найдены.\n"
                            + "Правила PC Care: 360 Total Security/Safe, Mail.ru Guard, Amigo, Search Protect, Web Companion, Comet, Sputnik и др.\n"
                            + "Ваши Яндекс Браузер, MAX, Skrinshoter и USB Adapter находятся в исключениях.");
                }
            });
        }, () -> setBusy(false));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private static String severityRu(String s) {
        if ("HIGH".equalsIgnoreCase(s)) return "высокий";
        if ("MEDIUM".equalsIgnoreCase(s)) return "средний";
        return "низкий";
    }

    private static Color severityColor(String s) {
        if ("HIGH".equalsIgnoreCase(s)) return Theme.DANGER;
        if ("MEDIUM".equalsIgnoreCase(s)) return Theme.WARN;
        return Theme.MUTED;
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (PuaScanner.Finding f : findings) {
            String hay = ((f.name == null ? "" : f.name) + " " + (f.publisher == null ? "" : f.publisher) + " "
                    + (f.reason == null ? "" : f.reason) + " " + (f.location == null ? "" : f.location)).toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            Theme.RowPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            JCheckBox cb = Theme.check("", selected.contains(f.key));
            checks.put(f.key, cb);
            cb.addItemListener(ev -> {
                if (cb.isSelected()) selected.add(f.key);
                else selected.remove(f.key);
                updateRemoveButton();
            });

            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            left.add(cb);
            String iconSrc = null;
            try {
                if (f.program != null) iconSrc = WinSoftware.iconSource(f.program);
            } catch (Exception ignored) {}
            JLabel appIcon = new JLabel(AppIcons.get(iconSrc == null ? "" : iconSrc, 26, f.name));
            appIcon.setToolTipText(iconSrc == null ? f.name : iconSrc);
            left.add(appIcon);
            row.add(left, BorderLayout.WEST);

            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>").append(esc(f.name)).append("</b>");
            if (f.publisher != null && !f.publisher.isBlank()) {
                sub.append(" <span style='color:#8FA3C0'>· ").append(esc(f.publisher)).append("</span>");
            }
            sub.append(" <span style='color:").append(severityColor(f.severity)).append("'>· ").append(severityRu(f.severity)).append("</span><br>");
            sub.append("<span style='color:#F5C04A'>").append(esc(f.reason)).append("</span>");
            if (f.location != null && !f.location.isBlank()) {
                sub.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#CBD5E1'>").append(esc(shorten(f.location, 150))).append("</span>");
            }
            if (f.entries != null && !f.entries.isEmpty()) {
                sub.append("<br><span style='color:#8FA3C0'>Связанных записей автозагрузки: ").append(f.entries.size()).append("</span>");
            }
            row.add(Theme.htmlLabel(sub.toString(), 660, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showMenu(f, me));
            Theme.addRow(listCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(findings.isEmpty()
                    ? "Нежелательные программы (PUA) не найдены."
                    : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        status.setText("Найдено PUA: " + findings.size() + " · выбрано: " + selected.size());
        updateRemoveButton();
    }

    private void updateRemoveButton() {
        if (busy) {
            removeBtn.setEnabled(false);
            return;
        }
        List<PuaScanner.Finding> chosen = chosen();
        removeBtn.setEnabled(!chosen.isEmpty());
        removeBtn.setText(chosen.isEmpty() ? "Удалить выбранное" : "Удалить выбранное (" + chosen.size() + ")");
    }

    private List<PuaScanner.Finding> chosen() {
        List<PuaScanner.Finding> res = new ArrayList<>();
        for (PuaScanner.Finding f : findings) if (selected.contains(f.key)) res.add(f);
        return res;
    }

    /** Вложенный прогресс одной PUA-программы внутри общего числа выбранных. */
    private static ProgressSink subSink(ProgressDialog pd, int outerDone, int outerTotal, String prefix) {
        return new ProgressSink() {
            @Override public void step(int done, int total, String detail) {
                String txt = prefix + (detail == null ? "" : detail);
                if (done >= 0 && total > 0) pd.subStep(outerDone, outerTotal, done, total, txt);
                else pd.detail(txt);
            }
            @Override public void info(String detail) {
                pd.info(prefix + (detail == null ? "" : detail));
            }
            @Override public void detail(String detail) {
                pd.detail(prefix + (detail == null ? "" : detail));
            }
        };
    }

    private void removeSelected() {
        if (busy) return;
        final List<PuaScanner.Finding> chosen = chosen();
        if (chosen.isEmpty()) return;
        StringBuilder list = new StringBuilder();
        for (PuaScanner.Finding f : chosen) {
            if (list.length() < 1600) list.append("• ").append(esc(f.name)).append(" <span style='color:#8FA3C0'>— ").append(esc(shorten(f.reason, 100))).append("</span><br>");
        }
        String msg = "Удалить выбранные нежелательные программы: <b>" + chosen.size() + "</b>?<br><br>" + list
                + "<br>Для установленных программ будет запущен их штатный деинсталлятор (может открыться его окно), "
                + "связанные записи автозагрузки будут отключены с резервной копией в data\\backups. "
                + "Удаление необратимо — сохраните нужные данные.";
        if (!Theme.confirm(this, "Удаление PUA-программ", msg, "Удалить", true)) return;

        final ProgressDialog pd = ProgressDialog.open(this, "Удаление PUA-программ", "Удаление выбранных нежелательных программ: " + chosen.size());
        setBusy(true);
        status.setText("Удаление выбранных PUA-программ…");
        out.setText("Удаление выбранных PUA-программ…\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("PUA");
                StringBuilder log = new StringBuilder();
                int ok = 0;
                final int n = chosen.size();
                for (int i = 0; i < n; i++) {
                    PuaScanner.Finding f = chosen.get(i);
                    final int idx = i;
                    SwingUtilities.invokeLater(() -> {
                        pd.stage("Удаление " + (idx + 1) + " из " + n + ": " + f.name);
                        status.setText("PUA: удаление " + (idx + 1) + " из " + n + " — " + f.name + "…");
                    });
                    pd.subStep(i, n, 0, 1, "Подготовка: " + f.name);
                    TraySupport.beginBusy("удаление PUA: " + f.name);
                    try {
                        String rep = PuaScanner.remove(f, session, subSink(pd, i, n, f.name + ": "));
                        log.append("[").append(f.name).append("] ").append(rep == null ? "выполнено" : rep).append("\n");
                        ok++;
                        pd.subStep(i + 1, n, 0, 1, "Готово: " + f.name);
                    } catch (Throwable t) {
                        log.append("[ОШИБКА] ").append(f.name).append(": ").append(t.getMessage()).append("\n");
                        pd.info("Ошибка удаления " + f.name + ": " + t.getMessage());
                    } finally {
                        TraySupport.endBusy();
                    }
                }
                pd.stage("Обновление списка PUA…");
                pd.info("Повторная проверка списка нежелательных программ…");
                List<PuaScanner.Finding> fresh = PuaScanner.scan();
                final String logText = log.toString();
                final int okCount = ok;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    findings.clear();
                    findings.addAll(fresh);
                    selected.clear();
                    renderList();
                    loaded = true;
                    out.setText("Обработано: " + okCount + " из " + chosen.size() + "\nРезервная копия: " + session + "\n\n" + logText
                            + (fresh.isEmpty() ? "\nНежелательные программы (PUA) больше не найдены." : "\nОсталось найти: " + fresh.size()));
                    status.setText("Готово · осталось PUA: " + findings.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Удаление PUA: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления PUA: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    private void showMenu(PuaScanner.Finding f, MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        boolean marked = selected.contains(f.key);
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> {
            JCheckBox cb = checks.get(f.key);
            if (cb != null) cb.setSelected(!cb.isSelected());
        }));
        pm.add(Theme.item("Удалить этот элемент…", () -> {
            selected.clear();
            for (JCheckBox cb : checks.values()) cb.setSelected(false);
            JCheckBox cb = checks.get(f.key);
            if (cb != null) cb.setSelected(true);
            removeSelected();
        }, !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Открыть расположение", () -> openLocation(f), f.location != null && !f.location.isBlank()));
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(f.name)));
        pm.add(Theme.item("Копировать причину", () -> Theme.copyText(f.reason), f.reason != null && !f.reason.isBlank()));
        pm.add(Theme.item("Копировать расположение", () -> Theme.copyText(f.location), f.location != null && !f.location.isBlank()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }

    private void openLocation(PuaScanner.Finding f) {
        if (f.location == null || f.location.isBlank()) return;
        try {
            Path p = Path.of(f.location);
            if (Files.isDirectory(p)) {
                Desktop.getDesktop().open(p.toFile());
            } else if (Files.exists(p)) {
                new ProcessBuilder("explorer.exe", "/select," + p).start();
            } else if (p.getParent() != null && Files.isDirectory(p.getParent())) {
                Desktop.getDesktop().open(p.getParent().toFile());
            } else {
                Theme.info(this, "Расположение", "Путь не найден: " + f.location);
            }
        } catch (Exception ex) {
            Theme.info(this, "Расположение", "Не удалось открыть: " + ex.getMessage());
        }
    }

    private void updateMonitorStatus() {
        boolean on = GuardMonitor.enabled();
        monitorStatus.setText(GuardMonitor.statusText());
        monitorStatus.setForeground(on ? Theme.ACCENT : Theme.MUTED);
    }

    private void toggleMonitor() {
        boolean on = monitorChk.isSelected();
        GuardMonitor.setEnabled(on);
        if (on) GuardMonitor.start(); else GuardMonitor.stop();
        updateMonitorStatus();
        AppData.history("Фоновый монитор PUA: " + (on ? "включён" : "выключен"));
        Toasts.info("Фоновый монитор PUA", on
                ? "Включён: PC Care следит за новыми PUA-программами, автозагрузкой и запуском установщиков."
                : "Выключен: фоновые проверки выполняться не будут.");
    }

    private void toggleAutoSandbox() {
        boolean on = sandboxChk.isSelected();
        InstallWatcher.setAutoSandboxEnabled(on);
        AppData.history("Авто-песочница установщиков: " + (on ? "включена" : "выключена"));
        Toasts.info("Авто-песочница установщиков", on
                ? "Новые setup/install будут останавливаться и сначала запускаться в PCCareSandbox: монитор и ClamAV работают внутри песочницы, отчёт — перед установкой в систему."
                : "Авто-песочница выключена: новые установщики снова только отслеживаются без автоматического запуска в песочнице.");
    }

    private void toggleAutostart() {
        if (adjustingAuto) return;
        boolean on = autoChk.isSelected();
        String exe = pcCareExe();
        if (exe == null) {
            revertAuto();
            Theme.info(this, "Автозагрузка", "Эта опция доступна только в собранной версии PC Care.exe.");
            return;
        }
        if (!setAutostart(on, exe)) {
            revertAuto();
            Theme.info(this, "Автозагрузка", "Не удалось изменить автозагрузку. Попробуйте запустить PC Care от имени администратора.");
            return;
        }
        AppData.history("Автозагрузка PC Care" + (on ? " включена" : " выключена"));
        Toasts.info("Автозагрузка PC Care", on
                ? "PC Care будет запускаться при входе в Windows скрыто в трее вместе с фоновым монитором."
                : "Автозагрузка PC Care отключена.");
    }

    private void revertAuto() {
        adjustingAuto = true;
        autoChk.setSelected(!autoChk.isSelected());
        adjustingAuto = false;
    }

    /** Путь к PC Care.exe для автозагрузки (если есть). */
    private static String pcCareExe() {
        try {
            String jp = System.getProperty("jpackage.app-path");
            if (jp != null && !jp.isBlank() && Files.isRegularFile(Path.of(jp))) return jp;
            Path home = AppData.home();
            Path exe = home.resolve("PC Care.exe");
            if (Files.isRegularFile(exe)) return exe.toString();
            if (home.getParent() != null) {
                Path parentExe = home.getParent().resolve("PC Care.exe");
                if (Files.isRegularFile(parentExe)) return parentExe.toString();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean autostartEnabled() {
        try {
            Process p = new ProcessBuilder("reg.exe", "query", RUN_KEY, "/v", RUN_VALUE)
                    .redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean setAutostart(boolean on, String exe) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("reg.exe");
            if (on) {
                cmd.addAll(List.of("add", RUN_KEY, "/v", RUN_VALUE, "/t", "REG_SZ", "/d", "\"" + exe + "\" --background", "/f"));
            } else {
                cmd.addAll(List.of("delete", RUN_KEY, "/v", RUN_VALUE, "/f"));
            }
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}

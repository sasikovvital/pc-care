package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.Desktop;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Пошаговый сценарий «Проверка и установка через песочницу»:
 *   1) подготовка портативной песочницы Sandboxie (при необходимости — автоматический запрос прав администратора);
 *   2) проверка файла установщика антивирусом ClamAV;
 *   3) запуск установщика в ящике PCCareSandbox (система не меняется);
 *   4) ожидание завершения, проверка антивирусом файлов, появившихся в песочнице;
 *   5) отчёт «файл в песочнице проверен» + полный список файлов внутри песочницы;
 *   6) выбор пользователя: «Установить в систему» (запуск установщика вне песочницы) или «Удалить из песочницы».
 */
public final class SandboxGuide {
    private SandboxGuide() {}

    /** Время начала текущего сценария песочницы: по нему удаляются временные папки, созданные установщиком. */
    private static volatile long flowStartedAt = 0L;
    private static volatile long flowDoneAt = 0L;

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String humanSize(long b) {
        if (b < 1024) return b + " Б";
        double kb = b / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.1f КБ", kb);
        return String.format(Locale.ROOT, "%.1f МБ", kb / 1024.0);
    }

    private static void setStatus(JLabel lbl, String text) {
        SwingUtilities.invokeLater(() -> lbl.setText(Theme.html("<b>" + text + "</b>", 700)));
    }

    private static void cleanupTemp(Path dir) {
        if (dir != null) {
            try { if (Files.isDirectory(dir)) WinSoftware.deleteTree(dir); else Files.deleteIfExists(dir); } catch (Exception ignored) {}
        }
        cleanupInstallerTemp();
    }

    /** Удаляет в реальном %TEMP% папки, которые создал перехваченный установщик во время этого сценария. */
    private static void cleanupInstallerTemp() {
        long start = flowStartedAt;
        if (start <= 0L) return;
        long end = flowDoneAt > 0L ? flowDoneAt + 1500L : System.currentTimeMillis();
        flowStartedAt = 0L;
        List<String> removed = InstallerTemp.cleanup(start, end);
        if (!removed.isEmpty()) {
            AppData.history("Песочница: удалены временные папки установщика в Temp: " + String.join(", ", removed));
        }
    }

    /** Имя копии установщика во временной папке: для файлов без исполняемого расширения (.tmp и т.п.)
     * Start.exe показывает окно «Run Sandboxed» — добавляем .exe, чтобы запустить программу сразу. */
    private static String launchCopyName(String fname) {
        String low = fname.toLowerCase(Locale.ROOT);
        for (String ext : new String[]{".exe", ".com", ".bat", ".cmd", ".msi", ".scr", ".pif", ".cpl", ".hta", ".vbs", ".js", ".ps1"}) {
            if (low.endsWith(ext)) return fname;
        }
        return fname + ".exe";
    }

    public static void start(Component owner, String installerPath, Consumer<String> log) {
        String name = fileNameOf(installerPath);
        String confirm = "Проверить и установить <b>" + esc(name) + "</b> через портативную песочницу?<br><br>"
                + "1. PC Care запустит портативный Sandboxie (при необходимости Windows автоматически запросит права администратора).<br>"
                + "2. Антивирус ClamAV проверит файл установщика.<br>"
                + "3. Установщик запустится в песочнице <b>PCCareSandbox</b> — система не изменится.<br>"
                + "4. После завершения PC Care проверит файлы в песочнице и покажет их полный список.<br>"
                + "5. Вы решите: <b>установить в систему</b> или <b>удалить из песочницы</b>.";
        if (!Theme.confirm(owner, "Проверка через песочницу", confirm, "Проверить в песочнице", false)) return;
        Consumer<String> lg = log != null ? log : s -> {};
        startFlow(owner, installerPath, lg, name, false);
    }

    /**
     * Автоматический сценарий для перехваченного установщика: без стартового подтверждения,
     * сразу ClamAV → запуск в PCCareSandbox → проверка файлов → отчёт с выбором пользователя.
     */
    public static void startAuto(Component owner, String installerPath, Consumer<String> log) {
        Consumer<String> lg = log != null ? log : s -> {};
        startFlow(owner, installerPath, lg, fileNameOf(installerPath), true);
    }

    private static String fileNameOf(String installerPath) {
        try { return Path.of(installerPath).getFileName().toString(); }
        catch (Exception e) { return installerPath == null ? "installer" : installerPath; }
    }

    private static void startFlow(Component owner, String installerPath, Consumer<String> log, String name, boolean auto) {
        flowStartedAt = System.currentTimeMillis();
        flowDoneAt = 0L;
        Window ownerWin = owner instanceof Window w ? w : (owner == null ? null : SwingUtilities.getWindowAncestor(owner));
        Frame frame = ownerWin instanceof Frame f ? f : null;
        final JDialog prog = frame != null
                ? new JDialog(frame, auto ? "Авто-песочница: проверка установщика" : "Проверка через песочницу", true)
                : new JDialog((Frame) null, auto ? "Авто-песочница: проверка установщика" : "Проверка через песочницу", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        final JLabel statusLbl = Theme.htmlLabel("<b>Подготовка…</b>", 700, 13f, Theme.TEXT);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        root.add(bar, BorderLayout.NORTH);
        final boolean[] cancel = {false};
        Theme.PillButton cancelBtn = new Theme.PillButton("Отменить ожидание", new Color(0x2A3A57), Theme.TEXT);
        cancelBtn.addActionListener(e -> {
            cancel[0] = true;
            cancelBtn.setEnabled(false);
            cancelBtn.setText("Завершаю ожидание…");
        });
        final java.util.List<String> messages = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        String initialMsg = auto
                ? "Авто-песочница: " + name + " — программа остановлена; запускаю её в песочнице и проверяю ClamAV."
                : "Проверка через песочницу: " + name + " — подготовка…";
        messages.add(initialMsg);
        JTextArea msgArea = Theme.outputArea(7);
        msgArea.setText(initialMsg + "\n");
        JPanel centerBox = new JPanel(new BorderLayout(0, 8));
        centerBox.setOpaque(false);
        centerBox.add(statusLbl, BorderLayout.NORTH);
        centerBox.add(Theme.outputCard(msgArea, 170), BorderLayout.CENTER);
        root.add(centerBox, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(cancelBtn, BorderLayout.SOUTH);
        root.add(south, BorderLayout.SOUTH);
        final Consumer<String> uiLog = msg -> {
            if (msg == null || msg.isBlank()) return;
            messages.add(msg);
            SwingUtilities.invokeLater(() -> {
                msgArea.append(msg + "\n");
                msgArea.setCaretPosition(msgArea.getDocument().getLength());
            });
            if (log != null) log.accept(msg);
        };
        prog.setContentPane(root);
        prog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        prog.pack();
        prog.setSize(700, Math.max(prog.getHeight(), 360));
        prog.setLocationRelativeTo(owner);

        final String fname = name;
        Thread worker = new Thread(() -> {
            Path tempDir = null;
            boolean aborted = false;
            try {
                InstallWatcher.setManualTracking(true);
                TraySupport.beginBusy("проверка в песочнице");
                if (!Files.isRegularFile(Path.of(installerPath))) {
                    uiLog.accept("Песочница: " + fname + " — временная копия установщика уже удалена, пропускаю.");
                    AppData.history("Авто-песочница: " + fname + " — временная копия уже удалена, пропуск сценария.");
                    aborted = true;
                    SwingUtilities.invokeLater(prog::dispose);
                    return;
                }
                String step1 = "1/4 · Запуск портативной песочницы Sandboxie…";
                setStatus(statusLbl, step1);
                uiLog.accept(step1);
                if (!SandboxBridge.preparePortableSandboxie()) {
                    finishError(prog, owner, "Не удалось подготовить портативную песочницу Sandboxie.\n"
                            + SandboxBridge.sandboxieStatus()
                            + (SandboxBridge.isElevated() ? "" : "\nПодтвердите запрос прав администратора (UAC) и повторите."), uiLog);
                    aborted = true;
                    return;
                }
                if (cancel[0]) {
                    finishError(prog, owner, "Отменено до запуска установщика — ничего не изменено.", uiLog);
                    aborted = true;
                    return;
                }

                tempDir = AppData.tempDir().resolve("sandbox-check-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
                Files.createDirectories(tempDir);
                Path copy = tempDir.resolve(launchCopyName(fname));
                Files.copy(Path.of(installerPath), copy, StandardCopyOption.REPLACE_EXISTING);

                String step2 = "2/4 · Проверка файла антивирусом ClamAV: " + fname;
                setStatus(statusLbl, step2);
                uiLog.accept(step2);
                ClamAv.Result fileScan = ClamAv.scanFile(copy.toString());
                if (!fileScan.ok) {
                    uiLog.accept("Песочница: проверка файла ClamAV не выполнена — " + fileScan.shortText);
                    uiLog.accept("Песочница: " + fname + " — проверка не выполнена: " + fileScan.shortText);
                    AppData.history("Песочница: " + fname + " — проверка ClamAV не выполнена (" + fileScan.shortText + ")");
                    final ClamAv.Result boxSkip = new ClamAv.Result(true, false, "ClamAV: проверка файлов не выполнялась", "Установщик не запускался.", "#34D399");
                    flowDoneAt = System.currentTimeMillis();
                    openReview(prog, owner, installerPath, fname, fileScan, boxSkip, List.of(), uiLog, tempDir, messages);
                    tempDir = null; // владение передано диалогу
                    return;
                }
                if (fileScan.threat) {
                    uiLog.accept("Песочница: ClamAV обнаружил угрозу в " + fname + " (" + fileScan.shortText + ") — запуск в песочнице отменён");
                    AppData.history("Песочница: " + fname + " — ClamAV обнаружил угрозу, запуск отменён");
                    final ClamAv.Result boxSkip = new ClamAv.Result(true, false, "ClamAV: файлов в песочнице нет", "Установщик не запускался (угроза в файле).", "#34D399");
                    flowDoneAt = System.currentTimeMillis();
                    openReview(prog, owner, installerPath, fname, fileScan, boxSkip, List.of(), uiLog, tempDir, messages);
                    tempDir = null;
                    return;
                }

                uiLog.accept("Песочница: " + fname + " — ClamAV проверил файл: чисто. Запуск в ящике PCCareSandbox…");
                uiLog.accept("Песочница: " + fname + " — ClamAV: угроз не найдено. Запуск в песочнице…");
                AppData.history("Песочница: " + fname + " — файл проверен ClamAV: чисто");
                String step3 = "3/4 · Установщик работает в песочнице — завершите установку в его окне…";
                setStatus(statusLbl, step3);
                uiLog.accept(step3);
                int initialCount = SandboxBridge.listBoxFiles().size();
                if (!SandboxBridge.launchInBox(copy.toString())) {
                    finishError(prog, owner, "Не удалось запустить установщик в песочнице. Проверьте журнал: " + AppData.tempDir().resolve("sandboxie-cleanup.log"), uiLog);
                    aborted = true;
                    return;
                }
                uiLog.accept("Установщик " + fname + " запущен в песочнице — завершите установку в его окне. После завершения появится отчёт.");

                // Ждём завершения именно установщика, а не всех процессов в песочнице:
                // установленная программа может остаться запущенной в песочнице и после установки.
                String tempTag = tempDir.getFileName() == null ? ""
                        : tempDir.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                boolean seen = false;
                int quiet = 0;
                long t0 = System.currentTimeMillis();
                long deadline = t0 + 15 * 60 * 1000L;
                while (!cancel[0] && System.currentTimeMillis() < deadline) {
                    Thread.sleep(800);
                    List<Integer> pids = SandboxBridge.boxProcessIds();
                    long elapsed = System.currentTimeMillis() - t0;
                    boolean installerActive = anyInstallerProcess(pids, tempTag, fname);
                    if (installerActive) {
                        seen = true;
                        quiet = 0;
                    } else {
                        if (seen) {
                            quiet++;
                            if (quiet >= 4) break; // ~3 секунды тишины после завершения установщика
                        } else {
                            // очень быстрый установщик мог завершиться до первого опроса процессов
                            if (elapsed > 2000 && SandboxBridge.listBoxFiles().size() > initialCount) break;
                            if (elapsed > 40000) break;
                        }
                    }
                }

                flowDoneAt = System.currentTimeMillis();
                String step4 = "4/4 · Проверка файлов в песочнице антивирусом ClamAV…";
                setStatus(statusLbl, step4);
                uiLog.accept(step4);
                List<SandboxBridge.BoxFile> files = SandboxBridge.listBoxFiles();
                ClamAv.Result boxScan;
                if (files.isEmpty()) {
                    boxScan = new ClamAv.Result(true, false, "ClamAV: файлов в песочнице нет", "Установщик не создал файлов в песочнице.", "#34D399");
                } else {
                    Path scanRoot = Files.isDirectory(SandboxBridge.boxUserRoot()) ? SandboxBridge.boxUserRoot() : SandboxBridge.boxRoot();
                    boxScan = ClamAv.scanPath(scanRoot.toString(), true);
                }
                AppData.history("Песочница: " + fname + " — файлов в песочнице: " + files.size() + ", ClamAV: " + boxScan.shortText);
                openReview(prog, owner, installerPath, fname, fileScan, boxScan, files, uiLog, tempDir, messages);
                tempDir = null; // владение передано диалогу
            } catch (Exception ex) {
                if (!aborted) finishError(prog, owner, "Ошибка сценария песочницы: " + ex.getMessage(), uiLog);
            } finally {
                if (flowStartedAt > 0L && flowDoneAt <= 0L) flowDoneAt = System.currentTimeMillis();
                TraySupport.endBusy();
                cleanupTemp(tempDir);
            }
        }, "pccare-sandbox-guide");
        worker.setDaemon(true);
        worker.start();
        prog.setVisible(true);
    }

    private static void finishError(JDialog prog, Component owner, String message, Consumer<String> log) {
        SwingUtilities.invokeLater(() -> {
            prog.dispose();
            InstallWatcher.setManualTracking(false);
            log.accept(message.replace("\n", " | "));
            Theme.info(owner, "Песочница", esc(message).replace("\n", "<br>"));
        });
    }

    private static void openReview(JDialog prog, Component owner, String installerPath, String name,
                                   ClamAv.Result fileScan, ClamAv.Result boxScan,
                                   List<SandboxBridge.BoxFile> files, Consumer<String> log, Path tempDir,
                                   List<String> messages) {
        boolean threatDetected = fileScan.threat || (boxScan != null && boxScan.threat);
        if (threatDetected) {
            try { SandboxTraces.recordFromSandbox(fileScan, boxScan, name); } catch (Throwable ignored) {}
            TraySupport.danger("угроза в песочнице: " + name);
        }
        SwingUtilities.invokeLater(() -> {
            prog.dispose();
            boolean threat = threatDetected;
            boolean error = !fileScan.ok || (boxScan != null && !boxScan.ok);
            if (threat) {
                if (log != null) {
                    log.accept("Песочница: следы сохранены для поиска в системе — " + SandboxTraces.summary());
                    log.accept("Песочница: обнаружена угроза — установка в систему заблокирована.");
                }
            } else if (error) {
                if (log != null) log.accept("Песочница: проверка не выполнена — установка в систему заблокирована.");
            } else {
                if (log != null) log.accept("Песочница: файл проверен, угроз не найдено · файлов в песочнице: " + files.size());
            }
            showReviewDialog(owner, installerPath, name, fileScan, boxScan, files, log, tempDir, messages);
        });
    }

    private static void showReviewDialog(Component owner, String installerPath, String name,
                                         ClamAv.Result fileScan, ClamAv.Result boxScan,
                                         List<SandboxBridge.BoxFile> files, Consumer<String> log, Path tempDir,
                                         List<String> messages) {
        Window ownerWin = owner instanceof Window w ? w : (owner == null ? null : SwingUtilities.getWindowAncestor(owner));
        Frame frame = ownerWin instanceof Frame f ? f : null;
        final JDialog dlg = frame != null ? new JDialog(frame, "Песочница: проверка завершена", true)
                : new JDialog((Frame) null, "Песочница: проверка завершена", true);
        InstallWatcher.setManualTracking(true);
        final boolean[] installing = {false};
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        boolean threat = fileScan.threat || (boxScan != null && boxScan.threat);
        boolean error = !fileScan.ok || (boxScan != null && !boxScan.ok);
        String status;
        if (threat) {
            status = "<span style='color:#F87171'><b>⚠ Обнаружена угроза — установка в систему заблокирована.</b></span>"
                    + "<br>ClamAV: " + esc(fileScan.threat ? fileScan.text : boxScan.text).replace("\n", "<br>");
        } else if (error) {
            status = "<span style='color:#F5C04A'><b>⚠ Проверка ClamAV выполнена не полностью — установка в систему заблокирована.</b></span>"
                    + "<br>" + esc(!fileScan.ok ? fileScan.text : boxScan.text).replace("\n", "<br>");
        } else {
            int verified = 0;
            try { verified = 1 + parseFileCount(boxScan); } catch (Exception ignored) {}
            status = "<span style='color:#34D399'><b>✅ Файл в песочнице проверен антивирусом ClamAV — угроз не найдено.</b></span>"
                    + "<br>Установщик: <b>" + esc(name) + "</b> · проверка файла: " + esc(fileScan.shortText)
                    + " · проверка файлов песочницы: " + esc(boxScan.shortText);
        }

        long total = 0;
        for (SandboxBridge.BoxFile f : files) total += f.size();
        StringBuilder list = new StringBuilder();
        list.append("Сообщения:\n");
        List<String> msgs;
        if (messages == null) msgs = List.of();
        else synchronized (messages) { msgs = new java.util.ArrayList<>(messages); }
        if (msgs.isEmpty()) list.append("—\n");
        else for (String m : msgs) list.append(" • ").append(m).append("\n");
        list.append('\n');
        list.append("Файлов в песочнице PCCareSandbox: ").append(files.size()).append(" (всего ").append(humanSize(total)).append(")\n");
        if (files.isEmpty()) {
            list.append("— файлов нет: установщик ничего не создал в песочнице.\n");
        } else {
            int limit = 2000;
            int shown = 0;
            for (SandboxBridge.BoxFile f : files) {
                if (shown++ >= limit) { list.append("…и ещё ").append(files.size() - limit).append(" файлов\n"); break; }
                list.append(f.relativePath()).append(" — ").append(humanSize(f.size())).append("\n");
            }
        }

        JLabel head = Theme.htmlLabel("", 700, 12.5f, Theme.TEXT);
        head.setText(Theme.html("<b>Проверка установки в песочнице завершена</b><br><br>" + status
                + "<br><br><span style='color:#92A4BF'>Папка песочницы:</span> <span style='font-family:Consolas;font-size:11.5px'>"
                + esc(SandboxBridge.boxRoot().toString()) + "</span>", 700));
        root.add(head, BorderLayout.NORTH);

        JTextArea area = new JTextArea(list.toString());
        area.setEditable(false);
        area.setFont(new Font("Consolas", Font.PLAIN, 12));
        area.setBackground(new Color(0x111A2B));
        area.setForeground(Theme.TEXT);
        area.setCaretColor(Theme.TEXT);
        area.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane sp = new JScrollPane(area);
        sp.setPreferredSize(new Dimension(820, 340));
        sp.setBorder(BorderFactory.createLineBorder(new Color(0x2A3A57)));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new GridLayout(0, 1, 0, 8));
        btns.setOpaque(false);
        Theme.PillButton allow = new Theme.PillButton("Разрешить и больше не спрашивать", new Color(0x166F5A), Color.WHITE);
        allow.setEnabled(!threat);
        if (threat) allow.setToolTipText("ClamAV обнаружил угрозу — разрешить нельзя");
        else allow.setToolTipText("Добавить программу в белый список (data\\allowed-programs.txt), очистить песочницу и запустить оригинал вне песочницы");
        allow.addActionListener(e -> {
            if (threat) return;
            AllowedPrograms.allow(installerPath);
            installing[0] = true;
            InstallWatcher.setApprovedInstaller(installerPath);
            dlg.dispose();
            Theme.async(() -> {
                InstallWatcher.setManualTracking(true);
                TraySupport.beginBusy("разрешённый запуск: " + name);
                try {
                    String clr = SandboxBridge.clearSandboxieBox();
                    cleanupTemp(tempDir);
                    AppData.history("Песочница: " + name + " — разрешено пользователем и добавлено в белый список: " + AllowedPrograms.allowFile());
                    long launchedAt = System.currentTimeMillis() - 2000L;
                    String err = SandboxBridge.launchInSystem(installerPath);
                    if (err != null) {
                        SwingUtilities.invokeLater(() -> {
                            log.accept("Песочница: " + name + " — разрешено, но не удалось запустить: " + err);
                            Theme.info(owner, "Песочница", esc(err));
                        });
                        return;
                    }
                    SwingUtilities.invokeLater(() -> {
                        log.accept("Песочница: " + name + " — разрешено и больше не перехватывается (белый список: " + AllowedPrograms.allowFile() + ").");
                        log.accept(clr);
                    });
                } finally {
                    TraySupport.endBusy();
                    InstallWatcher.clearApprovedInstaller();
                    InstallWatcher.setManualTracking(false);
                }
            }, null);
        });

        Theme.PillButton install = new Theme.PillButton("Установить в систему (запустить установщик вне песочницы)",
                Theme.ACCENT_DARK, Color.WHITE);
        install.setEnabled(!threat && !error);
        install.addActionListener(e -> {
            String msg = "Запустить <b>" + esc(name) + "</b> уже в реальной системе?<br><br>"
                    + "Все изменения будут внесены в систему. Песочница после этого будет очищена.";
            if (!Theme.confirm(owner, "Установить в систему", msg, "Установить в систему", true)) {
                log.accept("Песочница: установка в систему отменена пользователем.");
                return;
            }
            installing[0] = true;
            InstallWatcher.setApprovedInstaller(installerPath);
            dlg.dispose();
            Theme.async(() -> {
                InstallWatcher.setManualTracking(true);
                TraySupport.beginBusy("установка в систему");
                try {
                    long launchedAt = System.currentTimeMillis() - 2000L;
                    String err = SandboxBridge.launchInSystem(installerPath);
                    if (err != null) {
                        SwingUtilities.invokeLater(() -> {
                            log.accept("Песочница: " + err);
                            Theme.info(owner, "Песочница", esc(err));
                        });
                        return;
                    }
                    String clr = SandboxBridge.clearSandboxieBox();
                    cleanupTemp(tempDir);
                    AppData.history("Песочница: " + name + " — запущена установка в систему");
                    waitForApprovedInstaller(launchedAt);
                    SwingUtilities.invokeLater(() -> {
                        log.accept("Песочница: " + name + " — запущена установка в систему (установщик вне песочницы).");
                        log.accept(clr);
                        Theme.info(owner, "Песочница", "Установщик запущен в системе.<br>Песочница очищена: " + esc(clr));
                    });
                } finally {
                    TraySupport.endBusy();
                    InstallWatcher.setManualTracking(false);
                    InstallWatcher.clearApprovedInstaller();
                }
            }, null);
        });

        Theme.PillButton delete = new Theme.PillButton("Удалить из песочницы — ничего не устанавливать в систему",
                new Color(0x2A3A57), Theme.TEXT);
        delete.addActionListener(e -> {
            dlg.dispose();
            Theme.async(() -> {
                TraySupport.beginBusy("очистка песочницы");
                try {
                    String clr = SandboxBridge.clearSandboxieBox();
                    cleanupTemp(tempDir);
                    AppData.history("Песочница: " + name + " — удалено из песочницы, в систему ничего не установлено");
                    SwingUtilities.invokeLater(() -> {
                        log.accept("Песочница: " + name + " — удалено из песочницы; в систему ничего не установлено.");
                        log.accept(clr);
                        Theme.info(owner, "Песочница", "Удалено из песочницы. В систему ничего не установлено.<br>" + esc(clr));
                    });
                } finally {
                    TraySupport.endBusy();
                }
            }, null);
        });

        Theme.PillButton open = new Theme.PillButton("Открыть папку песочницы", new Color(0x2A3A57), Theme.TEXT);
        open.addActionListener(e -> {
            try {
                Path box = SandboxBridge.boxRoot();
                if (Files.isDirectory(box)) Desktop.getDesktop().open(box.toFile());
                else Theme.info(owner, "Песочница", "Папка песочницы пока пуста или не создана.");
            } catch (Exception ex) {
                Theme.info(owner, "Песочница", "Не удалось открыть папку: " + esc(ex.getMessage()));
            }
        });

        Theme.PillButton close = new Theme.PillButton("Закрыть (оставить в песочнице)", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> {
            dlg.dispose();
            cleanupTemp(tempDir);
            log.accept("Песочница: " + name + " — оставлено в песочнице; при выходе из PC Care ящик очистится автоматически.");
        });

        if (threat && SandboxTraces.hasTraces()) {
            Theme.PillButton tracesBtn = new Theme.PillButton("Искать следы из песочницы в системе…", new Color(0x2A3A57), Theme.TEXT);
            tracesBtn.addActionListener(e -> SandboxTraces.showDialog(owner));
            btns.add(tracesBtn);
        }
        btns.add(allow);
        btns.add(install);
        btns.add(delete);
        btns.add(open);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(880, Math.max(dlg.getHeight(), 700));
        dlg.setLocationRelativeTo(owner);
        dlg.setVisible(true);
        if (!installing[0]) InstallWatcher.setManualTracking(false);
    }

    /** Пока идёт одобренная пользователем установка в системе, авто-перехват не должен ловить её снова. */
    private static void waitForApprovedInstaller(long launchedAt) {
        long deadline = System.currentTimeMillis() + 20 * 60 * 1000L;
        boolean seen = false;
        int quiet = 0;
        while (System.currentTimeMillis() < deadline) {
            try { Thread.sleep(1500); } catch (InterruptedException e) { break; }
            boolean active = false;
            try {
                for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                    try {
                        long st = ph.info().startInstant().map(java.time.Instant::toEpochMilli).orElse(0L);
                        if (st >= launchedAt && InstallWatcher.isInstallerProcess(ph)) { active = true; break; }
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
            if (active) { seen = true; quiet = 0; }
            else if (seen) { quiet++; if (quiet >= 8) break; }
            else if (System.currentTimeMillis() - launchedAt > 60000L) break;
        }
    }

    /** Есть ли среди процессов песочницы процесс нашего установщика (по временной папке или имени файла). */
    private static boolean anyInstallerProcess(List<Integer> pids, String tempTag, String fname) {
        if (pids == null || pids.isEmpty()) return false;
        String fn = fname == null ? "" : fname.toLowerCase(java.util.Locale.ROOT);
        String base = fn.endsWith(".exe") ? fn.substring(0, fn.length() - 4) : fn;
        for (Integer pid : pids) {
            try {
                ProcessHandle ph = ProcessHandle.of(pid).orElse(null);
                if (ph == null || !ph.isAlive()) continue;
                String cmd = "";
                try { cmd = ph.info().command().orElse(""); } catch (Throwable ignored) {}
                if (cmd.isEmpty()) {
                    try { cmd = ph.info().commandLine().orElse(""); } catch (Throwable ignored) {}
                }
                String low = cmd.toLowerCase(java.util.Locale.ROOT);
                if (low.isEmpty()) continue;
                if ((!tempTag.isEmpty() && low.contains(tempTag)) || (!fn.isEmpty() && low.contains(fn))
                        || (!base.isEmpty() && low.contains(base))) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static int parseFileCount(ClamAv.Result r) {
        if (r == null || r.shortText == null) return 0;
        try {
            int i = r.shortText.indexOf("файлов: ");
            if (i < 0) return 0;
            String tail = r.shortText.substring(i + "файлов: ".length());
            int j = tail.indexOf(')');
            if (j >= 0) tail = tail.substring(0, j);
            return Integer.parseInt(tail.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}

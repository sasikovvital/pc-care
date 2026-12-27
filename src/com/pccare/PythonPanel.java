package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Экран «Python и PATH»: версии Python, пакеты pip, удаление версии/пакетов, управление PATH. */
@SuppressWarnings("serial")
public final class PythonPanel extends Page implements Screen {
    // --- версии Python
    private final Theme.RoundedPanel pyCard = Theme.listCard();
    private final JLabel pyStatus = Theme.plain("", 12.5f, Theme.MUTED);
    private final Map<String, JCheckBox> pyChecks = new LinkedHashMap<>();
    private final Set<String> pySel = new LinkedHashSet<>();
    private final List<WinPython.PyInstall> pythons = new ArrayList<>();
    private final Theme.PillButton pyRefreshBtn = new Theme.PillButton("Найти версии", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton pyPathBtn = new Theme.PillButton("Добавить в PATH", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton pyRemoveBtn = new Theme.PillButton("Удалить версию", Theme.DANGER_DARK, Color.WHITE);
    private boolean pyBusy = false, pyLoaded = false;

    // --- пакеты
    private final JLabel pkgTitle = Theme.plain("Пакеты: выберите версию Python", 13f, Theme.MUTED);
    private final Theme.RoundedPanel pkgCard = Theme.listCard();
    private final JLabel pkgStatus = Theme.plain("", 12.5f, Theme.MUTED);
    private final Map<String, JCheckBox> pkgChecks = new LinkedHashMap<>();
    private final Set<String> pkgSel = new LinkedHashSet<>();
    private final List<WinPython.PyPackage> packages = new ArrayList<>();
    private final Theme.PillButton pkgRefreshBtn = new Theme.PillButton("Обновить пакеты", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton pkgRemoveBtn = new Theme.PillButton("Удалить пакеты", Theme.DANGER_DARK, Color.WHITE);
    private String pkgPyExe = null;
    private boolean pkgBusy = false;
    private long pkgReq = 0;

    // --- PATH
    private final Theme.RoundedPanel pathCard = Theme.listCard();
    private final JLabel pathStatus = Theme.plain("", 12.5f, Theme.MUTED);
    private final Map<String, JCheckBox> pathChecks = new LinkedHashMap<>();
    private final Theme.PillButton pathRefreshBtn = new Theme.PillButton("Обновить PATH", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton pathAddBtn = new Theme.PillButton("Добавить программу в PATH…", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton pathRemoveBtn = new Theme.PillButton("Удалить из PATH", Theme.DANGER_DARK, Color.WHITE);
    private List<String> pathEntries = new ArrayList<>();
    private boolean pathBusy = false;

    private final JTextArea out = Theme.outputArea(8);

    public PythonPanel() {
        addL(Theme.screenHeader("🐍", "Python и PATH",
                "Версии Python на компьютере, их пакеты (плагины) и переменная PATH пользователя: можно удалить отдельную версию или пакеты, а любую программу — добавить в PATH."));
        gap(16);
        addL(Theme.tip("Версии Python различаются по папкам установки: можно удалить одну версию (например, 3.12), не затрагивая остальные. Пакеты удаляются через pip только у выбранной версии; сам pip защищён от удаления. «Добавить в PATH» прописывает папку программы в PATH пользователя — это же лечит «сломанный» Python, который не находится из командной строки. Перед изменением PATH и удалением версии создаётся резервная копия в data\\backups."));
        gap(16);

        // --- Версии Python
        addL(Theme.h2("Версии Python"));
        gap(8);
        pyRefreshBtn.addActionListener(e -> reloadPythons());
        pyPathBtn.addActionListener(e -> addSelectedToPath());
        pyRemoveBtn.addActionListener(e -> removeSelectedPython());
        pyPathBtn.setEnabled(false);
        pyRemoveBtn.setEnabled(false);
        JPanel pyActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        pyActions.setOpaque(false);
        pyActions.add(pyRefreshBtn);
        pyActions.add(pyPathBtn);
        pyActions.add(pyRemoveBtn);
        pyActions.add(pyStatus);
        addL(pyActions);
        gap(8);
        addL(pyCard);
        gap(18);

        // --- Пакеты
        addL(Theme.h2("Пакеты (плагины) Python"));
        gap(4);
        addL(pkgTitle);
        gap(8);
        pkgRefreshBtn.addActionListener(e -> {
            for (WinPython.PyInstall p : pythons) if (p.exe.equals(pkgPyExe)) { loadPackagesFor(p); break; }
        });
        pkgRemoveBtn.addActionListener(e -> removeSelectedPackages());
        pkgRefreshBtn.setEnabled(false);
        pkgRemoveBtn.setEnabled(false);
        JPanel pkgActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        pkgActions.setOpaque(false);
        pkgActions.add(pkgRefreshBtn);
        pkgActions.add(pkgRemoveBtn);
        pkgActions.add(pkgStatus);
        addL(pkgActions);
        gap(8);
        addL(pkgCard);
        gap(18);

        // --- PATH
        addL(Theme.h2("Переменная PATH пользователя"));
        gap(8);
        pathRefreshBtn.addActionListener(e -> loadPath());
        pathAddBtn.addActionListener(e -> showAddPathDialog());
        pathRemoveBtn.addActionListener(e -> removeSelectedPath());
        pathRemoveBtn.setEnabled(false);
        JPanel pathActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        pathActions.setOpaque(false);
        pathActions.add(pathRefreshBtn);
        pathActions.add(pathAddBtn);
        pathActions.add(pathRemoveBtn);
        pathActions.add(pathStatus);
        addL(pathActions);
        gap(8);
        addL(pathCard);
        gap(18);

        addL(Theme.h2("Результат"));
        gap(8);
        addL(Theme.outputCard(out, 140));
        out.setText("Здесь появится результат операций с Python и PATH.");
    }

    @Override
    public void onShown() {
        if (!pyLoaded && !pyBusy) reloadPythons();
        if (pathEntries.isEmpty() && !pathBusy) loadPath();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ================================================================ версии Python

    private void setPyBusy(boolean b) {
        pyBusy = b;
        pyRefreshBtn.setEnabled(!b);
        pyRefreshBtn.setText(b ? "Поиск…" : "Найти версии");
        updatePyButtons();
    }

    private WinPython.PyInstall selectedPython() {
        for (WinPython.PyInstall p : pythons) if (pySel.contains(p.exe)) return p;
        return null;
    }

    private void updatePyButtons() {
        if (pyBusy) {
            pyPathBtn.setEnabled(false);
            pyRemoveBtn.setEnabled(false);
            return;
        }
        int n = 0;
        for (WinPython.PyInstall p : pythons) if (pySel.contains(p.exe)) n++;
        pyPathBtn.setEnabled(n > 0);
        pyPathBtn.setText(n > 0 ? "Добавить в PATH (" + n + ")" : "Добавить в PATH");
        pyRemoveBtn.setEnabled(n > 0);
        pyRemoveBtn.setText(n == 1 ? "Удалить версию" : (n > 1 ? "Удалить версии (" + n + ")" : "Удалить версию"));
    }

    private void reloadPythons() {
        if (pyBusy) return;
        setPyBusy(true);
        pyStatus.setText("Поиск установленных версий Python…");
        Theme.async(() -> {
            List<WinPython.PyInstall> list = WinPython.detect();
            preloadPyIcons(list);
            SwingUtilities.invokeLater(() -> {
                pythons.clear();
                pythons.addAll(list);
                Set<String> alive = new LinkedHashSet<>();
                for (WinPython.PyInstall p : pythons) alive.add(p.exe);
                pySel.retainAll(alive);
                renderPythons();
                pyLoaded = true;
                setPyBusy(false);
                WinPython.PyInstall target = selectedPython();
                if (target == null && !pythons.isEmpty()) target = pythons.get(0);
                if (target != null) loadPackagesFor(target);
                else clearPackages("Python не найден на этом компьютере");
            });
        }, () -> setPyBusy(false));
    }

    private static void preloadPyIcons(List<WinPython.PyInstall> list) {
        List<String> s = new ArrayList<>();
        for (WinPython.PyInstall p : list) s.add(p.exe);
        AppIcons.preloadExe(s);
    }

    private void renderPythons() {
        pyCard.removeAll();
        pyChecks.clear();
        if (pythons.isEmpty()) {
            JLabel l = Theme.plain("Python не найден на этом компьютере. Если он установлен в нестандартную папку — проверьте, что в папке есть python.exe.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            pyCard.add(l);
        }
        for (WinPython.PyInstall p : pythons) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            JCheckBox cb = Theme.check("", pySel.contains(p.exe));
            pyChecks.put(p.exe, cb);
            cb.addItemListener(e -> {
                if (cb.isSelected()) pySel.add(p.exe);
                else pySel.remove(p.exe);
                updatePyButtons();
                if (cb.isSelected()) loadPackagesFor(p);
            });
            left.add(cb);
            JLabel pyIcon = new JLabel(AppIcons.get(p.exe, 24, "Python"));
            pyIcon.setToolTipText(p.exe);
            left.add(pyIcon);
            row.add(left, BorderLayout.WEST);
            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#E8EEF8;font-size:13.5px'>Python ").append(esc(p.version)).append("</b>")
                    .append("<span style='color:#8FA3C0'>  ").append(esc(p.bits)).append("-бит</span>")
                    .append(p.inPath ? "  <span style='color:#34D399'>в PATH</span>" : "  <span style='color:#F5C04A'>не в PATH</span>")
                    .append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>").append(esc(p.exe)).append("</span>");
            if (!p.sitePackages.isEmpty()) {
                sub.append("<br><span style='color:#92A4BF'>Пакеты (site-packages): ").append(esc(p.sitePackages)).append("</span>");
            }
            row.add(Theme.htmlLabel(sub.toString(), 640, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showPyMenu(p, me));
            Theme.addRow(pyCard, row);
        }
        pyCard.revalidate();
        pyCard.repaint();
        revalidate();
        repaint();
        pyStatus.setText("Найдено версий: " + pythons.size());
        updatePyButtons();
    }

    private void addSelectedToPath() {
        if (pyBusy || pySel.isEmpty()) return;
        List<WinPython.PyInstall> chosenList = new ArrayList<>();
        for (WinPython.PyInstall p : pythons) if (pySel.contains(p.exe)) chosenList.add(p);
        addPythonsToPath(chosenList);
    }

    private void addPythonsToPath(List<WinPython.PyInstall> chosenList) {
        if (pyBusy) return;
        final List<WinPython.PyInstall> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        for (WinPython.PyInstall p : chosenList) {
            if (p == null) continue;
            chosen.add(p);
            list.append("• Python ").append(esc(p.version)).append(" — ").append(esc(p.dir)).append("<br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будут добавлены в PATH пользователя папки:<br><br>" + list
                + "<br>для каждой версии — её папка и подпапка Scripts. После этого команды python и pip будут работать в новых окнах командной строки без полного пути. Старый PATH сохраняется в data\\backups.";
        if (!Theme.confirm(this, "Добавление в PATH", msg, "Добавить в PATH", false)) return;
        setPyBusy(true);
        out.setText("Добавление Python в PATH…\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            for (WinPython.PyInstall p : chosen) {
                int added = WinPython.addDirsToPath(List.of(p.dir, p.dir + "\\Scripts"), "Python " + p.version);
                if (added < 0) log.append("[ОШИБКА] Python ").append(p.version).append(" — не удалось изменить PATH\n");
                else if (added == 0) log.append("[OK] Python ").append(p.version).append(" — уже в PATH\n");
                else log.append("[OK] Python ").append(p.version).append(" — добавлено записей PATH: ").append(added).append("\n");
            }
            List<WinPython.PyInstall> fresh = WinPython.detect();
            preloadPyIcons(fresh);
            final String logText = log.toString();
            SwingUtilities.invokeLater(() -> {
                pythons.clear();
                pythons.addAll(fresh);
                renderPythons();
                out.setText(logText);
                setPyBusy(false);
                loadPath();
            });
        }, () -> setPyBusy(false));
    }

    private void removeSelectedPython() {
        if (pyBusy || pySel.isEmpty()) return;
        List<WinPython.PyInstall> chosenList = new ArrayList<>();
        for (WinPython.PyInstall p : pythons) if (pySel.contains(p.exe)) chosenList.add(p);
        removePythons(chosenList);
    }

    private void removePythons(List<WinPython.PyInstall> chosenList) {
        if (pyBusy) return;
        final List<WinPython.PyInstall> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        for (WinPython.PyInstall p : chosenList) {
            if (p == null) continue;
            chosen.add(p);
            list.append("• Python ").append(esc(p.version)).append(" — ").append(esc(p.dir)).append("<br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будет удалена только выбранная версия Python — остальные версии останутся на месте:<br><br>" + list
                + "<br>Запустится штатный деинсталлятор выбранной версии (или, если деинсталлятора нет, удалится её папка). "
                + "Записи PATH, указывающие на эту версию, будут удалены (старый PATH сохраняется в data\\backups). Пакеты других версий не затрагиваются.";
        if (!Theme.confirm(this, "Удаление версии Python", msg, "Удалить версию", true)) return;
        setPyBusy(true);
        pyStatus.setText("Удаление выбранной версии Python…");
        out.setText("Удаление выбранной версии Python…\n");
        Theme.async(() -> {
            Path session = Utils.newBackupSession("python");
            StringBuilder log = new StringBuilder();
            for (WinPython.PyInstall p : chosen) {
                log.append("=== Python ").append(p.version).append(" (").append(p.dir).append(") ===\n");
                try {
                    log.append(WinPython.uninstallVersion(p, session));
                } catch (Exception e) {
                    log.append("[ОШИБКА] ").append(e.getMessage()).append("\n");
                }
            }
            List<WinPython.PyInstall> fresh = WinPython.detect();
            preloadPyIcons(fresh);
            final String logText = log.toString();
            SwingUtilities.invokeLater(() -> {
                pythons.clear();
                pythons.addAll(fresh);
                pySel.clear();
                renderPythons();
                out.setText(logText);
                setPyBusy(false);
                loadPath();
                if (!pythons.isEmpty()) loadPackagesFor(pythons.get(0));
                else clearPackages("Python не найден на этом компьютере");
            });
        }, () -> setPyBusy(false));
    }

    // ================================================================ пакеты

    private void clearPackages(String message) {
        pkgReq++;
        packages.clear();
        pkgSel.clear();
        pkgChecks.clear();
        pkgCard.removeAll();
        JLabel l = Theme.plain(message, 14f, Theme.MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(14, 0, 14, 0));
        pkgCard.add(l);
        pkgCard.revalidate();
        pkgCard.repaint();
        pkgTitle.setText("Пакеты: " + message);
        pkgStatus.setText("");
        updatePkgButtons();
    }

    private void loadPackagesFor(WinPython.PyInstall py) {
        if (py == null) return;
        final long req = ++pkgReq;
        pkgPyExe = py.exe;
        pkgTitle.setText(Theme.html("Пакеты: <b>Python " + esc(py.version) + "</b> — " + esc(py.exe), 760));
        pkgStatus.setText("Чтение списка пакетов…");
        pkgBusy = true;
        updatePkgButtons();
        Theme.async(() -> {
            List<WinPython.PyPackage> list = WinPython.packages(py.exe);
            SwingUtilities.invokeLater(() -> {
                if (req != pkgReq) return;
                packages.clear();
                packages.addAll(list);
                pkgSel.clear();
                pkgBusy = false;
                renderPackages();
                updatePkgButtons();
            });
        }, () -> {});
    }

    private void renderPackages() {
        pkgCard.removeAll();
        pkgChecks.clear();
        if (packages.isEmpty()) {
            JLabel l = Theme.plain("Пакеты не найдены (возможно, pip недоступен для этой версии или пакеты ещё не устанавливались).", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            pkgCard.add(l);
        }
        for (WinPython.PyPackage p : packages) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(7, 0, 7, 0));
            boolean isPip = p.name.equalsIgnoreCase("pip");
            JCheckBox rowCb = null;
            if (isPip) {
                JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 13));
                lock.setForeground(Theme.MUTED);
                row.add(lock, BorderLayout.WEST);
            } else {
                JCheckBox cb = Theme.check("", pkgSel.contains(p.name));
                pkgChecks.put(p.name, cb);
                rowCb = cb;
                cb.addItemListener(e -> {
                    if (cb.isSelected()) pkgSel.add(p.name);
                    else pkgSel.remove(p.name);
                    updatePkgButtons();
                });
                row.add(cb, BorderLayout.WEST);
            }
            String sub = "<b style='color:#E8EEF8;font-size:13px'>" + esc(p.name) + "</b>"
                    + "<span style='color:#8FA3C0'>  " + esc(p.version) + "</span>"
                    + (isPip ? "  <span style='color:#F5C04A'>— менеджер пакетов, не удаляется</span>" : "");
            row.add(Theme.htmlLabel(sub, 640, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            if (rowCb != null) Theme.bindRow(row, rowCb);
            Theme.onRightClick(row, me -> showPkgMenu(p, me));
            Theme.addRow(pkgCard, row);
        }
        pkgCard.revalidate();
        pkgCard.repaint();
        revalidate();
        repaint();
        pkgStatus.setText("Пакетов: " + packages.size());
    }

    private void updatePkgButtons() {
        boolean busy = pkgBusy;
        pkgRefreshBtn.setEnabled(!busy && pkgPyExe != null);
        int n = pkgSel.size();
        pkgRemoveBtn.setEnabled(!busy && n > 0);
        pkgRemoveBtn.setText(n > 0 ? "Удалить пакеты (" + n + ")" : "Удалить пакеты");
    }

    private void removeSelectedPackages() {
        if (pkgBusy || pkgSel.isEmpty() || pkgPyExe == null) return;
        List<WinPython.PyPackage> chosenList = new ArrayList<>();
        for (WinPython.PyPackage p : packages) if (pkgSel.contains(p.name)) chosenList.add(p);
        removePackages(chosenList);
    }

    private void removePackages(List<WinPython.PyPackage> chosenList) {
        if (pkgBusy || pkgPyExe == null) return;
        final String exe = pkgPyExe;
        final List<WinPython.PyPackage> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        for (WinPython.PyPackage p : chosenList) {
            if (p == null || p.name.equalsIgnoreCase("pip")) continue;
            chosen.add(p);
            if (list.length() < 1200) list.append("• ").append(esc(p.name)).append(" ").append(esc(p.version)).append("<br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будут удалены пакеты Python (" + esc(exe) + "):<br><br>" + list
                + "<br>Удаление выполняется командой pip uninstall для выбранной версии Python. Другие версии Python не затрагиваются.";
        if (!Theme.confirm(this, "Удаление пакетов Python", msg, "Удалить пакеты", true)) return;
        final long req = ++pkgReq;
        pkgBusy = true;
        updatePkgButtons();
        pkgStatus.setText("Удаление пакетов…");
        out.setText("Удаление пакетов Python…\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            int ok = 0;
            for (WinPython.PyPackage p : chosen) {
                String err = WinPython.uninstallPackage(exe, p.name);
                if (err == null) {
                    ok++;
                    log.append("[OK] ").append(p.name).append(" — удалён\n");
                    AppData.history("Удалён пакет Python: " + p.name + " (" + exe + ")");
                } else {
                    log.append("[ОШИБКА] ").append(p.name).append(" — ").append(err).append("\n");
                }
            }
            List<WinPython.PyPackage> fresh = WinPython.packages(exe);
            final String logText = log.toString();
            final int okCount = ok;
            SwingUtilities.invokeLater(() -> {
                if (req != pkgReq) return;
                packages.clear();
                packages.addAll(fresh);
                pkgSel.clear();
                pkgBusy = false;
                renderPackages();
                updatePkgButtons();
                out.setText("Удалено пакетов: " + okCount + " из " + chosen.size() + "\n\n" + logText);
            });
        }, () -> {});
    }

    // ================================================================ PATH

    private void loadPath() {
        if (pathBusy) return;
        pathBusy = true;
        pathStatus.setText("Чтение PATH…");
        updatePathButtons();
        Theme.async(() -> {
            String up = WinPython.userPath();
            SwingUtilities.invokeLater(() -> {
                pathEntries = WinPython.splitPath(up);
                renderPath();
                pathBusy = false;
                updatePathButtons();
            });
        }, () -> pathBusy = false);
    }

    private void renderPath() {
        pathCard.removeAll();
        pathChecks.clear();
        if (pathEntries.isEmpty()) {
            JLabel l = Theme.plain("PATH пользователя пуст — добавьте программу кнопкой «Добавить программу в PATH…».", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            pathCard.add(l);
        }
        for (String e : pathEntries) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(7, 0, 7, 0));
            JCheckBox cb = Theme.check("", false);
            pathChecks.put(e, cb);
            cb.addItemListener(ev -> updatePathButtons());
            row.add(cb, BorderLayout.WEST);
            boolean exists = false;
            try { exists = Files.exists(Path.of(e.replace("\"", "").trim())); } catch (Exception ignored) {}
            String sub = "<span style='font-family:Consolas;font-size:12px;color:#CBD5E1'>" + esc(e) + "</span>"
                    + (exists ? "" : "  <span style='color:#F5C04A'>— папка не найдена</span>");
            JLabel l = Theme.htmlLabel(sub, 640, 12.5f, Theme.MUTED);
            l.setToolTipText(e);
            row.add(l, BorderLayout.CENTER);
            final String pathEntry = e;
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showPathMenu(pathEntry, me));
            Theme.addRow(pathCard, row);
        }
        pathCard.revalidate();
        pathCard.repaint();
        revalidate();
        repaint();
        pathStatus.setText("Записей в PATH пользователя: " + pathEntries.size());
        updatePathButtons();
    }

    private void updatePathButtons() {
        pathRefreshBtn.setEnabled(!pathBusy);
        pathAddBtn.setEnabled(!pathBusy);
        int n = 0;
        for (JCheckBox cb : pathChecks.values()) if (cb.isSelected()) n++;
        pathRemoveBtn.setEnabled(!pathBusy && n > 0);
        pathRemoveBtn.setText(n > 0 ? "Удалить из PATH (" + n + ")" : "Удалить из PATH");
    }

    private void removeSelectedPath() {
        if (pathBusy) return;
        List<String> listToRemove = new ArrayList<>();
        for (String e : pathEntries) {
            JCheckBox cb = pathChecks.get(e);
            if (cb != null && cb.isSelected()) listToRemove.add(e);
        }
        removePaths(listToRemove);
    }

    private void removePaths(List<String> listToRemove) {
        if (pathBusy) return;
        final List<String> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        for (String e : listToRemove) {
            if (e == null || !pathEntries.contains(e)) continue;
            chosen.add(e);
            if (list.length() < 1400) list.append("• ").append(esc(e)).append("<br>");
        }
        if (chosen.isEmpty()) return;
        String msg = "Будут удалены записи из PATH пользователя: <b>" + chosen.size() + "</b><br><br>" + list
                + "<br>Старый PATH сохраняется в data\\backups. Программы из этих папок перестанут находиться по имени в командной строке, пока вы не добавите их снова.";
        if (!Theme.confirm(this, "Удаление из PATH", msg, "Удалить из PATH", true)) return;
        pathBusy = true;
        updatePathButtons();
        Theme.async(() -> {
            Set<String> want = new HashSet<>();
            for (String c : chosen) want.add(WinPython.normDir(c));
            List<String> kept = new ArrayList<>();
            for (String e : pathEntries) if (!want.contains(WinPython.normDir(e))) kept.add(e);
            String err = WinPython.applyUserPath(kept, "удалено записей PATH пользователя: " + chosen.size());
            String up = WinPython.userPath();
            SwingUtilities.invokeLater(() -> {
                pathEntries = WinPython.splitPath(up);
                renderPath();
                pathBusy = false;
                updatePathButtons();
                out.setText(err == null
                        ? "Удалено записей PATH: " + chosen.size() + "\nPATH пользователя обновлён — новые окна программ уже видят изменения."
                        : "Не удалось изменить PATH: " + err);
            });
        }, () -> pathBusy = false);
    }

    private void showAddPathDialog() {
        if (pathBusy) return;
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Добавить программу в PATH", true)
                : new JDialog((Frame) null, "Добавить программу в PATH", true);
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        JLabel head = Theme.htmlLabel("Укажите .exe-файл программы или её папку — папка будет добавлена в PATH пользователя. После этого программу можно будет запускать по имени из командной строки. Старый PATH сохраняется в data\\backups.", 620, 13f, Theme.TEXT);
        root.add(head, BorderLayout.NORTH);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        final JTextField field = new JTextField();
        field.setBackground(Theme.INPUT);
        field.setForeground(Theme.TEXT);
        field.setCaretColor(Theme.TEXT);
        field.setFont(Theme.font(Font.PLAIN, 13.5f));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(field);
        center.add(Box.createVerticalStrut(10));

        JPanel ch = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        ch.setOpaque(false);
        ch.setAlignmentX(Component.LEFT_ALIGNMENT);
        Theme.PillButton pickFile = new Theme.PillButton("Обзор файла…", new Color(0x2A3A57), Theme.TEXT);
        Theme.PillButton pickDir = new Theme.PillButton("Обзор папки…", new Color(0x2A3A57), Theme.TEXT);
        pickFile.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            if (fc.showOpenDialog(dlg) == JFileChooser.APPROVE_OPTION) field.setText(fc.getSelectedFile().getAbsolutePath());
        });
        pickDir.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(dlg) == JFileChooser.APPROVE_OPTION) field.setText(fc.getSelectedFile().getAbsolutePath());
        });
        ch.add(pickFile);
        ch.add(pickDir);
        center.add(ch);
        root.add(center, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton cancel = new Theme.PillButton("Отмена", new Color(0x2A3A57), Theme.TEXT);
        Theme.PillButton ok = new Theme.PillButton("Добавить в PATH", Theme.ACCENT_DARK, Color.WHITE);
        cancel.addActionListener(e -> dlg.dispose());
        ok.addActionListener(e -> {
            String txt = field.getText() == null ? "" : field.getText().trim().replace("\"", "");
            if (txt.isEmpty()) return;
            Path p;
            try { p = Path.of(txt); } catch (Exception ex) {
                Theme.info(dlg, "PATH", "Некорректный путь: " + esc(ex.getMessage()));
                return;
            }
            Path dir = Files.isDirectory(p) ? p : (Files.isRegularFile(p) ? p.getParent() : null);
            if (dir == null) {
                Theme.info(dlg, "PATH", "Путь не найден: " + esc(txt) + "<br>Укажите существующий файл .exe или папку.");
                return;
            }
            dlg.dispose();
            addDirToPath(dir.toString());
        });
        btns.add(cancel);
        btns.add(ok);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.pack();
        dlg.setSize(Math.max(660, dlg.getWidth()), dlg.getHeight());
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private void addDirToPath(String dir) {
        pathBusy = true;
        updatePathButtons();
        Theme.async(() -> {
            int added = WinPython.addDirsToPath(List.of(dir), "добавлено вручную: " + dir);
            String up = WinPython.userPath();
            SwingUtilities.invokeLater(() -> {
                pathEntries = WinPython.splitPath(up);
                renderPath();
                pathBusy = false;
                updatePathButtons();
                if (added > 0) out.setText("Папка добавлена в PATH пользователя:\n" + dir + "\nНовые окна командной строки уже видят изменение.");
                else if (added == 0) out.setText("Эта папка уже есть в PATH пользователя:\n" + dir);
                else out.setText("Не удалось изменить PATH пользователя для:\n" + dir);
            });
        }, () -> pathBusy = false);
    }

    // ================================================================ контекстные меню (правая кнопка мыши)

    private void togglePy(String exe) {
        JCheckBox cb = pyChecks.get(exe);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    private void togglePkg(String name) {
        JCheckBox cb = pkgChecks.get(name);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    private void togglePath(String e) {
        JCheckBox cb = pathChecks.get(e);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    private void openDirByPath(String dir) {
        try {
            Path p = Path.of(dir.replace("\"", "").trim());
            Path target = Files.isDirectory(p) ? p : p.getParent();
            if (target != null && Files.exists(target)) {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(target.toFile());
                } else {
                    new ProcessBuilder("explorer.exe", target.toString()).start();
                }
            } else {
                Theme.info(this, "Папка", "Папка не найдена: " + dir);
            }
        } catch (Exception e) {
            Theme.info(this, "Папка", "Не удалось открыть папку: " + e.getMessage());
        }
    }

    /** Контекстное меню версии Python (правая кнопка мыши). */
    private void showPyMenu(WinPython.PyInstall p, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        boolean marked = pySel.contains(p.exe);
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> togglePy(p.exe)));
        pm.add(Theme.item("Добавить в PATH", () -> addPythonsToPath(List.of(p)), !pyBusy));
        pm.add(Theme.item("Удалить версию…", () -> removePythons(List.of(p)), !pyBusy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Открыть папку Python", () -> openDirByPath(p.dir), p.dir != null && !p.dir.isEmpty()));
        pm.add(Theme.item("Копировать путь к python.exe", () -> Theme.copyText(p.exe), p.exe != null && !p.exe.isEmpty()));
        pm.add(Theme.item("Копировать версию", () -> Theme.copyText(p.version)));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }

    /** Контекстное меню пакета Python (правая кнопка мыши). */
    private void showPkgMenu(WinPython.PyPackage p, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        boolean isPip = p.name.equalsIgnoreCase("pip");
        if (isPip) {
            pm.add(Theme.item("pip — менеджер пакетов, не удаляется", null, false));
        } else {
            boolean marked = pkgSel.contains(p.name);
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> togglePkg(p.name)));
            pm.add(Theme.item("Удалить пакет…", () -> removePackages(List.of(p)), !pkgBusy && pkgPyExe != null));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(p.name)));
        pm.add(Theme.item("Копировать версию", () -> Theme.copyText(p.version)));
        pm.add(Theme.item("Копировать название и версию", () -> Theme.copyText(p.name + " " + p.version)));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }

    /** Контекстное меню записи PATH (правая кнопка мыши). */
    private void showPathMenu(String e, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        JCheckBox cb = pathChecks.get(e);
        boolean marked = cb != null && cb.isSelected();
        pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> togglePath(e)));
        pm.add(Theme.item("Удалить из PATH…", () -> {
            if (cb != null && !cb.isSelected()) cb.setSelected(true);
            removePaths(List.of(e));
        }, !pathBusy));
        pm.add(Theme.menuSeparator());
        boolean exists = false;
        try { exists = Files.exists(Path.of(e.replace("\"", "").trim())); } catch (Exception ignored) {}
        pm.add(Theme.item("Открыть папку", () -> openDirByPath(e), exists));
        pm.add(Theme.item("Копировать путь", () -> Theme.copyText(e)));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

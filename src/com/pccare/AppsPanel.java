package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Экран приложений: список Appx-пакетов, удаление и переустановка выбранных. */
@SuppressWarnings("serial")
public final class AppsPanel extends Page implements Screen {
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField filterField = new JTextField();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить список", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить выбранные", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton repairBtn = new Theme.PillButton("Переустановить выбранные", new Color(0x2A3A57), Theme.TEXT);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(7);
    private final List<Windows.Appx> all = new ArrayList<>();
    private boolean busy = false, loaded = false;

    public AppsPanel() {
        addL(Theme.screenHeader("📦", "Приложения",
                "Встроенные приложения Windows и приложения из Microsoft Store. Отсюда их можно удалить или попробовать переустановить."));
        gap(16);
        addL(Theme.tip("Помеченные замком «не удаляется» защищены самой Windows — их удалить нельзя. Остальные можно удалить; вернуть приложение можно через Microsoft Store. Перед удалением список выбранных сохраняется в резервной копии (removed-apps.txt). Кнопка «Переустановить» заново регистрирует приложение — это помогает, если оно перестало открываться."));
        gap(16);

        filterField.setBackground(Theme.INPUT);
        filterField.setForeground(Theme.TEXT);
        filterField.setCaretColor(Theme.TEXT);
        filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        filterField.setPreferredSize(new Dimension(300, 36));
        filterField.setToolTipText("Фильтр по названию или издателю");
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { renderList(); }
            @Override public void removeUpdate(DocumentEvent e) { renderList(); }
            @Override public void changedUpdate(DocumentEvent e) { renderList(); }
        });

        refreshBtn.addActionListener(e -> reload());
        removeBtn.addActionListener(e -> removeSelected());
        repairBtn.addActionListener(e -> repairSelected());
        removeBtn.setEnabled(false);
        repairBtn.setEnabled(false);

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterRow.setOpaque(false);
        filterRow.add(Theme.plain("Поиск:", 13f, Theme.MUTED));
        filterRow.add(filterField);
        filterRow.add(status);
        addL(filterRow);
        gap(8);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(removeBtn);
        actions.add(repairBtn);
        addL(actions);
        gap(10);

        addL(listCard);
        gap(14);
        addL(Theme.outputCard(out, 130));
        out.setText("Здесь появится результат удаления или переустановки.");
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) reload();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        if (b) { removeBtn.setEnabled(false); repairBtn.setEnabled(false); }
        else updateButtons();
    }

    private void reload() {
        if (busy) return;
        setBusy(true);
        status.setText("Загрузка списка приложений…");
        Theme.async(() -> {
            List<Windows.Appx> list = Windows.listApps();
            AppIcons.preloadAppx(list);
            SwingUtilities.invokeLater(() -> {
                all.clear();
                all.addAll(list);
                Set<String> names = new LinkedHashSet<>();
                for (Windows.Appx a : all) if (!a.nonRemovable) names.add(a.name);
                selected.retainAll(names);
                loaded = true;
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = filterField.getText() == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (Windows.Appx a : all) {
            if (!q.isEmpty()
                    && !a.name.toLowerCase(Locale.ROOT).contains(q)
                    && !a.publisher.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(9, 0, 9, 0));
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            left.setOpaque(false);
            JCheckBox rowCb = null;
            if (a.nonRemovable) {
                JLabel lock = new JLabel(new Theme.EmojiIcon("🔒", 14));
                lock.setForeground(Theme.MUTED);
                left.add(lock);
            } else {
                JCheckBox cb = Theme.check("", selected.contains(a.name));
                checks.put(a.name, cb);
                rowCb = cb;
                cb.addItemListener(e -> {
                    if (cb.isSelected()) selected.add(a.name);
                    else selected.remove(a.name);
                    updateButtons();
                });
                left.add(cb);
            }
            left.add(new JLabel(AppIcons.getAppx(a, 26)));
            row.add(left, BorderLayout.WEST);
            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel t = new JLabel(a.name);
            t.setFont(Theme.font(Font.BOLD, 13.5f));
            t.setForeground(Theme.TEXT);
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            String pub = a.publisher.length() > 48 ? a.publisher.substring(0, 47) + "…" : a.publisher;
            JLabel p = Theme.plain(pub + "  ·  v" + a.version, 12f, Theme.MUTED);
            p.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(t);
            texts.add(p);
            row.add(texts, BorderLayout.CENTER);
            if (a.nonRemovable) {
                JLabel b = new JLabel("не удаляется", new Theme.EmojiIcon("🔒", 11), SwingConstants.RIGHT);
                b.setFont(Theme.font(Font.BOLD, 12f));
                b.setForeground(Theme.WARN);
                b.setIconTextGap(6);
                row.add(b, BorderLayout.EAST);
            }
            if (rowCb != null) Theme.bindRow(row, rowCb);
            Theme.onRightClick(row, me -> showMenu(a, me));
            Theme.addRow(listCard, row);
        }
        if (shown == 0) {
            JLabel l = Theme.plain(all.isEmpty() ? "Список приложений пуст (не удалось получить данные)." : "По фильтру ничего не найдено.",
                    14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        updateButtons();
    }

    private void updateButtons() {
        int removable = 0;
        for (Windows.Appx a : all) if (!a.nonRemovable) removable++;
        int sel = selected.size();
        if (!busy) {
            removeBtn.setEnabled(sel > 0);
            removeBtn.setText(sel > 0 ? "Удалить выбранные (" + sel + ")" : "Удалить выбранные");
            repairBtn.setEnabled(sel > 0);
            repairBtn.setText(sel > 0 ? "Переустановить выбранные (" + sel + ")" : "Переустановить выбранные");
        }
        status.setText("Всего: " + all.size() + " · можно удалить: " + removable + " · выбрано: " + sel);
    }

    private List<Windows.Appx> chosenApps() {
        List<Windows.Appx> res = new ArrayList<>();
        for (Windows.Appx a : all) if (selected.contains(a.name) && !a.nonRemovable) res.add(a);
        return res;
    }

    private void removeSelected() {
        if (busy) return;
        final List<Windows.Appx> chosen = chosenApps();
        if (chosen.isEmpty()) return;
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < chosen.size() && i < 14; i++) {
            list.append("• ").append(chosen.get(i).name).append("<br>");
        }
        if (chosen.size() > 14) list.append("… и ещё ").append(chosen.size() - 14).append("<br>");
        String msg = "Будут удалены приложения: <b>" + chosen.size() + "</b><br><br>" + list
                + "<br>Удаляются только для текущей учётной записи. Вернуть приложение можно через Microsoft Store. "
                + "Список удалённых сохранится в резервной копии (removed-apps.txt). Удалить выбранные?";
        if (!Theme.confirm(this, "Удаление приложений", msg, "Удалить", true)) return;

        final ProgressDialog pd = ProgressDialog.open(this, "Удаление приложений", "Удаление приложений: " + chosen.size());
        setBusy(true);
        status.setText("Удаление приложений…");
        out.setText("Удаление выбранных приложений…\n");
        Theme.async(() -> {
            try {
                Path session = Utils.newBackupSession("приложения");
                StringBuilder log = new StringBuilder();
                pd.stage("Сохранение списка удаляемых приложений…");
                pd.info("Сохранение резервной копии списка приложений…");
                for (Windows.Appx a : chosen) {
                    try {
                        Files.writeString(session.resolve("removed-apps.txt"),
                                a.name + "\t" + a.fullName + System.lineSeparator(),
                                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (Exception ignored) {}
                }
                int ok = 0;
                final int n = chosen.size();
                for (int i = 0; i < n; i++) {
                    Windows.Appx a = chosen.get(i);
                    final int idx = i;
                    SwingUtilities.invokeLater(() -> {
                        pd.stage("Удаление " + (idx + 1) + " из " + n + ": " + a.name);
                        status.setText("Удаление приложений: " + (idx + 1) + " из " + n + " — " + a.name + "…");
                    });
                    pd.step(i + 1, n, "Удаляется приложение: " + a.name);
                    String err = Windows.removeApp(a.fullName);
                    if (err == null) {
                        ok++;
                        log.append("[OK] ").append(a.name).append(" — удалено\n");
                        pd.info("[OK] " + a.name + " — удалено");
                        AppData.history("Удалено приложение Store: " + a.name);
                    } else {
                        log.append("[ОШИБКА] ").append(a.name).append(" — ").append(err).append("\n");
                        pd.info("[ОШИБКА] " + a.name + " — " + err);
                    }
                    final String report = log.toString();
                    SwingUtilities.invokeLater(() -> {
                        out.setText(report);
                        out.setCaretPosition(out.getDocument().getLength());
                    });
                }
                pd.stage("Обновление списка приложений…");
                pd.info("Обновление списка приложений…");
                List<Windows.Appx> fresh = Windows.listApps();
                AppIcons.preloadAppx(fresh);
                final String logText = log.toString();
                final int okCount = ok;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    all.clear();
                    all.addAll(fresh);
                    Set<String> names = new LinkedHashSet<>();
                    for (Windows.Appx a : all) if (!a.nonRemovable) names.add(a.name);
                    selected.retainAll(names);
                    renderList();
                    out.setText("Удалено приложений: " + okCount + " из " + chosen.size()
                            + "\nРезервная копия (список удалённых): " + session + "\n\n" + logText);
                    status.setText("Готово: удалено " + okCount + " из " + chosen.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Удаление приложений: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления приложений: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    private void repairSelected() {
        if (busy) return;
        repairApps(chosenApps());
    }

    private void repairApps(List<Windows.Appx> list) {
        if (busy) return;
        final List<Windows.Appx> chosen = new ArrayList<>();
        for (Windows.Appx a : list) if (!a.nonRemovable) chosen.add(a);
        if (chosen.isEmpty()) return;
        String msg = "Попытаться переустановить выбранные приложения: <b>" + chosen.size() + "</b>?<br><br>"
                + "Для каждого приложения заново регистрируется его манифест — это помогает, если приложение перестало открываться. "
                + "Системные приложения Windows так восстановить обычно нельзя (появится сообщение об ошибке), но это безопасно.";
        if (!Theme.confirm(this, "Переустановка приложений", msg, "Переустановить", false)) return;

        setBusy(true);
        status.setText("Переустановка приложений…");
        out.setText("Переустановка выбранных приложений…\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            int ok = 0;
            for (Windows.Appx a : chosen) {
                String err = Windows.repairApp(a.fullName);
                if (err == null) { ok++; log.append("[OK] ").append(a.name).append(" — переустановлено (зарегистрировано заново)\n"); AppData.history("Переустановлено приложение Store: " + a.name); }
                else log.append("[ОШИБКА] ").append(a.name).append(" — ").append(err).append("\n");
            }
            final String logText = log.toString();
            final int okCount = ok;
            SwingUtilities.invokeLater(() -> {
                out.setText("Успешно переустановлено: " + okCount + " из " + chosen.size() + "\n\n" + logText);
                status.setText("Готово: переустановлено " + okCount + " из " + chosen.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void toggleApp(String name) {
        JCheckBox cb = checks.get(name);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    private void showDetails(Windows.Appx a) {
        Theme.info(this, "О приложении",
                "<b>" + a.name + "</b><br><br>"
                        + "Издатель: " + a.publisher + "<br>"
                        + "Версия: " + a.version + "<br>"
                        + "Полное имя: <span style='font-family:Consolas'>" + a.fullName + "</span><br>"
                        + "Папка: <span style='font-family:Consolas'>" + (a.installLocation == null || a.installLocation.isEmpty() ? "не указана" : a.installLocation) + "</span><br>"
                        + (a.nonRemovable ? "<br><span style='color:#F5C04A'>Приложение защищено Windows — удалить нельзя.</span>" : ""));
    }

    /** Контекстное меню строки приложения (правая кнопка мыши). */
    private void showMenu(Windows.Appx a, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        if (a.nonRemovable) {
            pm.add(Theme.item("Защищено Windows — удалить нельзя", null, false));
        } else {
            boolean marked = selected.contains(a.name);
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleApp(a.name)));
            pm.add(Theme.item("Переустановить приложение", () -> repairApps(List.of(a)), !busy));
            pm.add(Theme.item("Удалить приложение…", () -> {
                if (!selected.contains(a.name)) toggleApp(a.name);
                removeSelected();
            }, !busy));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Подробности", () -> showDetails(a)));
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(a.name)));
        pm.add(Theme.item("Копировать полное имя", () -> Theme.copyText(a.fullName)));
        pm.add(Theme.item("Копировать папку", () -> Theme.copyText(a.installLocation),
                a.installLocation != null && !a.installLocation.isEmpty()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Полная автозагрузка: реестр, Winlogon, папки, задачи планировщика, службы. */
@SuppressWarnings("serial")
public final class AutoRunPanel extends Page implements Screen, Searchable {
    private final JPanel cardsPanel = Cards.grid();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final Map<String, Theme.RoundedPanel> cardByKey = new LinkedHashMap<>();
    private final Map<String, Cards.Tile> tileByKey = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton disableBtn = new Theme.PillButton("Отключить выбранное", Theme.DANGER_DARK, Color.WHITE);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JCheckBox showSystemBox = Theme.check("Показывать системные", true);
    private final JTextArea out = Theme.outputArea(7);
    private final List<WinAuto.Entry> entries = new ArrayList<>();
    private boolean loaded = false, busy = false;
    private String searchQuery = "";

    public AutoRunPanel() {
        addL(Theme.screenHeader("🚀", "Автозагрузка",
                "Все места, откуда программы запускаются вместе с Windows: реестр Run/RunOnce, Winlogon, папки автозагрузки, задачи планировщика и автоматические службы.",
                "Жёлтая пометка «Внимание» — системный компонент, отключайте его, только если уверены. Красная «Файл не найден» — мёртвый элемент, его можно смело убирать. Замок — запись Winlogon, она только для просмотра. Перед отключением создаётся резервная копия в data\\backups рядом с программой; вернуть отключённое можно на вкладке «Резервные копии»."));
        gap(16);

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterRow.setOpaque(false);
        filterRow.add(status);
        showSystemBox.setToolTipText("Отметьте, чтобы показывать системные элементы; снимите — скрыть их");
        showSystemBox.addItemListener(e -> renderList());
        filterRow.add(showSystemBox);
        addL(filterRow);
        gap(8);

        refreshBtn.addActionListener(e -> refresh());
        disableBtn.addActionListener(e -> disableSelected());
        disableBtn.setEnabled(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        actions.add(refreshBtn);
        actions.add(disableBtn);
        addL(actions);
        gap(10);

        addL(cardsPanel);
        gap(14);
        addL(Theme.outputCard(out, 140));
        out.setText("Здесь появится результат отключения.");
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) refresh();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        if (b) disableBtn.setEnabled(false);
        else updateDisableButton();
    }

    private void refresh() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение всех источников автозагрузки…");
        Theme.async(() -> {
            List<WinAuto.Entry> list = WinAuto.list();
            preloadIcons(list);
            SwingUtilities.invokeLater(() -> {
                entries.clear();
                entries.addAll(list);
                Set<String> alive = new LinkedHashSet<>();
                for (WinAuto.Entry e : entries) if (!"winlogon".equals(e.kind)) alive.add(e.key());
                selected.retainAll(alive);
                renderList();
                loaded = true;
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shortKind(String kind) {
        switch (kind) {
            case "run": return "реестр";
            case "file": return "папка";
            case "task": return "задача";
            case "service": return "служба";
            case "winlogon": return "Winlogon";
            default: return kind;
        }
    }

    private static String iconSource(WinAuto.Entry e) {
        try {
            if (e.filePath != null && !e.filePath.isEmpty()) return e.filePath;
            if (e.target != null && e.target.contains("\\") && e.target.toLowerCase(Locale.ROOT).endsWith(".exe")) return e.target;
        } catch (Exception ignored) {}
        return null;
    }

    private static void preloadIcons(List<WinAuto.Entry> list) {
        List<String> s = new ArrayList<>();
        for (WinAuto.Entry e : list) {
            String p = iconSource(e);
            if (p != null) s.add(p);
        }
        AppIcons.preloadExe(s);
    }

    @Override
    public void setSearchQuery(String query) {
        searchQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        renderList();
    }

    private static Color kindColor(String kind) {
        switch (kind == null ? "" : kind) {
            case "file": return Theme.CYAN;
            case "task": return Theme.SUCCESS;
            case "service": return Theme.BLUE;
            case "winlogon": return Theme.WARN;
            default: return Theme.ACCENT;
        }
    }

    /** Короткая подпись источника для карточки: «Планировщик · \\Microsoft\\Office · Ready» → «Microsoft Office». */
    private static String shortSource(String source) {
        if (source == null) return "";
        String s = source.trim();
        if (s.isEmpty()) return "";
        if (s.contains("\\")) {
            for (String part : s.split(" · ")) {
                String t = part.trim();
                if (!t.startsWith("\\")) continue;
                StringBuilder out = new StringBuilder();
                for (String seg : t.split("\\\\")) {
                    String w = seg.trim();
                    if (w.isEmpty() || w.equalsIgnoreCase("Ready") || w.matches("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
                            || w.matches("\\{[0-9A-Fa-f-]{8,}\\}") || w.matches("[A-Za-z0-9._-]{24,}")) continue;
                    if (out.length() > 0) out.append(' ');
                    out.append(w);
                    if (out.length() >= 24) break;
                }
                if (out.length() > 0) return out.toString();
            }
        }
        int dot = s.indexOf(" · ");
        return dot > 0 ? s.substring(0, dot) : s;
    }

    private void showEntryDetails(WinAuto.Entry e) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(e.name)).append("</b><br><br>");
        b.append("<b>Тип:</b> ").append(esc(shortKind(e.kind))).append("<br>");
        if (e.source != null && !e.source.isEmpty()) b.append("<b>Источник:</b> ").append(esc(e.source)).append("<br>");
        b.append("<b>Команда:</b><br><span style='font-family:Consolas;font-size:11.5px'>")
                .append(esc(e.command == null || e.command.isEmpty() ? "(не указана)" : e.command)).append("</span><br>");
        if (e.targetMissing) b.append("<br><span style='color:#F87171'>Файл не найден — элемент ссылается на отсутствующий файл.</span>");
        else if (e.systemHint) b.append("<br><span style='color:#F5C04A'>Похоже на системный компонент — отключайте, только если уверены, что он не нужен.</span>");
        Theme.info(this, "Об элементе автозагрузки", b.toString());
    }

    private void renderList() {
        cardsPanel.removeAll();
        checks.clear();
        cardByKey.clear();
        tileByKey.clear();
        String q = searchQuery;
        int shown = 0;
        for (WinAuto.Entry e : entries) {
            boolean sysEntry = e.systemHint || "winlogon".equals(e.kind);
            if (!showSystemBox.isSelected() && sysEntry) continue;
            String hay = ((e.name == null ? "" : e.name) + " " + (e.command == null ? "" : e.command) + " " + (e.source == null ? "" : e.source)).toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            shown++;
            String key = e.key();
            boolean winlogon = "winlogon".equals(e.kind);
            boolean sel = selected.contains(key);
            Theme.RoundedPanel card = Cards.card(sel);
            Cards.Tile tile = new Cards.Tile();
            String isrc = iconSource(e);
            tile.icon = AppIcons.get(isrc == null ? "" : isrc, 80, e.name);
            tile.badge = shortKind(e.kind).toUpperCase(Locale.ROOT);
            tile.badgeColor = kindColor(e.kind);
            tile.selected = sel;
            tile.locked = winlogon;
            tile.setPreferredSize(new Dimension(240, 150));
            card.add(tile, BorderLayout.CENTER);
            cardByKey.put(key, card);
            tileByKey.put(key, tile);

            if (!winlogon) {
                JCheckBox cb = Theme.check("", sel);
                checks.put(key, cb);
                cb.addItemListener(ev -> {
                    if (cb.isSelected()) selected.add(key);
                    else selected.remove(key);
                    updateDisableButton();
                    Cards.refreshSelection(cardByKey, tileByKey, selected);
                });
            }

            String d = "<span style='color:#92A4BF'>" + esc(Cards.shorten(shortSource(e.source), 40)) + "</span>";
            String badgeText = "";
            Color badgeColor = Theme.WARN;
            if (winlogon) {
                badgeText = "только просмотр";
            } else if (e.targetMissing) {
                badgeText = "файл не найден";
                badgeColor = Theme.DANGER;
            } else if (e.systemHint) {
                badgeText = "системный";
            }

            Cards.IconButton info = new Cards.IconButton("info", "Подробнее об элементе", null, () -> showEntryDetails(e));
            Cards.IconButton folder = new Cards.IconButton("openFolder", "Открыть папку с файлом", null, () -> openLocation(e));
            folder.setEnabledAction(!winlogon && locationOf(e) != null);
            Cards.IconButton trash = winlogon ? null : new Cards.IconButton("trash", "Отключить элемент", Theme.DANGER, () -> disableEntries(List.of(e)));
            card.add(Cards.bottom(e.name, badgeText, badgeColor, d.toString(), info, folder, trash), BorderLayout.SOUTH);
            if (!winlogon) Cards.installClick(card, () -> toggleKey(key));
            Theme.onRightClick(card, me -> showMenu(e, me));
            cardsPanel.add(card);
        }
        if (shown == 0) {
            cardsPanel.add(Cards.emptyLabel(entries.isEmpty() ? "Элементы автозагрузки не найдены." : "По фильтру ничего не найдено."));
        }
        Cards.finish(cardsPanel, shown == 0);
        revalidate();
        repaint();
        int system = 0;
        for (WinAuto.Entry e : entries) if (e.systemHint) system++;
        status.setText("Всего: " + entries.size() + " · системных: " + system + " · выбрано: " + selected.size());
        updateDisableButton();
    }

    private void updateDisableButton() {
        if (busy) { disableBtn.setEnabled(false); return; }
        int n = 0;
        for (WinAuto.Entry e : entries) if (!"winlogon".equals(e.kind) && selected.contains(e.key())) n++;
        disableBtn.setEnabled(n > 0);
        disableBtn.setText(n > 0 ? "Отключить выбранное (" + n + ")" : "Отключить выбранное");
    }

    private void disableSelected() {
        if (busy) return;
        List<WinAuto.Entry> listToDisable = new ArrayList<>();
        for (WinAuto.Entry e : entries) {
            if (selected.contains(e.key()) && !"winlogon".equals(e.kind)) listToDisable.add(e);
        }
        disableEntries(listToDisable);
    }

    private void disableEntries(List<WinAuto.Entry> listToDisable) {
        if (busy) return;
        final List<WinAuto.Entry> chosen = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        boolean hasSystem = false;
        for (WinAuto.Entry e : listToDisable) {
            if ("winlogon".equals(e.kind)) continue;
            chosen.add(e);
            if (e.systemHint) hasSystem = true;
            if (list.length() < 1500) {
                list.append("• ").append(esc(e.name)).append(" <span style='color:#8FA3C0'>(").append(shortKind(e.kind)).append(")</span>")
                        .append(e.targetMissing ? " — <span style='color:#F87171'>файл не найден</span>" : "").append("<br>");
            }
        }
        if (chosen.isEmpty()) return;
        String msg = "Будет отключено элементов автозагрузки: <b>" + chosen.size() + "</b><br><br>" + list
                + (hasSystem ? "<br><b style='color:#F5C04A'>Внимание: среди выбранных есть системные компоненты.</b> Отключайте их, только если уверены, что они не нужны.<br>" : "")
                + "<br>Перед отключением создаётся резервная копия в data\\backups рядом с программой (записи реестра — в .reg, задачи — в XML, службы — с прежним типом запуска). Вернуть отключённое можно на вкладке «Резервные копии».";
        if (!Theme.confirm(this, "Отключение автозагрузки", msg, "Отключить", true)) return;

        setBusy(true);
        status.setText("Отключение…");
        out.setText("Отключение элементов автозагрузки…\n");
        Theme.async(() -> {
            Path session = Utils.newBackupSession("автозагрузка");
            StringBuilder log = new StringBuilder();
            int ok = 0;
            for (WinAuto.Entry e : chosen) {
                String err = WinAuto.disable(e, session);
                if (err == null) { ok++; log.append("[OK] ").append(e.name).append(" — отключено\n"); }
                else log.append("[ОШИБКА] ").append(e.name).append(" — ").append(err).append("\n");
            }
            List<WinAuto.Entry> fresh = WinAuto.list();
            preloadIcons(fresh);
            final String logText = log.toString();
            final int okCount = ok;
            SwingUtilities.invokeLater(() -> {
                entries.clear();
                entries.addAll(fresh);
                selected.clear();
                renderList();
                out.setText("Отключено: " + okCount + " из " + chosen.size() + "\nРезервная копия: " + session + "\n\n" + logText);
                status.setText("Готово: отключено " + okCount + " из " + chosen.size() + " · всего: " + entries.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void toggleKey(String key) {
        JCheckBox cb = checks.get(key);
        if (cb != null) cb.setSelected(!cb.isSelected());
    }

    /** Путь к файлу, который можно показать в проводнике (файл автозагрузки или программа). */
    private static Path locationOf(WinAuto.Entry e) {
        try {
            if (e.filePath != null && !e.filePath.isEmpty()) return Path.of(e.filePath);
            if (e.target != null && e.target.contains("\\")) return Path.of(e.target);
        } catch (Exception ignored) {}
        return null;
    }

    private void openLocation(WinAuto.Entry e) {
        Path f = locationOf(e);
        if (f == null) { Theme.info(this, "Расположение", "Для этого элемента не указан путь к файлу."); return; }
        try {
            if (java.nio.file.Files.exists(f)) {
                new ProcessBuilder("explorer.exe", "/select," + f).start();
            } else {
                Path dir = f.getParent();
                if (dir != null && java.nio.file.Files.isDirectory(dir)) Desktop.getDesktop().open(dir.toFile());
                else Theme.info(this, "Расположение", "Файл не найден: " + f);
            }
        } catch (Exception ex) {
            Theme.info(this, "Расположение", "Не удалось открыть папку: " + ex.getMessage());
        }
    }

    /** Контекстное меню строки автозагрузки (правая кнопка мыши). */
    private void showMenu(WinAuto.Entry e, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        String key = e.key();
        boolean winlogon = "winlogon".equals(e.kind);
        if (winlogon) {
            pm.add(Theme.item("Запись Winlogon — только для просмотра", null, false));
        } else {
            boolean marked = selected.contains(key);
            pm.add(Theme.item(marked ? "Снять отметку" : "Отметить", () -> toggleKey(key)));
            pm.add(Theme.item("Отключить элемент", () -> disableEntries(List.of(e)), !busy));
        }
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Открыть папку с файлом", () -> openLocation(e), !winlogon && locationOf(e) != null));
        pm.add(Theme.item("Копировать команду", () -> Theme.copyText(e.command), e.command != null && !e.command.isEmpty()));
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(e.name)));
        pm.add(Theme.item("Копировать источник", () -> Theme.copyText(e.source), e.source != null && !e.source.isEmpty()));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}

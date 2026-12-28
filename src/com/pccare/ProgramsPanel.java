package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Экран «Программы»: установленные программы, удаление с поиском и очисткой следов. */
@SuppressWarnings("serial")
public final class ProgramsPanel extends Page implements Screen, Searchable {
    private String searchQuery = "";

    @Override
    public void setSearchQuery(String query) {
        searchQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        renderList();
    }
    private final JPanel cardsPanel = new JPanel(new GridLayout(0, 4, 14, 14));
    private final Map<String, Theme.RoundedPanel> cardByKey = new LinkedHashMap<>();
    private final Map<String, ProgramTile> tileByKey = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Theme.MenuButton checkMenuBtn;
    private final Theme.MenuButton installMenuBtn;
    private final Theme.MenuButton snapshotMenuBtn;
    private final Theme.MenuButton listMenuBtn;
    private final Map<String, Antivirus.ScanResult> avByPath = new HashMap<>();
    private final Map<String, VirusTotal.VtResult> vtByPath = new HashMap<>();
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(10);
    private final List<WinSoftware.Program> all = new ArrayList<>();
    private final Map<String, String> iconSources = new HashMap<>();
    private boolean busy = false, loaded = false;

    public ProgramsPanel() {
        addL(Theme.screenHeader("🧰", "Программы",
                "Установленные программы Windows. Удаление — штатным деинсталлятором, затем поиск и очистка оставшихся следов: папок, ярлыков и ключей реестра.",
                "Отметьте одну программу и выберите «Список и удаление» → «Удалить программу…». Сначала запустится её штатный деинсталлятор (может открыться отдельное окно). После удаления программа найдёт остатки — папки в AppData, ярлыки в меню «Пуск» и на рабочем столе, ключи реестра — и покажет списком: вы сами решите, что чистить. Явные следы отмечены заранее, совпадения по названию — нет. Ключи реестра перед удалением экспортируются в data\\backups. Удаление программы необратимо."));
        gap(10);

        Color bg = new Color(0x2A3A57);
        checkMenuBtn = new Theme.MenuButton("Проверка", bg, Theme.TEXT, "shield", this::buildCheckMenu);
        installMenuBtn = new Theme.MenuButton("Установка", bg, Theme.TEXT, "download", this::buildInstallMenu);
        snapshotMenuBtn = new Theme.MenuButton("Снимок и следы", bg, Theme.TEXT, "save", this::buildSnapshotMenu);
        listMenuBtn = new Theme.MenuButton("Список и удаление", bg, Theme.TEXT, "trash", this::buildListMenu);
        addL(Theme.buttonGrid(4, checkMenuBtn, installMenuBtn, snapshotMenuBtn, listMenuBtn));
        gap(8);

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterRow.setOpaque(false);
        filterRow.add(status);
        addL(filterRow);
        gap(10);

        InstallWatcher.setListener(this::onAutoTracked);

        cardsPanel.setOpaque(false);
        cardsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(cardsPanel);
        gap(14);
        addL(Theme.outputCard(out, 190));
        out.setText("Здесь появится ход удаления, очистки следов и антивирусных проверок.");
    }

    private void buildCheckMenu(JPopupMenu pm) {
        boolean en = !busy;
        pm.add(Theme.item(avStatusText(), null, false));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Проверить подпись", this::scanSelectedPrograms, en));
        pm.add(Theme.item("Проверить VirusTotal", this::vtCheckSelectedPrograms, en));
        pm.add(Theme.item(ClamAv.available() ? "Проверить ClamAV" : "ClamAV…",
                () -> ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam), en));
        pm.add(Theme.item("Ключ VirusTotal…", this::changeVtKey, true));
    }

    private void buildInstallMenu(JPopupMenu pm) {
        boolean en = !busy;
        pm.add(Theme.item("Установка с отслеживанием…", this::trackInstall, en));
        pm.add(Theme.item("Песочница с откатом…", this::sandboxInstall, en));
        pm.add(Theme.item("Изолированная установка…", this::showIsoSandboxDialog, en));
    }

    private void buildSnapshotMenu(JPopupMenu pm) {
        boolean en = !busy;
        boolean hasSnap = InstallTracker.hasSnapshot();
        int tracked = InstallTracker.list().size();
        int traceCount = SandboxTraces.traceCount();
        pm.add(Theme.item(hasSnap ? "Обновить снимок ПК" : "Запомнить снимок ПК", this::rememberPcSnapshot, en));
        pm.add(Theme.item("Сравнить со снимком", this::comparePcSnapshot, en));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item(tracked > 0 ? "Записи установок (" + tracked + ")" : "Записи установок", this::showTrackedDialog, en));
        pm.add(Theme.item(traceCount > 0 ? "Следы песочницы (" + traceCount + ")" : "Следы песочницы",
                () -> SandboxTraces.showDialog(this, this::reload), en));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Автоперехват: " + (InstallWatcher.autoEnabled() ? "вкл" : "выкл"), this::toggleAutoWatch, en));
    }

    private void buildListMenu(JPopupMenu pm) {
        boolean en = !busy;
        boolean sel = findSelected() != null;
        pm.add(Theme.item("Обновить список", this::reload, en));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Удалить программу…", this::removeSelected, en && sel));
        pm.add(Theme.item("Пакетное удаление…", this::showBatchDialog, en));
        pm.add(Theme.item("Принудительное удаление…", this::forcedUninstall, en));
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) reload();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Вложенный прогресс одной программы внутри общего числа программ. */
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

    private void setBusy(boolean b) { setBusy(b, null); }

    private void setBusy(boolean b, String reason) {
        if (b && !busy) TraySupport.beginBusy(reason == null || reason.isBlank() ? "операция в разделе «Программы»" : reason);
        else if (!b && busy) TraySupport.endBusy();
        busy = b;
        checkMenuBtn.setEnabled(!b);
        installMenuBtn.setEnabled(!b);
        snapshotMenuBtn.setEnabled(!b);
        listMenuBtn.setEnabled(!b);
        if (!b) updateButtons();
    }

    private void reload() {
        if (busy) return;
        setBusy(true);
        status.setText("Чтение списка установленных программ…");
        Theme.async(() -> {
            List<WinSoftware.Program> list = WinSoftware.listPrograms();
            preloadIcons(list);
            SwingUtilities.invokeLater(() -> {
                applyPrograms(list);
                setBusy(false);
                loaded = true;
            });
        }, () -> setBusy(false));
    }

    private void preloadIcons(List<WinSoftware.Program> list) {
        Map<String, String> src = new HashMap<>();
        List<String> paths = new ArrayList<>();
        for (WinSoftware.Program p : list) {
            String s = WinSoftware.iconSource(p);
            if (s != null) {
                src.put(p.regPath, s);
                paths.add(s);
            }
        }
        AppIcons.preloadExe(paths);
        synchronized (iconSources) {
            iconSources.clear();
            iconSources.putAll(src);
        }
    }

    private void applyPrograms(List<WinSoftware.Program> list) {
        all.clear();
        all.addAll(list);
        Set<String> keys = new HashSet<>();
        for (WinSoftware.Program p : all) keys.add(p.regPath);
        selected.retainAll(keys);
        renderList();
    }

    private WinSoftware.Program findSelected() {
        for (WinSoftware.Program p : all) if (selected.contains(p.regPath)) return p;
        return null;
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private void renderList() {
        cardsPanel.removeAll();
        cardByKey.clear();
        tileByKey.clear();
        String q = searchQuery;
        int shown = 0;
        for (WinSoftware.Program p : all) {
            if (!q.isEmpty() && !p.name.toLowerCase(Locale.ROOT).contains(q) && !p.publisher.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            cardsPanel.add(makeProgramCard(p));
        }
        if (shown == 0) {
            cardsPanel.setLayout(new GridLayout(1, 1, 0, 0));
            JLabel l = Theme.plain(all.isEmpty() ? "Установленные программы не найдены." : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setHorizontalAlignment(SwingConstants.CENTER);
            l.setBorder(new EmptyBorder(24, 0, 24, 0));
            cardsPanel.add(l);
        } else {
            cardsPanel.setLayout(new GridLayout(0, 4, 14, 14));
        }
        cardsPanel.revalidate();
        cardsPanel.repaint();
        cardsPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, cardsPanel.getPreferredSize().height));
        revalidate();
        repaint();
        updateButtons();
    }

    /** Карточка программы в стиле галереи: визуал с иконкой, название, мини-описание, вес и кнопки. */
    private JComponent makeProgramCard(WinSoftware.Program p) {
        String key = p.regPath;
        boolean sel = selected.contains(key);
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.CARD, sel ? Theme.ACCENT : Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 8));
        card.setBorder(new EmptyBorder(9, 9, 9, 9));
        card.setPreferredSize(new Dimension(258, 262));

        String iconSrc;
        synchronized (iconSources) { iconSrc = iconSources.get(key); }
        ImageIcon icon = AppIcons.get(iconSrc == null ? "" : iconSrc, 80, p.name);

        ProgramTile tile = new ProgramTile();
        tile.icon = icon;
        tile.selected = sel;
        tile.badge = "ПРОГРАММА";
        tile.badgeColor = Theme.ACCENT;
        tile.setPreferredSize(new Dimension(240, 150));
        card.add(tile, BorderLayout.CENTER);
        cardByKey.put(key, card);
        tileByKey.put(key, tile);

        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        bottom.setOpaque(false);

        String purpose = WinSoftware.purposeOf(p);
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        JLabel title = new JLabel(shorten(p.name, 26));
        title.setFont(Theme.font(Font.BOLD, 15f));
        title.setForeground(Theme.TEXT);
        top.add(title, BorderLayout.CENTER);
        String sizeText = p.sizeKb > 0 ? Utils.bytes(p.sizeKb * 1024) : "—";
        top.add(sizeBadge(sizeText), BorderLayout.EAST);
        bottom.add(top, BorderLayout.NORTH);

        String pubText = p.publisher == null || p.publisher.isBlank() ? "" : shorten(p.publisher, 40);
        JLabel desc = Theme.htmlLabel(esc(pubText), 236, 12.5f, Theme.TEXT_2);
        desc.setToolTipText("Для чего: " + purpose);
        bottom.add(desc, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        actions.setOpaque(false);
        actions.add(new CardIconButton("info", "Подробнее о программе", false, () -> showDetails(p)));
        actions.add(new CardIconButton("openFolder", "Открыть папку установки", false, () -> openProgramFolder(p)));
        actions.add(new CardIconButton("trash", "Удалить программу…", true, () -> { selectProgram(p); removeSelected(); }));
        bottom.add(actions, BorderLayout.SOUTH);
        card.add(bottom, BorderLayout.SOUTH);

        StringBuilder tip = new StringBuilder("<html><b>").append(esc(shorten(p.name, 70))).append("</b><br>");
        List<String> m = new ArrayList<>();
        if (!p.publisher.isEmpty()) m.add(esc(p.publisher));
        if (!p.version.isEmpty()) m.add("v" + esc(p.version));
        if (p.sizeKb > 0) m.add(Utils.bytes(p.sizeKb * 1024));
        if (!m.isEmpty()) tip.append("<span style='color:#92A4BF'>").append(String.join(" · ", m)).append("</span><br>");
        tip.append("Для чего: ").append(esc(purpose));
        if (!p.installLocation.isEmpty()) tip.append("<br><span style='color:#6F83A0'>").append(esc(p.installLocation)).append("</span>");
        tip.append("</html>");
        card.setToolTipText(tip.toString());

        java.awt.event.MouseAdapter click = new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (selected.contains(key)) selected.remove(key);
                else { selected.clear(); selected.add(key); }
                refreshSelection();
                updateButtons();
            }
        };
        card.addMouseListener(click);
        tile.addMouseListener(click);
        Theme.onRightClick(card, me -> showMenu(p, me));
        return card;
    }

    /** Бейдж с весом программы (как «PNG» в галерее). */
    private static JComponent sizeBadge(String text) {
        Theme.RoundedPanel p = new Theme.RoundedPanel(10, Theme.alpha(Theme.ACCENT, 40), Theme.alpha(Theme.ACCENT, 190));
        p.setLayout(new BorderLayout());
        p.setBorder(new EmptyBorder(2, 9, 2, 9));
        JLabel l = Theme.plain(text, 11.5f, Theme.NEON_PURPLE);
        p.add(l, BorderLayout.CENTER);
        return p;
    }

    private void refreshSelection() {
        for (Map.Entry<String, Theme.RoundedPanel> en : cardByKey.entrySet()) {
            boolean s = selected.contains(en.getKey());
            en.getValue().setBorderColor(s ? Theme.ACCENT : Theme.BORDER_SOFT);
            en.getValue().repaint();
            ProgramTile t = tileByKey.get(en.getKey());
            if (t != null) { t.selected = s; t.repaint(); }
        }
    }

    private void updateButtons() {
        if (busy) return;
        WinSoftware.Program sel = findSelected();
        status.setText("Установлено программ: " + all.size() + (sel != null ? " · выбрано: «" + (sel.name.length() > 34 ? sel.name.substring(0, 33) + "…" : sel.name) + "»" : " · выбрано: 0"));
    }

    private void selectProgram(WinSoftware.Program p) {
        selected.clear();
        selected.add(p.regPath);
        refreshSelection();
        updateButtons();
    }

    /** Визуал карточки: тёмный градиент, крупная иконка программы, бейдж и кружок выбора. */
    private static final class ProgramTile extends JComponent {
        ImageIcon icon;
        String badge = "";
        Color badgeColor = Theme.ACCENT;
        boolean selected;

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            Theme.gradientRound(g, 0, 0, w, h, 10, new Color(0x21193A), new Color(0x141322), false);
            if (icon != null && icon.getIconWidth() > 0 && icon.getIconHeight() > 0) {
                int iw = icon.getIconWidth(), ih = icon.getIconHeight();
                // мягкая подложка под иконку
                int cw = Math.max(iw, ih) + 32, ch = cw;
                int rx = (w - cw) / 2, ry = (h - ch) / 2;
                Theme.fillRound(g, rx, ry, cw, ch, cw / 2.0, Theme.alpha(Color.WHITE, 14));
                g.drawImage(icon.getImage(), (w - iw) / 2, (h - ih) / 2, null);
            } else {
                g.setFont(Theme.font(Font.PLAIN, 12.5f));
                g.setColor(Theme.TEXT_2);
                String msg = "нет значка";
                FontMetrics fm = g.getFontMetrics();
                g.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2 + fm.getAscent() / 2);
            }
            if (badge != null && !badge.isEmpty()) {
                g.setFont(Theme.font(Font.BOLD, 10.5f));
                FontMetrics fm = g.getFontMetrics();
                int bw = fm.stringWidth(badge) + 18, bh = 20;
                Theme.fillRound(g, 8, 8, bw, bh, 10, Theme.alpha(Theme.BG, 215));
                Theme.drawRound(g, 8.5, 8.5, bw - 1, bh - 1, 9.5, Theme.alpha(badgeColor, 200), 1f);
                g.setColor(badgeColor);
                g.drawString(badge, 8 + 9, 8 + (bh + fm.getAscent() - fm.getDescent()) / 2);
            }
            int cx = w - 8 - 20, cy = 8;
            if (selected) {
                Theme.fillRound(g, cx, cy, 20, 20, 10, Theme.ACCENT);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(cx + 4, cy + 10, cx + 8, cy + 14);
                g.drawLine(cx + 8, cy + 14, cx + 15, cy + 6);
            } else {
                Theme.fillRound(g, cx, cy, 20, 20, 10, Theme.alpha(Theme.BG, 170));
                Theme.drawRound(g, cx + 0.5, cy + 0.5, 19, 19, 9.5, Theme.alpha(Color.WHITE, 140), 1.3f);
            }
            g.dispose();
        }
    }

    /** Маленькая кнопка-иконка карточки (подробнее / папка / удалить). */
    private final class CardIconButton extends JComponent {
        private final String icon;
        private final boolean accent;
        private final Runnable action;
        private boolean hover;

        CardIconButton(String icon, String tip, boolean accent, Runnable action) {
            this.icon = icon;
            this.accent = accent;
            this.action = action;
            setOpaque(false);
            setPreferredSize(new Dimension(34, 34));
            setToolTipText(tip);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    e.consume();
                    CardIconButton.this.action.run();
                }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            if (accent) {
                Theme.fillRound(g2, 2, 2, w - 4, h - 4, (w - 4) / 2.0, hover ? Theme.lighten(Theme.DANGER, 0.12) : Theme.DANGER);
                Icons.paint(g2, icon, (w - 18) / 2.0, (h - 18) / 2.0, 18, Color.WHITE);
            } else {
                if (hover) Theme.fillRound(g2, 2, 2, w - 4, h - 4, 9, Theme.SURFACE_3);
                Icons.paint(g2, icon, (w - 19) / 2.0, (h - 19) / 2.0, 19, hover ? Theme.TEXT : Theme.TEXT_2);
            }
            g2.dispose();
        }
    }

    private void openProgramFolder(WinSoftware.Program p) {
        if (p.installLocation == null || p.installLocation.isBlank()) {
            Theme.info(this, "Папка программы", "Папка установки для этой программы не указана.");
            return;
        }
        try {
            Path dir = Path.of(p.installLocation.trim());
            if (Files.isDirectory(dir)) Desktop.getDesktop().open(dir.toFile());
            else Theme.info(this, "Папка программы", "Папка не найдена: " + p.installLocation);
        } catch (Exception e) {
            Theme.info(this, "Папка программы", "Не удалось открыть папку: " + e.getMessage());
        }
    }

    /** Подробное описание программы: что это, для чего, откуда и как удалить. */
    private void showDetails(WinSoftware.Program p) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(p.name)).append("</b><br><br>");
        b.append("<b>Для чего:</b> ").append(esc(WinSoftware.purposeOf(p))).append("<br>");
        b.append("<b>Издатель:</b> ").append(esc(p.publisher.isEmpty() ? "не указан" : p.publisher)).append("<br>");
        b.append("<b>Версия:</b> ").append(esc(p.version.isEmpty() ? "не указана" : p.version)).append("<br>");
        if (p.sizeKb > 0) b.append("<b>Размер:</b> ").append(Utils.bytes(p.sizeKb * 1024)).append("<br>");
        if (!p.installDate.isEmpty()) b.append("<b>Дата установки:</b> ").append(esc(p.installDate)).append("<br>");
        b.append("<b>Папка установки:</b><br><span style='font-family:Consolas;font-size:11.5px'>")
                .append(esc(p.installLocation.isEmpty() ? "не указана" : p.installLocation)).append("</span><br>");
        if (!p.fileDescription.isEmpty()) b.append("<b>Описание файла:</b> ").append(esc(p.fileDescription)).append("<br>");
        if (!p.comments.isEmpty()) b.append("<b>Комментарий разработчика:</b> ").append(esc(p.comments)).append("<br>");
        if (!p.urlInfo.isEmpty()) b.append("<b>Сайт:</b> ").append(esc(p.urlInfo)).append("<br>");
        b.append("<b>Запись в реестре:</b><br><span style='font-family:Consolas;font-size:11px'>").append(esc(p.regPath)).append("</span><br>");
        if (p.uninstallString != null && !p.uninstallString.isBlank()) {
            b.append("<b>Команда удаления:</b><br><span style='font-family:Consolas;font-size:11px'>").append(esc(p.uninstallString)).append("</span>");
        }
        Theme.info(this, "О программе", b.toString());
    }

    /** Контекстное меню строки программы (правая кнопка мыши). */
    private void showMenu(WinSoftware.Program p, java.awt.event.MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Удалить программу…", () -> { selectProgram(p); removeSelected(); }, !busy));
        boolean hasLoc = p.installLocation != null && !p.installLocation.isBlank();
        pm.add(Theme.item("Открыть папку установки", () -> openProgramFolder(p), hasLoc));
        pm.add(Theme.item("Подробнее о программе", () -> showDetails(p)));
        boolean fileOk = programExe(p) != null;
        pm.add(Theme.item("Проверить подпись и Защитником Windows", () -> scanProgramOne(p), fileOk && !busy));
        pm.add(Theme.item("Проверить в VirusTotal", () -> vtOneProgram(p), fileOk && !busy));
        pm.add(Theme.item("Проверить ClamAV", () -> clamOneProgram(p), fileOk && !busy));
        pm.add(Theme.item("Открыть страницу VirusTotal", () -> openVtPage(p), fileOk));
        pm.add(Theme.item("Загрузить файл в VirusTotal…", () -> vtUpload(p), fileOk && !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(p.name)));
        pm.add(Theme.item("Копировать папку установки", () -> Theme.copyText(p.installLocation), hasLoc));
        pm.add(Theme.item("Копировать издателя", () -> Theme.copyText(p.publisher), !p.publisher.isEmpty()));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    // ------------------------------------------------------------ встроенная антивирусная проверка

    private static boolean fileExists(String path) {
        try { return path != null && !path.isBlank() && Files.isRegularFile(Path.of(path)); }
        catch (Exception e) { return false; }
    }

    /** Исполняемый файл программы для антивирусной проверки (из кэша иконок). */
    private String programExe(WinSoftware.Program p) {
        String src;
        synchronized (iconSources) { src = iconSources.get(p.regPath); }
        if (src != null && src.toLowerCase(Locale.ROOT).endsWith(".exe") && fileExists(src)) return src;
        String byIcon = WinSoftware.iconSource(p);
        if (byIcon != null && byIcon.toLowerCase(Locale.ROOT).endsWith(".exe") && fileExists(byIcon)) return byIcon;
        return null;
    }

    private String avStatusText() {
        return Antivirus.stripText() + "  ·  VirusTotal: " + (VirusTotal.apiKey().isEmpty() ? "ключ не задан" : "ключ задан");
    }

    private void changeVtKey() {
        String cur = VirusTotal.apiKey();
        String msg = "Введите API-ключ VirusTotal. Бесплатный ключ выдаётся на странице <a href='" + VirusTotal.KEY_PAGE + "'>" + VirusTotal.KEY_PAGE + "</a> — войдите в аккаунт и скопируйте ключ из раздела API key.<br><br>"
                + "Ключ хранится только в папке данных программы: data\\settings.properties. Оставьте поле пустым, чтобы удалить ключ.";
        String key = Theme.prompt(this, "Ключ VirusTotal", msg, cur);
        if (key == null) return;
        VirusTotal.setApiKey(key.trim());
        out.append(key.trim().isEmpty() ? "Ключ VirusTotal удалён.\n" : "Ключ VirusTotal сохранён (data\\settings.properties).\n");
    }

    private List<WinSoftware.Program> chosenPrograms() {
        List<WinSoftware.Program> res = new ArrayList<>();
        for (WinSoftware.Program p : all) if (selected.contains(p.regPath)) res.add(p);
        return res;
    }

    private void scanProgramOne(WinSoftware.Program p) {
        if (busy) return;
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "Проверка программы", "Не удалось определить файл программы для проверки (нет доступного .exe)."); return; }
        setBusy(true);
        status.setText("Проверка «" + p.name + "»…");
        out.append("Проверка: " + p.name + " — " + exe + "\n");
        Theme.async(() -> {
            Antivirus.ScanResult res = Antivirus.localScan(exe);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(exe.toLowerCase(Locale.ROOT), res);
                out.append(res.fullText + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("Проверено: " + p.name + " — " + res.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void scanSelectedPrograms() {
        if (busy) return;
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка программ", "Отметьте флажками программы (можно несколько) и повторите."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка программ", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
        setBusy(true);
        status.setText("Проверка подписей: " + paths.size() + " файл(ов)…");
        out.append("\nПроверка цифровой подписи файлов программ: " + paths.size() + "\n");
        Theme.async(() -> {
            List<Antivirus.SigInfo> sigs = Antivirus.signatureCheckAll(paths);
            StringBuilder log = new StringBuilder();
            for (int i = 0; i < paths.size(); i++) {
                String path = paths.get(i);
                Antivirus.ScanResult res = Antivirus.batchScan(path, i < sigs.size() ? sigs.get(i) : null);
                final Antivirus.ScanResult fr = res;
                SwingUtilities.invokeLater(() -> avByPath.put(path.toLowerCase(Locale.ROOT), fr));
                log.append(res.shortText).append(" — ").append(path).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void vtCheckSelectedPrograms() {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка в VirusTotal", "Отметьте флажками программы (можно несколько)."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка в VirusTotal", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
        setBusy(true);
        status.setText("Проверка в VirusTotal: " + paths.size() + "…");
        out.append("\nПроверка в VirusTotal (по SHA-256, файл не отправляется): " + paths.size() + "\n");
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            for (String path : paths) {
                VirusTotal.VtResult r = VirusTotal.check(Path.of(path));
                SwingUtilities.invokeLater(() -> vtByPath.put(path.toLowerCase(Locale.ROOT), r));
                String plain = r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                log.append(path).append("\n  → ").append(r.verdict).append(": ").append(plain).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка VirusTotal завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void vtOneProgram(WinSoftware.Program p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) {
            changeVtKey();
            if (VirusTotal.apiKey().isEmpty()) return;
        }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "Проверка в VirusTotal", "Не удалось определить файл программы."); return; }
        setBusy(true);
        status.setText("Проверка в VirusTotal: " + p.name + "…");
        out.append("\nПроверка в VirusTotal: " + exe + "\n");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.check(Path.of(exe));
            SwingUtilities.invokeLater(() -> {
                vtByPath.put(exe.toLowerCase(Locale.ROOT), r);
                out.append(r.verdict + ": " + (r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ")) + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("VirusTotal: " + p.name + " — " + r.verdict);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void openVtPage(WinSoftware.Program p) {
        try {
            String exe = programExe(p);
            if (exe == null) { Theme.info(this, "VirusTotal", "Не удалось определить файл программы."); return; }
            String url = VirusTotal.pageUrl(Path.of(exe));
            if (url.isEmpty()) { Theme.info(this, "VirusTotal", "Не удалось прочитать файл."); return; }
            Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (Exception e) {
            Theme.info(this, "VirusTotal", "Не удалось открыть браузер: " + e.getMessage());
        }
    }

    private void vtUpload(WinSoftware.Program p) {
        if (busy) return;
        if (VirusTotal.apiKey().isEmpty()) { changeVtKey(); if (VirusTotal.apiKey().isEmpty()) return; }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "VirusTotal", "Не удалось определить файл программы."); return; }
        String msg = "Загрузить файл <b>" + esc(p.name) + "</b> в VirusTotal для анализа?<br><br>"
                + "Файл будет отправлен на серверы VirusTotal (третья сторона). Не отправляйте личные документы. Ограничение — 32 МБ. Продолжить?";
        if (!Theme.confirm(this, "Загрузка в VirusTotal", msg, "Загрузить", false)) return;
        setBusy(true);
        status.setText("Загрузка в VirusTotal: " + p.name + "…");
        Theme.async(() -> {
            VirusTotal.VtResult r = VirusTotal.upload(Path.of(exe));
            SwingUtilities.invokeLater(() -> {
                out.append("\nЗагрузка в VirusTotal: " + r.verdict + "\n" + (r.detail == null ? "" : r.detail.replaceAll("<[^>]+>", " ")) + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                if (r.link != null && !r.link.isEmpty()) {
                    out.append("Страница: " + r.link + "\n");
                    try { Desktop.getDesktop().browse(java.net.URI.create(r.link)); } catch (Exception ignored) {}
                }
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void removeSelected() {
        if (busy) return;
        final WinSoftware.Program prog = findSelected();
        if (prog == null) return;
        final List<String> plainCmd = WinSoftware.uninstallCommand(prog);
        // Для MSI — msiexec /x {GUID} /qn /norestart, чтобы не появлялось окно подтверждения Windows Installer;
        // для Inno/NSIS — тихие ключи; для остальных — прежняя команда деинсталлятора.
        final List<String> silentCmd = plainCmd == null ? null : WinSoftware.silentUninstallCommand(prog);
        final List<String> cmd = plainCmd == null ? null : (silentCmd != null && !silentCmd.isEmpty() ? silentCmd : plainCmd);
        String extra = cmd == null
                ? "<br><br>У программы не найден деинсталлятор — PC Care соберёт её папки, ярлыки и ключи реестра и покажет список: вы сами решите, что удалить, а что оставить."
                : "<br><br>PC Care запустит штатный деинсталлятор программы напрямую (не через песочницу), дождётся завершения, затем соберёт оставшиеся следы — папки, ярлыки, ключи реестра — и покажет списком: вы сами решите, что удалить, а что оставить. Ключи перед удалением сохраняются в data\\backups.";
        String msg = "Удалить программу <b>«" + esc(prog.name) + "»</b>?" + extra
                + "<br><br>Сохраните данные программы, если они вам нужны: удаление необратимо.";
        if (!Theme.confirm(this, "Удаление программы", msg, cmd == null ? "Удалить следы" : "Удалить", true)) return;

        final ProgressDialog pd = ProgressDialog.open(this, "Удаление программы", "Удаление программы «" + prog.name + "»");
        setBusy(true, "удаление программы «" + prog.name + "»");
        status.setText(cmd == null ? "Поиск следов программы…" : "Удаление программы «" + prog.name + "»…");
        out.setText(cmd == null ? "Деинсталлятор не найден — ищем следы программы «" + prog.name + "»…\n"
                : "Запущен штатный деинсталлятор программы «" + prog.name + "» (напрямую, без песочницы).\n"
                + "PC Care дождётся завершения, найдёт оставшиеся следы и покажет список для вашего решения.\n");
        final String progName = prog.name;
        RemovalBadge.show("Удаление программы «" + progName + "»", "Запуск штатного деинсталлятора…");
        InstallWatcher.beginUninstall();
        Theme.async(() -> {
            try {
                StringBuilder log = new StringBuilder();
                // Шаг 1 в стиле Revo Uninstaller: анализ следов программы до запуска штатного деинсталлятора.
                pd.indeterminate("Анализ перед удалением…", "Поиск возможных следов программы до запуска деинсталлятора…");
                RemovalBadge.update("Анализ перед удалением…");
                List<WinSoftware.Trace> before = WinSoftware.findTraces(prog);
                int beforeStrong = 0;
                for (WinSoftware.Trace t : before) if (t.strong) beforeStrong++;
                log.append("Анализ перед удалением: следов ").append(before.size())
                        .append(" (явных ").append(beforeStrong).append(").\n");
                pd.info("Анализ перед удалением: следов " + before.size() + " (явных " + beforeStrong + ").");
                boolean removed = true;
                if (cmd != null) {
                    String cmdLine = String.join(" ", cmd);
                    pd.indeterminate("Запуск деинсталлятора…", "Штатный деинсталлятор запущен напрямую, не через песочницу (в тихом режиме, если он поддерживается). Если откроется его окно — завершите удаление в нём.");
                    RemovalBadge.update("Запуск штатного деинсталлятора…");
                    pd.info("Запуск деинсталлятора: " + cmdLine);
                    Utils.Proc r = Utils.run(cmd, 1800, Utils.OEM);
                    if (r.code() != 0) log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                    pd.indeterminate("Ожидание завершения удаления…", "Деинсталлятор отработал — проверяю запись программы в реестре…");
                    RemovalBadge.update("Ожидание завершения удаления…");
                    boolean gone = false;
                    long deadline = System.currentTimeMillis() + 30_000L;
                    long started = System.currentTimeMillis();
                    int lastSec = -1;
                    while (System.currentTimeMillis() < deadline) {
                        if (!WinSoftware.regKeyExists(prog.regPath)) { gone = true; break; }
                        int sec = (int) ((System.currentTimeMillis() - started) / 1000);
                        if (sec != lastSec) { lastSec = sec; pd.detail("Ожидание завершения удаления… " + sec + " с"); RemovalBadge.update("Ожидание завершения удаления… " + sec + " с"); }
                        try { Thread.sleep(500); } catch (InterruptedException e) { break; }
                    }
                    removed = gone;
                    log.append(gone ? "Деинсталлятор завершил удаление.\n"
                            : "Удаление не подтверждено: запись о программе осталась в реестре (деинсталлятор мог быть отменён или ещё работает).\n");
                    if (gone) {
                        AppData.history("Удалена программа: " + progName);
                        pd.info("[OK] Деинсталлятор завершил удаление.");
                        try {
                            Path s = Utils.newBackupSession("программа " + progName);
                            java.nio.file.Files.writeString(s.resolve("removed-program.txt"), progName + "\n" + prog.regPath + "\n", java.nio.charset.StandardCharsets.UTF_8);
                        } catch (Exception ignored) {}
                    } else {
                        pd.info("Удаление не подтверждено: запись программы ещё в реестре.");
                    }
                } else {
                    pd.indeterminate("Поиск следов программы…", "Деинсталлятор не найден — ищу папки, ярлыки и ключи реестра.");
                    pd.info("Деинсталлятор не найден — ищу следы программы.");
                }

                // Сначала собираем следы и показываем список — пользователь сам решает, что удалить, а что оставить.
                pd.indeterminate("Поиск следов программы…", "Поиск оставшихся папок, ярлыков и ключей реестра…");
                RemovalBadge.update("Поиск оставшихся следов программы…");
                pd.info("Поиск оставшихся папок, ярлыков и ключей реестра…");
                final List<WinSoftware.Trace> traces = WinSoftware.findTraces(prog);
                int strongCnt = 0;
                for (WinSoftware.Trace t : traces) if (t.strong) strongCnt++;
                final int strongFound = strongCnt;
                final int weak = traces.size() - strongFound;
                log.append("Найдено следов после удаления: ").append(traces.size())
                        .append(" (явных ").append(strongFound).append(", совпадений по названию ").append(weak).append(").\n");
                if (!traces.isEmpty()) {
                    Path reportSession = Utils.newBackupSession("следы " + progName);
                    try {
                        StringBuilder rep = new StringBuilder();
                        rep.append("Программа: ").append(progName).append("\n");
                        rep.append("Анализ до удаления: ").append(before.size()).append(" (явных ").append(beforeStrong).append(")\n");
                        for (WinSoftware.Trace t : before) {
                            rep.append(t.strong ? "  strong " : "  weak   ").append(t.kind).append(" | ").append(t.path).append("\n");
                        }
                        rep.append("\nОсталось после удаления: ").append(traces.size())
                                .append(" (явных ").append(strongFound).append(", слабых ").append(weak).append(")\n");
                        for (WinSoftware.Trace t : traces) {
                            rep.append(t.strong ? "  strong " : "  weak   ").append(t.kind).append(" | ").append(t.path).append("\n");
                        }
                        Path repFile = reportSession.resolve("scan-report.txt");
                        java.nio.file.Files.writeString(repFile, rep.toString(), java.nio.charset.StandardCharsets.UTF_8);
                        log.append("Отчёт о сканировании: ").append(repFile).append("\n");
                    } catch (Exception ignored) {}
                }

                if (!removed) {
                    final String lg = log.toString();
                    List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                    preloadIcons(fresh);
                    SwingUtilities.invokeLater(() -> {
                        pd.finish();
                        RemovalBadge.close();
                        out.setText(lg + "Очистка следов не выполнялась.");
                        status.setText("Программа не удалена (или удаление не завершено)");
                        applyPrograms(fresh);
                        setBusy(false);
                        Toasts.warn("Удаление не подтверждено", "«" + progName + "» — запись о программе ещё в реестре.");
                    });
                    return;
                }
                final String lg = log.toString();
                final int foundCount = traces.size();
                final List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                preloadIcons(fresh);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    RemovalBadge.close();
                    setBusy(false);
                    out.setText(lg);
                    out.setCaretPosition(out.getDocument().getLength());
                    applyPrograms(fresh);
                    if (foundCount == 0) {
                        status.setText("Программа удалена · следов не найдено");
                        Toasts.info("Программа удалена", "«" + progName + "» — следов не найдено.");
                        return;
                    }
                    status.setText("Программа удалена · найдено следов: " + foundCount + " — выберите, что удалить");
                    Toasts.info("Программа удалена", "«" + progName + "» — найдено следов: " + foundCount + ". Отметьте, что удалить, а что оставить.");
                    showTracesDialog(prog, traces);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    RemovalBadge.close();
                    out.append("\n[ОШИБКА] Удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления: " + err);
                    setBusy(false);
                    Toasts.error("Ошибка удаления", "«" + progName + "»: " + err);
                });
            } finally {
                InstallWatcher.endUninstall();
                RemovalBadge.close();
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    /** Размер следа на диске: папка — суммарно все файлы рекурсивно, файл — его размер, реестр — -1 (не учитывается). */
    private static long traceBytes(WinSoftware.Trace t) {
        if (t == null || t.path == null) return -1L;
        if (!"folder".equals(t.kind) && !"file".equals(t.kind)) return -1L;
        try {
            Path p = Path.of(t.path);
            if (!Files.exists(p)) return 0L;
            if (Files.isDirectory(p)) {
                try (java.util.stream.Stream<Path> st = Files.walk(p)) {
                    return st.filter(Files::isRegularFile).mapToLong(f -> {
                        try { return Files.size(f); } catch (Exception e) { return 0L; }
                    }).sum();
                }
            }
            return Files.size(p);
        } catch (Exception e) {
            return 0L;
        }
    }

    private void showTracesDialog(WinSoftware.Program prog, List<WinSoftware.Trace> traces) {
        if (traces.isEmpty()) {
            Theme.info(this, "Следы программы", "Следов программы «" + esc(prog.name) + "» не найдено — чисто.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Следы программы «" + prog.name + "»", true)
                : new JDialog((Frame) null, "Следы программы «" + prog.name + "»", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        // Карточка программы: визуал (иконка), название, издатель · версия · размер, полное описание и путь.
        String iconSrc = WinSoftware.iconSource(prog);
        if (iconSrc == null || iconSrc.isBlank()) {
            String di = AppIcons.cleanPath(prog.displayIcon);
            if (!di.isEmpty()) iconSrc = di;
        }
        Theme.RoundedPanel progCard = new Theme.RoundedPanel(16, Theme.CARD, Theme.BORDER);
        progCard.setLayout(new BorderLayout(16, 0));
        progCard.setBorder(new EmptyBorder(14, 16, 14, 16));
        JPanel iconWrap = new JPanel(new GridBagLayout());
        iconWrap.setOpaque(false);
        iconWrap.setPreferredSize(new Dimension(72, 72));
        iconWrap.add(new JLabel(AppIcons.get(iconSrc == null ? "" : iconSrc, 64, prog.name)));
        progCard.add(iconWrap, BorderLayout.WEST);

        StringBuilder pb = new StringBuilder();
        pb.append("<b style='color:#ECEFF8;font-size:16px'>").append(esc(prog.name)).append("</b>");
        List<String> pmeta = new ArrayList<>();
        if (prog.publisher != null && !prog.publisher.isBlank()) pmeta.add(esc(prog.publisher));
        if (prog.version != null && !prog.version.isBlank()) pmeta.add("v" + esc(prog.version));
        if (prog.sizeKb > 0) pmeta.add(Utils.bytes(prog.sizeKb * 1024));
        if (!pmeta.isEmpty()) pb.append("<br><span style='color:#92A4BF'>").append(String.join(" · ", pmeta)).append("</span>");
        pb.append("<br><span style='color:#9FB3CE'><b>Для чего:</b> ").append(esc(WinSoftware.purposeOf(prog))).append("</span>");
        if (prog.installLocation != null && !prog.installLocation.isBlank()) {
            pb.append("<br><span style='font-family:Consolas;font-size:11.5px;color:#6F83A0'>")
                    .append(esc(prog.installLocation)).append("</span>");
        }
        progCard.add(Theme.htmlLabel(pb.toString(), 620, 12.5f, Theme.TEXT), BorderLayout.CENTER);

        int strongCnt = 0;
        for (WinSoftware.Trace t : traces) if (t.strong) strongCnt++;
        JLabel head = Theme.htmlLabel("<b>Найденные следы и файлы программы.</b> Отметьте то, что нужно удалить: следы, "
                + "установочный файл и резервные копии. Папки и файлы удаляются безвозвратно; ключи и значения реестра "
                + "перед удалением экспортируются в data\\backups. Всего: " + traces.size()
                + " (явных " + strongCnt + ").", 720, 12.5f, Theme.MUTED);
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        progCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(progCard);
        top.add(Box.createVerticalStrut(12));
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);
        root.add(top, BorderLayout.NORTH);

        Map<WinSoftware.Trace, Long> sizes = new LinkedHashMap<>();
        long allBytes = 0;
        for (WinSoftware.Trace t : traces) {
            long sz = traceBytes(t);
            sizes.put(t, sz);
            if (sz > 0) allBytes += sz;
        }

        Theme.RoundedPanel card = Theme.listCard();
        Map<WinSoftware.Trace, JCheckBox> cbs = new LinkedHashMap<>();
        final boolean[] cleaned = {false};
        final Theme.PillButton go = new Theme.PillButton("Удалить отмеченное", Theme.DANGER_DARK, Color.WHITE);
        final Theme.PillButton cancel = new Theme.PillButton("Не чистить", new Color(0x2A3A57), Theme.TEXT);
        final JLabel totals = Theme.plain("", 13f, Theme.TEXT);
        Runnable refreshTotals = () -> {
            int n = 0;
            long bytes = 0;
            for (Map.Entry<WinSoftware.Trace, JCheckBox> en : cbs.entrySet()) {
                if (!en.getValue().isSelected()) continue;
                n++;
                long sz = sizes.getOrDefault(en.getKey(), -1L);
                if (sz > 0) bytes += sz;
            }
            go.setEnabled(n > 0);
            go.setText(n > 0 ? "Удалить отмеченное (" + n + ")" : "Удалить отмеченное");
            totals.setText(n == 0 ? "Ничего не отмечено"
                    : "Отмечено: " + n + " · освободится: " + Utils.bytes(bytes));
        };
        for (WinSoftware.Trace t : traces) {
            Theme.RowPanel row = Theme.rowPanel(12);
            row.setBorder(new EmptyBorder(10, 4, 10, 4));
            JCheckBox cb = Theme.check("", t.strong);
            cbs.put(t, cb);
            cb.addItemListener(e -> refreshTotals.run());
            row.add(cb, BorderLayout.WEST);
            String kind = "folder".equals(t.kind) ? "Папка" : "file".equals(t.kind) ? "Файл"
                    : "regvalue".equals(t.kind) ? "Значение реестра" : "Реестр";
            String kindColor = "folder".equals(t.kind) ? "#F5C04A" : "file".equals(t.kind) ? "#38BDF8" : "#C084FC";
            long sz = sizes.getOrDefault(t, -1L);
            String sizeText = sz >= 0 ? Utils.bytes(sz) : "не учитывается (реестр)";
            String sub = "<span style='color:#8FB8FF'>Размер: <b>" + esc(sizeText) + "</b></span><br>"
                    + "<b style='color:" + kindColor + "'>" + kind + "</b> <span style='color:" + (t.strong ? "#34D399" : "#F5C04A") + "'>"
                    + (t.strong ? "· явный след" : "· проверьте") + "</span><br>"
                    + "<span style='font-family:Consolas;font-size:11.5px;color:#B8C0D6'>" + esc(t.path) + "</span><br>"
                    + "<span style='color:#92A4BF'>" + esc(t.note) + "</span>";
            row.add(Theme.htmlLabel(sub, 620, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.addRow(card, row);
        }
        refreshTotals.run();

        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(800, Math.min(440, Math.max(210, traces.size() * 104 + 24))));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        cancel.addActionListener(e -> dlg.dispose());
        go.addActionListener(e -> {
            List<WinSoftware.Trace> chosen = new ArrayList<>();
            for (Map.Entry<WinSoftware.Trace, JCheckBox> en : cbs.entrySet()) {
                if (en.getValue().isSelected()) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            cleaned[0] = true;
            dlg.dispose();
            cleanTraces(prog, chosen);
        });
        btns.add(cancel);
        btns.add(go);
        JPanel south = new JPanel(new BorderLayout(14, 0));
        south.setOpaque(false);
        south.add(totals, BorderLayout.WEST);
        south.add(btns, BorderLayout.EAST);
        root.add(south, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        if (!cleaned[0]) {
            out.append("Следы оставлены без изменений (пользователь отказался от очистки).\n");
            status.setText("Следы оставлены · установлено программ: " + all.size());
        }
    }

    private void cleanTraces(WinSoftware.Program prog, List<WinSoftware.Trace> chosen) {
        if (busy) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Очистка следов", "Удаление следов программы «" + prog.name + "»");
        setBusy(true);
        status.setText("Очистка следов…");
        out.append("\nОчистка следов программы «" + prog.name + "»…\n");
        Theme.async(() -> {
            try {
                pd.stage("Удаление выбранных следов: " + chosen.size() + "…");
                pd.info("Начинаю удаление следов: " + chosen.size() + " объектов.");
                Path session = Utils.newBackupSession("следы " + prog.name);
                String log = WinSoftware.cleanTraces(chosen, session, pd);
                List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                preloadIcons(fresh);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append(log);
                    out.append("\nКлючи реестра сохранены в: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    applyPrograms(fresh);
                    status.setText("Очистка следов завершена · установлено программ: " + all.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Очистка следов: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка очистки следов: " + err);
                    setBusy(false);
                });
            } finally {
                pd.finish();
            }
        }, () -> setBusy(false));
    }

    /** «Принудительное удаление» в стиле Revo Forced Uninstall: следы программы, которой нет в списке. */
    private void forcedUninstall() {
        if (busy) return;
        String nm = Theme.prompt(this, "Принудительное удаление",
                "Название программы (если не знаете точно — оставьте пустым и укажите папку на следующем шаге):", "");
        if (nm == null) return;
        String folder = Theme.prompt(this, "Принудительное удаление",
                "Папка программы (необязательно; например, C:\\Program Files\\OldApp):", "");
        if (folder == null) return;
        nm = nm.trim();
        folder = folder.trim();
        if (nm.isEmpty() && folder.isEmpty()) return;
        if (nm.isEmpty()) {
            try { nm = Path.of(folder).getFileName().toString(); } catch (Exception ignored) {}
        }
        runForcedTraceSearch(nm, folder);
    }

    private void runForcedTraceSearch(String name, String folder) {
        if (busy) return;
        final WinSoftware.Program fake = new WinSoftware.Program(name, "", "", folder,
                "", "", 0L, "", "", "", "", "", "");
        final ProgressDialog pd = ProgressDialog.open(this, "Поиск следов", "Поиск следов: «" + name + "»");
        setBusy(true, "поиск следов «" + name + "»");
        Theme.async(() -> {
            try {
                pd.stage("Сканирование папок и реестра…");
                pd.info("Поиск следов «" + name + "»…");
                final List<WinSoftware.Trace> traces = WinSoftware.findTraces(fake);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    setBusy(false);
                    if (traces.isEmpty()) {
                        Theme.info(this, "Принудительное удаление", "Следов программы «" + esc(name) + "» не найдено.");
                    } else {
                        showTracesDialog(fake, traces);
                    }
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    setBusy(false);
                    Theme.info(this, "Принудительное удаление", "Ошибка поиска следов: " + esc(err));
                });
            }
        }, () -> setBusy(false));
    }

    /** Диалог пакетного удаления: отметить программы и удалить все без участия. */
    private void showBatchDialog() {
        if (busy) return;
        if (all.isEmpty()) {
            Theme.info(this, "Пакетное удаление", "Список программ ещё не загружен.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Пакетное удаление программ", true)
                : new JDialog((Frame) null, "Пакетное удаление программ", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));

        JLabel head = Theme.htmlLabel("<b>Пакетное удаление без вашего участия.</b> Отметьте программы — PC Care запустит их штатные деинсталляторы в тихом режиме, дождётся завершения и сама удалит явные следы: папки установки и данных, ярлыки, ключи реестра (ключи перед удалением экспортируются в data\\backups). Если программа не поддерживает тихое удаление, может открыться её окно. Совпадения по названию не трогаются.", 720, 13f, Theme.TEXT);
        root.add(head, BorderLayout.NORTH);

        Theme.RoundedPanel card = Theme.listCard();
        Map<WinSoftware.Program, JCheckBox> cbs = new LinkedHashMap<>();
        for (WinSoftware.Program p : all) {
            JPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(6, 0, 6, 0));
            String label = p.name + (p.publisher.isEmpty() ? "" : "  —  " + (p.publisher.length() > 40 ? p.publisher.substring(0, 39) + "…" : p.publisher));
            JCheckBox cb = Theme.check(label, selected.contains(p.regPath));
            cbs.put(p, cb);
            row.add(cb, BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.addRow(card, row);
        }
        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(760, 420));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton cancel = new Theme.PillButton("Отмена", new Color(0x2A3A57), Theme.TEXT);
        Theme.PillButton go = new Theme.PillButton("Удалить выбранные без участия", Theme.DANGER_DARK, Color.WHITE);
        Runnable upd = () -> {
            int n = 0;
            for (JCheckBox c : cbs.values()) if (c.isSelected()) n++;
            go.setEnabled(n > 0);
            go.setText(n > 0 ? "Удалить выбранные без участия (" + n + ")" : "Удалить выбранные без участия");
        };
        for (JCheckBox c : cbs.values()) c.addItemListener(e -> upd.run());
        upd.run();
        cancel.addActionListener(e -> dlg.dispose());
        go.addActionListener(e -> {
            List<WinSoftware.Program> chosen = new ArrayList<>();
            for (Map.Entry<WinSoftware.Program, JCheckBox> en : cbs.entrySet()) {
                if (en.getValue().isSelected()) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            dlg.dispose();
            runBatch(chosen);
        });
        btns.add(cancel);
        btns.add(go);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    /** Пакетное удаление выбранных программ без участия пользователя. */
    private void runBatch(List<WinSoftware.Program> list0) {
        if (busy || list0.isEmpty()) return;
        final List<WinSoftware.Program> chosen = new ArrayList<>(list0);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < chosen.size() && i < 30; i++) {
            list.append("• ").append(esc(chosen.get(i).name)).append("<br>");
        }
        if (chosen.size() > 30) list.append("… и ещё ").append(chosen.size() - 30).append("<br>");
        String msg = "Будут удалены без вашего участия программы: <b>" + chosen.size() + "</b><br><br>" + list
                + "<br>Запустятся штатные деинсталляторы в тихом режиме; затем PC Care автоматически удалит явные следы — папки, ярлыки и ключи реестра (ключи сохраняются в data\\backups). "
                + "Если деинсталлятор не поддерживает тихий режим, может открыться его окно — завершите удаление в нём. Действие необратимо.";
        if (!Theme.confirm(this, "Пакетное удаление", msg, "Удалить все", true)) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Пакетное удаление", "Пакетное удаление: " + chosen.size() + " программ");
        setBusy(true, "пакетное удаление программ");
        RemovalBadge.show("Пакетное удаление программ", "Удаление 1 из " + chosen.size() + ": " + chosen.get(0).name);
        status.setText("Пакетное удаление: 0 из " + chosen.size() + "…");
        out.setText("Пакетное удаление без участия: " + chosen.size() + " программ\n\n");
        Theme.async(() -> {
            InstallWatcher.beginUninstall();
            try {
                Path session = Utils.newBackupSession("пакетное удаление");
                int done = 0, failed = 0;
                final int n = chosen.size();
                for (int i = 0; i < n; i++) {
                    WinSoftware.Program p = chosen.get(i);
                    final int idx = i;
                    SwingUtilities.invokeLater(() -> {
                        pd.stage("Удаление " + (idx + 1) + " из " + n + ": " + p.name);
                        RemovalBadge.update("Удаление " + (idx + 1) + " из " + n + ": " + p.name);
                        status.setText("Пакетное удаление: " + (idx + 1) + " из " + n + " — " + p.name + "…");
                    });
                    pd.subStep(i, n, 0, 1, "Подготовка: " + p.name);
                    ProgressSink inner = subSink(pd, i, n, p.name + ": ");
                    String rep = WinSoftware.uninstallSilently(p, session, inner);
                    boolean ok = rep.contains("[OK] Деинсталлятор завершил удаление") || rep.contains("[НЕТ ДЕИНСТАЛЛЯТОРА]");
                    if (ok) done++; else failed++;
                    final String report = rep;
                    SwingUtilities.invokeLater(() -> {
                        out.append(report);
                        out.setCaretPosition(out.getDocument().getLength());
                    });
                    pd.subStep(i + 1, n, 0, 1, "Готово: " + p.name + (ok ? " — удалена" : " — не подтверждена"));
                    AppData.history("Пакетное удаление: " + p.name + (ok ? " — удалена" : " — не подтверждена"));
                }
                List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
                preloadIcons(fresh);
                final int fDone = done, fFailed = failed;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    applyPrograms(fresh);
                    out.append("\nГотово: удалено " + fDone + " из " + chosen.size()
                            + (fFailed > 0 ? ", не подтверждено: " + fFailed : "")
                            + "\nРезервная копия ключей: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Пакетное удаление завершено · осталось программ: " + all.size());
                    setBusy(false);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Пакетное удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка пакетного удаления: " + err);
                    setBusy(false);
                });
            } finally {
                InstallWatcher.endUninstall();
                pd.finish();
                RemovalBadge.close();
            }
        }, () -> setBusy(false));
    }

    // ------------------------------------------------------------ установка с отслеживанием

    private static void section(StringBuilder b, String title, List<String> items) {
        if (items.isEmpty()) return;
        b.append("\n").append(title).append(" (").append(items.size()).append("):\n");
        for (int i = 0; i < items.size() && i < 12; i++) b.append("  • ").append(items.get(i)).append("\n");
        if (items.size() > 12) b.append("  … и ещё ").append(items.size() - 12).append("\n");
    }

    private static String recordText(InstallTracker.Record r) {
        StringBuilder b = new StringBuilder();
        section(b, "Папки", r.dirs);
        section(b, "Файлы", r.files);
        section(b, "Ярлыки", r.shortcuts);
        section(b, "Ключи реестра", r.regKeys);
        section(b, "Записи «Программы и компоненты»", r.uninstallKeys);
        section(b, "Автозагрузка", r.runValues);
        section(b, "Службы", r.services);
        section(b, "Задачи планировщика", r.tasks);
        return b.toString();
    }

    // ------------------------------------------------------------ снимок ПК «было → стало»

    /** Запомнить текущее состояние ПК как исходный снимок для сравнения. */
    private void rememberPcSnapshot() {
        if (busy) return;
        if (InstallTracker.hasSnapshot()) {
            String msg = "Снимок ПК уже сохранён (" + esc(InstallTracker.snapshotInfo()) + ").<br><br>"
                    + "Заменить его текущим состоянием? Всё, что уже установлено сейчас, станет частью нового снимка и при следующем сравнении изменением считаться не будет.";
            if (!Theme.confirm(this, "Запомнить ПК (снимок)", msg, "Заменить снимок", false)) return;
        }
        setBusy(true);
        status.setText("Снимок ПК: запоминаю состояние системы…");
        out.setText("Снимок ПК: сохраняю папки, файлы, ярлыки, программы, ключи реестра, автозагрузку, службы и задачи…\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            String err = null, info = "";
            try {
                InstallTracker.Snapshot s = InstallTracker.capture();
                InstallTracker.saveSnapshot(s);
                info = InstallTracker.snapshotInfo();
                AppData.history("Сделан снимок ПК: " + info);
            } catch (Throwable ex) {
                err = String.valueOf(ex.getMessage());
            }
            final String fe = err, fi = info;
            SwingUtilities.invokeLater(() -> {
                if (fe != null) {
                    out.append("Не удалось сохранить снимок ПК: " + fe + "\n");
                    setBusy(false);
                    status.setText("Снимок ПК не сохранён");
                    Theme.info(this, "Снимок ПК", "Не удалось сохранить снимок: " + esc(fe));
                } else {
                    out.append("Снимок ПК сохранён в data\\snapshots\\pc-snapshot.txt.\n" + fi + "\n"
                            + "Теперь установите программу, затем нажмите «Сравнить со снимком ПК».\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText("Снимок ПК сохранён · " + fi);
                    Theme.info(this, "Снимок ПК", "<b>Снимок ПК сохранён.</b><br><br>" + esc(fi)
                            + "<br><br>Файл: <span style='font-family:Consolas'>data\\snapshots\\pc-snapshot.txt</span>"
                            + "<br>Теперь установите программу и нажмите «Сравнить со снимком ПК».");
                }
            });
        }, null);
    }

    /** Сравнить текущее состояние ПК с запомненным снимком и предложить удалить появившееся. */
    private void comparePcSnapshot() {
        if (busy) return;
        if (!InstallTracker.hasSnapshot()) {
            boolean create = Theme.confirm(this, "Снимок ПК",
                    "Снимок ПК ещё не сделан.<br><br>Запомнить текущее состояние ПК сейчас? После этого установите программу и нажмите «Сравнить со снимком ПК» — PC Care покажет, что появилось, и поможет всё удалить.",
                    "Запомнить ПК", false);
            if (create) rememberPcSnapshot();
            return;
        }
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Сравнение с запомненным снимком ПК…");
        out.setText("Сравнение снимка ПК: читаю сохранённый снимок и текущее состояние системы…\n");
        Theme.async(() -> {
            String err = null, info = "";
            InstallTracker.Record rec = null;
            try {
                InstallTracker.Snapshot before = InstallTracker.loadSnapshot();
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, "", "Изменения после снимка ПК");
                info = "снимок от " + (before.created == null || before.created.isBlank() ? "—" : before.created);
            } catch (Throwable ex) {
                err = String.valueOf(ex.getMessage());
            }
            final InstallTracker.Record fr = rec;
            final String fe = err, fi = info;
            SwingUtilities.invokeLater(() -> {
                if (fe != null) {
                    InstallWatcher.setManualTracking(false);
                    out.append("Не удалось сравнить со снимком: " + fe + "\n");
                    setBusy(false);
                    status.setText("Сравнение со снимком не выполнено");
                    Theme.info(this, "Сравнение со снимком ПК", "Не удалось сравнить: " + esc(fe));
                    return;
                }
                if (fr == null || InstallTracker.isEmpty(fr)) {
                    InstallWatcher.setManualTracking(false);
                    out.append("После снимка ПК изменений не найдено.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText("Сравнение со снимком ПК: изменений нет");
                    Theme.info(this, "Сравнение со снимком ПК", "<b>Изменений после снимка ПК не найдено.</b><br><br>" + esc(fi));
                    return;
                }
                out.append("После снимка ПК появилось: " + fr.summary() + "\n");
                out.append(recordText(fr));
                out.setCaretPosition(out.getDocument().getLength());
                boolean remove = askSnapshotDiff(fr, fi);
                if (!remove) {
                    InstallWatcher.setManualTracking(false);
                    setBusy(false);
                    status.setText("Сравнение со снимком ПК: изменения не удалялись");
                    return;
                }
                removeAfterSnapshot(fr);
            });
        }, null);
    }

    /** Окно сравнения: показывает всё, что появилось после снимка, и спрашивает, удалять ли это. */
    private boolean askSnapshotDiff(InstallTracker.Record r, String snapshotLabel) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Сравнение со снимком ПК", true)
                : new JDialog((Frame) null, "Сравнение со снимком ПК", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        String header = "<b>Сравнение с запомненным снимком ПК</b><br>"
                + esc(snapshotLabel) + "<br>"
                + "После снимка появилось: " + esc(r.summary()) + "<br>"
                + "Кнопка «Удалить всё, что появилось» запустит штатные деинсталляторы новых программ и удалит записанные папки, файлы, ярлыки, ключи реестра, автозагрузку, службы и задачи (ключи реестра сохраняются в data\\backups). Действие необратимо: удаляется всё, что появилось после снимка.";
        root.add(Theme.htmlLabel(header, 760, 13f, Theme.TEXT), BorderLayout.NORTH);

        JTextArea ta = Theme.outputArea(18);
        ta.setText("Снимок: " + snapshotLabel + "\n"
                + "Новых папок: " + r.dirs.size() + " · файлов: " + r.files.size() + " · ярлыков: " + r.shortcuts.size()
                + " · записей «Программы и компоненты»: " + r.uninstallKeys.size() + " · ключей реестра: " + r.regKeys.size()
                + " · автозагрузки: " + r.runValues.size() + " · служб: " + r.services.size() + " · задач: " + r.tasks.size() + "\n\n"
                + recordText(r));
        ta.setCaretPosition(0);
        root.add(Theme.outputCard(ta, 360), BorderLayout.CENTER);

        final boolean[] remove = {false};
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton cancel = new Theme.PillButton("Закрыть", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton del = new Theme.PillButton("Удалить всё, что появилось", Theme.DANGER_DARK, Color.WHITE);
        cancel.addActionListener(e -> dlg.dispose());
        del.addActionListener(e -> { remove[0] = true; dlg.dispose(); });
        btns.add(cancel);
        btns.add(del);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        return remove[0];
    }

    /** Удалить всё, что появилось после запомненного снимка ПК. */
    private void removeAfterSnapshot(InstallTracker.Record rec) {
        if (rec == null) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Удаление после снимка ПК", "Удаление изменений после снимка ПК");
        status.setText("Удаление изменений после снимка ПК…");
        RemovalBadge.show("Удаление изменений после снимка ПК", "Поиск новых программ по снимку…");
        out.append("\nУдаление всего, что появилось после снимка ПК…\n");
        Theme.async(() -> {
            InstallWatcher.beginUninstall();
            try {
                Path session = Utils.newBackupSession("удаление после снимка");
                StringBuilder log = new StringBuilder();
                List<WinSoftware.Program> matched = new ArrayList<>();
                String fatal = null;
                pd.stage("Поиск новых программ по снимку ПК…");
                pd.info("Поиск новых программ в записях снимка…");
                try {
                    // Ключи Uninstall из снимка читаем напрямую через reg.exe, без PowerShell.
                    matched.addAll(WinSoftware.programsByUninstallKeys(rec.uninstallKeys));
                    if (matched.isEmpty()) {
                        log.append("Новых программ в списке «Программы и компоненты» не найдено — удаляются только записанные изменения.\n");
                        pd.info("Новых программ не найдено — удаляются только записанные изменения.");
                    } else {
                        for (int i = 0; i < matched.size(); i++) {
                            WinSoftware.Program p = matched.get(i);
                            pd.stage("Штатное удаление программы " + (i + 1) + " из " + matched.size() + ": " + p.name);
                            log.append("=== Штатное удаление: ").append(p.name).append(" ===\n");
                            List<String> cmd = WinSoftware.silentUninstallCommand(p);
                            if (cmd == null || cmd.isEmpty()) {
                                log.append("Деинсталлятор не найден — удаляются записанные следы.\n");
                                pd.info("Деинсталлятор не найден: " + p.name);
                                continue;
                            }
                            String cmdLine = String.join(" ", cmd);
                            log.append("Запуск деинсталлятора: ").append(cmdLine).append("\n");
                            pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + p.name + "\nКоманда: " + cmdLine);
                            Utils.Proc r = Utils.run(cmd, 1200, Utils.OEM);
                            log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                            pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                            pd.subStep(i + 1, matched.size(), 0, 1, "Обработано: " + p.name);
                        }
                    }
                } catch (Throwable e) {
                    log.append("Ошибка при запуске деинсталляторов: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка при запуске деинсталляторов: " + e.getMessage());
                }
                pd.stage("Удаление записанных изменений…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    fatal = String.valueOf(e.getMessage());
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text) || text.contains("Ошибка удаления:") || text.contains("Ошибка при запуске деинсталляторов:") || fatal != null;
                final List<WinSoftware.Program> removed = new ArrayList<>(matched);
                final String ferr = fatal;
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    if (ferr != null) out.append("Ошибка удаления: " + ferr + "\n");
                    out.append("\nРезервная копия ключей реестра: " + session + "\n");
                    out.append(incomplete
                            ? "Удалено не всё. Запустите PC Care от администратора и повторите: нажмите «Сравнить со снимком ПК» ещё раз.\n"
                            : "Если после удаления что-то осталось, нажмите «Сравнить со снимком ПК» ещё раз — остатки будут видны. Чтобы принять текущее состояние за новый снимок, нажмите «Запомнить ПК заново».\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Удаление после снимка завершено частично — нужны права администратора" : "Удаление после снимка завершено");
                    AppData.history((incomplete ? "Частично удалены" : "Удалены") + " изменения после снимка ПК: " + rec.summary());
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Удаление после снимка: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка удаления после снимка: " + err);
                    setBusy(false);
                });
            } finally {
                InstallWatcher.endUninstall();
                pd.finish();
                RemovalBadge.close();
            }
        }, null);
    }

    private static String normReg(String s) {
        return s == null ? "" : s.trim().replace('/', '\\').toLowerCase(Locale.ROOT);
    }

    /** Локально убирает из показанного списка программы, удалённые откатом (без PowerShell). */
    private List<WinSoftware.Program> withoutPrograms(List<WinSoftware.Program> removed) {
        if (removed == null || removed.isEmpty()) return new ArrayList<>(all);
        Set<String> regs = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (WinSoftware.Program p : removed) {
            if (p.regPath != null && !p.regPath.isBlank()) regs.add(normReg(p.regPath));
            if (p.name != null && !p.name.isBlank()) names.add(p.name.toLowerCase(Locale.ROOT));
        }
        List<WinSoftware.Program> res = new ArrayList<>();
        for (WinSoftware.Program p : all) {
            if (regs.contains(normReg(p.regPath)) || names.contains(p.name.toLowerCase(Locale.ROOT))) continue;
            res.add(p);
        }
        return res;
    }

    /** Сопоставляет запись с уже загруженным списком программ (без запуска PowerShell). */
    private List<WinSoftware.Program> programsForRecordLocal(InstallTracker.Record rec) {
        List<WinSoftware.Program> res = new ArrayList<>();
        if (rec == null) return res;
        Set<String> keys = new HashSet<>();
        for (String u : rec.uninstallKeys) keys.add(normReg(u));
        for (WinSoftware.Program p : all) {
            if (keys.contains(normReg(p.regPath))) res.add(p);
        }
        if (res.isEmpty() && rec.programName != null && !rec.programName.isBlank()
                && !rec.programName.equalsIgnoreCase("Установка")
                && !rec.programName.startsWith("Изменения после снимка")) {
            for (WinSoftware.Program p : all) {
                if (p.name.equalsIgnoreCase(rec.programName)) { res.add(p); break; }
            }
        }
        return res;
    }

    /** Установка программы с отслеживанием изменений в системе. */
    private void trackInstall() {
        if (busy) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Выберите установщик программы (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        final java.io.File f = fc.getSelectedFile();
        if (f == null || !f.isFile()) return;
        final String installer = f.getAbsolutePath();
        String msg = "Установить программу с отслеживанием изменений?<br><br>"
                + "Установщик: <b>" + esc(f.getName()) + "</b><br><br>"
                + "PC Care сделает снимок системы, запустит установщик и после завершения установки запишет все изменения: "
                + "новые папки и файлы, ярлыки, ключи реестра, автозагрузку, службы и задачи планировщика. Запись сохранится в data\\installs — потом такую программу можно будет полностью удалить по этой записи.";
        if (!Theme.confirm(this, "Установка с отслеживанием", msg, "Запустить установщик", false)) return;
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Снимок системы до установки…");
        out.setText("Установка с отслеживанием: " + f.getName() + "\nСнимок системы до установки…\n");
        Theme.async(() -> {
            InstallTracker.Snapshot before = InstallTracker.capture();
            SwingUtilities.invokeLater(() -> {
                status.setText("Запущен установщик — завершите установку в его окне…");
                out.append("Установщик запущен. Завершите установку в его окне (может появиться запрос прав администратора).\nОжидание завершения…\n");
            });
            String runMsg = InstallTracker.runInstaller(installer);
            InstallTracker.Record rec = null;
            for (int attempt = 0; attempt < 4; attempt++) {
                try { Thread.sleep(attempt == 0 ? 2500 : 3000); } catch (InterruptedException ignored) {}
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, installer, f.getName());
                if (!InstallTracker.isEmpty(rec)) break;
            }
            final boolean empty = rec == null || InstallTracker.isEmpty(rec);
            InstallTracker.Record r = rec;
            StringBuilder details = new StringBuilder();
            String saveErr = null;
            if (!empty) {
                details.append("Что изменилось в системе после установки:\n");
                details.append("  Новых папок: ").append(r.dirs.size()).append("\n");
                details.append("  Новых файлов: ").append(r.files.size()).append("\n");
                details.append("  Новых ярлыков: ").append(r.shortcuts.size()).append("\n");
                details.append("  Новых ключей реестра: ").append(r.regKeys.size() + r.uninstallKeys.size()).append("\n");
                details.append("  Автозагрузки: ").append(r.runValues.size()).append("\n");
                details.append("  Служб: ").append(r.services.size()).append("\n");
                details.append("  Задач планировщика: ").append(r.tasks.size()).append("\n");
                details.append("  Название программы: ").append(r.programName).append("\n");
                try { InstallTracker.save(r); } catch (Exception e) { saveErr = e.getMessage(); }
                details.append(recordText(r));
            }
            final String finalDetails = details.toString();
            final String err = saveErr;
            List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
            preloadIcons(fresh);
            SwingUtilities.invokeLater(() -> {
                applyPrograms(fresh);
                out.append(runMsg + "\n");
                if (empty) {
                    out.append("Изменений в системе не обнаружено: установщик, возможно, был отменён или ничего не установил.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Установка с отслеживанием: изменений не обнаружено");
                    setBusy(false);
                    Theme.info(this, "Установка с отслеживанием", "Изменений в системе не обнаружено.");
                } else {
                    out.append(finalDetails);
                    out.append(err == null ? "Запись сохранена: " + InstallTracker.exportDir() + "\\" + (r.id == null ? "" : r.id) + ".txt\n"
                            : "Не удалось сохранить запись: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Установка отслежена: " + r.programName + " · " + r.summary());
                    setBusy(false);
                    String info = "<b>" + esc(r.programName) + "</b><br><br>" + esc(finalDetails).replace("\n", "<br>")
                            + (err == null
                            ? "<br><br>Запись сохранена в data\\installs. Полностью удалить программу можно кнопкой «Записи установок»."
                            : "<br><br>Запись не сохранена: " + esc(err));
                    Theme.info(this, "Установка отслежена", info);
                }
            });
        }, () -> { InstallWatcher.setManualTracking(false); setBusy(false); });
    }

    /** Список записей об установке с полным удалением по записи. */
    private void showTrackedDialog() {
        if (busy) return;
        final List<InstallTracker.Record> recs = InstallTracker.list();
        if (recs.isEmpty()) {
            Theme.info(this, "Записи установок", "Записей об установке пока нет.<br><br>Нажмите «Установить с отслеживанием…», выберите установщик — PC Care запомнит все изменения, которые он сделает в системе, и потом сможет удалить программу целиком.");
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Записи установок", true)
                : new JDialog((Frame) null, "Записи установок", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        root.add(Theme.htmlLabel("<b>Отслеженные установки.</b> Для каждой записи можно полностью удалить программу: PC Care запустит её штатный деинсталлятор (если программа ещё установлена), затем удалит все записанные изменения — папки, файлы, ярлыки, ключи реестра (с экспортом в .reg), автозагрузку, службы и задачи.", 720, 13f, Theme.TEXT), BorderLayout.NORTH);

        Theme.RoundedPanel card = Theme.listCard();
        for (InstallTracker.Record rec : recs) {
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel t = new JLabel(rec.title());
            t.setFont(Theme.font(Font.BOLD, 13.5f));
            t.setForeground(Theme.TEXT);
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel s = Theme.plain(rec.summary(), 12f, Theme.MUTED);
            s.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel i = Theme.plain("Установщик: " + (rec.installer.length() > 90 ? rec.installer.substring(0, 89) + "…" : rec.installer), 11.5f, Theme.MUTED);
            i.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(t);
            texts.add(s);
            texts.add(i);
            row.add(texts, BorderLayout.CENTER);

            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            btns.setOpaque(false);
            Theme.PillButton det = new Theme.PillButton("Подробно", new Color(0x2A3A57), Theme.TEXT);
            det.setBorder(new EmptyBorder(7, 11, 7, 11));
            det.setFont(Theme.font(Font.BOLD, 12.5f));
            det.addActionListener(e -> Theme.info(this, "Запись об установке",
                    "<b>" + esc(rec.programName) + "</b> · " + esc(rec.created) + "<br><br>" + esc(recordText(rec)).replace("\n", "<br>")));
            Theme.PillButton del = new Theme.PillButton("Удалить полностью", Theme.DANGER_DARK, Color.WHITE);
            del.setBorder(new EmptyBorder(7, 11, 7, 11));
            del.setFont(Theme.font(Font.BOLD, 12.5f));
            del.addActionListener(e -> {
                dlg.dispose();
                removeByRecord(rec);
            });
            btns.add(det);
            btns.add(del);
            row.add(btns, BorderLayout.EAST);
            Theme.addRow(card, row);
        }
        JScrollPane sp = new JScrollPane(card);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.BG);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setPreferredSize(new Dimension(780, Math.min(420, Math.max(160, recs.size() * 96 + 24))));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton open = new Theme.PillButton("Открыть папку записей", new Color(0x2A3A57), Theme.TEXT);
        open.addActionListener(e -> {
            try { Files.createDirectories(InstallTracker.exportDir()); Desktop.getDesktop().open(InstallTracker.exportDir().toFile()); }
            catch (Exception ex) { Theme.info(this, "Папка записей", InstallTracker.exportDir().toString()); }
        });
        Theme.PillButton close = new Theme.PillButton("Закрыть", Theme.ACCENT_DARK, Color.WHITE);
        close.addActionListener(e -> dlg.dispose());
        btns.add(open);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    /** Полное удаление программы по записи об установке. */
    private void removeByRecord(InstallTracker.Record rec) {
        if (busy) return;
        String msg = "Полностью удалить <b>«" + esc(rec.programName) + "»</b> по записи об установке?<br><br>"
                + "Запись содержит: " + esc(rec.summary()) + "<br><br>"
                + "Сначала по возможности запустится штатный деинсталлятор (в тихом режиме), затем будут удалены все записанные папки, файлы, ярлыки, ключи реестра (с экспортом в data\\backups), элементы автозагрузки, службы и задачи. Действие необратимо.";
        if (!Theme.confirm(this, "Полное удаление по записи", msg, "Удалить полностью", true)) return;
        final List<WinSoftware.Program> progs = programsForRecordLocal(rec);
        final ProgressDialog pd = ProgressDialog.open(this, "Полное удаление программы", "Полное удаление: «" + rec.programName + "»");
        setBusy(true, "удаление программы «" + rec.programName + "»");
        RemovalBadge.show("Удаление программы «" + rec.programName + "»", "Запуск штатного деинсталлятора…");
        status.setText("Полное удаление по записи: " + rec.programName + "…");
        out.setText("Полное удаление по записи об установке: " + rec.programName + "\n\n");
        Theme.async(() -> {
            InstallWatcher.beginUninstall();
            try {
                Path session = Utils.newBackupSession("удаление по записи");
                StringBuilder log = new StringBuilder();
                try {
                    for (int i = 0; i < progs.size(); i++) {
                        WinSoftware.Program program = progs.get(i);
                        pd.stage("Штатный деинсталлятор " + (i + 1) + " из " + progs.size() + ": " + program.name);
                        List<String> cmd = WinSoftware.silentUninstallCommand(program);
                        if (cmd != null && !cmd.isEmpty()) {
                            String cmdLine = String.join(" ", cmd);
                            log.append("Запуск штатного деинсталлятора: ").append(cmdLine).append("\n");
                            pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + program.name + "\nКоманда: " + cmdLine);
                            Utils.Proc r = Utils.run(cmd, 900, Utils.OEM);
                            log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                            if (r.out().startsWith("Не удалось запустить команду")) log.append("[ОШИБКА] ").append(r.out().trim()).append("\n");
                            pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                        } else {
                            log.append("Тихая команда деинсталляции не найдена — удаляются записанные объекты.\n");
                            pd.info("Тихая команда деинсталляции не найдена — удаляются записанные объекты.");
                        }
                    }
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Деинсталлятор: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка деинсталлятора: " + e.getMessage());
                }
                pd.stage("Удаление записанных объектов…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Удаление: ").append(e.getMessage()).append("\n");
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text);
                final List<WinSoftware.Program> removed = new ArrayList<>(progs);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    out.append(incomplete
                            ? "\nУдалено не всё. Запустите PC Care от администратора и повторите удаление — запись сохранена.\n"
                            : "\nРезервная копия: " + session + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Удаление по записи выполнено частично — запись сохранена" : "Полное удаление по записи завершено: " + rec.programName);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    out.append("\n[ОШИБКА] Полное удаление: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка полного удаления: " + err);
                    setBusy(false);
                });
            } finally {
                InstallWatcher.endUninstall();
                pd.finish();
                RemovalBadge.close();
            }
        }, null);
    }

    // ------------------------------------------------------------ перехват установки и «песочница»

    private void toggleAutoWatch() {
        boolean on = !InstallWatcher.autoEnabled();
        InstallWatcher.setAutoEnabled(on);
        out.append(on ? "Автоперехват установки включён: пока PC Care открыта, запуск новых установщиков отслеживается, изменения анализируются и запись сохраняется в data\\installs.\n"
                : "Автоперехват установки выключен.\n");
        out.setCaretPosition(out.getDocument().getLength());
        AppData.history(on ? "Автоперехват установки включён" : "Автоперехват установки выключен");
    }

    /** Диалог анализа изменений установки: возвращает true, если пользователь выбрал «Откатить все изменения». */
    private boolean askRollback(InstallTracker.Record r, String title, String header) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, title, true)
                : new JDialog((Frame) null, title, true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        root.add(Theme.htmlLabel(header, 740, 13f, Theme.TEXT), BorderLayout.NORTH);

        JTextArea ta = Theme.outputArea(16);
        ta.setText("Программа: " + r.programName + "\n"
                + "Папок: " + r.dirs.size() + " · файлов: " + r.files.size() + " · ярлыков: " + r.shortcuts.size()
                + " · ключей реестра: " + (r.regKeys.size() + r.uninstallKeys.size()) + " · автозагрузки: " + r.runValues.size()
                + " · служб: " + r.services.size() + " · задач: " + r.tasks.size() + "\n"
                + recordText(r));
        ta.setCaretPosition(0);
        root.add(Theme.outputCard(ta, 330), BorderLayout.CENTER);

        final boolean[] rollback = {false};
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        Theme.PillButton keep = new Theme.PillButton("Оставить установленным", Theme.ACCENT_DARK, Color.WHITE);
        Theme.PillButton roll = new Theme.PillButton("Откатить все изменения", Theme.DANGER_DARK, Color.WHITE);
        keep.addActionListener(e -> { rollback[0] = false; dlg.dispose(); });
        roll.addActionListener(e -> { rollback[0] = true; dlg.dispose(); });
        btns.add(keep);
        btns.add(roll);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        return rollback[0];
    }

    /** «Песочница»: установить программу под наблюдением, показать анализ и предложить оставить или откатить. */
    private void sandboxInstall() {
        if (busy) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Песочница: выберите установщик программы (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        final java.io.File f = fc.getSelectedFile();
        if (f == null || !f.isFile()) return;
        String msg = "Песочница PC Care: установить программу под наблюдением?<br><br>"
                + "Установщик: <b>" + esc(f.getName()) + "</b><br><br>"
                + "PC Care сделает снимок системы, запустит установщик, после завершения покажет все изменения (папки, файлы, ярлыки, ключи реестра, автозагрузка, службы, задачи) и даст выбор: "
                + "<b>оставить программу установленной</b> (запись сохранится для полного удаления) или <b>откатить все изменения</b> — как в песочнице.<br><br>"
                + "Это не изолированная виртуальная машина: установщик работает в реальной системе, а изменения откатываются по снимку. Если установщику нужны права администратора, появится запрос UAC.";
        if (!Theme.confirm(this, "Песочница: установка с откатом", msg, "Запустить в песочнице", false)) return;
        startSandboxInstall(f);
    }

    /**
     * Запуск сценария «Песочница с откатом» для выбранного установщика.
     * Вызывается из мастера «Проверить установщик» (confirmed = true — пользователь уже подтвердил запуск).
     */
    void sandboxInstallPath(String installerPath, boolean confirmed) {
        if (busy) return;
        final java.io.File f = new java.io.File(installerPath == null ? "" : installerPath);
        if (!f.isFile()) return;
        if (!confirmed) {
            String msg = "Песочница PC Care: установить программу под наблюдением?<br><br>"
                    + "Установщик: <b>" + esc(f.getName()) + "</b><br><br>"
                    + "PC Care сделает снимок системы, запустит установщик, после завершения покажет все изменения и даст выбор: оставить или откатить.";
            if (!Theme.confirm(this, "Песочница: установка с откатом", msg, "Запустить в песочнице", false)) return;
        }
        startSandboxInstall(f);
    }

    private void startSandboxInstall(final java.io.File f) {
        final String installer = f.getAbsolutePath();
        setBusy(true);
        InstallWatcher.setManualTracking(true);
        status.setText("Песочница: снимок системы до установки…");
        out.setText("Песочница: установка " + f.getName() + "\nСнимок системы до установки…\n");
        Theme.async(() -> {
            InstallTracker.Snapshot before = InstallTracker.capture();
            SwingUtilities.invokeLater(() -> {
                status.setText("Песочница: запущен установщик — завершите установку в его окне…");
                out.append("Установщик запущен. Завершите установку в его окне (может появиться запрос прав администратора).\nОжидание завершения…\n");
            });
            String runMsg = InstallTracker.runInstaller(installer);
            InstallTracker.Record rec = null;
            for (int attempt = 0; attempt < 4; attempt++) {
                try { Thread.sleep(attempt == 0 ? 2500 : 3000); } catch (InterruptedException ignored) {}
                InstallTracker.Snapshot after = InstallTracker.capture();
                rec = InstallTracker.diff(before, after, installer, f.getName());
                if (!InstallTracker.isEmpty(rec)) break;
            }
            final InstallTracker.Record r = rec;
            final boolean empty = r == null || InstallTracker.isEmpty(r);
            List<WinSoftware.Program> fresh = WinSoftware.listPrograms();
            preloadIcons(fresh);
            SwingUtilities.invokeLater(() -> {
                InstallWatcher.setManualTracking(false);
                applyPrograms(fresh);
                out.append(runMsg + "\n");
                if (empty) {
                    out.append("Песочница: изменений в системе не обнаружено (установщик отменён или ничего не установил).\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Песочница: изменений не обнаружено");
                    setBusy(false);
                    Theme.info(this, "Песочница", "Изменений в системе не обнаружено.");
                    return;
                }
                boolean rollback = askRollback(r, "Песочница: анализ установки",
                        "<b>Установка завершена: " + esc(r.programName) + "</b><br>"
                                + "Выберите: «Оставить установленным» — запись сохранится в data\\installs для полного удаления; «Откатить все изменения» — PC Care запустит штатный деинсталлятор (если программа появилась в списке) и удалит всё, что создал установщик.");
                if (rollback) {
                    rollbackRecord(r);
                } else {
                    String saveErr = null;
                    try { InstallTracker.save(r); } catch (Exception e) { saveErr = e.getMessage(); }
                    out.append(recordText(r));
                    out.append(saveErr == null ? "Программа оставлена установленной. Запись сохранена: " + InstallTracker.exportDir() + "\\" + (r.id == null ? "" : r.id) + ".txt\n"
                            : "Не удалось сохранить запись: " + saveErr + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Песочница: оставлено установленным · " + r.programName);
                    setBusy(false);
                }
            });
        }, () -> { InstallWatcher.setManualTracking(false); setBusy(false); });
    }

    /** Автоматически отслеженная установка (фоновый наблюдатель). */
    private void onAutoTracked(InstallTracker.Record rec) {
        if (rec == null) return;
        if (out.getText().trim().isEmpty() || out.getText().startsWith("Здесь появится")) out.setText("");
        out.append("\nАвтоперехват установки: " + rec.programName + " — " + rec.summary() + "\n");
        out.setCaretPosition(out.getDocument().getLength());
        updateButtons();
        boolean rollback = askRollback(rec, "Автоперехват: установка отслежена",
                "<b>PC Care автоматически отследила установку: " + esc(rec.programName) + "</b><br>"
                        + "Снимок «до» сделан в момент обнаружения установщика, поэтому самые первые изменения могли не попасть в отчёт. "
                        + "Запись уже сохранена в data\\installs. «Оставить установленным» — ничего не менять; «Откатить все изменения» — удалить всё записанное.");
        if (rollback) {
            if (busy) {
                Theme.info(this, "Автоперехват установки", "Сейчас выполняется другая операция. Дождитесь её завершения и удалите установку через «Записи установок» → «Удалить полностью».");
                return;
            }
            rollbackRecord(rec);
        } else {
            out.append("Запись сохранена; программу можно полностью удалить через «Записи установок».\n");
            out.setCaretPosition(out.getDocument().getLength());
            status.setText("Автоперехват: установка отслежена — " + rec.programName);
        }
    }

    /** Откат изменений установки по записи («песочница»): деинсталлятор + удаление всего записанного. */
    private void rollbackRecord(InstallTracker.Record rec) {
        if (busy) return;
        final ProgressDialog pd = ProgressDialog.open(this, "Откат изменений установки", "Откат изменений: «" + rec.programName + "»");
        setBusy(true, "откат изменений «" + rec.programName + "»");
        InstallWatcher.setManualTracking(true);
        RemovalBadge.show("Удаление программы «" + rec.programName + "»", "Откат изменений установки…");
        status.setText("Откат изменений установки: " + rec.programName + "…");
        out.append("\nОткат изменений (песочница): " + rec.programName + "\n");
        Theme.async(() -> {
            InstallWatcher.beginUninstall();
            try {
                Path session = Utils.newBackupSession("откат установки");
                StringBuilder log = new StringBuilder();
                List<WinSoftware.Program> matched = new ArrayList<>();
                pd.stage("Поиск установленной программы…");
                pd.info("Поиск программы по записанным ключам установки…");
                try {
                    // Прямо читаем ключи Uninstall через reg.exe — без вызова PowerShell.
                    matched.addAll(WinSoftware.programsByUninstallKeys(rec.uninstallKeys));
                    for (int i = 0; i < matched.size(); i++) {
                        WinSoftware.Program prog = matched.get(i);
                        pd.stage("Штатный деинсталлятор " + (i + 1) + " из " + matched.size() + ": " + prog.name);
                        List<String> cmd = WinSoftware.silentUninstallCommand(prog);
                        if (cmd == null || cmd.isEmpty()) {
                            pd.info("Деинсталлятор не найден: " + prog.name);
                            continue;
                        }
                        String cmdLine = String.join(" ", cmd);
                        log.append("Запуск штатного деинсталлятора: ").append(cmdLine).append("\n");
                        pd.indeterminate("Запуск штатного деинсталлятора…", "Программа: " + prog.name + "\nКоманда: " + cmdLine);
                        Utils.Proc r = Utils.run(cmd, 900, Utils.OEM);
                        log.append("Деинсталлятор завершился (код ").append(r.code()).append(").\n");
                        if (r.out().startsWith("Не удалось запустить команду")) log.append("[ОШИБКА] ").append(r.out().trim()).append("\n");
                        pd.info("Деинсталлятор завершился (код " + r.code() + ").");
                        try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
                    }
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Деинсталлятор: ").append(e.getMessage()).append("\n");
                    pd.info("Ошибка деинсталлятора: " + e.getMessage());
                }
                pd.stage("Удаление записанных объектов…");
                pd.info("Удаление записанных папок, файлов, ярлыков, ключей реестра, автозагрузки, служб и задач…");
                try {
                    log.append(InstallTracker.uninstallByRecord(rec, session, pd));
                } catch (Throwable e) {
                    log.append("[ОШИБКА] Удаление: ").append(e.getMessage()).append("\n");
                }
                final String text = log.toString();
                final boolean incomplete = InstallTracker.uninstallLogHasFailures(text);
                final List<WinSoftware.Program> removed = new ArrayList<>(matched);
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    if (!incomplete) applyPrograms(withoutPrograms(removed));
                    out.append(text);
                    out.append("Резервная копия ключей реестра: " + session + "\n");
                    out.append(incomplete
                            ? "Откат выполнен частично: запустите PC Care от администратора и повторите откат; запись сохранена.\n"
                            : "Откат завершён.\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    setBusy(false);
                    status.setText(incomplete ? "Откат изменений выполнен частично — нужны права администратора" : "Откат изменений завершён: " + rec.programName);
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                SwingUtilities.invokeLater(() -> {
                    pd.finish();
                    InstallWatcher.setManualTracking(false);
                    out.append("\n[ОШИБКА] Откат изменений: " + err + "\n");
                    out.setCaretPosition(out.getDocument().getLength());
                    status.setText("Ошибка отката изменений: " + err);
                    setBusy(false);
                });
            } finally {
                InstallWatcher.endUninstall();
                pd.finish();
                RemovalBadge.close();
            }
        }, null);
    }

    // ------------------------------------------------------------ изолированные песочницы и ClamAV

    private java.io.File pickInstaller(String title) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(title);
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        java.io.File f = fc.getSelectedFile();
        return f != null && f.isFile() ? f : null;
    }

    /** Диалог выбора изолированной песочницы: Windows Sandbox, Sandboxie Plus или песочница PC Care. */
    private void showIsoSandboxDialog() {
        if (busy) return;
        Window owner = SwingUtilities.getWindowAncestor(this);
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, "Изолированная песочница", true)
                : new JDialog((Frame) null, "Изолированная песочница", true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        String winDesc;
        if (SandboxBridge.windowsSandboxAvailable()) {
            winDesc = "доступна: откроется изолированная копия Windows, установка начнётся автоматически, изменения исчезнут при закрытии окна.";
        } else if (SandboxBridge.windowsSandboxEditionSupported()) {
            winDesc = "компонент не включён — PC Care может включить его (потребуются права администратора и перезагрузка компьютера).";
        } else {
            winDesc = "не поддерживается в вашей редакции Windows (нужна Pro/Enterprise/Education); используйте портативный Sandboxie Plus из комплекта.";
        }
        boolean sbAvail = SandboxBridge.sandboxieAvailable();
        boolean sbBundled = sbAvail && SandboxBridge.isBundledSandboxie(SandboxBridge.sandboxieStart());
        String sbDesc;
        if (!sbAvail) {
            sbDesc = "не найдена.";
        } else if (sbBundled) {
            sbDesc = "портативная версия уже в комплекте PC Care: PC Care сама запустит её при необходимости (права администратора — автоматически: при запуске через «PC Care (от администратора).exe» без UAC, иначе один обычный запрос UAC). Установщик запустится в песочнице PCCareSandbox, ClamAV проверит файл и появившиеся в песочнице файлы, PC Care покажет их список — вы решите: установить в систему или удалить из песочницы.";
        } else {
            sbDesc = "найдена: установщик запустится в ящике PCCareSandbox; изменения останутся в песочнице Sandboxie.";
        }
        String head = "<b>Изолированный запуск установщика.</b> Установщик запускается в отдельной песочнице, чтобы не трогать систему.<br><br>"
                + "• <b>Windows Sandbox</b> — " + esc(winDesc)
                + "<br>• <b>Sandboxie Plus</b> — " + esc(sbDesc)
                + "<br>• <b>Песочница PC Care (снимок и откат)</b> — всегда доступна: установка идёт в реальной системе, PC Care записывает изменения и умеет их откатить (не виртуальная машина).";
        root.add(Theme.htmlLabel(head, 740, 13f, Theme.TEXT), BorderLayout.CENTER);

        JPanel btns = new JPanel(new GridLayout(0, 1, 0, 8));
        btns.setOpaque(false);
        final boolean winAvail = SandboxBridge.windowsSandboxAvailable();
        final boolean winCanEnable = !winAvail && SandboxBridge.windowsSandboxEditionSupported();
        Theme.PillButton win = new Theme.PillButton(winAvail
                ? "Windows Sandbox (изолированная ВМ)"
                : winCanEnable ? "Включить Windows Sandbox (нужна перезагрузка)" : "Windows Sandbox — недоступна", Theme.ACCENT_DARK, Color.WHITE);
        win.setEnabled(winAvail || winCanEnable);
        win.addActionListener(e -> {
            dlg.dispose();
            if (winAvail) {
                runIso(1);
            } else {
                status.setText("Включение Windows Sandbox…");
                Theme.async(() -> {
                    String res = SandboxBridge.enableWindowsSandbox();
                    SwingUtilities.invokeLater(() -> {
                        out.append("\nWindows Sandbox: " + res + "\n");
                        out.setCaretPosition(out.getDocument().getLength());
                        status.setText("Готово");
                        Theme.info(this, "Windows Sandbox", esc(res).replace("\n", "<br>"));
                    });
                }, null);
            }
        });
        Theme.PillButton sb = new Theme.PillButton(sbAvail
                ? (sbBundled ? "Sandboxie Plus — портативный из комплекта PC Care" : "Sandboxie Plus (открытая песочница)")
                : "Sandboxie Plus — не найдена", Theme.ACCENT_DARK, Color.WHITE);
        sb.setEnabled(sbAvail);
        sb.addActionListener(e -> { dlg.dispose(); runIso(2); });
        Theme.PillButton own = new Theme.PillButton("Песочница PC Care: снимок и откат (всегда доступна)", new Color(0x2A3A57), Theme.TEXT);
        own.addActionListener(e -> { dlg.dispose(); sandboxInstall(); });
        Theme.PillButton clear = new Theme.PillButton("Очистить ящик Sandboxie (PCCareSandbox)", new Color(0x2A3A57), Theme.TEXT);
        clear.setEnabled(SandboxBridge.sandboxieAvailable());
        clear.addActionListener(e -> { dlg.dispose(); isoClearSandboxie(); });
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> dlg.dispose());
        btns.add(win);
        btns.add(sb);
        btns.add(own);
        btns.add(clear);
        btns.add(close);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(820, Math.max(dlg.getHeight(), 400));
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private void runIso(int mode) {
        java.io.File f = pickInstaller(mode == 1 ? "Windows Sandbox: выберите установщик" : "Sandboxie Plus: выберите установщик");
        if (f == null) return;
        final String installer = f.getAbsolutePath();
        if (mode == 2) {
            SandboxGuide.start(this, installer, s -> SwingUtilities.invokeLater(() -> {
                out.append(s + "\n");
                out.setCaretPosition(out.getDocument().getLength());
            }));
            return;
        }
        String msg = "Запустить <b>" + esc(f.getName()) + "</b> в Windows Sandbox?<br><br>Откроется отдельная изолированная копия Windows, установка начнётся автоматически. Все изменения внутри песочницы исчезнут при её закрытии.";
        if (!Theme.confirm(this, "Windows Sandbox", msg, "Запустить", false)) return;
        status.setText("Запуск Windows Sandbox…");
        out.append("\nWindows Sandbox: " + installer + "\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            String res = SandboxBridge.runInWindowsSandbox(installer);
            SwingUtilities.invokeLater(() -> {
                out.append(res + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("Windows Sandbox запущена");
                Theme.info(this, "Windows Sandbox", esc(res).replace("\n", "<br>"));
            });
        }, null);
    }

    private void isoClearSandboxie() {
        Theme.async(() -> {
            String res = SandboxBridge.clearSandboxieBox();
            SwingUtilities.invokeLater(() -> {
                out.append(res + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                Theme.info(this, "Ящик Sandboxie", esc(res));
            });
        }, null);
    }

    private static Antivirus.ScanResult clamAsScan(ClamAv.Result r) {
        return new Antivirus.ScanResult(r.threat, !r.ok, r.shortText, r.text, r.color);
    }

    /** Проверка выбранных программ открытым антивирусом ClamAV. */
    private void scanSelectedClam() {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        List<WinSoftware.Program> list = chosenPrograms();
        if (list.isEmpty()) { Theme.info(this, "Проверка ClamAV", "Отметьте флажками программы (можно несколько) и повторите."); return; }
        LinkedHashSet<String> exes = new LinkedHashSet<>();
        for (WinSoftware.Program p : list) {
            String exe = programExe(p);
            if (exe != null) exes.add(exe);
        }
        if (exes.isEmpty()) { Theme.info(this, "Проверка ClamAV", "У выбранных программ не нашлось доступных .exe-файлов."); return; }
        List<String> paths = new ArrayList<>(exes);
        setBusy(true);
        status.setText("Проверка ClamAV: " + paths.size() + " файл(ов)…");
        out.append("\nПроверка ClamAV: " + paths.size() + " файл(ов)\n");
        out.setCaretPosition(out.getDocument().getLength());
        Theme.async(() -> {
            StringBuilder log = new StringBuilder();
            for (String path : paths) {
                final String fp = path;
                SwingUtilities.invokeLater(() -> status.setText("ClamAV: проверяем " + fp));
                ClamAv.Result r = ClamAv.scanFile(path);
                SwingUtilities.invokeLater(() -> avByPath.put(fp.toLowerCase(Locale.ROOT), clamAsScan(r)));
                log.append(r.shortText).append(" — ").append(path).append("\n");
            }
            final String lg = log.toString();
            SwingUtilities.invokeLater(() -> {
                out.append(lg);
                out.setCaretPosition(out.getDocument().getLength());
                renderList();
                status.setText("Проверка ClamAV завершена · файлов: " + paths.size());
                setBusy(false);
            });
        }, () -> setBusy(false));
    }

    private void clamOneProgram(WinSoftware.Program p) {
        if (busy) return;
        if (!ClamAv.available()) { ClamAvUi.showDialog(SwingUtilities.getWindowAncestor(this), this::scanSelectedClam); return; }
        String exe = programExe(p);
        if (exe == null) { Theme.info(this, "ClamAV", "Не удалось определить файл программы."); return; }
        setBusy(true);
        status.setText("ClamAV: " + p.name + "…");
        Theme.async(() -> {
            ClamAv.Result r = ClamAv.scanFile(exe);
            SwingUtilities.invokeLater(() -> {
                avByPath.put(exe.toLowerCase(Locale.ROOT), clamAsScan(r));
                out.append("\n" + r.text + "\n");
                out.setCaretPosition(out.getDocument().getLength());
                status.setText("ClamAV: " + p.name + " — " + r.shortText);
                renderList();
                setBusy(false);
            });
        }, () -> setBusy(false));
    }
}

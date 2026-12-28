package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Вкладка «История»: таблица посещений, периоды, экспорт и карточка выбранной записи. */
@SuppressWarnings("serial")
public final class BrowserHistoryPanel extends JPanel implements Searchable {
    private static final int PAGE = 200;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Color CARD_BG = new Color(0x141824);
    private static final Color HEADER_BG = new Color(0x1A1F2D);

    /** Список-строки: тянется по ширине вьюпорта и прокручивается по вертикали. */
    private static final class ScrollableList extends JPanel implements Scrollable {
        ScrollableList() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 26; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private String searchQuery = "";
    private final JLabel stats = Theme.plain("", 11.5f, Theme.MUTED);
    private final JLabel shownLabel = Theme.plain("Показано: 0", 11.5f, Theme.MUTED);
    private final JPanel list = new ScrollableList();
    private final JScrollPane scroll = new JScrollPane(list);
    private final List<BrowserCookies.HistoryItem> all = new ArrayList<>();
    private final List<BrowserCookies.HistoryItem> view = new ArrayList<>();
    private final List<Chip> periodChips = new ArrayList<>();
    private int period = 0;
    private String filterBrowser = null, filterProfile = null;
    private final Theme.PillButton more = new Theme.PillButton("Показать ещё", new Color(0x2A3A57), Theme.TEXT);
    private boolean busy, loaded;
    private int limit = PAGE;
    private long loadMs;

    private final JLabel detailTitle = new JLabel("Выберите запись в таблице");
    private final JLabel detailMeta = Theme.plain("Клик по строке — подробности и действия · двойной клик — открыть сайт", 11.5f, Theme.MUTED);
    private final JLabel detailUrl = Theme.plain("", 11.5f, Theme.CYAN);
    private final Theme.PillButton saveBtn = new Theme.PillButton("Сохранить ярлык", Theme.SUCCESS_DARK, Color.WHITE, new Theme.EmojiIcon("download", 14));
    private final Theme.PillButton copyBtn = new Theme.PillButton("Копировать URL", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("copy", 14));
    private final Theme.PillButton openBtn = new Theme.PillButton("Открыть сайт", Theme.MEDIA, Color.WHITE, new Theme.EmojiIcon("external", 14));
    private BrowserCookies.HistoryItem selectedItem;
    private Theme.RowPanel selectedRow;

    public BrowserHistoryPanel() {
        setLayout(new BorderLayout(0, 10));
        setOpaque(false);
        setBorder(new EmptyBorder(2, 0, 0, 0));

        // ── Шапка раздела ───────────────────────────────────────────────
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        JPanel header = new JPanel(new BorderLayout(14, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brand.setOpaque(false);
        brand.add(circleIcon("history", Theme.HISTORY, 38));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel h = new JLabel("История");
        h.setFont(Theme.font(Font.BOLD, 17.5f));
        h.setForeground(Theme.TEXT);
        stats.setAlignmentX(Component.LEFT_ALIGNMENT);
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(h);
        titles.add(Box.createVerticalStrut(2));
        titles.add(stats);
        brand.add(titles);
        header.add(brand, BorderLayout.WEST);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        controls.setOpaque(false);
        Theme.PillButton exportBtn = new Theme.PillButton("Экспорт", Theme.SUCCESS_DARK, Color.WHITE, new Theme.EmojiIcon("download", 14));
        exportBtn.setToolTipText("Сохранить показанные записи истории в CSV (в активную папку сохранения)");
        exportBtn.addActionListener(e -> exportCsv());
        controls.add(exportBtn);
        JComponent refreshBtn = iconCircleButton("refresh", "Перечитать историю браузеров", this::reload);
        controls.add(refreshBtn);
        JComponent infoBtn = iconCircleButton("help", "Что показывает вкладка «История»", () ->
                Theme.info(this, "История",
                        "Полная локальная история Chrome, Edge, Яндекс Браузера, Opera, Brave, Vivaldi, Chromium и Firefox.<br><br>"
                                + "Клик по строке — выбрать запись и посмотреть подробности ниже.<br>"
                                + "Двойной клик — открыть сайт в браузере.<br>"
                                + "Правая кнопка — копировать URL, заголовок, браузер и профиль.<br>"
                                + "Перетащите строку на папку справа — ярлык .url сохранится в неё."));
        controls.add(infoBtn);
        header.add(controls, BorderLayout.EAST);
        top.add(header);
        top.add(Box.createVerticalStrut(12));

        // ── Чипсы периодов ──────────────────────────────────────────────
        JPanel chipsRow = new JPanel(new BorderLayout(10, 0));
        chipsRow.setOpaque(false);
        chipsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chips.setOpaque(false);
        String[] labels = {"Всё время", "Сегодня", "7 дней", "30 дней"};
        String[] icons = {"history", "clock", "history", "history"};
        int[] days = {0, 1, 7, 30};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Chip chip = new Chip(labels[i], icons[i], Theme.HISTORY, () -> selectPeriod(idx, days[idx]));
            chip.setSelected(i == 0);
            periodChips.add(chip);
            chips.add(chip);
        }
        chipsRow.add(chips, BorderLayout.WEST);
        JPanel shownWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        shownWrap.setOpaque(false);
        shownLabel.setFont(Theme.font(Font.PLAIN, 11.5f));
        shownLabel.setForeground(Theme.MUTED);
        shownWrap.add(shownLabel);
        chipsRow.add(shownWrap, BorderLayout.EAST);
        top.add(chipsRow);
        top.add(Box.createVerticalStrut(10));
        add(top, BorderLayout.NORTH);

        // ── Таблица ─────────────────────────────────────────────────────
        Theme.RoundedPanel tableCard = new Theme.RoundedPanel(14, CARD_BG, Theme.BORDER_SOFT);
        tableCard.setLayout(new BorderLayout());
        tableCard.add(buildTableHeader(), BorderLayout.NORTH);

        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setWheelScrollingEnabled(true);
        scroll.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        scroll.getVerticalScrollBar().setUnitIncrement(26);
        tableCard.add(scroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        bottom.setOpaque(false);
        more.addActionListener(e -> { limit += PAGE; render(); });
        more.setVisible(false);
        bottom.add(more);
        tableCard.add(bottom, BorderLayout.SOUTH);
        add(tableCard, BorderLayout.CENTER);

        // ── Карточка выбранной записи ───────────────────────────────────
        add(buildDetailsCard(), BorderLayout.SOUTH);

        load();
    }

    private void selectPeriod(int idx, int days) {
        period = days;
        for (int i = 0; i < periodChips.size(); i++) periodChips.get(i).setSelected(i == idx);
        limit = PAGE;
        render();
    }

    /** Фильтр по выбранному в левой колонке браузеру/профилю. */
    public void setSourceFilter(String browser, String profile) {
        this.filterBrowser = browser;
        this.filterProfile = profile;
        limit = PAGE;
        if (loaded) render();
    }

    public void reload() {
        if (busy) return;
        load();
    }

    @SuppressWarnings("serial")
    private static JComponent circleIcon(String icon, Color accent, int size) {
        return new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, Theme.alpha(accent, 46));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, Theme.alpha(accent, 120), 1f);
                double s = Math.min(18, w * 0.5);
                Icons.paint(g2, icon, (w - s) / 2.0, (h - s) / 2.0, s, accent);
                g2.dispose();
            }
            @Override public Dimension getPreferredSize() { return new Dimension(size, size); }
            @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        };
    }

    private static JComponent iconCircleButton(String icon, String tip, Runnable action) {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setPreferredSize(new Dimension(34, 34));
                setToolTipText(tip);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, hover ? Theme.SURFACE_3 : CARD_BG);
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, hover ? Theme.BORDER : Theme.BORDER_SOFT, 1f);
                Icons.paint(g2, icon, (w - 16) / 2.0, (h - 16) / 2.0, 16, hover ? Theme.TEXT : Theme.TEXT_2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    private static void addCol(Container row, GridBagLayout grid, GridBagConstraints gc, int x, Component c, double weight, int minWidth) {
        gc.gridx = x;
        gc.weightx = weight;
        gc.gridwidth = 1;
        JComponent jc = (JComponent) c;
        if (minWidth > 0) {
            jc.setPreferredSize(new Dimension(minWidth, jc.getPreferredSize().height));
        }
        grid.setConstraints(c, gc);
        row.add(c);
    }

    private static JComponent col(String text, float size, Color color, int style, boolean bold) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(style, size));
        l.setForeground(color);
        return l;
    }

    private JComponent buildTableHeader() {
        GridBagLayout grid = new GridBagLayout();
        JPanel row = new JPanel(grid);
        row.setBackground(HEADER_BG);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER_SOFT),
                new EmptyBorder(9, 14, 9, 14)));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 0, 10);
        gc.anchor = GridBagConstraints.WEST;
        addCol(row, grid, gc, 0, col("ЗАГОЛОВОК", 10f, Theme.MUTED, Font.BOLD, true), 1.0, 0);
        addCol(row, grid, gc, 1, col("САЙТ", 10f, Theme.MUTED, Font.BOLD, true), 0.25, 100);
        addCol(row, grid, gc, 2, col("ССЫЛКА", 10f, Theme.MUTED, Font.BOLD, true), 0.45, 140);
        addCol(row, grid, gc, 3, col("ПОСЕЩЕН ▼", 10f, Theme.MUTED, Font.BOLD, true), 0.2, 108);
        addCol(row, grid, gc, 4, col("ВИЗИТЫ", 10f, Theme.MUTED, Font.BOLD, true), 0.0, 52);
        return row;
    }

    private JComponent buildDetailsCard() {
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, CARD_BG, Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(12, 8));
        card.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setOpaque(false);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        detailTitle.setFont(Theme.font(Font.BOLD, 13.5f));
        detailTitle.setForeground(Theme.TEXT);
        detailTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        detailMeta.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(detailTitle);
        titles.add(Box.createVerticalStrut(3));
        titles.add(detailMeta);
        head.add(titles, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        saveBtn.setToolTipText("Сохранить ярлык .url в активную папку сохранения");
        copyBtn.setToolTipText("Скопировать ссылку выбранной записи");
        openBtn.setToolTipText("Открыть сайт в браузере");
        saveBtn.addActionListener(e -> { if (selectedItem != null) saveShortcut(selectedItem, ExportFolders.active()); });
        copyBtn.addActionListener(e -> { if (selectedItem != null) { Theme.copyText(selectedItem.url); detailMeta.setText("URL скопирован в буфер обмена"); } });
        openBtn.addActionListener(e -> { if (selectedItem != null) openUrl(selectedItem.url); });
        btns.add(saveBtn);
        btns.add(copyBtn);
        btns.add(openBtn);
        head.add(btns, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        JPanel line = new JPanel(new BorderLayout(8, 0));
        line.setOpaque(false);
        detailUrl.setFont(new Font("Consolas", Font.PLAIN, 11));
        detailUrl.setForeground(Theme.CYAN);
        line.add(detailUrl, BorderLayout.CENTER);
        card.add(line, BorderLayout.CENTER);

        updateDetails();
        return card;
    }

    private void updateDetails() {
        boolean has = selectedItem != null;
        saveBtn.setEnabled(has);
        copyBtn.setEnabled(has);
        openBtn.setEnabled(has);
        if (!has) {
            detailTitle.setText("Выберите запись в таблице");
            detailMeta.setText("Клик по строке — подробности и действия · двойной клик — открыть сайт");
            detailUrl.setText("");
            return;
        }
        BrowserCookies.HistoryItem h = selectedItem;
        detailTitle.setText(shorten(h.title == null || h.title.isBlank() ? h.url : h.title, 110));
        String visits = "Посещений: " + h.visits;
        String visit = h.lastVisitText == null || h.lastVisitText.isBlank() ? "" : " · Последний визит: " + h.lastVisitText;
        String src = " · " + h.browser + (h.profile == null || h.profile.isBlank() ? "" : " / " + h.profile);
        detailMeta.setText(visits + visit + src);
        detailUrl.setText("URL: " + shorten(h.url, 140));
        detailUrl.setToolTipText(h.url);
    }

    private void load() {
        if (busy) return;
        busy = true;
        long t0 = System.currentTimeMillis();
        stats.setText("Чтение истории браузеров…");
        BrowserCookies.Progress p = (text, pct) -> SwingUtilities.invokeLater(() -> stats.setText(text));
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            List<BrowserCookies.HistoryItem> items = BrowserCookies.loadFullHistory(notes, p);
            SwingUtilities.invokeLater(() -> {
                all.clear();
                all.addAll(items);
                loaded = true;
                busy = false;
                loadMs = System.currentTimeMillis() - t0;
                limit = PAGE;
                selectedItem = null;
                selectedRow = null;
                render();
            });
        }, () -> {
            busy = false;
            SwingUtilities.invokeLater(() -> {
                if (!loaded) stats.setText("История не прочитана");
            });
        });
    }

    private static LocalDateTime parseDate(String text) {
        if (text == null || text.isBlank()) return null;
        try { return LocalDateTime.parse(text.trim(), FMT); } catch (Exception e) { return null; }
    }

    private static String ago(LocalDateTime dt) {
        Duration d = Duration.between(dt, LocalDateTime.now());
        if (d.isNegative()) return "только что";
        long m = d.toMinutes();
        if (m < 1) return "только что";
        if (m < 60) return m + " мин назад";
        long h = d.toHours();
        if (h < 24) return h + " ч назад";
        long days = d.toDays();
        return days + " дн назад";
    }

    @Override
    public void setSearchQuery(String query) {
        searchQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        render();
    }

    private void render() {
        if (!loaded) return;
        String q = searchQuery;
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        view.clear();
        LocalDateTime newest = null;
        int todayCount = 0;
        for (BrowserCookies.HistoryItem h : all) {
            if (filterBrowser != null && (!filterBrowser.equals(h.browser)
                    || (filterProfile != null && !filterProfile.equals(h.profile)))) continue;
            LocalDateTime dt = parseDate(h.lastVisitText);
            if (period == 1 && (dt == null || !dt.toLocalDate().equals(today))) continue;
            if (period > 1 && (dt == null || dt.isBefore(now.minusDays(period)))) continue;
            if (!q.isEmpty()) {
                String hay = (h.title + " " + h.url + " " + h.browser + " " + h.profile + " " + h.host).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            view.add(h);
            if (dt != null) {
                if (dt.toLocalDate().equals(today)) todayCount++;
                if (newest == null || dt.isAfter(newest)) newest = dt;
            }
        }
        view.sort((a, b) -> {
            LocalDateTime da = parseDate(a.lastVisitText), db = parseDate(b.lastVisitText);
            if (da == null && db == null) return 0;
            if (da == null) return 1;
            if (db == null) return -1;
            return db.compareTo(da);
        });
        stats.setText("Записей: " + BrowserSidebar.num(view.size())
                + " · сегодня: " + todayCount
                + " · самая свежая: " + (newest == null ? "—" : ago(newest))
                + (loadMs > 0 ? " · " + loadMs + " мс" : ""));
        shownLabel.setText("Показано: " + BrowserSidebar.num(Math.min(view.size(), limit)) + " из " + BrowserSidebar.num(view.size()));

        list.removeAll();
        selectedRow = null;
        if (selectedItem != null && !view.contains(selectedItem)) selectedItem = null;
        int shown = 0;
        for (BrowserCookies.HistoryItem h : view) {
            if (shown >= limit) break;
            Theme.RowPanel row = makeRow(h);
            if (h == selectedItem) {
                row.setSelected(true);
                selectedRow = row;
            }
            list.add(row);
            shown++;
        }
        if (view.isEmpty()) {
            JLabel empty = Theme.plain(all.isEmpty() ? "История браузеров не найдена." : "Ничего не найдено по выбранным условиям.", 13f, Theme.MUTED);
            empty.setBorder(new EmptyBorder(24, 16, 24, 16));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(empty);
        }
        list.revalidate();
        list.repaint();
        more.setVisible(view.size() > shown);
        updateDetails();
    }

    private static JComponent textCol(String text, float size, Color color, int style, String fontName) {
        JLabel l = new JLabel(text);
        l.setFont(fontName == null ? Theme.font(style, size) : new Font(fontName, style, Math.round(size)));
        l.setForeground(color);
        return l;
    }

    private Theme.RowPanel makeRow(BrowserCookies.HistoryItem h) {
        GridBagLayout grid = new GridBagLayout();
        Theme.RowPanel row = new Theme.RowPanel(grid);
        row.setBorder(new EmptyBorder(7, 14, 7, 14));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        row.setPreferredSize(new Dimension(400, 36));

        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 0, 10);
        gc.anchor = GridBagConstraints.WEST;
        String title = h.title == null || h.title.isBlank() ? h.url : h.title;
        addCol(row, grid, gc, 0, textCol(shorten(title, 64), 12.5f, Theme.TEXT, Font.BOLD, null), 1.0, 0);
        addCol(row, grid, gc, 1, textCol(shorten(h.host == null || h.host.isBlank() ? "—" : h.host, 22), 11.5f, Theme.CYAN, Font.PLAIN, null), 0.25, 100);
        addCol(row, grid, gc, 2, textCol(shorten(h.url == null ? "" : h.url, 52), 11f, Theme.TEXT_2, Font.PLAIN, "Consolas"), 0.45, 140);
        addCol(row, grid, gc, 3, textCol(h.lastVisitText == null || h.lastVisitText.isBlank() ? "—" : h.lastVisitText, 11f, Theme.MUTED, Font.PLAIN, null), 0.2, 108);
        addCol(row, grid, gc, 4, textCol(String.valueOf(h.visits), 11f, Theme.MUTED, Font.PLAIN, null), 0.0, 52);

        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        row.setToolTipText("<html><b>" + esc(shorten(title, 90)) + "</b><br>"
                + "<span style='color:#38BDF8'>" + esc(shorten(h.url, 110)) + "</span><br>"
                + "Посещён: " + esc(h.lastVisitText == null ? "" : h.lastVisitText) + " · визитов: " + h.visits + "<br>"
                + "Клик — выбрать запись. Двойной клик — открыть сайт.<br>"
                + "Перетащите строку на папку справа — сохранится ярлык .url.</html>");

        // клик / двойной клик + перетаскивание ярлыка на папку
        final Point[] press = new Point[1];
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) press[0] = e.getPoint();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (press[0] == null) return;
                if (press[0].distance(e.getPoint()) < 8) return;
                press[0] = null;
                TransferHandler th = new TransferHandler() {
                    @Override public int getSourceActions(JComponent c) { return COPY; }
                    @Override protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                        return new SaveFolderPanel.PayloadTransferable(dir -> {
                            Path file = saveShortcutTo(h, dir);
                            SwingUtilities.invokeLater(() -> detailMeta.setText("Сохранено: " + file.getFileName() + " → " + dir.getFileName()));
                        });
                    }
                };
                row.setTransferHandler(th);
                th.exportAsDrag(row, e, TransferHandler.COPY);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (e.getClickCount() >= 2) {
                    openUrl(h.url);
                    return;
                }
                select(h, row);
            }
            private void select(BrowserCookies.HistoryItem item, Theme.RowPanel r) {
                if (selectedRow != null && selectedRow != r) selectedRow.setSelected(false);
                selectedItem = item;
                selectedRow = r;
                r.setSelected(true);
                updateDetails();
            }
        };
        row.addMouseListener(mouse);
        row.addMouseMotionListener(mouse);
        for (Component ch : row.getComponents()) {
            ch.addMouseListener(mouse);
            ch.addMouseMotionListener(mouse);
        }
        Theme.onRightClick(row, me -> {
            JPopupMenu pm = Theme.popup();
            pm.add(Theme.item("Открыть сайт", () -> openUrl(h.url)));
            pm.add(Theme.item("Сохранить ярлык в активную папку", () -> saveShortcut(h, ExportFolders.active())));
            pm.add(Theme.menuSeparator());
            pm.add(Theme.item("Копировать URL", () -> Theme.copyText(h.url)));
            pm.add(Theme.item("Копировать заголовок", () -> Theme.copyText(title)));
            pm.add(Theme.item("Копировать браузер и профиль", () -> Theme.copyText(h.browser + " / " + h.profile)));
            pm.show(Theme.invokerOf(me, row), me.getX(), me.getY());
        });
        return row;
    }

    private static String safeName(String s) {
        String t = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        if (t.length() > 70) t = t.substring(0, 70).trim();
        return t.isEmpty() ? "history" : t;
    }

    private static Path saveShortcutTo(BrowserCookies.HistoryItem h, Path dir) throws Exception {
        Files.createDirectories(dir);
        String base = safeName(h.title == null || h.title.isBlank() ? h.host : h.title);
        Path file = ExportFolders.unique(dir, base + ".url");
        Files.writeString(file, "[InternetShortcut]\r\nURL=" + (h.url == null ? "" : h.url) + "\r\n", StandardCharsets.UTF_8);
        return file;
    }

    private void saveShortcut(BrowserCookies.HistoryItem h, Path dir) {
        try {
            Path file = saveShortcutTo(h, dir);
            detailMeta.setText("Ярлык сохранён: " + file.getFileName() + " → " + dir.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Сохранить ярлык", "Не удалось сохранить: " + e.getMessage());
        }
    }

    private void exportCsv() {
        if (view.isEmpty()) { Theme.info(this, "Экспорт истории", "Нет записей для экспорта."); return; }
        try {
            Path dir = ExportFolders.active();
            Path file = ExportFolders.unique(dir, "history.csv");
            StringBuilder sb = new StringBuilder("\uFEFFЗаголовок,Сайт,Ссылка,Посещён,Визиты,Браузер,Профиль\n");
            for (BrowserCookies.HistoryItem h : view) {
                sb.append(csv(h.title)).append(',').append(csv(h.host)).append(',').append(csv(h.url)).append(',')
                        .append(csv(h.lastVisitText)).append(',').append(h.visits).append(',')
                        .append(csv(h.browser)).append(',').append(csv(h.profile)).append('\n');
            }
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
            detailMeta.setText("Экспортировано записей: " + view.size() + " → " + file.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Экспорт истории", "Не удалось сохранить: " + e.getMessage());
        }
    }

    private static String csv(String s) {
        return "\"" + (s == null ? "" : s.replace("\"", "\"\"")) + "\"";
    }

    private void openUrl(String url) {
        try {
            if (url != null && !url.isBlank() && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI.create(url));
            } else {
                Theme.info(this, "История", "Не удалось открыть ссылку: " + url);
            }
        } catch (Exception e) {
            Theme.info(this, "История", "Не удалось открыть ссылку: " + e.getMessage());
        }
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\n", " ").replace("\r", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

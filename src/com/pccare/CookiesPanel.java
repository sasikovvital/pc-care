package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Раздел «Куки браузера»: просмотр cookies всех браузеров, медиа-поиск, проверка и удаление. */
@SuppressWarnings("serial")
public final class CookiesPanel extends JPanel implements Screen, Searchable {
    private String searchQuery = "";

    @Override
    public void setSearchQuery(String query) {
        searchQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        renderList();
        if ("history".equals(currentTab) && fullHistoryPanel != null) fullHistoryPanel.setSearchQuery(query);
        if ("media".equals(currentTab) && mediaPanel != null) mediaPanel.setSearchQuery(query);
    }
    private static final int MAX_VISIBLE = 200;
    private static final int COOKIE_PAGE = 120;
    private static final DateTimeFormatter EXPIRY_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private final JPanel cookieList = new JPanel();
    private final Theme.PillButton moreBtn = new Theme.PillButton("Показать ещё", new Color(0x2A3A57), Theme.TEXT);
    private final Map<BrowserCookies.Cookie, CookieRow> rowMap = new LinkedHashMap<>();
    private final JLabel banner1Text = new JLabel();
    private final JLabel banner2Text = new JLabel();
    private JComponent banner1, banner2;
    private int cookieLimit = COOKIE_PAGE;
    private final BrowserSidebar browserSidebar = new BrowserSidebar();
    private final SaveFolderPanel saveFolder = new SaveFolderPanel();
    private final JLabel headerStat = Theme.plain("", 11.5f, Theme.MUTED);
    private MediaGalleryDialog mediaPanel;
    private ArchiveTabPanel archivePanel;
    private String filterBrowser = null, filterProfile = null;
    private final Map<Integer, Chip> filterChips = new LinkedHashMap<>();
    private int filterIndex = 0;
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JLabel selectedLabel = Theme.plain("", 12.5f, Theme.MUTED);
    private final JProgressBar scanBar = new JProgressBar(0, 100);
    private BrowserHistoryPanel fullHistoryPanel;
    private final JTextArea out = Theme.outputArea(7);
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("🔄", 14));
    private final Theme.PillButton maskBtn = new Theme.PillButton("Скрыть значения", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("👁", 14));
    private final Theme.PillButton exportBtn = new Theme.PillButton("Экспорт", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("📤", 14));
    private final Theme.PillButton showAllBtn = new Theme.PillButton("Сбросить фильтры", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton mediaBtn = new Theme.PillButton("Медиа-галерея", new Color(0x4C1D95), Color.WHITE, new Theme.EmojiIcon("🖼", 14));
    private final Theme.PillButton avBtn = new Theme.PillButton("Проверить антивирусом", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🛡", 14));
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить выбранные", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton removeAllBtn = new Theme.PillButton("Удалить все куки", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton copyValBtn = new Theme.PillButton("Копировать значение", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("📋", 13));
    private final Theme.PillButton copyPairBtn = new Theme.PillButton("name=value", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🔗", 13));
    private final Theme.PillButton saveBtn = new Theme.PillButton("Сохранить", Theme.SUCCESS_DARK, Color.WHITE, new Theme.EmojiIcon("💾", 13));
    private final JLabel detailName = new JLabel("Выберите cookie в списке");
    private final JLabel detailMeta = Theme.plain("Детали выбранной записи появятся здесь", 12f, Theme.MUTED);
    private final JTextArea detailValue = new JTextArea();
    private BrowserCookies.Cookie detailCookie;
    private boolean maskValues = false;

    private final List<BrowserCookies.Cookie> cookies = new ArrayList<>();
    /** Медиа-записи истории (для галереи «Медиа» и списка загрузок). */
    private final List<BrowserCookies.HistoryItem> history = new ArrayList<>();
    /** Полная история всех браузеров (для сайдбара и счётчиков — как в CookieVault). */
    private final List<BrowserCookies.HistoryItem> fullHistory = new ArrayList<>();
    private final Map<BrowserCookies.Cookie, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<BrowserCookies.Cookie> selected = new LinkedHashSet<>();
    private final JPanel contentHost = new JPanel(new BorderLayout());
    private JPanel centerColumn;
    private final JPanel cookiesContent = new JPanel();
    private final PillTabs innerTabs = new PillTabs(this::showInnerTab).compact();
    private String currentTab = "cookies";
    private boolean loaded = false, busy = false;

    public CookiesPanel() {
        super(new BorderLayout(14, 0));
        setOpaque(false);
        setBorder(new EmptyBorder(14, 16, 8, 16));

        browserSidebar.setListener(src -> {
            filterBrowser = src == null ? null : src.browser;
            filterProfile = src == null ? null : src.profile;
            applySourceFilter();
        });
        browserSidebar.setOnAddSource(this::refresh);
        add(browserSidebar, BorderLayout.WEST);

        innerTabs.addTab("cookies", "Куки", "cookie", Theme.COOKIE);
        innerTabs.addTab("history", "История", "history", Theme.HISTORY);
        innerTabs.addTab("media", "Медиа", "media", Theme.MEDIA);
        innerTabs.addTab("archive", "Архив", "archive", Theme.ARCHIVE);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        centerColumn = center;
        center.setOpaque(false);
        JPanel tabRow = new JPanel(new BorderLayout());
        tabRow.setOpaque(false);
        tabRow.add(innerTabs, BorderLayout.WEST);
        JPanel tabHelp = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        tabHelp.setOpaque(false);
        tabHelp.add(Theme.helpButton("Куки браузера",
                "Раздел читает локальные базы cookies, истории и кэша браузеров на этом компьютере (Chrome, Edge, Яндекс Браузер, Opera, Brave, Vivaldi, Chromium, Firefox) напрямую, только для чтения."
                        + "<br><br><b>Куки</b> — таблица cookies с фильтрами, маскировкой значений, деталями выбранной записи, копированием значения, экспортом CSV/JSON/Netscape и удалением (с резервной копией). Cookies, зашифрованные ключом App-Bound (Chrome/Edge 127+), показываются без значения — PC Care не обходит защиту браузера."
                        + "<br><b>История</b> — полная история посещений всех браузеров: поиск, периоды, экспорт CSV и сохранение ярлыков."
                        + "<br><b>Медиа</b> — поиск фото, видео и аудио в истории, cookies и кэше выбранного браузера; двойной клик открывает просмотр."
                        + "<br><b>Архив</b> — ZIP-архивы папки сохранения exports."
                        + "<br><br>Слева — список браузеров и профилей: клик по карточке фильтрует раздел по этому источнику. Справа — папка сохранения: выбранная папка становится активной для скачивания и экспорта (перетащите карточку или строку на папку, чтобы сохранить файл в неё)."));
        tabRow.add(tabHelp, BorderLayout.EAST);
        center.add(tabRow, BorderLayout.NORTH);
        contentHost.setLayout(new BorderLayout());
        contentHost.setOpaque(false);
        center.add(contentHost, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        saveFolder.setMessenger(s -> status.setText(s));
        add(saveFolder, BorderLayout.EAST);

        buildCookiesContent();
        renderList();
        showInnerTab("cookies");
        out.setText("Нажмите «Обновить» — PC Care прочитает локальные cookie-базы, историю и кэш браузеров напрямую (read-only).\n"
                + "Выберите cookie, чтобы увидеть детали, скопировать значение, name=value или сохранить файл в выбранную папку справа.");
        updateButtons();
        updateDetails();
    }

    /**
     * Адаптивная раскладка трёх колонок: в узком окне боковые панели сжимаются,
     * отдавая место центральной колонке с таблицей и вкладками.
     */
    @Override
    public void doLayout() {
        if (centerColumn == null || browserSidebar == null || saveFolder == null) {
            super.doLayout();
            return;
        }
        Insets in = getInsets();
        int x = in.left, y = in.top;
        int w = Math.max(0, getWidth() - in.left - in.right);
        int h = Math.max(0, getHeight() - in.top - in.bottom);
        int gap = 14;
        int left = 268, right = 262, minSide = 230, centerMin = 430;
        int need = centerMin - (w - gap * 2 - left - right);
        if (need > 0) {
            int give = Math.min(need, left - minSide); left -= give; need -= give;
            give = Math.min(need, right - minSide); right -= give; need -= give;
            if (need > 0) {
                give = Math.min(need, left - 140); left -= give; need -= give;
                give = Math.min(need, right - 140); right -= give;
            }
        }
        int cw = Math.max(120, w - left - right - gap * 2);
        browserSidebar.setBounds(x, y, left, h);
        centerColumn.setBounds(x + left + gap, y, cw, h);
        saveFolder.setBounds(x + left + gap + cw + gap, y, right, h);
    }

    private void buildCookiesContent() {
        cookiesContent.setLayout(new BoxLayout(cookiesContent, BoxLayout.Y_AXIS));
        cookiesContent.setOpaque(false);
        cookiesContent.setAlignmentX(Component.LEFT_ALIGNMENT);
        cookiesContent.setBorder(new EmptyBorder(2, 0, 6, 0));

        // Плашки про шифрование App-Bound — в самом верху, как на скрине
        banner1 = buildNotice(banner1Text, "lock", "Что это?", "help", () -> Theme.info(this, "Защита App-Bound",
                "Chrome и Edge 127+ шифруют cookies ключом App-Bound (v20), привязанным к системной службе браузера.<br><br>"
                        + "PC Care не обходит эту защиту: такие cookies показываются без значения — домен, имя, путь, срок, флаги и статус."));
        banner1.setAlignmentX(Component.LEFT_ALIGNMENT);
        banner1.setVisible(false);
        cookiesContent.add(banner1);
        cookiesContent.add(Box.createVerticalStrut(8));

        banner2 = buildNotice(banner2Text, "bulb", "Обновить", "refresh", this::refresh);
        banner2.setAlignmentX(Component.LEFT_ALIGNMENT);
        banner2.setVisible(false);
        cookiesContent.add(banner2);
        cookiesContent.add(Box.createVerticalStrut(8));

        // Таблица и панель деталей — сразу под уведомлениями, как на скрине
        cookiesContent.add(buildCookiesTable());
        cookiesContent.add(Box.createVerticalStrut(10));
        cookiesContent.add(buildDetailsCard());
        cookiesContent.add(Box.createVerticalStrut(10));

        // Статус и полоса чтения
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        statusRow.setOpaque(false);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.add(status);
        statusRow.add(selectedLabel);
        cookiesContent.add(statusRow);
        scanBar.setStringPainted(true);
        scanBar.setString("");
        scanBar.setForeground(Theme.ACCENT);
        scanBar.setBackground(Theme.INPUT);
        scanBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(2, 4, 2, 4)));
        scanBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        scanBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        scanBar.setVisible(false);
        cookiesContent.add(Box.createVerticalStrut(6));
        cookiesContent.add(scanBar);
        cookiesContent.add(Box.createVerticalStrut(10));

        // Чипсы-фильтры
        String[] labels = {"Все куки", "Медиа", "Видео", "Аудио", "Фото", "Подозрительные", "Без защищённых", "Защищённые", "Не расшифрованы"};
        String[] icons = {"cookie", "media", "media", "music", "image", "shield", "eye", "lock", "help"};
        Color[] accents = {Theme.COOKIE, Theme.MEDIA, Theme.NEON_CYAN, Theme.SUCCESS, Theme.MEDIA, Theme.WARN, Theme.SUCCESS, Theme.ACCENT, Theme.DANGER};
        JPanel chipsRow = new JPanel(new WrapLayout(FlowLayout.LEFT, 6, 6));
        chipsRow.setOpaque(false);
        chipsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Chip chip = new Chip(labels[i], icons[i], accents[i], () -> selectFilter(idx));
            chip.setSelected(i == 0);
            filterChips.put(idx, chip);
            chipsRow.add(chip);
        }
        cookiesContent.add(chipsRow);
        cookiesContent.add(Box.createVerticalStrut(8));

        // Кнопки действий
        maskBtn.addActionListener(e -> {
            maskValues = !maskValues;
            maskBtn.setText(maskValues ? "Показать значения" : "Скрыть значения");
            renderList();
            updateDetails();
        });
        showAllBtn.addActionListener(e -> {
            searchQuery = "";
            filterBrowser = null;
            filterProfile = null;
            browserSidebar.clearSelection();
            selectFilter(0);
            renderList();
        });
        avBtn.addActionListener(e -> runAntivirus());
        removeBtn.addActionListener(e -> removeSelected());
        removeAllBtn.addActionListener(e -> removeAllCookies());
        removeBtn.setEnabled(false);
        removeAllBtn.setEnabled(false);
        exportBtn.setToolTipText("Экспорт показанных cookies в CSV, JSON или Netscape cookies.txt");
        exportBtn.addActionListener(e -> showExportMenu());
        refreshBtn.setToolTipText("Перечитать cookies и историю браузеров");
        refreshBtn.addActionListener(e -> refresh());
        JPanel actionRow = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 6));
        actionRow.setOpaque(false);
        actionRow.add(refreshBtn);
        actionRow.add(exportBtn);
        actionRow.add(maskBtn);
        actionRow.add(showAllBtn);
        actionRow.add(avBtn);
        actionRow.add(removeBtn);
        actionRow.add(removeAllBtn);
        actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        cookiesContent.add(actionRow);
        cookiesContent.add(Box.createVerticalStrut(8));

        removeBtn.setToolTipText("Ctrl+клик по строкам отмечает cookies для удаления; перед удалением создаётся резервная копия баз");

        JComponent outCard = Theme.outputCard(out, 130);
        outCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        cookiesContent.add(outCard);
    }

    // ── Плашки-уведомления и таблица куков ──────────────────────────────

    @SuppressWarnings("serial")
    private static JComponent noticeIcon(String icon) {
        return new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, Theme.alpha(Theme.WARN, 34));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, Theme.alpha(Theme.WARN, 110), 1f);
                Icons.paint(g2, icon, (w - 15) / 2.0, (h - 15) / 2.0, 15, Theme.WARN);
                g2.dispose();
            }
            @Override public Dimension getPreferredSize() { return new Dimension(28, 28); }
        };
    }

    private static JComponent noticeButton(String text, String icon, Runnable action) {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setFont(Theme.font(Font.BOLD, 12f));
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override public Dimension getPreferredSize() {
                FontMetrics fm = getFontMetrics(getFont());
                return new Dimension(14 + 14 + 6 + fm.stringWidth(text) + 14, 30);
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, h / 2.0, hover ? Theme.alpha(Theme.WARN, 40) : Theme.alpha(Theme.WARN, 18));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, (h - 1) / 2.0, Theme.alpha(Theme.WARN, hover ? 210 : 140), 1f);
                Icons.paint(g2, icon, 14, (h - 13) / 2.0, 13, Theme.WARN);
                g2.setFont(getFont());
                g2.setColor(Theme.WARN);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, 14 + 14 + 6, (h + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    private JComponent buildNotice(JLabel textLabel, String icon, String btnText, String btnIcon, Runnable action) {
        Theme.RoundedPanel p = new Theme.RoundedPanel(12, new Color(0x221D11), new Color(0x6E5A22));
        p.setLayout(new BorderLayout(10, 6));
        p.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel left = new JPanel(new BorderLayout(10, 0));
        left.setOpaque(false);
        JPanel iconWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        iconWrap.setOpaque(false);
        iconWrap.add(noticeIcon(icon));
        left.add(iconWrap, BorderLayout.WEST);
        textLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
        textLabel.setForeground(new Color(0xE6C36B));
        left.add(textLabel, BorderLayout.CENTER);
        p.add(left, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        right.setOpaque(false);
        right.add(noticeButton(btnText, btnIcon, action));
        p.add(right, BorderLayout.EAST);
        return p;
    }

    private static void addCol(Container row, GridBagLayout grid, GridBagConstraints gc, int x, Component c, double weight, int minWidth) {
        gc.gridx = x;
        gc.weightx = weight;
        gc.gridwidth = 1;
        if (minWidth > 0) {
            // Минимальный размер задаём явно: у «голых» JComponent (плашки) своего минимума нет,
            // и GridBagLayout при нехватке ширины схлопывает колонку до нуля.
            Dimension pref = new Dimension(minWidth, c.getPreferredSize().height > 0 ? c.getPreferredSize().height : 18);
            c.setPreferredSize(pref);
            c.setMinimumSize(new Dimension(0, pref.height));
        }
        grid.setConstraints(c, gc);
        row.add(c);
    }

    private static JLabel headerLabel(String t) {
        JLabel l = new JLabel(t);
        l.setFont(Theme.font(Font.BOLD, 9.5f));
        l.setForeground(Theme.MUTED);
        return l;
    }

    private JComponent buildTableHeader() {
        GridBagLayout grid = new GridBagLayout();
        JPanel row = new JPanel(grid);
        row.setBackground(new Color(0x1A1F2D));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER_SOFT),
                new EmptyBorder(9, 14, 9, 10)));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 0, 4);
        gc.anchor = GridBagConstraints.WEST;
        addCol(row, grid, gc, 0, headerLabel("ДОМЕН ▲"), 0.9, 92);
        addCol(row, grid, gc, 1, headerLabel("ИМЯ"), 0.26, 62);
        addCol(row, grid, gc, 2, headerLabel("ЗНАЧЕНИЕ"), 0.5, 112);
        addCol(row, grid, gc, 3, headerLabel("ПУТЬ"), 0.04, 32);
        addCol(row, grid, gc, 4, headerLabel("ИСТЕКАЕТ"), 0.16, 72);
        addCol(row, grid, gc, 5, headerLabel("ФЛАГИ"), 0.42, 118);
        addCol(row, grid, gc, 6, headerLabel("СТАТУС"), 0.16, 72);
        return row;
    }

    private JComponent buildCookiesTable() {
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, new Color(0x141824), Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout());
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(buildTableHeader(), BorderLayout.NORTH);

        cookieList.setLayout(new BoxLayout(cookieList, BoxLayout.Y_AXIS));
        cookieList.setOpaque(false);
        cookieList.setBorder(new EmptyBorder(4, 0, 4, 0));
        JScrollPane sp = new JScrollPane(cookieList);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        sp.getVerticalScrollBar().setUnitIncrement(22);
        sp.setPreferredSize(new Dimension(600, 420));
        card.add(sp, BorderLayout.CENTER);

        JPanel foot = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 6));
        foot.setOpaque(false);
        moreBtn.addActionListener(e -> { cookieLimit += COOKIE_PAGE; renderList(); });
        moreBtn.setVisible(false);
        foot.add(moreBtn);
        card.add(foot, BorderLayout.SOUTH);
        return card;
    }

    private static JComponent flagPill(String text, Color color) {
        JComponent p = new JComponent() {
            {
                setFont(Theme.font(Font.BOLD, 8.5f));
                FontMetrics fm = getFontMetrics(getFont());
                Dimension d = new Dimension(fm.stringWidth(text) + 10, 18);
                setPreferredSize(d);
                setMinimumSize(d);
                setMaximumSize(d);
                setOpaque(false);
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, h / 2.0, Theme.alpha(color, 30));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, (h - 1) / 2.0, Theme.alpha(color, 90), 1f);
                g2.setFont(getFont());
                g2.setColor(color);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, (w - fm.stringWidth(text)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        };
        return p;
    }

    private static String shortProtection(BrowserCookies.Cookie c) {
        String p = c.protection == null ? "" : c.protection;
        if (p.contains("App-Bound") || p.startsWith("v20")) return "App-Bound";
        if (p.isBlank()) return c.encrypted ? "защищено" : "открыто";
        int br = p.indexOf(" (");
        return br > 0 ? p.substring(0, br) : p;
    }

    private static String expiryDate(long epochMs) {
        try {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault()).format(EXPIRY_FMT);
        } catch (Exception e) {
            return "";
        }
    }

    /** Срок действия cookie по-русски: «через 12 мес.», «через 6 дн.», «истёк срок». */
    private static String expiresText(long expiresUtc) {
        if (expiresUtc <= 0) return "сеансовая";
        long diff = expiresUtc - System.currentTimeMillis();
        if (diff <= 0) return "истёк срок";
        long mins = diff / 60000L;
        if (mins < 60) return "через " + Math.max(1, mins) + " мин";
        long hours = diff / 3600000L;
        if (hours < 24) return "через " + hours + " ч.";
        long days = diff / 86400000L;
        if (days < 31) return "через " + days + " дн.";
        long months = Math.max(1, (long) (days * 12.0 / 365.0));
        if (months >= 24) return "через " + (days / 365) + " г.";
        return "через " + months + " мес.";
    }

    private boolean inSource(String browser, String profile) {
        if (filterBrowser == null) return true;
        if (!filterBrowser.equals(browser)) return false;
        return filterProfile == null || filterProfile.equals(profile);
    }

    private void updateRowSelection() {
        for (Map.Entry<BrowserCookies.Cookie, CookieRow> en : rowMap.entrySet()) {
            en.getValue().setSelected(en.getKey() == detailCookie || selected.contains(en.getKey()));
        }
    }

    /** Строка таблицы куков: цветная точка, домен, имя, значение, путь, срок, флаги, статус. */
    private final class CookieRow extends JPanel {
        private final BrowserCookies.Cookie cookie;
        private boolean selected, hover;

        CookieRow(BrowserCookies.Cookie c) {
            super(new GridBagLayout());
            this.cookie = c;
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(new EmptyBorder(6, 14, 6, 10));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            setPreferredSize(new Dimension(400, 38));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            GridBagLayout grid = (GridBagLayout) getLayout();
            GridBagConstraints gc = new GridBagConstraints();
            gc.fill = GridBagConstraints.HORIZONTAL;
            gc.insets = new Insets(0, 0, 0, 4);
            gc.anchor = GridBagConstraints.WEST;

            // Домен: жёлтая точка + домен
            JPanel domainCell = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
            domainCell.setOpaque(false);
            JComponent dot = new JComponent() {
                { setPreferredSize(new Dimension(8, 8)); setOpaque(false); }
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = Theme.prep(g);
                    Theme.fillRound(g2, 0, 0, 8, 8, 4, c.suspicious.isEmpty() ? Theme.COOKIE : Theme.DANGER);
                    g2.dispose();
                }
            };
            domainCell.add(dot);
            JLabel host = new JLabel(shorten(c.host == null || c.host.isBlank() ? "(без домена)" : c.host, 18));
            host.setFont(Theme.font(Font.BOLD, 12.5f));
            host.setForeground(Theme.TEXT);
            domainCell.add(host);
            addCol(this, grid, gc, 0, domainCell, 0.9, 92);

            // Имя
            JLabel nameLbl = new JLabel(shorten(c.name == null || c.name.isBlank() ? "—" : c.name, 18));
            nameLbl.setFont(Theme.font(Font.PLAIN, 11.5f));
            nameLbl.setForeground(Theme.TEXT_2);
            addCol(this, grid, gc, 1, nameLbl, 0.26, 62);

            // Значение
            JComponent valCell;
            if (c.encrypted && !c.decrypted) {
                JLabel lock = new JLabel("скрыто (" + shortProtection(c) + ")",
                        new SaveFolderPanel.IconView("lock", 11, new Color(0xE8C06A)), SwingConstants.LEFT);
                lock.setFont(Theme.font(Font.PLAIN, 11f));
                lock.setForeground(new Color(0xE8C06A));
                lock.setIconTextGap(5);
                valCell = lock;
            } else {
                String v = c.value == null ? "" : c.value;
                boolean empty = v.isEmpty();
                if (empty) v = "(пусто)";
                else if (maskValues) v = "••••••••";
                JLabel vl = new JLabel(shorten(v, 24));
                vl.setFont(new Font("Consolas", Font.PLAIN, 11));
                vl.setForeground(empty ? Theme.MUTED : Theme.TEXT_2);
                vl.setToolTipText(empty || maskValues ? null : shorten(c.value, 300));
                valCell = vl;
            }
            addCol(this, grid, gc, 2, valCell, 0.5, 112);

            // Путь
            JLabel pathLbl = new JLabel(shorten(c.path == null || c.path.isBlank() ? "/" : c.path, 9));
            pathLbl.setFont(Theme.font(Font.PLAIN, 11f));
            pathLbl.setForeground(Theme.MUTED);
            addCol(this, grid, gc, 3, pathLbl, 0.04, 32);

            // Истекает
            JLabel expLbl = new JLabel(expiresText(c.expiresUtc));
            expLbl.setFont(Theme.font(Font.PLAIN, 11f));
            expLbl.setForeground(Theme.MUTED);
            addCol(this, grid, gc, 4, expLbl, 0.16, 72);

            // Флаги: не больше двух плашек в строке + «+N»
            JPanel flags = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
            flags.setOpaque(false);
            String[] flagNames = new String[3];
            Color[] flagColors = new Color[3];
            int flagCount = 0;
            if (c.secure) { flagNames[flagCount] = "Secure"; flagColors[flagCount++] = Theme.SUCCESS; }
            if (c.httpOnly) { flagNames[flagCount] = "HttpOnly"; flagColors[flagCount++] = new Color(0x4F8DFF); }
            if (c.sameSite != null && !c.sameSite.isBlank()) {
                flagNames[flagCount] = "SameSite=" + c.sameSite; flagColors[flagCount++] = Theme.MUTED;
            }
            int showFlags = Math.min(2, flagCount);
            for (int fi = 0; fi < showFlags; fi++) flags.add(flagPill(flagNames[fi], flagColors[fi]));
            if (flagCount > 2) flags.add(flagPill("+" + (flagCount - 2), Theme.FAINT));
            addCol(this, grid, gc, 5, flags, 0.42, 118);

            // Статус
            String statusStr;
            Color statusColor;
            if (c.encrypted && !c.decrypted) {
                statusStr = shortProtection(c);
                statusColor = Theme.WARN;
            } else if (!c.suspicious.isEmpty()) {
                statusStr = "подозрительная";
                statusColor = Theme.DANGER;
            } else {
                statusStr = c.encrypted ? "расшифровано" : "открыто";
                statusColor = Theme.SUCCESS;
            }
            JLabel statusLbl = new JLabel("● " + shorten(statusStr, 12));
            statusLbl.setFont(Theme.font(Font.PLAIN, 11f));
            statusLbl.setForeground(statusColor);
            addCol(this, grid, gc, 6, statusLbl, 0.16, 72);

            setToolTipText("<html><b>" + esc(c.host) + "</b> · " + esc(c.name) + "<br>"
                    + "Путь: " + esc(c.path) + " · " + esc(expiresText(c.expiresUtc)) + "<br>"
                    + (c.encrypted && !c.decrypted ? "Значение защищено: " + esc(c.protection)
                    : "Значение: " + esc(shorten(c.value, 90))) + "<br>"
                    + "Клик — выбрать. Ctrl+клик — отметить для удаления. Правая кнопка — меню.</html>");

            java.awt.event.MouseAdapter ma = new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    if (e.isControlDown()) {
                        if (CookiesPanel.this.selected.contains(c)) CookiesPanel.this.selected.remove(c);
                        else CookiesPanel.this.selected.add(c);
                        updateButtons();
                    }
                    detailCookie = c;
                    updateRowSelection();
                    updateDetails();
                    if (e.getClickCount() >= 2 && c.value != null && !c.value.isEmpty()) {
                        Theme.copyText(c.value);
                        status.setText("Скопировано значение cookie");
                    }
                }
            };
            addMouseListenerDeep(this, ma);
            Theme.onRightClick(this, me -> showMenu(c, me));
        }

        void setSelected(boolean b) {
            if (selected != b) { selected = b; repaint(); }
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            if (selected) {
                Theme.fillRound(g2, 4, 2, w - 8, h - 4, 8, Theme.alpha(Theme.CYAN, 44));
                Theme.fillRound(g2, 4, 4, 3, h - 8, 2, Theme.CYAN);
            } else if (hover) {
                Theme.fillRound(g2, 4, 2, w - 8, h - 4, 8, Theme.alpha(Theme.SURFACE_2, 120));
            }
            g2.setColor(Theme.alpha(Theme.BORDER_SOFT, 170));
            g2.fillRect(12, h - 1, w - 24, 1);
            g2.dispose();
        }
    }

    private static void addMouseListenerDeep(Component c, java.awt.event.MouseAdapter ma) {
        c.addMouseListener(ma);
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) addMouseListenerDeep(ch, ma);
    }

    private void applySourceFilter() {
        renderList();
        if (fullHistoryPanel != null) fullHistoryPanel.setSourceFilter(filterBrowser, filterProfile);
        if (mediaPanel != null) mediaPanel.setSourceFilter(filterBrowser, filterProfile);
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
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, hover ? Theme.SURFACE_3 : new Color(0x141824));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, hover ? Theme.BORDER : Theme.BORDER_SOFT, 1f);
                Icons.paint(g2, icon, (w - 16) / 2.0, (h - 16) / 2.0, 16, hover ? Theme.TEXT : Theme.TEXT_2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    private static JScrollPane scrollWrap(JComponent content) {
        JScrollPane sp = new JScrollPane(new VScroll(content));
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        sp.getVerticalScrollBar().setUnitIncrement(18);
        return sp;
    }

    private static final class VScroll extends JPanel implements Scrollable {
        VScroll(JComponent content) {
            super(new BorderLayout());
            setOpaque(false);
            add(content, BorderLayout.NORTH);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 140; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private void selectFilter(int idx) {
        filterIndex = Math.max(0, Math.min(filterChips.size() - 1, idx));
        for (Map.Entry<Integer, Chip> e : filterChips.entrySet()) e.getValue().setSelected(e.getKey() == filterIndex);
        renderList();
    }

    private JPanel buildDetailsCard() {
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, new Color(0x141824), Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(12, 0));
        card.setBorder(new EmptyBorder(12, 14, 12, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        detailName.setFont(Theme.font(Font.BOLD, 14f));
        detailName.setForeground(Theme.TEXT);
        detailName.setAlignmentX(Component.LEFT_ALIGNMENT);
        detailMeta.setFont(Theme.font(Font.PLAIN, 11.5f));
        detailMeta.setForeground(Theme.MUTED);
        detailMeta.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(detailName);
        titles.add(Box.createVerticalStrut(3));
        titles.add(detailMeta);
        card.add(titles, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        btns.setOpaque(false);
        copyValBtn.addActionListener(e -> {
            if (detailCookie != null && detailCookie.value != null && !detailCookie.value.isEmpty()) {
                Theme.copyText(detailCookie.value);
                status.setText("Скопировано значение cookie");
            }
        });
        copyPairBtn.addActionListener(e -> {
            if (detailCookie != null) {
                Theme.copyText(detailCookie.name + "=" + (detailCookie.value == null ? "" : detailCookie.value));
                status.setText("Скопировано: name=value");
            }
        });
        saveBtn.addActionListener(e -> saveDetailCookie());
        copyValBtn.setToolTipText("Копировать полное значение выбранной cookie");
        copyPairBtn.setToolTipText("Копировать строку name=value");
        saveBtn.setToolTipText("Сохранить cookie в активную папку сохранения");
        // порядок как на скрине: Сохранить · name=value · Копировать значение
        btns.add(saveBtn);
        btns.add(copyPairBtn);
        btns.add(copyValBtn);
        card.add(btns, BorderLayout.EAST);
        return card;
    }

    private void updateDetails() {
        BrowserCookies.Cookie c = detailCookie;
        boolean has = c != null;
        boolean locked = has && c.encrypted && !c.decrypted;
        boolean hasValue = has && c.value != null && !c.value.isEmpty();
        copyValBtn.setEnabled(hasValue && !locked);
        copyPairBtn.setEnabled(hasValue && !locked);
        saveBtn.setEnabled(has);
        if (!has) {
            detailName.setText("Выберите cookie в таблице");
            detailMeta.setText("Клик по строке — подробности и действия");
            return;
        }
        detailName.setText(c.name == null || c.name.isBlank() ? "(без имени)" : c.name);
        String host = c.host == null || c.host.isEmpty() ? "(без домена)" : c.host;
        String path = c.path == null || c.path.isBlank() ? "/" : c.path;
        StringBuilder meta = new StringBuilder("<html>");
        meta.append(esc(host)).append(esc(path.equals("/") ? "/" : path + "/"));
        if (c.expiresUtc > 0) {
            meta.append(" · до ").append(esc(expiryDate(c.expiresUtc))).append(" (").append(esc(expiresText(c.expiresUtc))).append(")");
        } else {
            meta.append(" · сеансовая");
        }
        meta.append(" · ").append(esc(c.browser)).append(" · ").append(esc(c.profile.isBlank() ? "профиль по умолчанию" : c.profile));
        meta.append("</html>");
        detailMeta.setText(meta.toString());
        detailValue.setText("");
    }

    private static String uniqueFile(Path dir, String base, String ext) {
        try { Files.createDirectories(dir); } catch (Exception ignored) {}
        String safe = (base == null ? "cookie" : base).replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        if (safe.length() > 80) safe = safe.substring(0, 80);
        Path p = dir.resolve(safe + "." + ext);
        int n = 2;
        while (Files.exists(p)) p = dir.resolve(safe + "-" + (n++) + "." + ext);
        return p.toString();
    }

    private void saveDetailCookie() {
        BrowserCookies.Cookie c = detailCookie;
        if (c == null) return;
        try {
            Path dir = ExportFolders.active();
            Path file = Path.of(uniqueFile(dir, safePart(c.host + "-" + c.name), "txt"));
            StringBuilder sb = new StringBuilder();
            sb.append("Домен: ").append(c.host).append("\n")
                    .append("Имя: ").append(c.name).append("\n")
                    .append("Значение: ").append(c.value == null ? "" : c.value).append("\n")
                    .append("Путь: ").append(c.path).append("\n")
                    .append("Браузер: ").append(c.browser).append(" / ").append(c.profile).append("\n")
                    .append("Защита: ").append(c.encrypted ? (c.decrypted ? "расшифровано" : "защищено") : "открыто").append(" (").append(c.protection).append(")\n")
                    .append("Secure: ").append(c.secure).append(", HttpOnly: ").append(c.httpOnly).append(", SameSite: ").append(c.sameSite).append("\n")
                    .append("Последний доступ: ").append(c.lastAccessText == null ? "" : c.lastAccessText).append("\n");
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
            status.setText("Сохранено: " + file);
            out.append("Cookie сохранена: " + file + "\n");
        } catch (Exception e) {
            out.append("Не удалось сохранить cookie: " + e.getMessage() + "\n");
        }
    }

    private static String safePart(String s) {
        String t = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        return t.isEmpty() ? "cookie" : t;
    }

    private List<BrowserCookies.Cookie> visibleCookies() {
        String q = searchQuery;
        List<BrowserCookies.Cookie> res = new ArrayList<>();
        for (BrowserCookies.Cookie c : cookies) {
            if (!matches(c, q, filterIndex)) continue;
            if (filterBrowser != null && (!filterBrowser.equals(c.browser)
                    || (filterProfile != null && !filterProfile.equals(c.profile)))) continue;
            res.add(c);
        }
        return res;
    }

    private void showExportMenu() {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("CSV (таблица)…", () -> exportCookies("csv")));
        pm.add(Theme.item("JSON…", () -> exportCookies("json")));
        pm.add(Theme.item("Netscape cookies.txt…", () -> exportCookies("txt")));
        pm.show(this, 10, exportBtn.getHeight());
    }

    private void exportCookies(String type) {
        if (busy) return;
        List<BrowserCookies.Cookie> list = visibleCookies();
        if (list.isEmpty()) {
            status.setText("Нечего экспортировать");
            return;
        }
        try {
            Path dir = ExportFolders.active();
            Path file = Path.of(uniqueFile(dir, "cookies-" + type, type.equals("txt") ? "txt" : type));
            StringBuilder sb = new StringBuilder();
            if ("csv".equals(type)) {
                sb.append('\uFEFF').append("Браузер,Профиль,Домен,Имя,Путь,Значение,Защита,Расшифровано,Secure,HttpOnly,SameSite,Последний доступ\n");
                for (BrowserCookies.Cookie c : list) {
                    sb.append(csv(c.browser)).append(',').append(csv(c.profile)).append(',').append(csv(c.host)).append(',')
                            .append(csv(c.name)).append(',').append(csv(c.path)).append(',').append(csv(c.value)).append(',')
                            .append(csv(c.protection)).append(',').append(c.decrypted).append(',').append(c.secure).append(',')
                            .append(c.httpOnly).append(',').append(csv(c.sameSite)).append(',').append(csv(c.lastAccessText)).append('\n');
                }
            } else if ("json".equals(type)) {
                sb.append("[\n");
                for (int i = 0; i < list.size(); i++) {
                    BrowserCookies.Cookie c = list.get(i);
                    sb.append("  {\"browser\":\"").append(json(c.browser)).append("\",\"profile\":\"").append(json(c.profile))
                            .append("\",\"domain\":\"").append(json(c.host)).append("\",\"name\":\"").append(json(c.name))
                            .append("\",\"path\":\"").append(json(c.path)).append("\",\"value\":\"").append(json(c.value))
                            .append("\",\"protection\":\"").append(json(c.protection)).append("\",\"encrypted\":").append(c.encrypted)
                            .append(",\"decrypted\":").append(c.decrypted).append(",\"secure\":").append(c.secure)
                            .append(",\"httpOnly\":").append(c.httpOnly).append(",\"sameSite\":\"").append(json(c.sameSite)).append("\"}");
                    sb.append(i + 1 < list.size() ? ",\n" : "\n");
                }
                sb.append("]\n");
            } else {
                sb.append("# Netscape HTTP Cookie File\n# Экспорт PC Care\n");
                for (BrowserCookies.Cookie c : list) {
                    if (c.encrypted && !c.decrypted) continue;
                    sb.append(c.host).append('\t').append(c.host.startsWith(".") ? "TRUE" : "FALSE").append('\t')
                            .append(c.path == null || c.path.isEmpty() ? "/" : c.path).append('\t')
                            .append(c.secure ? "TRUE" : "FALSE").append('\t')
                            .append(c.expiresUtc > 0 ? c.expiresUtc / 1000L : 0).append('\t')
                            .append(c.name).append('\t').append(c.value == null ? "" : c.value).append('\n');
                }
            }
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
            status.setText("Экспортировано: " + list.size() + " → " + file);
            out.append("Экспорт cookies (" + list.size() + "): " + file + "\n");
            out.setCaretPosition(out.getDocument().getLength());
        } catch (Exception e) {
            out.append("Ошибка экспорта: " + e.getMessage() + "\n");
        }
    }

    private static String csv(String s) {
        String v = s == null ? "" : s;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private static String json(String s) {
        String v = s == null ? "" : s;
        return v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
    }

    private void showInnerTab(String key) {
        currentTab = key;
        innerTabs.setActive(key);
        contentHost.removeAll();
        if ("cookies".equals(key)) {
            contentHost.add(scrollWrap(cookiesContent), BorderLayout.CENTER);
        } else if ("history".equals(key)) {
            if (fullHistoryPanel == null) fullHistoryPanel = new BrowserHistoryPanel();
            fullHistoryPanel.setSourceFilter(filterBrowser, filterProfile);
            fullHistoryPanel.setSearchQuery(searchQuery);
            contentHost.add(fullHistoryPanel, BorderLayout.CENTER);
        } else if ("media".equals(key)) {
            if (mediaPanel == null) mediaPanel = new MediaGalleryDialog(history, cookies, 0, true);
            mediaPanel.setSourceFilter(filterBrowser, filterProfile);
            mediaPanel.setSearchQuery(searchQuery);
            contentHost.add(mediaPanel, BorderLayout.CENTER);
        } else if ("archive".equals(key)) {
            if (archivePanel == null) archivePanel = new ArchiveTabPanel();
            contentHost.add(archivePanel, BorderLayout.CENTER);
        }
        contentHost.revalidate();
        contentHost.repaint();
        revalidate();
        repaint();
    }

    private JPanel buildDownloadsPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel h = Theme.h2("История загрузок");
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(h);
        JLabel sub = Theme.plain("Все загрузки браузеров (ZIP, EXE, PDF, документы, медиа) и журнал сохранений PC Care. Клик по строке загрузки — открыть файл с диска или исходную ссылку.", 12.5f, Theme.MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(sub);
        p.add(Box.createVerticalStrut(10));

        List<BrowserCookies.HistoryItem> downloads = new ArrayList<>();
        for (BrowserCookies.HistoryItem hi : history) if (hi.fromDownload) downloads.add(hi);
        if (!downloads.isEmpty()) {
            JLabel bh = Theme.plain("Загрузки из браузеров: " + downloads.size(), 13f, Theme.TEXT);
            bh.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(bh);
            p.add(Box.createVerticalStrut(6));
            Theme.RoundedPanel bcard = Theme.listCard();
            bcard.setAlignmentX(Component.LEFT_ALIGNMENT);
            int bn = 0;
            for (BrowserCookies.HistoryItem d : downloads) {
                if (bn++ >= 400) break;
                boolean exists = false;
                long fs = d.fileSize;
                try {
                    if (d.localPath != null && !d.localPath.isBlank()) {
                        java.nio.file.Path fp = java.nio.file.Path.of(d.localPath);
                        exists = java.nio.file.Files.isRegularFile(fp);
                        if (exists && fs <= 0) fs = java.nio.file.Files.size(fp);
                    }
                } catch (Exception ignored) {}
                Theme.RowPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(8, 8, 8, 8));
                StringBuilder sb = new StringBuilder();
                sb.append("<b>").append(esc(shorten(d.fileName, 75))).append("</b>")
                        .append(" <span style='color:").append(exists ? "#34D399" : "#FBBF24").append("'>")
                        .append(exists ? "· на диске" : "· файл удалён").append("</span>")
                        .append("<br><span style='color:#7C86A2'>").append(esc(d.browser)).append(" / ").append(esc(d.profile))
                        .append(" · ").append(esc(d.lastVisitText == null ? "" : d.lastVisitText));
                if (fs > 0) sb.append(" · ").append(Utils.bytes(fs));
                if (!d.mimeType.isEmpty()) sb.append(" · ").append(esc(d.mimeType));
                sb.append("</span><br><span style='color:#607A9E;font-family:Consolas;font-size:11px'>")
                        .append(esc(shorten(exists ? d.localPath : (d.url == null ? "" : d.url), 130))).append("</span>");
                JLabel lbl = Theme.htmlLabel(sb.toString(), 760, 12.5f, Theme.MUTED);
                row.add(lbl, BorderLayout.CENTER);
                final boolean ex = exists;
                final BrowserCookies.HistoryItem item = d;
                attachRowClick(row, () -> openDownloadItem(item, ex));
                Theme.addRow(bcard, row);
            }
            p.add(bcard);
            p.add(Box.createVerticalStrut(12));
        }

        JLabel logH = Theme.plain("Журнал PC Care (медиа: скачано / ошибки / проигрывание)", 13f, Theme.TEXT);
        logH.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(logH);
        p.add(Box.createVerticalStrut(6));
        List<MediaDownloadLog.Entry> entries = MediaDownloadLog.readAll();
        if (entries.isEmpty()) {
            JLabel empty = Theme.plain("Записей PC Care пока нет. Скачайте файлы во вкладках «Фото», «Аудио» или «Видео».", 13f, Theme.MUTED);
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            empty.setBorder(new EmptyBorder(6, 0, 10, 0));
            p.add(empty);
        } else {
            Theme.RoundedPanel card = Theme.listCard();
            card.setAlignmentX(Component.LEFT_ALIGNMENT);
            int n = 0;
            for (MediaDownloadLog.Entry e : entries) {
                if (n++ >= 200) break;
                Theme.RowPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(8, 0, 8, 0));
                String color = "Ошибка".equals(e.status) ? "#F87171" : "Скачано".equals(e.status) ? "#34D399"
                        : "Пропуск".equals(e.status) ? "#FBBF24" : "#38BDF8";
                StringBuilder sb = new StringBuilder();
                sb.append("<b style='color:").append(color).append("'>").append(esc(e.status)).append("</b> · ")
                        .append(esc(shorten(e.fileName, 70)))
                        .append(" <span style='color:#7C86A2'>· ").append(esc(e.format)).append("</span>");
                try { long sz = Long.parseLong(e.size); if (sz > 0) sb.append(" · ").append(Utils.bytes(sz)); } catch (Exception ignored) {}
                sb.append("<br><span style='color:#7C86A2'>").append(esc(e.time)).append(" · ")
                        .append(esc(e.domain)).append(" · ").append(esc(e.browser)).append(" / ").append(esc(e.profile))
                        .append(" · ").append(esc(e.source)).append("</span>");
                if (e.message != null && !e.message.isEmpty()) {
                    sb.append("<br><span style='color:#F87171'>Примечание/ошибка: ").append(esc(e.message)).append("</span>");
                }
                row.add(Theme.htmlLabel(sb.toString(), 760, 12.5f, Theme.MUTED), BorderLayout.CENTER);
                Theme.addRow(card, row);
            }
            p.add(card);
        }
        p.add(Box.createVerticalStrut(12));
        return p;
    }

    private static void attachRowClick(Component c, Runnable r) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) r.run();
            }
        });
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) attachRowClick(ch, r);
    }

    private void openDownloadItem(BrowserCookies.HistoryItem item, boolean existsOnDisk) {
        try {
            if (existsOnDisk && item.localPath != null && !item.localPath.isBlank()) {
                java.nio.file.Path fp = java.nio.file.Path.of(item.localPath);
                if (java.nio.file.Files.isRegularFile(fp)) {
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(fp.toFile());
                    } else {
                        new ProcessBuilder("explorer.exe", "/select," + fp).start();
                    }
                    return;
                }
            }
            if (item.url != null && !item.url.isBlank() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI.create(item.url));
                return;
            }
            Theme.info(this, "Загрузка", "Файл удалён с диска, а исходная ссылка недоступна.\n" + item.localPath);
        } catch (Exception e) {
            Theme.info(this, "Загрузка", "Не удалось открыть: " + e.getMessage());
        }
    }

    private static void makeField(JTextField f, int width) {
        f.setBackground(Theme.INPUT);
        f.setForeground(Theme.TEXT);
        f.setCaretColor(Theme.TEXT);
        f.setFont(Theme.font(Font.PLAIN, 13.5f));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        f.setPreferredSize(new Dimension(width, 36));
    }

    private static void styleCombo(JComboBox<String> cb) {
        cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton("▾") {
                    @Override protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                        g2.setColor(Theme.INPUT);
                        g2.fillRect(0, 0, getWidth(), getHeight());
                        Theme.paintChevronDown(g2, getWidth() / 2.0, getHeight() / 2.0, 4.2,
                                getModel().isRollover() || getModel().isPressed() ? Theme.ACCENT : Theme.NEON_CYAN);
                        g2.dispose();
                    }
                };
                b.setUI(new javax.swing.plaf.basic.BasicButtonUI());
                b.setFont(Theme.font(Font.BOLD, 13f));
                b.setForeground(Theme.NEON_CYAN);
                b.setBackground(Theme.INPUT);
                b.setOpaque(false);
                b.setContentAreaFilled(false);
                b.setFocusPainted(false);
                b.setBorder(new EmptyBorder(0, 8, 0, 8));
                b.setPreferredSize(new Dimension(30, 24));
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
                g.setColor(Theme.INPUT);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        cb.setOpaque(true);
        cb.setBackground(Theme.INPUT);
        cb.setForeground(Theme.TEXT);
        cb.setFont(Theme.font(Font.PLAIN, 13f));
        cb.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(0, 4, 0, 0)));
        cb.setPreferredSize(new Dimension(270, 36));
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                l.setBackground(isSelected ? new Color(0x17324A) : Theme.INPUT);
                l.setForeground(Theme.TEXT);
                l.setFont(Theme.font(Font.PLAIN, 13f));
                l.setBorder(new EmptyBorder(5, 8, 5, 8));
                return l;
            }
        });
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) refresh();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        mediaBtn.setEnabled(!b && (!cookies.isEmpty() || !history.isEmpty()));
        avBtn.setEnabled(!b && !cookies.isEmpty());
        if (b) { removeBtn.setEnabled(false); removeAllBtn.setEnabled(false); }
        else updateButtons();
    }

    private void openMediaGallery() {
        if (busy) return;
        if (cookies.isEmpty() && history.isEmpty()) { refresh(); return; }
        MediaGalleryDialog.open(SwingUtilities.getWindowAncestor(this), history, cookies);
    }

    private void refresh() {
        if (busy) return;
        BrowserProcessControl.CloseResult closed = BrowserProcessControl.promptCloseIfRunning(this);
        final boolean closedAny = closed.closed > 0;
        final String closedMsg = closed.message;
        setBusy(true);
        scanBar.setVisible(true);
        scanBar.setIndeterminate(true);
        scanBar.setValue(0);
        status.setText("Поиск: чтение cookies и истории браузеров…");
        BrowserCookies.Progress progress = (text, pct) -> SwingUtilities.invokeLater(() -> {
            status.setText(text);
            if (pct >= 0) { scanBar.setIndeterminate(false); scanBar.setValue(Math.max(0, Math.min(100, pct))); }
            else scanBar.setIndeterminate(true);
        });
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            if (closedAny) notes.add(closedMsg);
            else if (closed.remaining > 0) notes.add(closedMsg);
            progress.status("Поиск: чтение cookies браузеров…", 0);
            List<BrowserCookies.Cookie> list = BrowserCookies.loadAll(notes, progress);
            progress.status("Поиск: чтение истории, загрузок и кэша браузеров…", 0);
            List<BrowserCookies.HistoryItem> hist = BrowserCookies.loadHistory(notes, progress);
            progress.status("Поиск: чтение полной истории браузеров…", 0);
            List<BrowserCookies.HistoryItem> fullHist = BrowserCookies.loadFullHistory(notes, progress);
            SwingUtilities.invokeLater(() -> {
                cookies.clear();
                cookies.addAll(list);
                history.clear();
                history.addAll(hist);
                fullHistory.clear();
                fullHistory.addAll(fullHist);
                sortCookiesByHistory();
                selected.clear();
                checks.clear();
                loaded = true;
                browserSidebar.setData(cookies, fullHistory);
                renderList();
                setBusy(false);
                scanBar.setVisible(false);
                if (mediaPanel != null) {
                    mediaPanel.dispose();
                    mediaPanel = new MediaGalleryDialog(history, cookies, 0, true);
                    mediaPanel.setSourceFilter(filterBrowser, filterProfile);
                }
                if (!"cookies".equals(currentTab)) showInnerTab(currentTab);
                int media = 0, susp = 0, dec = 0, enc = 0;
                for (BrowserCookies.Cookie c : cookies) {
                    if (!c.mediaKinds.isEmpty()) media++;
                    if (!c.suspicious.isEmpty()) susp++;
                    if (c.decrypted && c.encrypted) dec++;
                    if (c.encrypted && !c.decrypted) enc++;
                }
                StringBuilder sb = new StringBuilder();
                sb.append("Прочитано cookies: ").append(cookies.size())
                        .append(" · медиа в cookies: ").append(media)
                        .append(" · записей истории/загрузок/кэша: ").append(history.size())
                        .append(" · подозрительных: ").append(susp)
                        .append(" · расшифровано: ").append(dec)
                        .append(" · защищено без расшифровки: ").append(enc).append("\n");
                sb.append("Поиск медиа: локальные история, cookies, кэш и файлы профилей браузеров; базы читаются напрямую read-only, без копий в temp.\n");
                for (String n : notes) sb.append("• ").append(n).append("\n");
                out.setText(sb.toString());
            });
        }, () -> setBusy(false));
    }

    /** Сначала cookies, связанные с историей/медиа, затем остальные. */
    private void sortCookiesByHistory() {
        Set<String> hosts = new LinkedHashSet<>();
        for (BrowserCookies.HistoryItem h : history) {
            if (h.host != null && !h.host.isBlank()) hosts.add(h.host.toLowerCase(Locale.ROOT));
        }
        cookies.sort((a, b) -> Integer.compare(cookieRank(a, hosts), cookieRank(b, hosts)));
    }

    private static int cookieRank(BrowserCookies.Cookie c, Set<String> hosts) {
        String h = c.host == null ? "" : c.host.toLowerCase(Locale.ROOT);
        if (h.startsWith(".")) h = h.substring(1);
        if (!h.isEmpty()) {
            for (String hh : hosts) {
                if (hh.equals(h) || hh.endsWith("." + h) || h.endsWith("." + hh)) return 0;
            }
        }
        return c.mediaKinds.isEmpty() ? 2 : 1;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ");
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private boolean matches(BrowserCookies.Cookie c, String q, int filter) {
        if (filter == 1 && c.mediaKinds.isEmpty()) return false;
        if (filter == 2 && !c.mediaKinds.contains("Видео")) return false;
        if (filter == 3 && !c.mediaKinds.contains("Аудио")) return false;
        if (filter == 4 && !c.mediaKinds.contains("Фото")) return false;
        if (filter == 5 && c.suspicious.isEmpty()) return false;
        if (filter == 6 && c.encrypted && !c.decrypted) return false; // без нерасшифрованных
        if (filter == 7 && !c.encrypted) return false;                 // только зашифрованные
        if (filter == 8 && (!c.encrypted || c.decrypted)) return false; // только нерасшифрованные
        if (q.isEmpty()) return true;
        String hay = (c.browser + " " + c.profile + " " + c.host + " " + c.name + " " + c.path + " " + c.value + " "
                + String.join(" ", c.mediaKinds)).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    private boolean matchesHistory(BrowserCookies.HistoryItem h, String q, int filter) {
        if (filter < 1 || filter > 4) return false;
        if (filter == 2 && !h.mediaKinds.contains("Видео")) return false;
        if (filter == 3 && !h.mediaKinds.contains("Аудио")) return false;
        if (filter == 4 && !h.mediaKinds.contains("Фото")) return false;
        if (q.isEmpty()) return true;
        String hay = (h.browser + " " + h.profile + " " + h.host + " " + h.title + " " + String.join(" ", h.mediaKinds)).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    private void renderList() {
        cookieList.removeAll();
        rowMap.clear();
        checks.clear();
        String q = searchQuery;
        int filter = filterIndex;

        // Данные выбранного источника — для баннеров и счётчиков вкладок
        int srcCookies = 0, srcHistory = 0, srcLocked = 0, srcDec = 0;
        for (BrowserCookies.Cookie c : cookies) {
            if (!inSource(c.browser, c.profile)) continue;
            srcCookies++;
            if (c.encrypted && !c.decrypted) srcLocked++;
            else if (c.encrypted) srcDec++;
        }
        for (BrowserCookies.HistoryItem h : fullHistory) {
            if (inSource(h.browser, h.profile)) srcHistory++;
        }
        innerTabs.setBadge("cookies", cookies.isEmpty() ? "" : BrowserSidebar.num(srcCookies));
        innerTabs.setBadge("history", fullHistory.isEmpty() ? "" : BrowserSidebar.num(srcHistory));

        List<BrowserCookies.Cookie> visible = new ArrayList<>();
        for (BrowserCookies.Cookie c : cookies) {
            if (!matches(c, q, filter)) continue;
            if (!inSource(c.browser, c.profile)) continue;
            visible.add(c);
        }
        visible.sort((a, b) -> {
            int d = String.CASE_INSENSITIVE_ORDER.compare(a.host == null ? "" : a.host, b.host == null ? "" : b.host);
            return d != 0 ? d : String.CASE_INSENSITIVE_ORDER.compare(a.name == null ? "" : a.name, b.name == null ? "" : b.name);
        });
        if (detailCookie != null && !visible.contains(detailCookie)) detailCookie = null;
        if (detailCookie == null && !visible.isEmpty()) detailCookie = visible.get(0);

        int shown = 0;
        for (BrowserCookies.Cookie c : visible) {
            if (shown >= cookieLimit) break;
            CookieRow row = new CookieRow(c);
            rowMap.put(c, row);
            cookieList.add(row);
            shown++;
        }
        if (visible.isEmpty()) {
            JLabel l = Theme.plain(cookies.isEmpty() ? "Нажмите «Обновить», чтобы прочитать cookies браузеров."
                    : "По фильтру ничего не найдено.", 13f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(22, 16, 22, 16));
            cookieList.add(l);
        }
        moreBtn.setVisible(visible.size() > shown);
        if (visible.size() > shown) moreBtn.setText("Показать ещё (" + Math.min(COOKIE_PAGE, visible.size() - shown) + ")");
        updateRowSelection();
        cookieList.revalidate();
        cookieList.repaint();

        // Баннеры про шифрование App-Bound
        boolean showLock = srcLocked > 0;
        banner1.setVisible(showLock);
        banner2.setVisible(showLock);
        if (showLock) {
            String n = BrowserSidebar.num(srcLocked);
            banner1Text.setText("<html><div style='width:430px'>Куки этого профиля (" + n + ") зашифрованы ключом App-Bound (Chrome и Edge 127+). "
                    + "Значения недоступны для чтения — показаны домен, имя, срок и флаги.</div></html>");
            banner2Text.setText("<html><div style='width:430px'>" + n + " куков зашифрованы ключом App-Bound (v20): "
                    + "значения недоступны без системного сервиса (Edge/Chrome 127+).</div></html>");
        }

        headerStat.setText(cookies.isEmpty()
                ? "Cookies выбранного браузера — нажмите «Обновить»"
                : "Записей: " + BrowserSidebar.num(srcCookies) + " · расшифровано: " + BrowserSidebar.num(srcDec)
                + " · защищено без расшифровки: " + BrowserSidebar.num(srcLocked) + " · показано: " + BrowserSidebar.num(shown));
        status.setText(cookies.isEmpty() ? "Данные не загружены"
                : "Cookies: " + cookies.size() + " · показано: " + shown + " из " + visible.size());
        updateDetails();
        updateButtons();
        revalidate();
        repaint();
    }

    private void updateButtons() {
        if (busy) { removeBtn.setEnabled(false); removeAllBtn.setEnabled(false); exportBtn.setEnabled(false); maskBtn.setEnabled(false); selectedLabel.setText(""); return; }
        removeBtn.setEnabled(!selected.isEmpty());
        removeBtn.setText(selected.isEmpty() ? "Удалить выбранные" : "Удалить выбранные (" + selected.size() + ")");
        removeAllBtn.setEnabled(!cookies.isEmpty());
        avBtn.setEnabled(!cookies.isEmpty());
        exportBtn.setEnabled(!cookies.isEmpty());
        maskBtn.setEnabled(!cookies.isEmpty());
        mediaBtn.setEnabled(!cookies.isEmpty() || !history.isEmpty());
        selectedLabel.setText("выбрано: " + selected.size());
    }

    private List<BrowserCookies.Cookie> chosen() {
        List<BrowserCookies.Cookie> res = new ArrayList<>();
        for (BrowserCookies.Cookie c : cookies) if (selected.contains(c)) res.add(c);
        return res;
    }

    private void showMenu(BrowserCookies.Cookie c, MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Подробнее о куке", () -> showDetails(c)));
        pm.add(Theme.item("Удалить эту куку…", () -> deleteOne(c), !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать домен", () -> Theme.copyText(c.host)));
        if (!c.value.isEmpty()) pm.add(Theme.item("Копировать значение", () -> Theme.copyText(c.value)));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    private void showHistoryMenu(BrowserCookies.HistoryItem h, MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Подробнее о записи истории", () -> showHistoryDetails(h)));
        pm.add(Theme.item("Копировать заголовок", () -> Theme.copyText(h.title)));
        pm.add(Theme.item("Копировать домен", () -> Theme.copyText(h.host)));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    private void showHistoryDetails(BrowserCookies.HistoryItem h) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(h.title)).append("</b><br><br>");
        b.append("<b>Источник:</b> локальная история браузера<br>");
        b.append("<b>Браузер:</b> ").append(esc(h.browser)).append(" (").append(esc(h.profile)).append(")<br>");
        if (h.host != null && !h.host.isBlank()) b.append("<b>Домен:</b> ").append(esc(h.host)).append("<br>");
        b.append("<b>Посещений:</b> ").append(h.visits).append("<br>");
        if (h.lastVisitText != null && !h.lastVisitText.isEmpty()) b.append("<b>Посещено:</b> ").append(esc(h.lastVisitText)).append("<br>");
        b.append("<b>Медиа:</b> ").append(esc(BrowserCookies.mediaSummary(h))).append("<br><br>");
        b.append("Запись найдена по локальной истории браузера; ссылки не открывались и не проверялись.");
        Theme.info(this, "История — подробности", b.toString());
    }

    private void showDetails(BrowserCookies.Cookie c) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(c.host)).append("</b><br><br>");
        b.append("<b>Имя:</b> ").append(esc(c.name)).append("<br>");
        b.append("<b>Браузер:</b> ").append(esc(c.browser)).append(" (").append(esc(c.profile)).append(")<br>");
        b.append("<b>Путь:</b> ").append(esc(c.path)).append("<br>");
        b.append("<b>Защита:</b> ").append(esc(c.protection)).append("<br>");
        if (c.lastAccessText != null && !c.lastAccessText.isEmpty()) b.append("<b>Последний доступ:</b> ").append(esc(c.lastAccessText)).append("<br>");
        if (c.createdText != null && !c.createdText.isEmpty()) b.append("<b>Создана:</b> ").append(esc(c.createdText)).append("<br>");
        b.append("<b>Secure / HttpOnly:</b> ").append(Theme.yesNo(c.secure)).append(" / ").append(Theme.yesNo(c.httpOnly)).append("<br>");
        if (!c.mediaKinds.isEmpty()) b.append("<b>Медиа:</b> ").append(esc(BrowserCookies.mediaSummary(c))).append("<br>");
        if (!c.suspicious.isEmpty()) b.append("<b>Проверка:</b> <span style='color:#F87171'>").append(esc(BrowserCookies.suspiciousSummary(c))).append("</span><br>");
        b.append("<b>База:</b> <span style='font-family:Consolas;font-size:11px'>").append(esc(c.dbPath)).append("</span><br><br>");
        b.append("<b>Значение:</b><br><span style='font-family:Consolas;font-size:11.5px'>")
                .append(esc(shorten(c.value, 4000).isEmpty() ? "(пусто или не расшифровано)" : shorten(c.value, 4000))).append("</span>");
        Theme.info(this, "Кука — подробности", b.toString());
    }

    private void runAntivirus() {
        if (busy || cookies.isEmpty()) return;
        setBusy(true);
        status.setText("Проверка cookies антивирусом и эвристиками…");
        out.setText("Запущена проверка cookies: эвристики + ClamAV…\n");
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            int susp = 0;
            for (BrowserCookies.Cookie c : cookies) if (!c.suspicious.isEmpty()) susp++;
            String report;
            if (susp > 0) {
                StringBuilder sb = new StringBuilder("Эвристики: подозрительных cookies — " + susp + "\n");
                int n = 0;
                for (BrowserCookies.Cookie c : cookies) {
                    if (!c.suspicious.isEmpty() && n++ < 30) sb.append("• ").append(c.host).append(" / ").append(c.name).append(" — ").append(BrowserCookies.suspiciousSummary(c)).append("\n");
                }
                report = sb.toString();
            } else {
                report = "Эвристики: подозрительных cookies не найдено.\n";
            }
            String clam = BrowserCookies.scanClamAv(cookies);
            String full = report + "\n" + clam;
            SwingUtilities.invokeLater(() -> {
                out.setText(full + "\n");
                setBusy(false);
                status.setText("Проверка антивирусом завершена");
            });
        }, () -> setBusy(false));
    }

    private void deleteOne(BrowserCookies.Cookie c) {
        if (busy) return;
        String msg = "Удалить cookie <b>" + esc(c.host) + "</b> / <b>" + esc(c.name) + "</b>?"
                + "<br><br>Перед удалением закройте " + esc(c.browser) + " — база будет сохранена в data\\backups.";
        if (!Theme.confirm(this, "Удалить cookie", msg, "Удалить", true)) return;
        runDelete(List.of(c));
    }

    private void removeSelected() {
        if (busy) return;
        List<BrowserCookies.Cookie> chosen = chosen();
        if (chosen.isEmpty()) return;
        String msg = "Удалить выбранные cookies: <b>" + chosen.size() + "</b>?"
                + "<br><br>Перед удалением закройте браузеры. Будет создана резервная копия cookie-баз в data\\backups.";
        if (!Theme.confirm(this, "Удаление cookies", msg, "Удалить", true)) return;
        runDelete(chosen);
    }

    private void removeAllCookies() {
        if (busy || cookies.isEmpty()) return;
        String msg = "Удалить <b>все cookies</b> всех найденных браузеров: <b>" + cookies.size() + "</b> шт.?"
                + "<br><br>Вы выйдете из аккаунтов во всех браузерах. Перед удалением закройте браузеры. "
                + "Будет создана резервная копия баз в data\\backups.";
        if (!Theme.confirm(this, "Удалить все cookies", msg, "Удалить все", true)) return;
        runDelete(new ArrayList<>(cookies));
    }

    private void runDelete(List<BrowserCookies.Cookie> chosen) {
        setBusy(true);
        status.setText("Удаление cookies: " + chosen.size() + "…");
        out.setText("Удаление cookies: " + chosen.size() + "…\n");
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            String report = BrowserCookies.deleteCookies(chosen, notes);
            StringBuilder sb = new StringBuilder(report);
            for (String n : notes) sb.append("• ").append(n).append("\n");
            String finalText = sb.toString();
            SwingUtilities.invokeLater(() -> {
                out.setText(finalText + "\n");
                selected.clear();
                setBusy(false);
                loaded = false;
                refresh();
            });
        }, () -> setBusy(false));
    }
}
